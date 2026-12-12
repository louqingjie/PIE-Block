package asia.pieblock.core.codegen

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import kotlin.math.abs
import kotlin.math.max

/**
 * 五线谱显示模型（对齐 Dart `staff_notation.dart`）：把 [MusicConfig] 解析成
 * 固件/模拟器共用的显示事件。
 *
 * 这是“画面与蜂鸣器同源”的落点：
 * - 发声区间来自 [MusicTimeline.soundingSpans]（与固件音乐段、卷帘灰色显示一致）；
 * - 区间之间的空白按标准时值拆成休止符；
 * - 每个事件预先算好固件渲染需要的一切：谱号、相对谱号底线的全音阶步数
 *   （已按调号拼写）、临时记号、时值编码、毫秒时长。这样 C 渲染器只做几何，
 *   不需要在单片机上重做乐理判断。
 */

// ---------------------------------------------------------------------------
// 调号
// ---------------------------------------------------------------------------

/** 调号升/降号个数的合法范围（15 个大调 / 15 个关系小调）。 */
internal const val staffKeyFifthsMin: Int = -7
internal const val staffKeyFifthsMax: Int = 7

internal val letterSemitones: List<Int> = listOf(0, 2, 4, 5, 7, 9, 11)
internal val sharpOrderLetters: List<Int> = listOf(3, 0, 4, 1, 5, 2, 6)
internal val flatOrderLetters: List<Int> = listOf(6, 2, 5, 1, 4, 0, 3)

internal val trebleSharpSteps: List<Int> = listOf(8, 5, 9, 6, 3, 7, 4)
internal val trebleFlatSteps: List<Int> = listOf(4, 7, 3, 6, 2, 5, 1)
internal val bassSharpSteps: List<Int> = listOf(6, 3, 7, 4, 1, 5, 2)
internal val bassFlatSteps: List<Int> = listOf(2, 5, 1, 4, 0, 3, -1)

/** 调号每个升降号在谱表上的步数（相对底线，不含谱号偏移）。 */
internal fun staffKeyStepsForClef(fifths: Int, bass: Boolean): List<Int> {
    val table = if (bass) {
        if (fifths >= 0) bassSharpSteps else bassFlatSteps
    } else {
        if (fifths >= 0) trebleSharpSteps else trebleFlatSteps
    }
    return table.take(abs(fifths))
}

internal fun keyAlterationForLetter(letter: Int, fifths: Int): Int {
    if (fifths > 0 && sharpOrderLetters.indexOf(letter) < fifths) return 1
    if (fifths < 0 && flatOrderLetters.indexOf(letter) < -fifths) return -1
    return 0
}

/** 一个 MIDI 音高按调号倾向拼写后的音名/八度/升降号。 */
internal class PitchSpelling(val letter: Int, val octave: Int, val alteration: Int) {
    /** 音高在同一八度内的稳定键，用于小节内临时记号记忆。 */
    val id: Int get() = (letter shl 4) or octave

    val name: String
        get() {
            val letterNames = "CDEFGAB"
            val suffix = when (alteration) {
                1 -> "#"
                -1 -> "b"
                else -> ""
            }
            return "${letterNames[letter]}$suffix$octave"
        }
}

/** MIDI 音高按调号倾向拼写（降号调优先用降号拼写）。 */
internal fun spellPitch(pitch: Int, fifths: Int): PitchSpelling {
    val sharpLetters = listOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    val sharpAlterations = listOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)
    val flatLetters = listOf(0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6)
    val flatAlterations = listOf(0, -1, 0, -1, 0, 0, -1, 0, -1, 0, -1, 0)
    val preferFlat = fifths < 0
    val pc = pitch % 12
    val letter = (if (preferFlat) flatLetters else sharpLetters)[pc]
    val alteration = (if (preferFlat) flatAlterations else sharpAlterations)[pc]
    val naturalTick = letterSemitones[letter]
    // Dart `~/`：向零截断（负数也一样）。
    val octave = (pitch - alteration - naturalTick) / 12 - 1
    return PitchSpelling(letter, octave, alteration)
}

