package asia.pieblock.app.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.music.MusicTimeline
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 钢琴卷帘的纯逻辑层：工具/视窗枚举、几何换算、音符编辑操作、网格与播放头换算。
 *
 * 这一层不依赖 Compose，也不碰 [asia.pieblock.app.shell.AppController]，
 * 因此可以在 `kotlin.test` 里直接覆盖（见 `app/src/test/.../music/`）。
 * Compose 页面只负责把鼠标手势翻译成这里的函数调用，并把结果写回工程。
 *
 * 语义与 Flutter 参考实现 `lib/src/music_editor.dart` 对齐：
 * - 坐标全部用“内容坐标”（不含滚动偏移），滚动偏移由页面单独持有；
 * - 音符最短绘制宽度 8px、命中判定外扩 2px、右缘缩放区 `min(10, max(3, w*25%))`；
 * - 吸附档位是「每四分音符切 n 份」：0 = 不吸附，1/2/4/6/8 对应 1/4…1/32；
 * - 拖动时对整组选中音符统一施加 (tick, pitch) 位移，并夹到合法音高/起点范围。
 */

/** 卷帘编辑工具（对齐 Flutter `_MusicTool`）。 */
enum class MusicTool(val label: String, val iconHint: String) {
    Select("选择", "near_me"),
    Pencil("画笔", "edit"),
    Erase("删除", "delete"),
    Pan("平移", "pan_tool"),
}

/** 播放视窗跟随模式（对齐 Flutter `MusicViewportMode`）。 */
enum class MusicViewportMode(val label: String) {
    /** 固定视窗：播放头滚出屏幕也不移动滚动条。 */
    Fixed("固定视窗"),

    /** 逐页跟随：播放头越过当前页时整页跳转。 */
    Paged("逐页跟随"),

    /** 固定跟随：播放头始终保持在视窗宽度的 30% 处。 */
    Anchored("固定跟随"),
}

/** 编辑器的硬边界（与校验器/固件的合法范围一致）。 */
object MusicEditLimits {
    /** 最低 MIDI 音高（0 是固件里“休止符”的哨兵，不能作为音符）。 */
    const val MIN_PITCH: Int = 1

    /** 最高 MIDI 音高。 */
    const val MAX_PITCH: Int = 127

    /** 撤销栈上限（与 Flutter `_undo.length > 100` 一致）。 */
    const val MAX_UNDO: Int = 100

    /** 吸附档位（每四分音符切几份；0 = 不吸附）。 */
    val SNAP_DIVISORS: List<Int> = listOf(0, 1, 2, 4, 6, 8)

    /** 吸附档位文案。 */
    fun snapLabel(divisor: Int): String = when (divisor) {
        0 -> "不吸附"
        1 -> "1/4"
        2 -> "1/8"
        4 -> "1/16"
        6 -> "1/16 三连音"
        8 -> "1/32"
        else -> "1/$divisor"
    }
}

