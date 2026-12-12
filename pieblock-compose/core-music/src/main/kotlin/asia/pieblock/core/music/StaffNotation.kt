package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 五线谱显示模型：把 [MusicConfig] 解析成固件/模拟器/UI 共用的显示事件。
 *
 * 这是「画面与蜂鸣器同源」的落点：
 * - 发声区间来自 [MusicTimeline.soundingSpans]（与固件音乐段、卷帘灰色显示一致）；
 * - 区间之间的空白按标准时值拆成休止符；
 * - 每个事件预先算好渲染需要的一切：谱号、相对谱号底线的全音阶步数（已按调号
 *   拼写）、临时记号、时值编码、毫秒时长。这样 C 渲染器与 UI 只做几何，不需要
 *   重做乐理判断。
 *
 * 与 Dart `staff_notation.dart` 逐行为对齐；任何改动都要同步刷新参考基准。
 */

// ---------------------------------------------------------------------------
// 调号
// ---------------------------------------------------------------------------

/** 调号升/降号个数的合法范围（15 个大调 / 15 个关系小调）。 */
const val STAFF_KEY_FIFTHS_MIN: Int = -7
const val STAFF_KEY_FIFTHS_MAX: Int = 7

/** 编辑器下拉用的调号选项（标签同时给出大调与关系小调）。 */
data class StaffKeySignatureOption(val fifths: Int, val label: String)

/** 调号下拉选项（顺序与 Dart `staffKeySignatureOptions` 一致）。 */
val staffKeySignatureOptions: List<StaffKeySignatureOption> = listOf(
    StaffKeySignatureOption(0, "C 大调 / A 小调"),
    StaffKeySignatureOption(1, "G 大调 / E 小调"),
    StaffKeySignatureOption(2, "D 大调 / B 小调"),
    StaffKeySignatureOption(3, "A 大调 / F♯ 小调"),
    StaffKeySignatureOption(4, "E 大调 / C♯ 小调"),
    StaffKeySignatureOption(5, "B 大调 / G♯ 小调"),
    StaffKeySignatureOption(6, "F♯ 大调 / D♯ 小调"),
    StaffKeySignatureOption(7, "C♯ 大调 / A♯ 小调"),
    StaffKeySignatureOption(-1, "F 大调 / D 小调"),
    StaffKeySignatureOption(-2, "B♭ 大调 / G 小调"),
    StaffKeySignatureOption(-3, "E♭ 大调 / C 小调"),
    StaffKeySignatureOption(-4, "A♭ 大调 / F 小调"),
    StaffKeySignatureOption(-5, "D♭ 大调 / B♭ 小调"),
    StaffKeySignatureOption(-6, "G♭ 大调 / E♭ 小调"),
    StaffKeySignatureOption(-7, "C♭ 大调 / A♭ 小调"),
)

/** 升降号个数 → 下拉标签（越界回退到 C 大调）。 */
fun staffKeyLabelForFifths(fifths: Int): String =
    staffKeySignatureOptions.firstOrNull { it.fifths == fifths }?.label ?: "C 大调 / A 小调"

/** 调号名（大调/关系小调）→ 升降号个数。 */
val staffKeyFifthsByName: Map<String, Int> = mapOf(
    "C" to 0,
    "G" to 1,
    "D" to 2,
    "A" to 3,
    "E" to 4,
    "B" to 5,
    "F#" to 6,
    "C#" to 7,
    "F" to -1,
    "Bb" to -2,
    "Eb" to -3,
    "Ab" to -4,
    "Db" to -5,
    "Gb" to -6,
    "Cb" to -7,
    "Am" to 0,
    "Em" to 1,
    "Bm" to 2,
    "F#m" to 3,
    "C#m" to 4,
    "G#m" to 5,
    "D#m" to 6,
    "A#m" to 7,
    "Dm" to -1,
    "Gm" to -2,
    "Cm" to -3,
    "Fm" to -4,
    "Bbm" to -5,
    "Ebm" to -6,
    "Abm" to -7,
)

