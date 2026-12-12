package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TempoEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [MusicTimeline] 行为测试：从 Dart `music_overlap_test.dart` / `music_test.dart`
 * 反向移植的断言（单音裁决、重叠统计、tempo 换算、MIDI 往返）。
 */
class MusicTimelineTest {
    private fun note(id: String, pitch: Int, startTick: Int, durationTicks: Int) =
        MusicNote(id = id, pitch = pitch, startTick = startTick, durationTicks = durationTicks)

    private fun config(
        notes: List<MusicNote>,
        mode: MusicOverlapMode = MusicOverlapMode.Nearest,
        interrupts: Boolean = true,
    ): MusicConfig = MusicConfig(notes = notes, overlapMode = mode, newNoteInterrupts = interrupts)

    /** 单声部发声区间：(音符 id, 起始 tick, 结束 tick, 音高)。 */
    private fun spansOf(config: MusicConfig): List<MusicSoundingSpan> = MusicTimeline.soundingSpans(config)

    private fun spanTuple(span: MusicSoundingSpan) =
        listOf(span.noteId, span.startTick.toString(), span.endTick.toString(), span.pitch.toString())

    private fun tuples(config: MusicConfig): List<List<String>> = spansOf(config).map(::spanTuple)

    // ---------------------------------------------------------------------
    // 单音裁决（music_overlap_test.dart「重叠裁决」组）
    // ---------------------------------------------------------------------

    @Test
    fun sequentialMelodyIgnoresStrategy() {
        val spans = spansOf(config(listOf(note("a", 60, 0, 480), note("b", 62, 480, 480))))
        assertEquals(
            listOf(listOf("a", "0", "480", "60"), listOf("b", "480", "960", "62")),
            tuples(config(listOf(note("a", 60, 0, 480), note("b", 62, 480, 480)))),
        )
        assertEquals(listOf(60, 62), MusicTimeline.segments(config(listOf(note("a", 60, 0, 480), note("b", 62, 480, 480)))).map { it.pitch })
        assertEquals(2, spans.size)
    }

    @Test
    fun restGapBecomesNullSegment() {
        val melody = config(listOf(note("a", 60, 0, 240), note("b", 62, 480, 240)))
        assertEquals(listOf(listOf("a", "0", "240", "60"), listOf("b", "480", "720", "62")), tuples(melody))
        assertEquals(listOf(60, null, 62), MusicTimeline.segments(melody).map { it.pitch })
    }

    @Test
    fun chordAtStartPicksHighestWhenNearestHasNoReference() {
        val notes = listOf(note("low", 60, 0, 480), note("high", 67, 0, 480))
        assertEquals(listOf(listOf("high", "0", "480", "67")), tuples(config(notes)))
        assertEquals(
            listOf(listOf("high", "0", "480", "67")),
            tuples(config(notes, mode = MusicOverlapMode.Highest)),
        )
        assertEquals(
            listOf(listOf("low", "0", "480", "60")),
            tuples(config(notes, mode = MusicOverlapMode.Lowest)),
        )
    }

    @Test
    fun chordLoserNeverSoundsAndDoesNotBecomeReference() {
        val melody = config(
            listOf(
                note("a", 60, 0, 120),
                note("b", 72, 0, 120),
                note("c", 60, 120, 120),
            ),
        )
        assertEquals(
            listOf(listOf("b", "0", "120", "72"), listOf("c", "120", "240", "60")),
            tuples(melody),
        )
    }

    @Test
    fun sameTickSamePitchPrefersLongerNote() {
        val melody = config(
            listOf(note("short", 60, 0, 480), note("long", 60, 0, 960)),
            mode = MusicOverlapMode.Highest,
        )
        assertEquals(listOf(listOf("long", "0", "960", "60")), tuples(melody))
    }

    @Test
    fun nearestPicksSmallestDistance() {
        val melody = config(
            listOf(
                note("a", 60, 0, 480),
                note("near", 62, 480, 480),
                note("far", 69, 480, 480),
            ),
            mode = MusicOverlapMode.Nearest,
        )
        assertEquals(
            listOf(listOf("a", "0", "480", "60"), listOf("near", "480", "960", "62")),
            tuples(melody),
        )
    }

    @Test
    fun nearestTiePicksHigherNote() {
        val melody = config(
            listOf(
                note("a", 60, 0, 480),
                note("lower", 58, 480, 480),
                note("higher", 62, 480, 480),
            ),
            mode = MusicOverlapMode.Nearest,
        )
        assertTrue(tuples(melody).containsAll(listOf(listOf("a", "0", "480", "60"), listOf("higher", "480", "960", "62"))))
    }

