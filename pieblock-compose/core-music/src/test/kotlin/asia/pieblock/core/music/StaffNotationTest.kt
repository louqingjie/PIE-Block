package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.asStringOrNull
import asia.pieblock.core.model.boolOrNull
import asia.pieblock.core.model.intOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 五线谱记谱模型测试：
 * 1. 与 Dart 参考数据逐字段对拍（`buildStaffSong` 全字段 + 发声区间/片段/重叠数）；
 * 2. 移植 Dart `staff_notation_test.dart` 的显式行为断言（调号、临时记号、时值、
 *    谱号分配、音名拼写）。
 */
class StaffNotationTest {
    private fun configs(): Map<String, MusicConfig> = musicReferenceConfigs()

    // ---------------------------------------------------------------------
    // 与 Dart 逐字段对拍
    // ---------------------------------------------------------------------

    @Test
    fun staffSongMatchesDartForEveryReferenceCase() {
        for ((name, config) in configs()) {
            val song = buildStaffSong(config)
            val reference = DartMusicReference.staffCase(name)
            assertEquals(reference.intOrNull("keyFifths"), song.keyFifths, "$name: keyFifths")
            assertEquals(
                reference.intOrNull("ticksPerQuarter"),
                song.ticksPerQuarter,
                "$name: ticksPerQuarter",
            )
            assertEquals(
                reference.intOrNull("timeNumerator"),
                song.timeNumerator,
                "$name: timeNumerator",
            )
            assertEquals(
                reference.intOrNull("timeDenominator"),
                song.timeDenominator,
                "$name: timeDenominator",
            )
            assertEquals(
                DartMusicReference.intList(reference, "keyStepsTreble"),
                song.keyStepsTreble,
                "$name: keyStepsTreble",
            )
            assertEquals(
                DartMusicReference.intList(reference, "keyStepsBass"),
                song.keyStepsBass,
                "$name: keyStepsBass",
            )
            assertEquals(reference.intOrNull("keyCount"), song.keyCount, "$name: keyCount")
            assertEquals(reference.boolOrNull("keyIsSharp"), song.keyIsSharp, "$name: keyIsSharp")
            assertEquals(reference.intOrNull("barTicks"), song.barTicks, "$name: barTicks")

            val expectedEvents = reference.arrayOrEmpty("events").map { item ->
                item.asArrayOrNull()!!.items.map { it.asIntOrNull()!! }
            }
            assertEquals(expectedEvents.size, song.events.size, "$name: 事件数")
            for ((index, expected) in expectedEvents.withIndex()) {
                val event = song.events[index]
                val actual = listOf(
                    event.tickDuration,
                    event.durationMs,
                    event.pitch,
                    event.step,
                    event.clef,
                    event.accidental,
                    event.noteValue.denominator,
                    event.noteValue.dots,
                    event.noteValue.code,
                )
                assertEquals(
                    expected,
                    actual,
                    "$name: 事件[$index] 的 (tickDuration, durationMs, pitch, step, clef, accidental, " +
                        "denominator, dots, code) 应与 Dart 一致",
                )
            }
        }
    }

    @Test
    fun derivedTimelineDataMatchesDartForEveryReferenceCase() {
        for ((name, config) in configs()) {
            val reference = DartMusicReference.staffCase(name)

            val expectedSegments = reference.arrayOrEmpty("segments").map { item ->
                val parts = item.asArrayOrNull()!!.items
                (parts[0].asIntOrNull() ?: -1) to (parts[1].asIntOrNull()!!)
            }
            val segments = MusicTimeline.segments(config)
            assertEquals(
                expectedSegments,
                segments.map { (it.pitch ?: -1) to it.durationMs },
                "$name: segments",
            )

            val expectedSpans = reference.arrayOrEmpty("soundingSpans").map { item ->
                val parts = item.asArrayOrNull()!!.items
                listOf(
                    parts[0].asStringOrNull()!!,
                    parts[1].asIntOrNull()!!,
                    parts[2].asIntOrNull()!!,
                    parts[3].asIntOrNull()!!,
                )
            }
            val spans = MusicTimeline.soundingSpans(config).map {
                listOf(it.noteId, it.pitch, it.startTick, it.endTick)
            }
            assertEquals(expectedSpans, spans, "$name: soundingSpans")
            assertEquals(reference.intOrNull("overlapCount"), MusicTimeline.overlapCount(config), "$name: overlapCount")
        }
    }