/**
 * 调号名 → 升降号个数。
 *
 * @throws IllegalArgumentException 不支持的调号（文案与 Dart `ArgumentError` 相同）。
 */
fun staffKeyFifths(key: String): Int =
    staffKeyFifthsByName[key]
        ?: throw IllegalArgumentException(
            "不支持的调号 $key；可用：${staffKeyFifthsByName.keys.joinToString(" / ")}",
        )

/** 各音名字母的自然半音（C=0, D=2, …）。 */
val letterSemitones: List<Int> = listOf(0, 2, 4, 5, 7, 9, 11)
val sharpOrderLetters: List<Int> = listOf(3, 0, 4, 1, 5, 2, 6)
val flatOrderLetters: List<Int> = listOf(6, 2, 5, 1, 4, 0, 3)

val trebleSharpSteps: List<Int> = listOf(8, 5, 9, 6, 3, 7, 4)
val trebleFlatSteps: List<Int> = listOf(4, 7, 3, 6, 2, 5, 1)
val bassSharpSteps: List<Int> = listOf(6, 3, 7, 4, 1, 5, 2)
val bassFlatSteps: List<Int> = listOf(2, 5, 1, 4, 0, 3, -1)

/**
 * 调号每个升降号在谱表上的步数（相对底线，不含谱号偏移）。
 *
 * [bass] = true 取低音谱号表；升号调取升号表、降号调取降号表，取前 `|fifths|` 项。
 */
fun staffKeyStepsForClef(fifths: Int, bass: Boolean): List<Int> {
    val table = if (bass) {
        if (fifths >= 0) bassSharpSteps else bassFlatSteps
    } else {
        if (fifths >= 0) trebleSharpSteps else trebleFlatSteps
    }
    return table.take(fifths.absoluteValue())
}

/** 调号对某个音名字母的升降：1 = ♯，-1 = ♭，0 = 自然。 */
fun keyAlterationForLetter(letter: Int, fifths: Int): Int {
    val sharpIndex = sharpOrderLetters.indexOf(letter)
    if (fifths > 0 && sharpIndex >= 0 && sharpIndex < fifths) return 1
    val flatIndex = flatOrderLetters.indexOf(letter)
    if (fifths < 0 && flatIndex >= 0 && flatIndex < -fifths) return -1
    return 0
}

/** MIDI 音高按调号拼写的结果：音名字母（0=C…6=B）、八度、升降（1/0/-1）。 */
data class PitchSpelling(val letter: Int, val octave: Int, val alteration: Int) {
    /** 掩码 id：同一音名 + 八度共用（用于小节内临时记号记忆）。 */
    val id: Int get() = (letter shl 4) or octave

    /** 可读音名，如 `C4`、`F#4`、`Bb3`。 */
    val name: String
        get() {
            val letterName = "CDEFGAB"[letter]
            val suffix = when (alteration) {
                1 -> "#"
                -1 -> "b"
                else -> ""
            }
            return "$letterName$suffix$octave"
        }
}

/**
 * MIDI 音高按调号倾向拼写（降号调优先用降号拼写）。
 *
 * 与 Dart `spellPitch` 相同：音级 → 字母/升降查表，再按自然半音反推八度，
 * 保证 `spelledDiatonicIndex` 与调号一致。
 */
fun spellPitch(pitch: Int, fifths: Int): PitchSpelling {
    val sharpLetters = listOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    val sharpAlterations = listOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)
    val flatLetters = listOf(0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6)
    val flatAlterations = listOf(0, -1, 0, -1, 0, 0, -1, 0, -1, 0, -1, 0)
    val preferFlat = fifths < 0
    val pitchClass = ((pitch % 12) + 12) % 12
    val letter = (if (preferFlat) flatLetters else sharpLetters)[pitchClass]
    val alteration = (if (preferFlat) flatAlterations else sharpAlterations)[pitchClass]
    val naturalTick = letterSemitones[letter]
    val octave = ((pitch - alteration - naturalTick) / 12) - 1
    return PitchSpelling(letter = letter, octave = octave, alteration = alteration)
}