    @Test
    fun newNoteInterruptsTakesOverWithoutResume() {
        val melody = config(
            listOf(note("a", 60, 0, 1920), note("b", 64, 600, 600)),
            mode = MusicOverlapMode.Nearest,
        )
        assertEquals(
            listOf(listOf("a", "0", "600", "60"), listOf("b", "600", "1200", "64")),
            tuples(melody),
        )
        assertEquals(1, tuples(melody).count { it[0] == "a" }, "a 不会在 1200 之后恢复发声")
    }

    @Test
    fun multipleInterruptsTakeOverInSequence() {
        val melody = config(
            listOf(
                note("a", 60, 0, 1920),
                note("b", 64, 300, 1920),
                note("c", 67, 600, 300),
            ),
        )
        assertEquals(
            listOf(
                listOf("a", "0", "300", "60"),
                listOf("b", "300", "600", "64"),
                listOf("c", "600", "900", "67"),
            ),
            tuples(melody),
        )
    }

    @Test
    fun noInterruptHighestStillTakesOverWhenHigher() {
        val melody = config(
            listOf(note("a", 60, 0, 960), note("b", 64, 480, 960)),
            mode = MusicOverlapMode.Highest,
            interrupts = false,
        )
        assertEquals(
            listOf(listOf("a", "0", "480", "60"), listOf("b", "480", "1440", "64")),
            tuples(melody),
        )
    }

    @Test
    fun noInterruptHighestKeepsCurrentWhenLower() {
        val melody = config(
            listOf(note("a", 60, 0, 960), note("b", 55, 480, 960)),
            mode = MusicOverlapMode.Highest,
            interrupts = false,
        )
        assertEquals(listOf(listOf("a", "0", "960", "60")), tuples(melody))
    }

    @Test
    fun noInterruptLowestTakesOverWhenLower() {
        val melody = config(
            listOf(note("a", 60, 0, 960), note("b", 55, 480, 960)),
            mode = MusicOverlapMode.Lowest,
            interrupts = false,
        )
        assertEquals(
            listOf(listOf("a", "0", "480", "60"), listOf("b", "480", "1440", "55")),
            tuples(melody),
        )
    }

    @Test
    fun noInterruptNearestKeepsSoundingNote() {
        val melody = config(
            listOf(note("a", 60, 0, 960), note("b", 64, 480, 960)),
            mode = MusicOverlapMode.Nearest,
            interrupts = false,
        )
        assertEquals(listOf(listOf("a", "0", "960", "60")), tuples(melody))
    }

    @Test
    fun threeStrategiesDifferOnSameOverlap() {
        val notes = listOf(
            note("a", 62, 0, 960),
            note("b", 60, 480, 960),
            note("c", 67, 480, 480),
        )
        assertEquals(
            listOf("c", "480", "960", "67"),
            tuples(config(notes, mode = MusicOverlapMode.Highest)).last(),
        )
        assertEquals(
            listOf("b", "480", "1440", "60"),
            tuples(config(notes, mode = MusicOverlapMode.Lowest)).last(),
        )
        assertEquals(
            listOf("b", "480", "1440", "60"),
            tuples(config(notes, mode = MusicOverlapMode.Nearest)).last(),
            "60 距离上一有效音高 62 更近",
        )
    }

    @Test
    fun soundingSpansInvariantsHold() {
        val melody = config(
            listOf(
                note("a", 60, 0, 1920),
                note("b", 64, 300, 1920),
                note("c", 67, 600, 300),
                note("d", 55, 1950, 120),
            ),
        )
        val spans = spansOf(melody)
        assertTrue(spans.isNotEmpty())
        for (index in spans.indices) {
            val span = spans[index]
            assertTrue(span.endTick > span.startTick, "区间必须非空")
            val note = melody.notes.first { it.id == span.noteId }
            assertTrue(span.startTick >= note.startTick, "区间必须落在音符内部（起点）")
            assertTrue(span.endTick <= note.endTick, "区间必须落在音符内部（终点）")
            if (index > 0) {
                assertTrue(
                    span.startTick >= spans[index - 1].endTick,
                    "单声部区间不得重叠",
                )
            }
        }
    }

    @Test
    fun invalidNotesAreIgnored() {
        val melody = config(
            listOf(
                note("bad-pitch", 0, 0, 480),
                note("bad-duration", 60, 0, 0),
                note("ok", 62, 0, 480),
            ),
        )
        assertEquals(listOf(listOf("ok", "0", "480", "62")), tuples(melody))
    }

    // ---------------------------------------------------------------------
    // 重叠统计（music_overlap_test.dart「重叠统计」组）
    // ---------------------------------------------------------------------

