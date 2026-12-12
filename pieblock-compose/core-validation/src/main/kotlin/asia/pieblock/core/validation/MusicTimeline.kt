package asia.pieblock.core.validation

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 校验器需要的音乐时间线子集（对齐 Dart `MusicTimeline`）。
 *
 * `core-validation` 不依赖 `core-music` 模块，因此这里只移植校验用得到的部分：
 * 单声部发声区间的裁决、重叠处数、片段与总时长。逐条规则、排序稳定性与文案都
 * 与 `packages/pieblock_core/lib/src/music.dart` 保持一致；后续 `core-music`
 * 落地后可以替换为共享实现（校验口径不变）。
 */
internal object ValidationMusicTimeline {
    /** 一段连续发声或不发声的区间；`pitch == null` 表示静音。 */
    data class MusicSegment(val pitch: Int?, val durationMs: Long)

    /** 一次真正发声的区间 `[startTick, endTick)`。 */
    data class MusicSoundingSpan(
        val noteId: String,
        val pitch: Int,
        val startTick: Int,
        val endTick: Int,
    ) {
        val durationTicks: Int get() = endTick - startTick
    }

    /**
     * 重叠处数：同时活动音符数 ≥ 2 的极大 tick 区间个数（和弦算一处）。
     */
    fun overlapCount(config: MusicConfig): Int {
        val notes = playableNotes(config)
        if (notes.size < 2) return 0
        val events = ArrayList<Pair<Int, Int>>(notes.size * 2)
        for (note in notes) {
            events.add(note.startTick to 1)
            events.add(note.endTick to -1)
        }
        events.sortWith(compareBy({ it.first }, { it.second }))
        var active = 0
        var count = 0
        var overlapping = false
        var index = 0
        while (index < events.size) {
            val tick = events[index].first
            while (index < events.size && events[index].first == tick) {
                active += events[index].second
                index++
            }
            if (active >= 2) {
                if (!overlapping) {
                    count++
                    overlapping = true
                }
            } else {
                overlapping = false
            }
        }
        return count
    }

    /** 按配置里的重叠策略把全部合法音符裁决成单声部发声区间。 */
    fun soundingSpans(config: MusicConfig): List<MusicSoundingSpan> {
        val notes = playableNotes(config)
        val spans = ArrayList<MusicSoundingSpan>()
        var sounding: MusicNote? = null
        var effectivePitch: Int? = null
        var index = 0
        while (index < notes.size) {
            val tick = notes[index].startTick
            val group = ArrayList<MusicNote>()
            while (index < notes.size && notes[index].startTick == tick) {
                group.add(notes[index])
                index++
            }
            // 前一个发声音符已经自然结束：它的区间在产出时就已经截止。
            if (sounding != null && tick >= sounding.endTick) sounding = null
            val active = sounding
            val pick = pick(group, config.overlapMode, active?.pitch ?: effectivePitch)
            var winner: MusicNote? = null
            if (active == null || config.newNoteInterrupts) {
                winner = pick
            } else if (beats(pick, active, config.overlapMode, effectivePitch ?: active.pitch)) {
                winner = pick
            }
            if (winner == null) continue
            if (active != null && spans.isNotEmpty()) {
                val last = spans.removeAt(spans.size - 1)
                // 组按起始 tick 严格递增处理，接管点必然晚于上一段的起点。
                if (tick > last.startTick) {
                    spans.add(
                        MusicSoundingSpan(
                            noteId = last.noteId,
                            pitch = last.pitch,
                            startTick = last.startTick,
                            endTick = tick,
                        ),
                    )
                }
            }
            spans.add(
                MusicSoundingSpan(
                    noteId = winner.id,
                    pitch = winner.pitch,
                    startTick = tick,
                    endTick = winner.endTick,
                ),
            )
            sounding = winner
            effectivePitch = winner.pitch
        }
        return spans
    }

    /** 按发声区间把曲目切成「发声/静音」片段，相邻同音高片段合并。 */
    fun segments(config: MusicConfig): List<MusicSegment> {
        val result = ArrayList<MusicSegment>()
        var cursorTick = 0
        for (span in soundingSpans(config)) {
            if (span.startTick > cursorTick) {
                append(
                    result,
                    null,
                    microsecondsAtTick(config, span.startTick) - microsecondsAtTick(config, cursorTick),
                )
            }
            append(
                result,
                span.pitch,
                microsecondsAtTick(config, span.endTick) - microsecondsAtTick(config, span.startTick),
            )
            cursorTick = span.endTick
        }
        return result
    }