// ---------------------------------------------------------------------------
// 音高 → 谱表步数
// ---------------------------------------------------------------------------

/** 高音谱号底线（最下面一条线）对应的全音阶序号（E4 = 30）。 */
const val TREBLE_BOTTOM_LINE_DIATONIC: Int = 30

/** 低音谱号底线（最下面一条线）对应的全音阶序号（G2 = 18）。 */
const val BASS_BOTTOM_LINE_DIATONIC: Int = 18

/** 谱号底线（最下面一条线）对应的全音阶序号；0 = 高音谱号，1 = 低音谱号。 */
fun clefBottomDiatonic(clef: Int): Int =
    if (clef == 1) BASS_BOTTOM_LINE_DIATONIC else TREBLE_BOTTOM_LINE_DIATONIC

/** 按调号拼写后的全音阶序号（C4 = 28，E4 = 30，G2 = 18 …）。 */
fun spelledDiatonicIndex(pitch: Int, fifths: Int): Int {
    val spelling = spellPitch(pitch, fifths)
    return spelling.octave * 7 + spelling.letter
}

/** 符头相对谱号底线的步数（0 = 底线；正数向上）。 */
fun staffStepForPitch(pitch: Int, clef: Int, fifths: Int): Int =
    spelledDiatonicIndex(pitch, fifths) - clefBottomDiatonic(clef)

/** 需要画的加线数量（0 = 谱表内）。 */
fun staffLedgerCountForStep(step: Int): Int = when {
    step > 8 -> (step - 8) / 2
    step < 0 -> (-step) / 2
    else -> 0
}

/** 符干方向：中线以下向上（返回 true）。 */
fun staffStemUpForStep(step: Int): Boolean = step - 4 < 0

// ---------------------------------------------------------------------------
// 时值
// ---------------------------------------------------------------------------

/**
 * 标准时值。
 *
 * @property denominator 1=全音符、2=二分、4=四分、8=八分、16=十六分。
 * @property dots 附点数（0 或 1）。
 * @property code 固件里的紧凑编码；C 侧 `StaffRender.h` 使用同一组数值。
 */
data class StaffNoteValue(val denominator: Int, val dots: Int, val code: Int) {
    /** 拍数（四分音符为一拍）。 */
    val beats: Double get() = (4.0 / denominator) * (if (dots == 1) 1.5 else 1.0)

    /** 符头是否空心（全音符/二分音符）。 */
    val hollow: Boolean get() = denominator <= 2

    /** 是否有符干（全音符之外都有）。 */
    val hasStem: Boolean get() = denominator > 1