    @Test
    fun spellPitchMatchesDartForAllPitchesAndKeys() {
        for (fifths in listOf(-7, -3, -1, 0, 1, 3, 7)) {
            val expected = DartMusicReference.spellings(fifths)
            assertEquals(128, expected.size, "参考数据应覆盖 MIDI 0…127")
            for (pitch in 0..127) {
                val spelling = spellPitch(pitch, fifths)
                val item = expected[pitch]
                assertEquals(item.name, spelling.name, "spellPitch($pitch, $fifths).name")
                assertEquals(item.trebleStep, staffStepForPitch(pitch, 0, fifths), "treble step($pitch, $fifths)")
                assertEquals(item.bassStep, staffStepForPitch(pitch, 1, fifths), "bass step($pitch, $fifths)")
                assertEquals(item.trebleLedger, staffLedgerCountForStep(item.trebleStep), "ledger($pitch, $fifths)")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Dart staff_notation_test.dart 行为断言
    // ---------------------------------------------------------------------

    @Test
    fun twinkleHasFourteenSoundingEvents() {
        val song = buildStaffSong(twinkleConfig())
        assertEquals(14, song.events.size)
        assertTrue(song.events.none { it.isRest })
        assertEquals(60, song.events.first().pitch)
        val displayMs = song.events.sumOf { it.durationMs }
        val audioMs = MusicTimeline.segments(twinkleConfig()).sumOf { it.durationMs }
        assertTrue(Math.abs(displayMs - audioMs) < 60, "显示时长与音频时长应基本一致")
    }

    @Test
    fun restSplitsIntoStandardNoteValues() {
        val config = MusicConfig(
            ticksPerQuarter = 480,
            notes = listOf(
                MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
                MusicNote(id = "b", pitch = 62, startTick = 1440, durationTicks = 480),
            ),
        )
        val song = buildStaffSong(config)
        assertEquals(3, song.events.size)
        assertTrue(song.events[1].isRest)
        assertEquals(960, song.events[1].tickDuration)
        assertEquals(1, song.events[1].noteValue.code, "二分休止")
        assertTrue(song.events[1].durationMs > 0)
    }

    @Test
    fun flatsAreSpelledAndPositionedByKeySignature() {
        val config = MusicConfig(
            ticksPerQuarter = 480,
            keySignatureFifths = -1,
            notes = listOf(
                MusicNote(id = "ab", pitch = 68, startTick = 0, durationTicks = 480),
                MusicNote(id = "bb", pitch = 70, startTick = 480, durationTicks = 480),
                MusicNote(id = "gb", pitch = 66, startTick = 960, durationTicks = 480),
            ),
        )
        val song = buildStaffSong(config)
        // step 相对高音谱号底线 E4（30）：A4=33→3，B4=34→4，G4=32→2。
        assertEquals(listOf(3, 4, 2), song.events.map { it.step })
        // F 大调调号里已有 Bb，所以 Bb4 不画临时记号；Ab4/Gb4 才画降号。
        assertEquals(listOf(2, 0, 2), song.events.map { it.accidental })
        assertEquals(listOf("Ab4", "Bb4", "Gb4"), listOf(68, 70, 66).map { spellPitch(it, -1).name })
    }

    @Test
    fun keySignatureAccidentalsAndNaturals() {
        val song = buildStaffSong(
            MusicConfig(
                ticksPerQuarter = 480,
                notes = listOf(
                    MusicNote(id = "fsharp", pitch = 66, startTick = 0, durationTicks = 480),
                    MusicNote(id = "f", pitch = 65, startTick = 480, durationTicks = 480),
                    MusicNote(id = "fsharp2", pitch = 66, startTick = 960, durationTicks = 480),
                ),
            ),
        )
        assertEquals(listOf(1, 3, 1), song.events.map { it.accidental }, "♯ → ♮ → ♯")
    }

    @Test
    fun accidentalResetsAtMeasureBoundary() {
        val song = buildStaffSong(
            MusicConfig(
                ticksPerQuarter = 480,
                notes = listOf(
                    MusicNote(id = "a", pitch = 66, startTick = 0, durationTicks = 480),
                    // 第二小节（tick 1920 起）里 F 自然音，不需要还原号。
                    MusicNote(id = "b", pitch = 65, startTick = 1920, durationTicks = 480),
                ),
            ),
        )
        // 两个音符之间是 1440 tick 的休止（拆成一个附点二分休止），不是音符。
        assertEquals(3, song.events.size)
        assertTrue(song.events[1].isRest)
        assertEquals(1, song.events[0].accidental, "第一小节里的 F♯ 需要升号")
        assertEquals(0, song.events[2].accidental, "下一小节的 F 自然音不再画还原号")
    }

    @Test
    fun autoClefSwitchesFromBassToTreble() {
        val song = buildStaffSong(
            MusicConfig(
                ticksPerQuarter = 480,
                notes = listOf(
                    MusicNote(id = "a", pitch = 43, startTick = 0, durationTicks = 480),
                    MusicNote(id = "b", pitch = 45, startTick = 480, durationTicks = 480),
                    MusicNote(id = "c", pitch = 72, startTick = 960, durationTicks = 480),
                    MusicNote(id = "d", pitch = 74, startTick = 1440, durationTicks = 480),
                ),
            ),
        )
        assertEquals(1, song.events.first().clef, "低音区用低音谱号")
        assertEquals(0, song.events.last().clef, "跨音域后换高音谱号")
        assertEquals(setOf(0, 1), song.events.map { it.clef }.toSet())
        assertTrue(
            song.events.indices.count { staffClefChangeAt(song, it) } >= 1,
            "跨音域应至少发生一次换谱号",
        )
    }

    @Test
    fun noteValueEncodingMatchesBeats() {
        assertEquals(0, staffNoteValueForBeats(4.0).value.code)
        assertEquals(2, staffNoteValueForBeats(3.0).value.code)
        assertEquals(1, staffNoteValueForBeats(2.0).value.code)
        assertEquals(4, staffNoteValueForBeats(1.5).value.code)
        assertEquals(3, staffNoteValueForBeats(1.0).value.code)
        assertEquals(6, staffNoteValueForBeats(0.75).value.code)
        assertEquals(5, staffNoteValueForBeats(0.5).value.code)
        assertEquals(7, staffNoteValueForBeats(0.25).value.code)
        assertTrue(staffNoteValueForBeats(1.0).approx.not())
        assertTrue(staffNoteValueForBeats(0.3).approx, "三连音近似应标记 approx")
        for (code in 0..8) {
            assertEquals(code, staffNoteValueForCode(code).code)
        }
        assertEquals("1/4.", StaffNoteValue(4, 1, 4).toString())
        assertTrue(staffNoteValueForCode(0).hollow)
        assertFalse(staffNoteValueForCode(0).hasStem)
        assertTrue(staffNoteValueForCode(1).hasStem)
        assertEquals(1, staffNoteValueForCode(5).flagCount)
        assertEquals(2, staffNoteValueForCode(7).flagCount)
    }

    @Test
    fun keySignatureVerticalStepTables() {
        val gMajor = buildStaffSong(twinkleConfig(fifths = 1))
        assertEquals(1, gMajor.keyCount)
        assertTrue(gMajor.keyIsSharp)
        assertEquals(listOf(8), gMajor.keyStepsTreble)
        assertEquals(listOf(6), gMajor.keyStepsBass)

        val fMajor = buildStaffSong(twinkleConfig(fifths = -1))
        assertTrue(fMajor.keyIsSharp.not())
        assertEquals(listOf(4), fMajor.keyStepsTreble)
        assertEquals(listOf(2), fMajor.keyStepsBass)

        val seven = buildStaffSong(twinkleConfig(fifths = 7))
        assertEquals(listOf(8, 5, 9, 6, 3, 7, 4), seven.keyStepsTreble)
        assertEquals(listOf(6, 3, 7, 4, 1, 5, 2), seven.keyStepsBass)
    }

    @Test
    fun keySignatureOptionsAndNames() {
        assertEquals(15, staffKeySignatureOptions.size)
        assertEquals("C 大调 / A 小调", staffKeyLabelForFifths(0))
        assertEquals("E♭ 大调 / C 小调", staffKeyLabelForFifths(-3))
        assertEquals("C 大调 / A 小调", staffKeyLabelForFifths(8), "越界回退默认标签")
        assertEquals(0, staffKeyFifths("C"))
        assertEquals(-3, staffKeyFifths("Eb"))
        assertEquals(4, staffKeyFifths("C#m"))
        val error = assertFailsWith<IllegalArgumentException> { staffKeyFifths("H") }
        assertTrue(error.message!!.startsWith("不支持的调号 H；可用："), error.message!!)
        // 调号越界会被 clamp 到 ±7（校验器的越界报错属于 core-validation）。
        assertEquals(7, buildStaffSong(twinkleConfig(fifths = 8)).keyFifths)
        assertEquals(-7, buildStaffSong(twinkleConfig(fifths = -8)).keyFifths)
    }

    @Test
    fun ledgerAndStemHelpers() {
        assertEquals(0, staffLedgerCountForStep(8))
        assertEquals(1, staffLedgerCountForStep(10))
        assertEquals(2, staffLedgerCountForStep(12))
        assertEquals(0, staffLedgerCountForStep(-1))
        assertEquals(1, staffLedgerCountForStep(-2))
        assertTrue(staffStemUpForStep(3))
        assertTrue(staffStemUpForStep(2))
        assertTrue(staffStemUpForStep(4).not())
    }

    @Test
    fun forcedClefIsPreviewOnlyRewrite() {
        val song = buildStaffSong(twinkleConfig())
        val bass = forceStaffClef(song, 1)
        assertTrue(bass.events.all { it.clef == 1 })
        for ((index, event) in bass.events.withIndex()) {
            if (!event.isRest) {
                assertEquals(
                    staffStepForPitch(event.pitch, 1, song.keyFifths),
                    event.step,
                    "强制低音谱号后第 $index 个事件的步数应按低音谱号重算",
                )
            }
        }
        assertFailsWith<IllegalArgumentException> { forceStaffClef(song, 2) }
    }

    @Test
    fun emptyProjectBuildsEmptySong() {
        val song = buildStaffSong(MusicConfig())
        assertEquals(0, song.events.size)
        assertEquals(0, song.keyCount)
        assertEquals(1920, song.barTicks)
        assertEquals(MusicOverlapMode.Nearest, MusicConfig().overlapMode)
    }

    @Test
    fun configClampsAndFirstTimeSignatureAreUsed() {
        val song = buildStaffSong(
            MusicConfig(
                ticksPerQuarter = 0,
                notes = listOf(
                    MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
                ),
                timeSignatureEvents = listOf(
                    TimeSignatureEvent(tick = 0, numerator = 7, denominator = 8),
                ),
            ),
        )
        assertEquals(1, song.ticksPerQuarter, "PPQ 至少为 1")
        assertEquals(7, song.timeNumerator)
        assertEquals(8, song.timeDenominator)
        assertEquals((1 * 4 / 8) * 7, song.barTicks)
    }
}