    /** 某个 tick 对应的绝对时间（微秒），与 Dart `MusicTimeline.microsecondsAtTick` 一致。 */
    fun microsecondsAtTick(config: MusicConfig, tick: Int): Long {
        val events = config.tempoEvents.sortedBy { it.tick }
        var cursor = 0
        var tempo = if (events.isEmpty()) 500_000 else events.first().microsecondsPerQuarter
        var total = 0.0
        for (event in events) {
            if (event.tick <= 0) {
                tempo = event.microsecondsPerQuarter
                continue
            }
            if (event.tick >= tick) break
            total += (event.tick - cursor).toDouble() * tempo / config.ticksPerQuarter
            cursor = event.tick
            tempo = event.microsecondsPerQuarter
        }
        // Dart `(tick - cursor).clamp(0, tick)`：tick >= 0 时等价于 coerceIn(0, tick)。
        val tail = if (tick >= 0) (tick - cursor).coerceIn(0, tick) else 0
        total += tail.toDouble() * tempo / config.ticksPerQuarter
        return dartRound(total)
    }

    /** 合法音符，按 (起始 tick, 音高降序, id) 稳定排序。 */
    fun playableNotes(config: MusicConfig): List<MusicNote> =
        config.notes
            .filter { note ->
                note.startTick >= 0 &&
                    note.durationTicks > 0 &&
                    note.pitch >= 1 &&
                    note.pitch <= 127
            }
            .sortedWith(
                compareBy<MusicNote> { it.startTick }
                    .thenByDescending { it.pitch }
                    .thenBy { it.id },
            )

    /** 同一 tick 组内挑一个发声候选。 */
    private fun pick(group: List<MusicNote>, mode: MusicOverlapMode, reference: Int?): MusicNote {
        var best = group.first()
        for (candidate in group.drop(1)) {
            best = when (mode) {
                MusicOverlapMode.Highest -> preferredHigher(best, candidate)
                MusicOverlapMode.Lowest -> preferredLower(best, candidate)
                MusicOverlapMode.Nearest ->
                    if (reference == null) preferredHigher(best, candidate) else preferredNearer(best, candidate, reference)
            }
        }
        return best
    }

    /** 后起始候选是否比正在发声的音符更优（仅在「新音符打断」未勾选时使用）。 */
    private fun beats(
        candidate: MusicNote,
        current: MusicNote,
        mode: MusicOverlapMode,
        reference: Int,
    ): Boolean = when (mode) {
        MusicOverlapMode.Highest -> candidate.pitch > current.pitch
        MusicOverlapMode.Lowest -> candidate.pitch < current.pitch
        // current 就是「上一个有效发声音高」本身（距离 0），候选不可能更近。
        MusicOverlapMode.Nearest ->
            abs(candidate.pitch - reference) < abs(current.pitch - reference)
    }

    private fun preferredHigher(a: MusicNote, b: MusicNote): MusicNote {
        if (a.pitch != b.pitch) return if (a.pitch > b.pitch) a else b
        return preferredLonger(a, b)
    }

    private fun preferredLower(a: MusicNote, b: MusicNote): MusicNote {
        if (a.pitch != b.pitch) return if (a.pitch < b.pitch) a else b
        return preferredLonger(a, b)
    }

    private fun preferredNearer(a: MusicNote, b: MusicNote, reference: Int): MusicNote {
        val ad = abs(a.pitch - reference)
        val bd = abs(b.pitch - reference)
        if (ad != bd) return if (ad < bd) a else b
        return preferredHigher(a, b)
    }

    private fun preferredLonger(a: MusicNote, b: MusicNote): MusicNote {
        if (a.durationTicks != b.durationTicks) {
            return if (a.durationTicks > b.durationTicks) a else b
        }
        return if (a.id <= b.id) a else b
    }

    private fun append(target: MutableList<MusicSegment>, pitch: Int?, micros: Long) {
        val millis = dartRound(micros.toDouble() / 1000.0).coerceIn(1L, 0x7fffffffL)
        if (target.isNotEmpty() && target.last().pitch == pitch) {
            val previous = target.removeAt(target.size - 1)
            target.add(MusicSegment(pitch, previous.durationMs + millis))
        } else {
            target.add(MusicSegment(pitch, millis))
        }
    }
}

/** Dart `double.round()`：四舍五入、.5 远离 0。 */
internal fun dartRound(value: Double): Long = if (value >= 0.0) {
    floor(value + 0.5).toLong()
} else {
    ceil(value - 0.5).toLong()
}