// ---------------------------------------------------------------------------
// 音高 → 谱表步数
// ---------------------------------------------------------------------------

internal const val trebleBottomLineDiatonic: Int = 30 // E4
internal const val bassBottomLineDiatonic: Int = 18 // G2

/** 谱号底线（最下面一条线）对应的全音阶序号。 */
internal fun clefBottomDiatonic(clef: Int): Int =
    if (clef == 1) bassBottomLineDiatonic else trebleBottomLineDiatonic

/** 按调号拼写后的全音阶序号（C4 = 28，E4 = 30，G2 = 18 …）。 */
internal fun spelledDiatonicIndex(pitch: Int, fifths: Int): Int {
    val spelling = spellPitch(pitch, fifths)
    return spelling.octave * 7 + spelling.letter
}

/** 符头相对谱号底线的步数（0 = 底线；正数向上）。 */
internal fun staffStepForPitch(pitch: Int, clef: Int, fifths: Int): Int =
    spelledDiatonicIndex(pitch, fifths) - clefBottomDiatonic(clef)

/** 需要画的加线数量（0 = 谱表内）。 */
internal fun staffLedgerCountForStep(step: Int): Int = when {
    step > 8 -> (step - 8) / 2
    step < 0 -> (-step) / 2
    else -> 0
}

/** 符干方向：中线以下向上。 */
internal fun staffStemUpForStep(step: Int): Boolean = step - 4 < 0

// ---------------------------------------------------------------------------
// 时值
// ---------------------------------------------------------------------------

/** 一个标准时值；[code] 是固件里的紧凑编码（C 侧 `StaffRender.h` 用同一组数值）。 */
internal class StaffNoteValue(val denominator: Int, val dots: Int, val code: Int) {
    val beats: Double get() = (4.0 / denominator) * (if (dots == 1) 1.5 else 1.0)

    val hollow: Boolean get() = denominator <= 2

    val hasStem: Boolean get() = denominator > 1

    val flagCount: Int
        get() = when (denominator) {
            8 -> 1
            16 -> 2
            else -> 0
        }

    override fun toString(): String = "1/$denominator${if (dots == 1) "." else ""}"
}

private val noteValueCandidates: List<StaffNoteValue> = listOf(
    StaffNoteValue(1, 0, 0),
    StaffNoteValue(2, 1, 2),
    StaffNoteValue(2, 0, 1),
    StaffNoteValue(4, 1, 4),
    StaffNoteValue(4, 0, 3),
    StaffNoteValue(8, 1, 6),
    StaffNoteValue(8, 0, 5),
    StaffNoteValue(16, 1, 8),
    StaffNoteValue(16, 0, 7),
)

/** 按拍数取最近的标准时值；`approx` 表示发生了取整（如三连音）。 */
internal class StaffNoteValueMatch(val value: StaffNoteValue, val approx: Boolean)

internal fun staffNoteValueForBeats(beats: Double): StaffNoteValueMatch {
    var best = noteValueCandidates.first()
    var bestDistance = Double.POSITIVE_INFINITY
    for (candidate in noteValueCandidates) {
        val distance = abs(candidate.beats - beats)
        // Dart：`distance < bestDistance - 1e-9`，并列时保留先出现的候选。
        if (distance < bestDistance - 1e-9) {
            best = candidate
            bestDistance = distance
        }
    }
    return StaffNoteValueMatch(best, bestDistance > 1e-6)
}

internal fun staffNoteValueForCode(code: Int): StaffNoteValue =
    noteValueCandidates.first { it.code == code }

// ---------------------------------------------------------------------------
// 乐谱事件：发声区间 + 休止拆分
// ---------------------------------------------------------------------------

/** 乐谱事件；[pitch] 为 null 表示休止符。 */
internal class StaffScoreEvent(
    val startTick: Int,
    val durationTicks: Int,
    val pitch: Int?,
) {
    val isRest: Boolean get() = pitch == null

    val endTick: Int get() = startTick + durationTicks
}