    @Test
    fun chordCountsAsSingleOverlapRegion() {
        assertEquals(
            1,
            MusicTimeline.overlapCount(
                config(listOf(note("a", 60, 0, 480), note("b", 64, 0, 480))),
            ),
        )
    }

    @Test
    fun separatedOverlapsCountSeparately() {
        val melody = config(
            listOf(
                note("a", 60, 0, 480),
                note("b", 64, 240, 480),
                note("c", 67, 960, 480),
                note("d", 69, 1200, 480),
            ),
        )
        assertEquals(2, MusicTimeline.overlapCount(melody))
    }

    @Test
    fun contiguousOverlapCountsAsOne() {
        val melody = config(
            listOf(
                note("a", 60, 0, 1440),
                note("b", 64, 240, 240),
                note("c", 67, 480, 240),
            ),
        )
        assertEquals(1, MusicTimeline.overlapCount(melody))
    }

    @Test
    fun backToBackNotesAreNotOverlap() {
        assertEquals(0, MusicTimeline.overlapCount(config(listOf(note("a", 60, 0, 480), note("b", 64, 480, 480)))))
    }

    @Test
    fun containmentCountsAsOne() {
        assertEquals(
            1,
            MusicTimeline.overlapCount(config(listOf(note("a", 60, 0, 1920), note("b", 64, 480, 480)))),
        )
    }

    @Test
    fun emptyAndInvalidProjectsHaveNoOverlap() {
        assertEquals(0, MusicTimeline.overlapCount(MusicConfig()))
        assertEquals(
            0,
            MusicTimeline.overlapCount(config(listOf(note("a", 60, 0, 0), note("b", 64, 0, 0)))),
        )
    }

    // ---------------------------------------------------------------------
    // 派生数据（music_test.dart「tempo map 累计、休止和重叠截断准确」等）
    // ---------------------------------------------------------------------

    @Test
    fun tempoMapAccumulatesRestAndTruncationAccurately() {
        val melody = MusicConfig(
            sourceName = "melody.mid",
            trackName = "主旋律",
            notes = listOf(
                MusicNote(id = "a", pitch = 60, startTick = 240, durationTicks = 960),
                MusicNote(id = "b", pitch = 62, startTick = 720, durationTicks = 480),
            ),
            tempoEvents = listOf(
                TempoEvent(tick = 0, microsecondsPerQuarter = 500_000),
                TempoEvent(tick = 480, microsecondsPerQuarter = 1_000_000),
            ),
        )
        val segments = MusicTimeline.segments(melody)
        assertEquals(listOf(null, 60, 62), segments.map { it.pitch })
        assertEquals(listOf(250, 750, 1000), segments.map { it.durationMs })
    }

    @Test
    fun segmentsMergeAdjacentSamePitch() {
        val melody = MusicConfig(
            notes = listOf(
                MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
                MusicNote(id = "b", pitch = 67, startTick = 0, durationTicks = 480),
            ),
            overlapMode = MusicOverlapMode.Highest,
            tempoEvents = listOf(TempoEvent(tick = 0, microsecondsPerQuarter = 500_000)),
        )
        val segments = MusicTimeline.segments(melody)
        assertEquals(1, segments.size)
        assertEquals(67, segments.single().pitch)
        assertEquals(500, segments.single().durationMs)
    }

    @Test
    fun microsecondsAtTickUsesTempoEvents() {
        val melody = MusicConfig(
            tempoEvents = listOf(
                TempoEvent(tick = 0, microsecondsPerQuarter = 500_000),
                TempoEvent(tick = 480, microsecondsPerQuarter = 250_000),
                TempoEvent(tick = 960, microsecondsPerQuarter = 1_000_000),
            ),
        )
        assertEquals(0L, MusicTimeline.microsecondsAtTick(melody, 0))
        assertEquals(250_000L, MusicTimeline.microsecondsAtTick(melody, 240))
        assertEquals(500_000L, MusicTimeline.microsecondsAtTick(melody, 480))
        assertEquals(625_000L, MusicTimeline.microsecondsAtTick(melody, 720))
        assertEquals(750_000L, MusicTimeline.microsecondsAtTick(melody, 960))
        assertEquals(1_250_000L, MusicTimeline.microsecondsAtTick(melody, 1200))
    }

    @Test
    fun defaultConfigHasNearestAndInterrupts() {
        val config = MusicConfig()
        assertEquals(MusicOverlapMode.Nearest, config.overlapMode)
        assertTrue(config.newNoteInterrupts)
        assertEquals("取高音", MusicOverlapMode.Highest.label)
        assertEquals("取低音", MusicOverlapMode.Lowest.label)
        assertEquals("取最近音阶", MusicOverlapMode.Nearest.label)
    }