    /** 符尾数：八分 1 条、十六分 2 条。 */
    val flagCount: Int get() = when (denominator) {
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

/** 时值匹配结果；[approx] 表示发生了取整（如三连音）。 */
data class StaffNoteValueMatch(val value: StaffNoteValue, val approx: Boolean)

/** 按拍数取最近的标准时值；`approx` 表示发生了取整（如三连音）。 */
fun staffNoteValueForBeats(beats: Double): StaffNoteValueMatch {
    var best = noteValueCandidates.first()
    var bestDistance = Double.POSITIVE_INFINITY
    for (candidate in noteValueCandidates) {
        val distance = Math.abs(candidate.beats - beats)
        if (distance < bestDistance - 1e-9) {
            best = candidate
            bestDistance = distance
        }
    }
    return StaffNoteValueMatch(best, bestDistance > 1e-6)
}

/** 时值编码 → 标准时值。 */
fun staffNoteValueForCode(code: Int): StaffNoteValue =
    noteValueCandidates.firstOrNull { it.code == code }
        ?: throw IllegalArgumentException("未知的时值编码 $code")

// ---------------------------------------------------------------------------
// 乐谱事件：发声区间 + 休止拆分
// ---------------------------------------------------------------------------

/** 乐谱事件：[pitch] 为 `null` 表示休止符。 */
data class StaffScoreEvent(
    val startTick: Int,
    val durationTicks: Int,
    val pitch: Int?,
) {
    val isRest: Boolean get() = pitch == null
    val endTick: Int get() = startTick + durationTicks
}

/** 把 [MusicConfig] 解析成「发声区间 + 休止符」事件序列。 */
fun buildStaffScoreEvents(config: MusicConfig): List<StaffScoreEvent> {
    val spans = MusicTimeline.soundingSpans(config)
    val events = ArrayList<StaffScoreEvent>()
    var cursor = 0
    for (span in spans) {
        if (span.startTick > cursor) {
            events.addAll(
                splitRestEvents(cursor, span.startTick - cursor, config.ticksPerQuarter),
            )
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

private fun splitRestEvents(
    startTick: Int,
    durationTicks: Int,
    ticksPerQuarter: Int,
): List<StaffScoreEvent> {
    val standardBeats = doubleArrayOf(4.0, 3.0, 2.0, 1.5, 1.0, 0.75, 0.5, 0.25)
    val result = ArrayList<StaffScoreEvent>()
    var remaining = durationTicks
    var tick = startTick
    val minimumTicks = max(1, (ticksPerQuarter * 0.25).roundToInt())
    while (remaining > 0) {
        if (remaining < minimumTicks) {
            result.add(StaffScoreEvent(startTick = tick, durationTicks = remaining, pitch = null))
            break
        }
        var chosen = standardBeats.last()
        for (beats in standardBeats) {
            val ticks = (beats * ticksPerQuarter).roundToInt()
            if (ticks <= remaining) {
                chosen = beats
                break
            }
        }
        var ticks = (chosen * ticksPerQuarter).roundToInt()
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
 *
 * @param forcedClef 0 = 高音谱号、1 = 低音谱号、`null` = 自动分配。
 */
fun assignStaffClefs(
    events: List<StaffScoreEvent>,
    fifths: Int,
    forcedClef: Int? = null,
): List<Int> {
    val forced = forcedClef
    if (forced != null && (forced == 0 || forced == 1)) {
        return List(events.size) { forced }
    }
    val result = IntArray(events.size)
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
    while (firstIndex < events.size && events[firstIndex].isRest) {
        firstIndex++
    }
    if (firstIndex < events.size) {
        current = if (cost(firstIndex, 0) <= cost(firstIndex, 1)) 0 else 1
    }
    for (i in events.indices) {
        if (!events[i].isRest) {
            val other = 1 - current
            if (cost(i, other) <= cost(i, current) - 2) current = other
        }
        result[i] = current
    }
    return result.toList()
}

// ---------------------------------------------------------------------------
// 显示事件 / 显示歌曲
// ---------------------------------------------------------------------------

/**
 * 供固件 C 渲染器使用的紧凑事件。字段与 `StaffRender.h` 的 SoA 表一一对应。
 *
 * @property tickDuration 本事件占用的 tick 数（事件首尾相接，C 侧用累加得到 startTick）。
 * @property durationMs 蜂鸣器/等待使用的毫秒时长（≥1）。
 * @property pitch MIDI 音高；0 = 休止符。
 * @property step 相对谱号底线的全音阶步数（已按调号拼写；休止符为 0）。
 * @property clef 0 = 高音谱号，1 = 低音谱号。
 * @property accidental 0 = 无，1 = ♯，2 = ♭，3 = ♮。
 */
data class StaffEventData(
    val tickDuration: Int,
    val durationMs: Int,
    val pitch: Int,
    val step: Int,
    val clef: Int,
    val accidental: Int,
    val noteValue: StaffNoteValue,
) {
    val isRest: Boolean get() = pitch == 0
}

/** 固件/模拟器/UI 共用的显示歌曲。 */
data class StaffSongData(
    val keyFifths: Int,
    val ticksPerQuarter: Int,
    val timeNumerator: Int,
    val timeDenominator: Int,
    /** 调号每个升降号在谱表上的步数（相对底线，不含谱号偏移）。 */
    val keyStepsTreble: List<Int>,
    val keyStepsBass: List<Int>,
    val events: List<StaffEventData>,
) {
    /** 调号升降号个数（0 = C 大调）。 */
    val keyCount: Int get() = if (keyFifths < 0) -keyFifths else keyFifths

    /** 升号调为 true（C 大调也算升号侧，与 Dart 一致）。 */
    val keyIsSharp: Boolean get() = keyFifths >= 0

    /** 一小节的 tick 数（与模拟器/固件同一公式）。 */
    val barTicks: Int
        get() = (ticksPerQuarter * 4 / max(1, timeDenominator)) * max(1, timeNumerator)
}

/**
 * 把 [MusicConfig] 解析成固件/模拟器/UI 共用的显示歌曲。
 *
 * @throws IllegalArgumentException 时值编码异常（理论上不会发生）。
 */
fun buildStaffSong(config: MusicConfig): StaffSongData {
    val fifths = config.keySignatureFifths.coerceIn(STAFF_KEY_FIFTHS_MIN, STAFF_KEY_FIFTHS_MAX)
    val ticksPerQuarter = max(1, config.ticksPerQuarter)
    val scoreEvents = buildStaffScoreEvents(config)
    val clefs = assignStaffClefs(scoreEvents, fifths = fifths)
    val barTicks = (ticksPerQuarter * 4 / max(1, firstDenominator(config))) *
        max(1, firstNumerator(config))
    val measureAlterations = HashMap<Int, Int>()
    var currentMeasure = -1

    val events = ArrayList<StaffEventData>(scoreEvents.size)
    for (i in scoreEvents.indices) {
        val event = scoreEvents[i]
        val noteValue = staffNoteValueForBeats(event.durationTicks.toDouble() / ticksPerQuarter).value
        val startMicros = MusicTimeline.microsecondsAtTick(config, event.startTick)
        val endMicros = MusicTimeline.microsecondsAtTick(config, event.endTick)
        val durationMs = max(1, ((endMicros - startMicros).toDouble() / 1000.0).roundToInt())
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
        val pitch = event.pitch!!
        val spelling = spellPitch(pitch, fifths)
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
                pitch = pitch,
                step = staffStepForPitch(pitch, clefs[i], fifths),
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
        events = events,
    )
}

/**
 * 用强制谱号重写事件表的谱号与步数（只影响预览；固件/对拍使用自动谱号）。
 *
 * 对齐 Dart `tool/staff_render.dart` 的 `_forceClefSong`：UI 的「强制高音/低音
 * 谱号预览」直接复用，不需要在 UI 里重做步数换算。
 */
fun forceStaffClef(song: StaffSongData, clef: Int): StaffSongData {
    require(clef == 0 || clef == 1) { "谱号只能是 0（高音）或 1（低音），实际为 $clef" }
    return song.copy(
        events = song.events.map { event ->
            event.copy(
                step = if (event.isRest) 0 else staffStepForPitch(event.pitch, clef, song.keyFifths),
                clef = clef,
            )
        },
    )
}

/** 便携访问字形表（模拟器与代码生成器共用）。 */
fun staffGlyphById(id: StaffGlyphId): StaffGlyph = staffGlyphList[id.ordinal]

private fun firstNumerator(config: MusicConfig): Int =
    if (config.timeSignatureEvents.isEmpty()) 4 else config.timeSignatureEvents.first().numerator

private fun firstDenominator(config: MusicConfig): Int =
    if (config.timeSignatureEvents.isEmpty()) 4 else config.timeSignatureEvents.first().denominator

private fun Int.absoluteValue(): Int = if (this < 0) -this else this