/** 音符在卷帘内容坐标里的矩形（像素）。 */
data class MusicNoteBody(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/** 内容坐标里的矩形选框（框选/命中用）。 */
data class MusicContentRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    companion object {
        /** 由任意两个角点构造（拖动框选时方向不定）。 */
        fun between(x1: Float, y1: Float, x2: Float, y2: Float): MusicContentRect =
            MusicContentRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
    }

    fun overlaps(other: MusicContentRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/**
 * 卷帘几何：tick ↔ 像素、音高 ↔ 行、音符矩形、内容尺寸。
 *
 * @param ticksPerQuarter 工程的 MIDI PPQ。
 * @param pixelsPerQuarter 当前缩放下的横向像素/四分音符（= 120 × zoom）。
 * @param rowHeight 每个音高行的像素高度（默认 18dp 换算成 px）。
 */
data class MusicRollMetrics(
    val ticksPerQuarter: Int,
    val pixelsPerQuarter: Float,
    val rowHeight: Float,
) {
    /** tick → 内容 x（像素）。 */
    fun xOfTick(tick: Int): Float = tick.toFloat() / ticksPerQuarter.coerceAtLeast(1) * pixelsPerQuarter

    /** 内容 x → tick（四舍五入到最近 tick）。 */
    fun tickAtX(x: Float): Int =
        (x / pixelsPerQuarter * ticksPerQuarter).roundToInt()

    /** 音高 → 行顶 y（像素）；127 号音在最上面一行。 */
    fun yOfPitch(pitch: Int): Float = (MusicEditLimits.MAX_PITCH - pitch) * rowHeight

    /** 内容 y → 音高（越界夹到 1…127）。 */
    fun pitchAtY(y: Float): Int {
        val raw = MusicEditLimits.MAX_PITCH - floor(y / rowHeight).toInt()
        return raw.coerceIn(MusicEditLimits.MIN_PITCH, MusicEditLimits.MAX_PITCH)
    }

    /** 一个 tick 时值对应的绘制宽度（最小 [MIN_NOTE_WIDTH]，短音符也看得见）。 */
    fun widthOfDuration(durationTicks: Int): Float =
        max(MIN_NOTE_WIDTH, durationTicks.toFloat() / ticksPerQuarter.coerceAtLeast(1) * pixelsPerQuarter)

    /** 音符在内容坐标里的矩形体。 */
    fun bodyOf(note: MusicNote): MusicNoteBody = MusicNoteBody(
        left = xOfTick(note.startTick),
        top = yOfPitch(note.pitch) + 1f,
        width = widthOfDuration(note.durationTicks),
        height = max(1f, rowHeight - 2f),
    )

    /** 卷帘内容总高（127 个音高行）。 */
    val contentHeight: Float
        get() = MusicEditLimits.MAX_PITCH * rowHeight

    /** 卷帘内容总宽（至少 16 个四分音符，且覆盖最晚结束的音符再留 4 拍）。 */
    fun contentWidth(config: MusicConfig): Float =
        xOfTick(MusicEdit.timelineTicks(config))

    companion object {
        /** 固定钢琴键栏宽度（逻辑像素，页面用 dp 布局）。 */
        const val KEYS_WIDTH: Float = 72f

        /** 顶部时间轴/事件栏高度（逻辑像素）。 */
        const val EVENT_LANE_HEIGHT: Float = 48f

        /** 音符最小绘制宽度（像素）。 */
        const val MIN_NOTE_WIDTH: Float = 8f

        /** 缩放基准：100% 时每个四分音符 120px（与 Flutter 一致）。 */
        const val BASE_PIXELS_PER_QUARTER: Float = 120f

        /** 缩放范围。 */
        const val MIN_ZOOM: Float = 0.5f
        const val MAX_ZOOM: Float = 3f

        /** 播放头在当前视窗里的目标横向位置（固定跟随时保持 30%）。 */
        const val FOLLOW_ANCHOR_FRACTION: Float = 0.3f

        /** 由 zoom 换算出 pixelsPerQuarter。 */
        fun pixelsPerQuarterFor(zoom: Float): Float =
            BASE_PIXELS_PER_QUARTER * zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }
}

/** 一次粘贴的结果：新配置 + 新增音符（页面随后把它们设为选中）。 */
data class MusicPasteResult(val config: MusicConfig, val pasted: List<MusicNote>)

/**
 * 音符编辑的纯函数集合。
 *
 * 所有函数都返回新 [MusicConfig]（或新的音符列表），不修改入参，方便撤销栈/测试。
 */
object MusicEdit {
    // ------------------------------------------------------------------
    // 吸附与时间换算
    // ------------------------------------------------------------------

    /** 当前吸附档位下，一个“格”是多少 tick；不吸附时为 1。 */
    fun snapTicks(config: MusicConfig, divisor: Int): Int {
        if (divisor <= 0) return 1
        val ppq = config.ticksPerQuarter.coerceAtLeast(1)
        return max(1, ppq / divisor)
    }

    /** 把 tick 吸附到最近的格（四舍五入，结果不小于 0）。 */
    fun snapTick(tick: Int, snapTicks: Int): Int {
        if (snapTicks <= 1) return max(0, tick)
        val snapped = (tick.toFloat() / snapTicks).roundToInt() * snapTicks
        return max(0, snapped)
    }

    /** 卷帘内容的最晚 tick：至少 16 个四分音符，且最后一个音符结束后再留 4 拍。 */
    fun timelineTicks(config: MusicConfig): Int {
        val ppq = config.ticksPerQuarter.coerceAtLeast(1)
        val lastEnd = config.notes.maxOfOrNull { it.endTick } ?: 0
        return max(ppq * 16, lastEnd + ppq * 4)
    }

    /**
     * 微秒 → tick（二分查找，考虑速度事件）。
     *
     * 与 Flutter `_tickAtMicros` 等价；用于把音频播放位置换算成播放头 tick。
     */
    fun tickAtMicros(config: MusicConfig, micros: Long): Int {
        var low = 0
        var high = timelineTicks(config)
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (MusicTimeline.microsecondsAtTick(config, middle) <= micros) {
                low = middle
            } else {
                high = middle - 1
            }
        }
        return low
    }

    /** 毫秒 → tick（音频播放位置换算用）。 */
    fun tickAtMillis(config: MusicConfig, millis: Long): Int =
        tickAtMicros(config, millis * 1000L)

    /** tick 落在哪个拍号事件下（缺失时回退 4/4）。 */
    fun meterAtTick(config: MusicConfig, tick: Int): TimeSignatureEvent {
        val events = config.timeSignatureEvents
        if (events.isEmpty()) return TimeSignatureEvent(0, 4, 4)
        return events.filter { it.tick <= tick }.maxByOrNull { it.tick }
            ?: events.minByOrNull { it.tick } ?: TimeSignatureEvent(0, 4, 4)
    }

    /** 一个拍号下的一小节 tick 数（与固件/五线谱同一公式）。 */
    fun barTicks(meter: TimeSignatureEvent, ticksPerQuarter: Int): Int {
        val ppq = ticksPerQuarter.coerceAtLeast(1)
        val beatTicks = max(1, ppq * 4 / max(1, meter.denominator))
        return beatTicks * max(1, meter.numerator)
    }

    /** 播放头位置的小节:拍文案（小节从 1 开始；拍号事件中途切换也能正确换算）。 */
    fun barBeatLabel(config: MusicConfig, tick: Int): String {
        val meters = config.timeSignatureEvents.ifEmpty {
            listOf(TimeSignatureEvent(0, 4, 4))
        }.sortedBy { it.tick }
        var active = meters.first()
        var segmentStart = 0
        for (meter in meters) {
            if (meter.tick <= tick) {
                active = meter
                segmentStart = meter.tick
            }
        }
        val barTicks = barTicks(active, config.ticksPerQuarter)
        val beatTicks = max(1, barTicks / max(1, active.numerator))
        val offset = (tick - segmentStart).coerceAtLeast(0)
        val bar = offset / barTicks + segmentStart / barTicks
        val beat = (offset % barTicks) / beatTicks
        return "${bar + 1}:${beat + 1}"
    }

    /** 直接用拍号参数换算小节:拍文案（谱面预览只有“首个拍号”信息时用）。 */
    fun barBeatLabel(
        ticksPerQuarter: Int,
        numerator: Int,
        denominator: Int,
        tick: Int,
    ): String {
        val barTicks = barTicks(
            TimeSignatureEvent(tick = 0, numerator = numerator, denominator = denominator),
            ticksPerQuarter,
        )
        val beatTicks = max(1, barTicks / max(1, numerator))
        val safeTick = tick.coerceAtLeast(0)
        return "${safeTick / barTicks + 1}:${(safeTick % barTicks) / beatTicks + 1}"
    }

    // ------------------------------------------------------------------
    // 音符增删改
    // ------------------------------------------------------------------

    /** 追加一个音符（音高/起点/时值都夹到合法范围）。 */
    fun addNote(
        config: MusicConfig,
        pitch: Int,
        startTick: Int,
        durationTicks: Int,
        id: String,
    ): MusicConfig {
        val note = MusicNote(
            id = id,
            pitch = pitch.coerceIn(MusicEditLimits.MIN_PITCH, MusicEditLimits.MAX_PITCH),
            startTick = max(0, startTick),
            durationTicks = max(1, durationTicks),
        )
        return config.copy(notes = config.notes + note)
    }

    /** 用同 id 的新音符替换旧音符；不存在时原样返回。 */
    fun replaceNote(config: MusicConfig, note: MusicNote): MusicConfig {
        if (config.notes.none { it.id == note.id }) return config
        return config.copy(
            notes = config.notes.map { if (it.id == note.id) note else it },
        )
    }

    /** 删除指定 id 的音符（空集合原样返回）。 */
    fun deleteNotes(config: MusicConfig, ids: Set<String>): MusicConfig {
        if (ids.isEmpty()) return config
        val remaining = config.notes.filterNot { it.id in ids }
        if (remaining.size == config.notes.size) return config
        return config.copy(notes = remaining)
    }

    /**
     * 整组平移：`originals` 是按下那一刻的音符快照，`deltaTick` / `deltaPitch`
     * 已由调用方夹到合法范围（见 [clampTickDelta] / [clampPitchDelta]）。
     */
    fun moveNotes(
        config: MusicConfig,
        originals: Map<String, MusicNote>,
        deltaTick: Int,
        deltaPitch: Int,
    ): MusicConfig {
        if (originals.isEmpty() || (deltaTick == 0 && deltaPitch == 0)) return config
        return config.copy(
            notes = config.notes.map { note ->
                val origin = originals[note.id] ?: return@map note
                note.copy(
                    startTick = max(0, origin.startTick + deltaTick),
                    pitch = (origin.pitch + deltaPitch)
                        .coerceIn(MusicEditLimits.MIN_PITCH, MusicEditLimits.MAX_PITCH),
                )
            },
        )
    }

    /**
     * 修改单个音符的时值（夹到 1 tick 以上；页面会先吸附再调用）。
     *
     * @return 时值为正的新配置；音符不存在或时值没变时原样返回。
     */
    fun resizeNote(config: MusicConfig, noteId: String, durationTicks: Int): MusicConfig {
        val note = config.notes.firstOrNull { it.id == noteId } ?: return config
        val next = durationTicks.coerceAtLeast(1)
        if (next == note.durationTicks) return config
        return replaceNote(config, note.copy(durationTicks = next))
    }

    /** 平移量下限：不能让任何一个选中音符的起点变成负数。 */
    fun clampTickDelta(originals: Collection<MusicNote>, delta: Int): Int =
        max(delta, -(originals.minOfOrNull { it.startTick } ?: 0))

    /** 平移量上下限：不能让任何一个选中音符的音高越界。 */
    fun clampPitchDelta(originals: Collection<MusicNote>, delta: Int): Int {
        if (originals.isEmpty()) return delta
        val lowest = originals.minOf { it.pitch }
        val highest = originals.maxOf { it.pitch }
        return delta.coerceIn(
            MusicEditLimits.MIN_PITCH - lowest,
            MusicEditLimits.MAX_PITCH - highest,
        )
    }

    // ------------------------------------------------------------------
    // 选择 / 剪贴板
    // ------------------------------------------------------------------

    /** 全选（Ctrl+A）：所有音符都是可编辑、可发声候选。 */
    fun allNoteIds(config: MusicConfig): Set<String> = config.notes.mapTo(LinkedHashSet()) { it.id }

    /**
     * 把选区里已经不存在的 id 清掉（撤销/重做/删除后调用）。
     */
    fun pruneSelection(selection: Set<String>, config: MusicConfig): Set<String> {
        if (selection.isEmpty()) return selection
        val existing = allNoteIds(config)
        val next = selection.filter { it in existing }.toSet()
        return if (next.size == selection.size) selection else next
    }

    /**
     * 复制选中音符：按（起始 tick ↑，音高 ↓，id ↑）排序，并把起始 tick 归一化到
     * 最小时刻（相对偏移），粘贴时整块落到播放头。
     */
    fun normalizedClipboard(config: MusicConfig, ids: Set<String>): List<MusicNote> {
        val copies = config.notes.filter { it.id in ids }.sortedWith(
            compareBy<MusicNote> { it.startTick }
                .thenByDescending { it.pitch }
                .thenBy { it.id },
        )
        if (copies.isEmpty()) return emptyList()
        val baseTick = copies.first().startTick
        return copies.map { it.copy(startTick = it.startTick - baseTick) }
    }

    /**
     * 粘贴：整块从 `baseTick`（页面已吸附到网格）开始落下，保持相对时刻与音高。
     *
     * @param idPrefix 新 id 前缀（页面用时间戳生成，保证多次粘贴不撞 id）。
     */
    fun paste(
        config: MusicConfig,
        clipboard: List<MusicNote>,
        baseTick: Int,
        idPrefix: String,
    ): MusicPasteResult {
        if (clipboard.isEmpty()) return MusicPasteResult(config, emptyList())
        val start = max(0, baseTick)
        val pasted = clipboard.mapIndexed { index, source ->
            source.copy(
                id = "$idPrefix$index",
                startTick = start + source.startTick,
            )
        }
        return MusicPasteResult(config.copy(notes = config.notes + pasted), pasted)
    }

    /** tick 落在哪个音符内部（用于点击定位；多个重叠时取最晚结束的）。 */
    fun noteAtTick(config: MusicConfig, pitch: Int, tick: Int): MusicNote? =
        config.notes.lastOrNull { it.pitch == pitch && tick in it.startTick until it.endTick }

    // ------------------------------------------------------------------
    // 命中 / 框选
    // ------------------------------------------------------------------

    /**
     * 命中测试：按绘制顺序倒序查找（后画的音符优先被点中）。
     *
     * @param inflate 命中矩形外扩像素（Flutter 用 2）。
     */
    fun hitTest(
        config: MusicConfig,
        metrics: MusicRollMetrics,
        x: Float,
        y: Float,
        inflate: Float = 2f,
    ): MusicNote? {
        for (note in config.notes.asReversed()) {
            val body = metrics.bodyOf(note)
            if (x >= body.left - inflate && x <= body.right + inflate &&
                y >= body.top - inflate && y <= body.bottom + inflate
            ) {
                return note
            }
        }
        return null
    }

    /** 音符右缘缩放热区宽度：`min(10, max(3, 宽度的 25%))`，短音符也留得下可拖区域。 */
    fun resizeZoneWidth(body: MusicNoteBody): Float =
        min(10f, max(3f, body.width * 0.25f))

    /** 框选：与矩形重叠的全部音符 id。 */
    fun notesInRect(
        config: MusicConfig,
        metrics: MusicRollMetrics,
        rect: MusicContentRect,
    ): Set<String> {
        val result = LinkedHashSet<String>()
        for (note in config.notes) {
            val body = metrics.bodyOf(note)
            val noteRect = MusicContentRect(body.left, body.top, body.right, body.bottom)
            if (noteRect.overlaps(rect)) result.add(note.id)
        }
        return result
    }

    /** 框选也算“命中”把音符纳入：完全包含更直观？这里用重叠语义，便于拖拽大框。 */
    fun rectForNotes(
        config: MusicConfig,
        metrics: MusicRollMetrics,
        ids: Set<String>,
    ): MusicContentRect? {
        val notes = config.notes.filter { it.id in ids }
        if (notes.isEmpty()) return null
        val bodies = notes.map { metrics.bodyOf(it) }
        return MusicContentRect(
            left = bodies.minOf { it.left },
            top = bodies.minOf { it.top },
            right = bodies.maxOf { it.right },
            bottom = bodies.maxOf { it.bottom },
        )
    }
}

/** 卷帘时值网格里的一条竖线（beat = 拍线，bar = 小节线）。 */
data class MusicGridLine(val tick: Int, val bar: Boolean, val barIndex: Int)

/**
 * 时间轴网格（拍线/小节线）的纯计算：按拍号事件分段，中途变拍号也能正确排布。
 *
 * 页面只负责把 tick 换算成像素后画线；这里保证「强拍/小节线/小节号」语义
 * 与固件五线谱的 `barTicks` 同源。
 */
object MusicTimelineGrid {
    /** 最多产出多少条线（防止异常工程把 UI 卡死）。 */
    private const val MAX_LINES: Int = 20000

    /**
     * 计算 `0..upToTick` 范围内的拍线。
     *
     * @return 按 tick 升序的线表；`bar == true` 的是小节线，`barIndex` 从 1 开始。
     */
    fun lines(config: MusicConfig, upToTick: Int): List<MusicGridLine> {
        val ppq = config.ticksPerQuarter.coerceAtLeast(1)
        val sorted = config.timeSignatureEvents.sortedBy { it.tick }
        val fallbackMeter = TimeSignatureEvent(tick = 0, numerator = 4, denominator = 4)
        // 首段没有从 tick 0 开始时（工程尚未通过校验），先按 4/4 补齐 0 起的网格，
        // 保证卷帘在任何配置下都有拍线可画。
        val meters = buildList {
            if (sorted.isEmpty() || sorted.first().tick > 0) add(fallbackMeter)
            addAll(sorted.filter { it.tick >= 0 })
        }
        val result = ArrayList<MusicGridLine>()
        var barIndex = 0
        for ((index, meter) in meters.withIndex()) {
            val nextStart = meters.getOrNull(index + 1)?.tick
            // 本段拍线覆盖 [meter.tick, nextStart)；最后一段覆盖到 upToTick。
            val segmentEndExclusive = nextStart ?: (upToTick + 1)
            val beatTicks = max(1, ppq * 4 / max(1, meter.denominator))
            val barTicks = beatTicks.toLong() * max(1, meter.numerator)
            var tick = max(0, meter.tick).toLong()
            while (tick <= upToTick && tick < segmentEndExclusive &&
                result.size < MAX_LINES
            ) {
                val isBar = (tick - meter.tick) % barTicks == 0L
                if (isBar) barIndex++
                result.add(MusicGridLine(tick = tick.toInt(), bar = isBar, barIndex = barIndex))
                tick += beatTicks
            }
        }
        return result
    }
}

/**
 * 播放视窗跟随：根据播放头位置计算新的横向滚动偏移（纯函数）。
 *
 * 页面在播放轮询里调用，测试覆盖三种模式的边界行为。
 *
 * @param panX 当前横向滚动偏移（像素）。
 * @param playheadX 播放头内容 x（像素）。
 * @param viewportWidth 视窗宽度（像素）。
 * @param previousTick 上一帧播放头 tick（用于识别循环回到开头）。
 * @param tick 当前播放头 tick。
 * @param contentWidth 内容总宽（像素）。
 */
fun followPanX(
    mode: MusicViewportMode,
    panX: Float,
    playheadX: Float,
    viewportWidth: Float,
    previousTick: Int,
    tick: Int,
    contentWidth: Float,
): Float {
    val maxPan = max(0f, contentWidth - viewportWidth)
    if (viewportWidth <= 0f) return clampPanX(panX, maxPan)
    return when (mode) {
        MusicViewportMode.Fixed -> clampPanX(panX, maxPan)
        MusicViewportMode.Paged -> {
            val looped = tick < previousTick
            val visible = playheadX >= panX && playheadX < panX + viewportWidth
            if (looped || !visible) {
                val page = floor(playheadX / viewportWidth).coerceAtLeast(0f)
                clampPanX(page * viewportWidth, maxPan)
            } else {
                clampPanX(panX, maxPan)
            }
        }
        MusicViewportMode.Anchored ->
            clampPanX(
                playheadX - viewportWidth * MusicRollMetrics.FOLLOW_ANCHOR_FRACTION,
                maxPan,
            )
    }
}

/** 把横向滚动偏移夹到合法范围。 */
fun clampPanX(panX: Float, maxPan: Float): Float = panX.coerceIn(0f, max(0f, maxPan))

/** 把纵向滚动偏移夹到合法范围。 */
fun clampPanY(panY: Float, maxPan: Float): Float = panY.coerceIn(0f, max(0f, maxPan))

// ---------------------------------------------------------------------------
// 展示小工具（工具栏/状态栏/预览页共用）
// ---------------------------------------------------------------------------

/** 八度内黑键的音级（pitch % 12）。 */
val MUSIC_BLACK_PITCH_CLASSES: Set<Int> = setOf(1, 3, 6, 8, 10)

/** 该音高在钢琴上是否黑键。 */
fun isBlackPitch(pitch: Int): Boolean = (pitch % 12) in MUSIC_BLACK_PITCH_CLASSES

/** 音高可读名（C4 = 60、A4 = 69；黑键用 ♯ 拼音名，与卷帘左侧标签同源）。 */
fun pitchName(pitch: Int): String {
    val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val pitchClass = ((pitch % 12) + 12) % 12
    val octave = pitch / 12 - 1
    return names[pitchClass] + octave
}

/** 毫秒 → `m:ss.d` 文案（总时长/播放位置展示）。 */
fun formatMillis(millis: Long): String {
    val safe = millis.coerceAtLeast(0)
    val totalSeconds = (safe + 50) / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/** BPM 展示：保留两位小数去掉多余的 0（例如 120、119.88）。 */
fun formatBpm(microsecondsPerQuarter: Int): String {
    if (microsecondsPerQuarter <= 0) return "—"
    val bpm = 60_000_000.0 / microsecondsPerQuarter
    val rounded = (bpm * 100).roundToInt() / 100.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}

// ---------------------------------------------------------------------------
// 撤销栈
// ---------------------------------------------------------------------------

/**
 * 撤销/重做栈（快照式，保存整份 [MusicConfig]）。
 *
 * 用 Compose 快照状态承载栈长度，页面里的“撤销可用”按钮无需额外刷新；
 * 逻辑本身与 UI 无关，单元测试可直接驱动。
 */
class MusicUndoHistory(private val limit: Int = MusicEditLimits.MAX_UNDO) {
    private val undoStack = ArrayDeque<MusicConfig>()
    private val redoStack = ArrayDeque<MusicConfig>()

    /** 可撤销的步数（变更时触发重组）。 */
    var undoCount by mutableStateOf(0)
        private set

    /** 可重做的步数（变更时触发重组）。 */
    var redoCount by mutableStateOf(0)
        private set

    val canUndo: Boolean get() = undoCount > 0

    val canRedo: Boolean get() = redoCount > 0

    /** 记录一次修改：把修改前的配置压栈，并清空重做栈。 */
    fun record(previous: MusicConfig) {
        undoStack.addLast(previous)
        while (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
        undoCount = undoStack.size
        redoCount = 0
    }

    /**
     * 撤销：弹出上一份快照并返回；当前配置压入重做栈。
     *
     * @return 要恢复的配置；无历史时返回 `null`。
     */
    fun undo(current: MusicConfig): MusicConfig? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        undoCount = undoStack.size
        redoCount = redoStack.size
        return previous
    }

    /**
     * 重做：弹出重做栈里的配置并返回；当前配置压回撤销栈。
     *
     * @return 要恢复的配置；无历史时返回 `null`。
     */
    fun redo(current: MusicConfig): MusicConfig? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        while (undoStack.size > limit) undoStack.removeFirst()
        undoCount = undoStack.size
        redoCount = redoStack.size
        return next
    }

    /** 清空两侧历史（重新导入 MIDI / 换工程时用）。 */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
        undoCount = 0
        redoCount = 0
    }

    /** 测试/调试用：撤销栈里的快照只读副本。 */
    fun undoSnapshots(): List<MusicConfig> = undoStack.toList()

    /** 测试/调试用：重做栈里的快照只读副本。 */
    fun redoSnapshots(): List<MusicConfig> = redoStack.toList()
}