internal fun buildStaffScoreEvents(config: MusicConfig): List<StaffScoreEvent> {
    val spans = MusicTimeline.soundingSpans(config)
    val events = ArrayList<StaffScoreEvent>()
    var cursor = 0
    for (span in spans) {
        if (span.startTick > cursor) {
            events.addAll(splitRestEvents(cursor, span.startTick - cursor, config.ticksPerQuarter))
        }
        events.add(
            StaffScoreEvent(
                startTick = span.startTick,
                durationTicks = span.durationTicks,
                pitch = span.pitch,
            ),
        )
        cursor = span.endTick
    }
    return events
}

private fun splitRestEvents(startTick: Int, durationTicks: Int, ticksPerQuarter: Int): List<StaffScoreEvent> {
    val standardBeats = listOf(4.0, 3.0, 2.0, 1.5, 1.0, 0.75, 0.5, 0.25)
    val result = ArrayList<StaffScoreEvent>()
    var remaining = durationTicks
    var tick = startTick
    val minimumTicks = max(1, dartRound(ticksPerQuarter * 0.25))
    while (remaining > 0) {
        if (remaining < minimumTicks) {
            result.add(StaffScoreEvent(startTick = tick, durationTicks = remaining, pitch = null))
            break
        }
        var chosen = standardBeats.last()
        for (beats in standardBeats) {
            val ticks = dartRound(beats * ticksPerQuarter)
            if (ticks <= remaining) {
                chosen = beats
                break
            }
        }
        var ticks = dartRound(chosen * ticksPerQuarter)
        if (ticks <= 0) ticks = remaining
        result.add(StaffScoreEvent(startTick = tick, durationTicks = ticks, pitch = null))
        tick += ticks
        remaining -= ticks
    }
    return result
}

// ---------------------------------------------------------------------------
// 谱号分配（单谱表自动换谱号）
// ---------------------------------------------------------------------------

/**
 * 顺序遍历事件分配谱号（3 个音符前瞻 + 迟滞）：同一个音符的谱号不随播放
 * 位置改变；换谱号时固件在滚动区画一个小谱号。
 */
internal fun assignStaffClefs(events: List<StaffScoreEvent>, fifths: Int, forcedClef: Int? = null): List<Int> {
    if (forcedClef != null && (forcedClef == 0 || forcedClef == 1)) {
        return List(events.size) { forcedClef }
    }
    val result = ArrayList<Int>(events.size)

    fun cost(index: Int, clef: Int): Int {
        var maxLedger = 0
        var seen = 0
        var i = index
        while (i < events.size && seen < 3) {
            val event = events[i]
            if (!event.isRest) {
                val step = staffStepForPitch(event.pitch!!, clef, fifths)
                maxLedger = max(maxLedger, staffLedgerCountForStep(step))
                seen++
            }
            i++
        }
        return maxLedger
    }

    var current = 0
    var firstIndex = 0
    while (firstIndex < events.size && events[firstIndex].isRest) firstIndex++
    if (firstIndex < events.size) {
        current = if (cost(firstIndex, 0) <= cost(firstIndex, 1)) 0 else 1
    }
    for (i in events.indices) {
        if (!events[i].isRest) {
            val other = 1 - current
            if (cost(i, other) <= cost(i, current) - 2) current = other
        }
        result.add(current)
    }
    return result
}

// ---------------------------------------------------------------------------
// 显示事件 / 显示歌曲
// ---------------------------------------------------------------------------

/** 供固件 C 渲染器使用的紧凑事件。字段与 `StaffRender.h` 的 SoA 表一一对应。 */
internal class StaffEventData(
    /** 本事件占用的 tick 数（事件首尾相接，C 侧用累加得到 startTick）。 */
    val tickDuration: Int,
    /** 蜂鸣器/等待使用的毫秒时长（≥1）。 */
    val durationMs: Int,
    /** MIDI 音高；0 = 休止符。 */
    val pitch: Int,
    /** 相对谱号底线的全音阶步数（已按调号拼写；休止符为 0）。 */
    val step: Int,
    /** 0 = 高音谱号，1 = 低音谱号。 */
    val clef: Int,
    /** 0 = 无，1 = ♯，2 = ♭，3 = ♮。 */
    val accidental: Int,
    val noteValue: StaffNoteValue,
) {
    val isRest: Boolean get() = pitch == 0
}