    // ---------------------------------------------------------------------
    // MIDI 往返（music_test.dart 的 MIDI 用例）
    // ---------------------------------------------------------------------

    @Test
    fun midiWriteParseKeepsAllNotesTempoAndMeter() {
        val source = MusicConfig(
            sourceName = "melody.mid",
            trackName = "主旋律",
            notes = listOf(
                MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
                MusicNote(id = "a-ref", pitch = 67, startTick = 0, durationTicks = 960),
                MusicNote(id = "b", pitch = 62, startTick = 480, durationTicks = 480),
            ),
            tempoEvents = listOf(
                TempoEvent(tick = 0, microsecondsPerQuarter = 500_000),
                TempoEvent(tick = 480, microsecondsPerQuarter = 1_000_000),
            ),
        )
        val midi = MidiCodec.parse(MidiCodec.write(source))
        assertEquals(0, midi.format)
        assertEquals(480, midi.ticksPerQuarter)
        assertEquals(3, midi.tracks.single().melodicNoteCount)
        assertEquals(2, midi.tempoEvents.size)
        assertEquals(4, midi.timeSignatureEvents.single().denominator)
        val selected = midi.selectTrack(0, sourceName = "roundtrip.mid")
        assertEquals(3, selected.notes.size)
        assertEquals("roundtrip.mid", selected.sourceName)
        assertEquals("主旋律", selected.trackName)
        val pairs = selected.notes.map { it.pitch to it.startTick }
        assertTrue(pairs.containsAll(listOf(60 to 0, 67 to 0, 62 to 480)))
    }

    @Test
    fun format1MultiTrackParsesByTrackLength() {
        val midi = MidiCodec.parse(
            byteArrayOf(
                // MThd：Format 1、2 条轨道、PPQ 480
                0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 1, 0, 2, 1, 0xe0.toByte(),
                // 轨道 1：只有 end-of-track（4 字节）
                0x4d, 0x54, 0x72, 0x6b, 0, 0, 0, 4, 0, 0xff.toByte(), 0x2f, 0,
                // 轨道 2：note-on 60 → vlq(480) = 0x83 0x60 → note-off，共 12 字节
                0x4d, 0x54, 0x72, 0x6b, 0, 0, 0, 12, 0, 0x90.toByte(), 60, 100,
                0x83.toByte(), 0x60, 0x80.toByte(), 60, 0, 0, 0xff.toByte(), 0x2f, 0,
            ),
        )
        assertEquals(1, midi.format)
        assertEquals(2, midi.tracks.size)
        assertEquals(480, midi.tracks[1].notes.single().durationTicks)
    }

    @Test
    fun midiImportKeepsChordsAndPassesOverlapSettings() {
        val source = MusicConfig(
            notes = listOf(
                MusicNote(id = "a", pitch = 67, startTick = 0, durationTicks = 120),
                MusicNote(id = "b", pitch = 65, startTick = 120, durationTicks = 120),
                MusicNote(id = "c", pitch = 69, startTick = 120, durationTicks = 120),
            ),
        )
        val imported = MidiCodec.parse(MidiCodec.write(source)).selectTrack(
            0,
            overlapMode = MusicOverlapMode.Lowest,
            newNoteInterrupts = false,
        )
        assertEquals(3, imported.notes.size, "和弦不再被丢弃")
        assertEquals(MusicOverlapMode.Lowest, imported.overlapMode)
        assertEquals(false, imported.newNoteInterrupts)
        assertTrue(
            imported.notes.filter { it.startTick == 120 }.map { it.pitch }.containsAll(listOf(65, 69)),
        )
        assertEquals(listOf("m0", "m1", "m2"), imported.notes.map { it.id })
    }

    @Test
    fun midiKeySignatureRoundTrips() {
        for (fifths in listOf(0, 2, -3, 7, -7)) {
            val bytes = MidiCodec.write(twinkleConfig(fifths))
            assertEquals(fifths, MidiCodec.parse(bytes).keySignatureFifths, "调号 $fifths 往返")
        }
    }

    @Test
    fun midiWithoutKeySignatureDefaultsToC() {
        // 轨道长度 12：轨名 "abc"（6 字节）+ end-of-track（4 字节），无 0x59 调号 meta。
        val file = byteArrayOf(
            0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 0, 0, 1, 1, 0xe0.toByte(),
            0x4d, 0x54, 0x72, 0x6b, 0, 0, 0, 11,
            0x00, 0xff.toByte(), 0x03, 0x03, 0x61, 0x62, 0x63,
            0x00, 0xff.toByte(), 0x2f, 0x00,
        )
        assertEquals(0, MidiCodec.parse(file).keySignatureFifths)
    }
}
