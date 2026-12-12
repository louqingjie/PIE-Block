package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode

/**
 * 蜂鸣器片段：音高为 `null` 表示静音。
 *
 * 对齐 Dart `MusicSegment`；[durationMs] 与固件 `musicSegments` 表里的时长一致，
 * 相邻同音高的发声音符会被合并成一个片段。
 */
data class MusicSegment(
    /** 发声的音高（1…127）；`null` 表示静音间隔。 */
    val pitch: Int?,
    /** 片段时长（毫秒，≥1）。 */
    val durationMs: Int,
)

/**
 * 一次真正发声的区间：落在某个音符内部，范围是 `[startTick, endTick)`。
 *
 * 蜂鸣器同时只能发一个音，所以重叠音符会被裁决成单声部区间序列：同一个音符
 * 可能只有一部分出现在结果里（被后起始的音符打断）；完全没有出现在结果里的
 * 音符整段不发声（卷帘里显示为灰色）。
 */
data class MusicSoundingSpan(
    val noteId: String,
    val pitch: Int,
    val startTick: Int,
    val endTick: Int,
) {
    val durationTicks: Int get() = endTick - startTick
}

/**
 * 音乐时间轴：重叠裁决、发声区间、重叠计数、tick→微秒换算与蜂鸣器片段。
 *
 * 与 Dart `music.dart` / Rust `music.rs` 逐行为对齐；音乐编辑器 UI 与固件代码生成
 * 共用同一份裁决结果，保证「卷帘灰色显示 / 试听 / 烧录」三处一致。
 */
