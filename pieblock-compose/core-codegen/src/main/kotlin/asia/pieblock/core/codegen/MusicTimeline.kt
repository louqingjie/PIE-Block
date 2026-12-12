package asia.pieblock.core.codegen

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode

/**
 * 音乐生成用的一段单声部区段（对齐 Dart `MusicSegment`）。
 *
 * [pitch] 为 null 表示休止（固件用 note 0 表示静音）；[durationMs] 恒 ≥ 1。
 */
internal data class MusicSegment(val pitch: Int?, val durationMs: Int)

/**
 * 一次真正发声的区间：落在某个音符内部，范围是 `[startTick, endTick)`。
 *
 * 蜂鸣器同时只能发一个音，所以重叠音符会被裁决成单声部区间序列：同一个
 * 音符可能只有一部分出现在结果里（被后起始的音符打断）；完全没有出现在
 * 结果里的音符整段不发声（钢琴卷帘里显示为灰色）。
 */
internal data class MusicSoundingSpan(
    val noteId: String,
    val pitch: Int,
    val startTick: Int,
    val endTick: Int,
) {
    val durationTicks: Int get() = endTick - startTick
}

/**
 * 时间轴裁决：把 `MusicConfig` 里的音符按重叠策略裁成单声部序列，并换算成毫秒。
 *
 * 逐条对应 Dart `MusicTimeline`，固件音乐段、五线谱显示与卷帘灰色显示共用同一份结果。
 */
internal object MusicTimeline {
    /**
     * 按配置里的重叠策略把全部合法音符裁决成单声部发声区间。
     *
     * 规则（与卷帘灰色显示、固件音乐段一一对应）：
     * - 合法音符按起始 tick 分组处理；同一 tick 起始的一组按 [MusicConfig.overlapMode]
     *   选一个发声，其余整段不发声；
     * - 后起始的音符与前一个仍在发声的音符重叠时：
     *   - [MusicConfig.newNoteInterrupts] 勾选 → 后起始音符无条件接管，前一个音符从
     *     接管点起到结束不发声；
     *   - 未勾选 → 按策略严格比较，不更优就整条不发声；
     * - 已经被打断的音符不会在压住它的音符结束后恢复发声；
     * - 曲首没有“上一个有效发声音高”，`nearest` 退化为取最高音。
     */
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
                group.add(notes[index++])
            }
            // 前一个发声音符已经自然结束：它的区间在产出时就已经截止。
            if (sounding != null && tick >= sounding!!.endTick) sounding = null
            val pick = pick(
                group,
                config.overlapMode,
                sounding?.pitch ?: effectivePitch,
            )
            var winner: MusicNote? = null
            if (sounding == null || config.newNoteInterrupts) {
                winner = pick
            } else if (beats(
                    pick,
                    sounding!!,
                    config.overlapMode,
                    effectivePitch ?: sounding!!.pitch,
                )
            ) {
                winner = pick
            }
            if (winner == null) continue
            if (sounding != null && spans.isNotEmpty()) {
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

    /**
     * 重叠处数：同时活动音符数 ≥ 2 的极大 tick 区间的个数。
     *
     * 统计的是“重叠区域”而不是音符对数，和弦（同一时刻三个音）算一处；同一个
     * tick 上「一个音符结束、另一个音符开始」时先合并结算该 tick 的所有端点。
     */
    fun overlapCount(config: MusicConfig): Int {
        val notes = playableNotes(config)
        if (notes.size < 2) return 0
        val events = ArrayList<Pair<Int, Int>>()
        for (note in notes) {
            events.add(note.startTick to 1)
            events.add(note.endTick to -1)
        }
        events.sortWith(
            compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second },
        )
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

    /** 指定 tick 处的累计毫秒偏移（微秒，四舍五入）＝ Dart `microsecondsAtTick`。 */
    fun microsecondsAtTick(config: MusicConfig, tick: Int): Int {
        val events = config.tempoEvents.sortedBy { it.tick }
        var cursor = 0
        var tempo = if (events.isEmpty()) 500000 else events.first().microsecondsPerQuarter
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
        total += (tick - cursor).coerceIn(0, tick).toDouble() * tempo / config.ticksPerQuarter
        return dartRound(total)
    }

    /** 把发声区间折算成固件音乐段（休止按毫秒补齐，相邻同音区段合并）。 */
    fun segments(config: MusicConfig): List<MusicSegment> {
        val result = ArrayList<MusicSegment>()
        var cursorTick = 0
        for (span in soundingSpans(config)) {
            if (span.startTick > cursorTick) {
                append(
                    result,
                    null,
                    microsecondsAtTick(config, span.startTick) -
                        microsecondsAtTick(config, cursorTick),
                )
            }
            append(
                result,
                span.pitch,
                microsecondsAtTick(config, span.endTick) -
                    microsecondsAtTick(config, span.startTick),
            )
            cursorTick = span.endTick
        }
        return result
    }

    /** 合法音符，按 (起始 tick, 音高降序, id) 稳定排序。 */
    private fun playableNotes(config: MusicConfig): List<MusicNote> =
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
                    if (reference == null) {
                        preferredHigher(best, candidate)
                    } else {
                        preferredNearer(best, candidate, reference)
                    }
            }
        }
        return best
    }

    /** 后起始候选是否比正在发声的音符更优（仅在“新音符打断”未勾选时使用）。 */
    private fun beats(
        candidate: MusicNote,
        current: MusicNote,
        mode: MusicOverlapMode,
        reference: Int,
    ): Boolean = when (mode) {
        MusicOverlapMode.Highest -> candidate.pitch > current.pitch
        MusicOverlapMode.Lowest -> candidate.pitch < current.pitch
        // current 就是“上一个有效发声音高”本身（距离 0），候选不可能更近，
        // 因此取最近音阶且不勾选打断时，正在发声的音符保持。
        MusicOverlapMode.Nearest ->
            (candidate.pitch - reference).let { if (it < 0) -it else it } <
                (current.pitch - reference).let { if (it < 0) -it else it }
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
        val ad = (a.pitch - reference).let { if (it < 0) -it else it }
        val bd = (b.pitch - reference).let { if (it < 0) -it else it }
        if (ad != bd) return if (ad < bd) a else b
        return preferredHigher(a, b)
    }

    private fun preferredLonger(a: MusicNote, b: MusicNote): MusicNote {
        if (a.durationTicks != b.durationTicks) {
            return if (a.durationTicks > b.durationTicks) a else b
        }
        return if (a.id <= b.id) a else b
    }

    private fun append(target: MutableList<MusicSegment>, pitch: Int?, micros: Int) {
        val millis = dartRound(micros.toDouble() / 1000).coerceIn(1, 0x7fffffff)
        if (target.isNotEmpty() && target.last().pitch == pitch) {
            val previous = target.removeAt(target.size - 1)
            target.add(MusicSegment(pitch = pitch, durationMs = previous.durationMs + millis))
        } else {
            target.add(MusicSegment(pitch = pitch, durationMs = millis))
        }
    }
}

/** Dart `num.round()`：四舍五入、.5 时远离零（Kotlin 的 roundToInt 对负数 .5 是向 +∞）。 */
internal fun dartRound(value: Double): Int {
    val floor = kotlin.math.floor(value)
    val fraction = value - floor
    val rounded = when {
        fraction < 0.5 -> floor
        fraction > 0.5 -> floor + 1.0
        // 恰好 .5：远离零。
        value >= 0.0 -> floor + 1.0
        else -> floor
    }
    return rounded.toInt()
}