/** 固件/模拟器共用的显示歌曲。 */
internal class StaffSongData(
    val keyFifths: Int,
    val ticksPerQuarter: Int,
    val timeNumerator: Int,
    val timeDenominator: Int,
    /** 调号每个升降号在谱表上的步数（相对底线，不含谱号偏移）。 */
    val keyStepsTreble: List<Int>,
    val keyStepsBass: List<Int>,
    val events: List<StaffEventData>,
) {
    val keyCount: Int get() = abs(keyFifths)

    val keyIsSharp: Boolean get() = keyFifths >= 0

    /** 一小节的 tick 数（与模拟器/固件同一公式）。 */
    val barTicks: Int
        get() = (ticksPerQuarter * 4 / max(1, timeDenominator)) * max(1, timeNumerator)
}

/** 把 [MusicConfig] 解析成固件/模拟器共用的显示歌曲。 */
internal fun buildStaffSong(config: MusicConfig): StaffSongData {
    val fifths = config.keySignatureFifths.coerceIn(staffKeyFifthsMin, staffKeyFifthsMax)
    val ticksPerQuarter = max(1, config.ticksPerQuarter)
    val scoreEvents = buildStaffScoreEvents(config)
    val clefs = assignStaffClefs(scoreEvents, fifths = fifths)
    val barTicks =
        (ticksPerQuarter * 4 / max(1, firstDenominator(config))) * max(1, firstNumerator(config))
    val measureAlterations = HashMap<Int, Int>()
    var currentMeasure = -1

    val events = ArrayList<StaffEventData>()
    for (i in scoreEvents.indices) {
        val event = scoreEvents[i]
        val noteValue = staffNoteValueForBeats(
            event.durationTicks.toDouble() / ticksPerQuarter,
        ).value
        val startMicros = MusicTimeline.microsecondsAtTick(config, event.startTick)
        val endMicros = MusicTimeline.microsecondsAtTick(config, event.endTick)
        val durationMs = max(1, dartRound((endMicros - startMicros).toDouble() / 1000))
        if (event.isRest) {
            events.add(
                StaffEventData(
                    tickDuration = event.durationTicks,
                    durationMs = durationMs,
                    pitch = 0,
                    step = 0,
                    clef = clefs[i],
                    accidental = 0,
                    noteValue = noteValue,
                ),
            )
            continue
        }
        val spelling = spellPitch(event.pitch!!, fifths)
        val measure = if (barTicks <= 0) 0 else event.startTick / barTicks
        if (measure != currentMeasure) {
            measureAlterations.clear()
            currentMeasure = measure
        }
        val keyAlteration = keyAlterationForLetter(spelling.letter, fifths)
        val previous = measureAlterations[spelling.id] ?: keyAlteration
        val accidental = when {
            spelling.alteration == previous -> 0
            spelling.alteration == 0 -> 3
            spelling.alteration > 0 -> 1
            else -> 2
        }
        measureAlterations[spelling.id] = spelling.alteration
        events.add(
            StaffEventData(
                tickDuration = event.durationTicks,
                durationMs = durationMs,
                pitch = event.pitch!!,
                step = staffStepForPitch(event.pitch!!, clefs[i], fifths),
                clef = clefs[i],
                accidental = accidental,
                noteValue = noteValue,
            ),
        )
    }

    return StaffSongData(
        keyFifths = fifths,
        ticksPerQuarter = ticksPerQuarter,
        timeNumerator = firstNumerator(config),
        timeDenominator = firstDenominator(config),
        keyStepsTreble = staffKeyStepsForClef(fifths, bass = false),
        keyStepsBass = staffKeyStepsForClef(fifths, bass = true),
        events = events.toList(),
    )
}

private fun firstNumerator(config: MusicConfig): Int =
    if (config.timeSignatureEvents.isEmpty()) 4 else config.timeSignatureEvents.first().numerator

private fun firstDenominator(config: MusicConfig): Int =
    if (config.timeSignatureEvents.isEmpty()) 4 else config.timeSignatureEvents.first().denominator