object MusicTimeline {
    /**
     * 按配置里的重叠策略把全部合法音符裁决成单声部发声区间。
     *
     * 规则（与卷帘灰色显示、固件音乐段一一对应）：
     * - 合法音符按起始 tick 分组处理；同一 tick 起始的一组按 [MusicConfig.overlapMode]
     *   选一个发声，其余整段不发声；
     * - 后起始的音符与前一个仍在发声的音符重叠时：
     *   - [MusicConfig.newNoteInterrupts] 勾选 → 后起始音符无条件接管，
     *     前一个音符从接管点起到结束不发声；
     *   - 未勾选 → 按策略严格比较（取高音/取低音看音高，取最近音阶看与
     *     「上一个有效发声音高」的距离，而正在发声的音符本身就是该音高，
     *     所以等同于「后起始音符让位」），不更优就整条不发声；
     * - 已经被打断的音符不会在压住它的音符结束后恢复发声；
     * - 曲首没有「上一个有效发声音高」，`nearest` 退化为取最高音。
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
            val soundingBeforeGroup = sounding
            if (soundingBeforeGroup != null && tick >= soundingBeforeGroup.endTick) sounding = null
            val current = sounding
            val pick = pick(group, config.overlapMode, current?.pitch ?: effectivePitch)
            var winner: MusicNote? = null
            if (current == null || config.newNoteInterrupts) {
                winner = pick
            } else if (beats(pick, current, config.overlapMode, effectivePitch ?: current.pitch)) {
                winner = pick
            }
            if (winner == null) continue
            if (current != null && spans.isNotEmpty()) {
                val last = spans.removeAt(spans.size - 1)
                // 组按起始 tick 严格递增处理，接管点必然晚于上一段的起点。
                if (tick > last.startTick) {
                    spans.add(last.copy(endTick = tick))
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
     * 用于工具栏的「N 处重叠」提示与校验器警告，统计的是「重叠区域」而不是
     * 音符对数，和弦（同一时刻三个音）算一处。同一个 tick 上「一个音符结束、
     * 另一个音符开始」时先合并结算该 tick 的所有端点，因此连续重叠段（如
     * A 持续、B 结束后 C 紧接着开始）仍算一处。
     */
    fun overlapCount(config: MusicConfig): Int {
        val notes = playableNotes(config)
        if (notes.size < 2) return 0
        val events = ArrayList<Pair<Int, Int>>(notes.size * 2)
        for (note in notes) {
            events.add(note.startTick to 1)
            events.add(note.endTick to -1)
        }
        events.sortWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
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

    /**
     * 某 tick 对应的微秒数（考虑速度事件）。
     *
     * 与 Dart `MusicTimeline.microsecondsAtTick` 相同：tick ≤ 0 的变速事件直接
     * 覆盖起点速度；其余事件按 `[cursor, event.tick)` 区间累计。
     */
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
            // 用 Long 做 tick×tempo 的中间乘积：Dart int 无上限，Int 乘积在长曲目
            // （tick 较大）会溢出，导致毫秒时长错乱。
            total += (event.tick - cursor).toLong() * tempo.toLong() /
                config.ticksPerQuarter.toDouble()
            cursor = event.tick
            tempo = event.microsecondsPerQuarter
        }
        val delta = (tick - cursor).coerceAtLeast(0)
        total += delta.toLong() * tempo.toLong() / config.ticksPerQuarter.toDouble()
        return Math.round(total)
    }

    /**
     * 蜂鸣器播放片段序列（对齐固件 Keil 回退分支的 `musicSegments` 表）。
     *
     * 空白区间折算成 [MusicSegment.pitch] 为 `null` 的静音段；相邻同音高片段
     * 自动合并。
     */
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
                    note.pitch in 1..127
            }
            .sortedWith(
                compareBy<MusicNote> { it.startTick }
                    .thenByDescending { it.pitch }
                    .thenBy { it.id },
            )

    /** 同一 tick 组内挑一个发声候选。 */
    private fun pick(
        group: List<MusicNote>,
        mode: MusicOverlapMode,
        reference: Int?,
    ): MusicNote {
        var best = group.first()
        for (candidate in group.subList(1, group.size)) {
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

    /** 后起始候选是否比正在发声的音符更优（仅在「新音符打断」未勾选时使用）。 */
    private fun beats(
        candidate: MusicNote,
        current: MusicNote,
        mode: MusicOverlapMode,
        reference: Int,
    ): Boolean = when (mode) {
        MusicOverlapMode.Highest -> candidate.pitch > current.pitch
        MusicOverlapMode.Lowest -> candidate.pitch < current.pitch
        // current 就是「上一个有效发声音高」本身（距离 0），候选不可能更近，
        // 因此取最近音阶且不勾选打断时，正在发声的音符保持。
        MusicOverlapMode.Nearest ->
            (candidate.pitch - reference).absoluteValue() <
                (current.pitch - reference).absoluteValue()
    }

    private fun preferredHigher(a: MusicNote, b: MusicNote): MusicNote =
        if (a.pitch != b.pitch) {
            if (a.pitch > b.pitch) a else b
        } else {
            preferredLonger(a, b)
        }

    private fun preferredLower(a: MusicNote, b: MusicNote): MusicNote =
        if (a.pitch != b.pitch) {
            if (a.pitch < b.pitch) a else b
        } else {
            preferredLonger(a, b)
        }

    private fun preferredNearer(a: MusicNote, b: MusicNote, reference: Int): MusicNote {
        val distanceA = (a.pitch - reference).absoluteValue()
        val distanceB = (b.pitch - reference).absoluteValue()
        if (distanceA != distanceB) return if (distanceA < distanceB) a else b
        return preferredHigher(a, b)
    }

    private fun preferredLonger(a: MusicNote, b: MusicNote): MusicNote =
        if (a.durationTicks != b.durationTicks) {
            if (a.durationTicks > b.durationTicks) a else b
        } else {
            if (a.id <= b.id) a else b
        }

    private fun append(target: MutableList<MusicSegment>, pitch: Int?, micros: Long) {
        val millis = (micros.toDouble() / 1000.0).roundToIntClamped()
        if (target.isNotEmpty() && target.last().pitch == pitch) {
            val previous = target.removeAt(target.size - 1)
            target.add(MusicSegment(pitch = pitch, durationMs = previous.durationMs + millis))
        } else {
            target.add(MusicSegment(pitch = pitch, durationMs = millis))
        }
    }
}

private fun Int.absoluteValue(): Int = if (this < 0) -this else this

/** Dart `(micros / 1000).round().clamp(1, 0x7fffffff)`：四舍五入并夹到合法毫秒区间。 */
private fun Double.roundToIntClamped(): Int {
    val rounded = Math.round(this)
    return when {
        rounded < 1L -> 1
        rounded > 0x7fffffffL -> 0x7fffffff
        else -> rounded.toInt()
    }
}

/** 12 平均律频率换算（A4 = 440Hz），与 Dart `_music` 生成器、试听 WAV 同源。 */
object MusicTuning {
    /** 基准音 A4 的频率（Hz）。 */
    const val A4_FREQUENCY = 440.0

    /** 基准音 A4 的 MIDI 音高。 */
    const val A4_PITCH = 69

    /** 音高（0…127）对应的频率（Hz）。 */
    fun frequencyForPitch(pitch: Int): Double =
        A4_FREQUENCY * Math.pow(2.0, (pitch - A4_PITCH) / 12.0)

    /** 音高对应的整数频率（四舍五入，Hz）；固件 `musicFrequencies` 表使用。 */
    fun roundedFrequencyForPitch(pitch: Int): Int =
        Math.round(frequencyForPitch(pitch)).toInt()

    /**
     * 固件代码生成用的 128 项频率表（Dart `_music` 的 `musicFrequencies`）。
     *
     * 与 Dart 实现一致：0 号项（休止符哨兵）写 1000Hz，其余为四舍五入后的频率。
     */
    fun buzzerFrequencyTable(): IntArray =
        IntArray(128) { pitch -> if (pitch == 0) 1000 else roundedFrequencyForPitch(pitch) }

    // 便于和 Dart 常量名对照的公开别名（UI 下拉/标签使用）。
    /** 音高对应的频率（Hz）。 */
    fun hz(pitch: Int): Double = frequencyForPitch(pitch)
}
