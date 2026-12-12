package asia.pieblock.core.music

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.boolOrNull
import asia.pieblock.core.model.asStringOrNull
import asia.pieblock.core.model.dartStringOr
import asia.pieblock.core.model.intOrNull
import asia.pieblock.core.model.objectOrEmpty
import asia.pieblock.core.model.objects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `core-music/src/test/resources/golden/midi.json` 全用例对拍（Dart 行为基准）。
 *
 * 3 个写出用例（`document` → [MidiCodec.write] 字节逐字节一致）+
 * 9 个解析用例（3 个往返结构 + 5 个错误文案 + 1 个 running status 手工样本）。
 */
class MidiGoldenTest {
    private val golden: JsonObject = readGoldenJson("midi.json")

    @Test
    fun goldensAreCurrentFormat() {
        assertEquals("Flutter/Dart MIDI 编解码行为基准。", golden.dartStringOr("description", ""))
        val writeCases = golden.arrayOrEmpty("writeCases").objects()
        val parseCases = golden.arrayOrEmpty("parseCases").objects()
        assertEquals(3, writeCases.size, "写出用例数")
        assertEquals(9, parseCases.size, "解析用例数")
        assertEquals(
            listOf("music_template", "music_default", "music_synthetic"),
            writeCases.map { it.dartStringOr("name", "") },
        )
        assertEquals(
            listOf(
                "music_template_roundtrip",
                "music_default_roundtrip",
                "music_synthetic_roundtrip",
                "bad_header",
                "format2",
                "smpte",
                "ppq_zero",
                "truncated_header",
                "running_status_handcrafted",
            ),
            parseCases.map { it.dartStringOr("name", "") },
        )
    }

    @Test
    fun writeCasesMatchDartByteForByte() {
        for (case in golden.arrayOrEmpty("writeCases").objects()) {
            val name = case.dartStringOr("name", "?")
            // 文档 JSON 先过 core-model 的 ProjectDocument.fromJson，再取 musicConfig：
            // 顺带验证「golden 文档 → 音乐配置」这条 UI/CLI 共用路径。
            val document = ProjectDocument.fromJson(case.objectOrEmpty("document"))
            val config = document.musicConfig ?: error("$name: 文档不是音乐工程")
            val expectedHex = case.dartStringOr("hex", "")
            val actualHex = toHex(MidiCodec.write(config))
            assertEquals(expectedHex, actualHex, "$name: 写出字节应与 Dart 逐字节一致")
        }
    }

    @Test
    fun parseRoundtripCasesMatchDartStructures() {
        var checked = 0
        for (case in golden.arrayOrEmpty("parseCases").objects()) {
            val name = case.dartStringOr("name", "?")
            val expectedError = case.get("error").asStringOrNull()
            if (expectedError != null) continue // 错误用例由下一个测试覆盖
            checked++
            assertNull(case.get("error"), "$name: 非错误用例不应有 error 字段")
            val midi = MidiCodec.parse(hexToBytes(case.dartStringOr("hex", "")))
            assertEquals(case.intOrNull("format"), midi.format, "$name: format")
            assertEquals(case.intOrNull("ticksPerQuarter"), midi.ticksPerQuarter, "$name: PPQ")
            assertEquals(case.intOrNull("keySignatureFifths"), midi.keySignatureFifths, "$name: 调号")

            val expectedTracks = case.arrayOrEmpty("tracks").objects()
            assertEquals(expectedTracks.size, midi.tracks.size, "$name: 轨道数")
            for ((index, expected) in expectedTracks.withIndex()) {
                val track = midi.tracks[index]
                assertEquals(expected.dartStringOr("name", ""), track.name, "$name: track[$index].name")
                assertEquals(
                    expected.intOrNull("melodicNoteCount"),
                    track.melodicNoteCount,
                    "$name: track[$index].melodicNoteCount",
                )
                assertEquals(expected.boolOrNull("playable"), track.playable, "$name: track[$index].playable")
                assertEquals(
                    expected.boolOrNull("polyphonic"),
                    track.polyphonic,
                    "$name: track[$index].polyphonic",
                )
                assertEquals(expected.intOrNull("endTick"), track.endTick, "$name: track[$index].endTick")
                val expectedNotes = expected.arrayOrEmpty("notes").objects()
                assertEquals(expectedNotes.size, track.notes.size, "$name: track[$index] 音符数")
                for ((noteIndex, expectedNote) in expectedNotes.withIndex()) {
                    val note = track.notes[noteIndex]
                    assertEquals(expectedNote.intOrNull("pitch"), note.pitch, "$name: [$index][$noteIndex].pitch")
                    assertEquals(
                        expectedNote.intOrNull("channel"),
                        note.channel,
                        "$name: [$index][$noteIndex].channel",
                    )
                    assertEquals(
                        expectedNote.intOrNull("startTick"),
                        note.startTick,
                        "$name: [$index][$noteIndex].startTick",
                    )
                    assertEquals(
                        expectedNote.intOrNull("durationTicks"),
                        note.durationTicks,
                        "$name: [$index][$noteIndex].durationTicks",
                    )
                }
            }

            val expectedTempos = case.arrayOrEmpty("tempoEvents").objects()
            assertEquals(expectedTempos.size, midi.tempoEvents.size, "$name: 变速事件数")
            for ((index, expected) in expectedTempos.withIndex()) {
                assertEquals(expected.intOrNull("tick"), midi.tempoEvents[index].tick, "$name: tempo[$index].tick")
                assertEquals(
                    expected.intOrNull("microsecondsPerQuarter"),
                    midi.tempoEvents[index].microsecondsPerQuarter,
                    "$name: tempo[$index].microsecondsPerQuarter",
                )
            }

            val expectedMeters = case.arrayOrEmpty("timeSignatureEvents").objects()
            assertEquals(expectedMeters.size, midi.timeSignatureEvents.size, "$name: 拍号事件数")
            for ((index, expected) in expectedMeters.withIndex()) {
                assertEquals(
                    expected.intOrNull("tick"),
                    midi.timeSignatureEvents[index].tick,
                    "$name: meter[$index].tick",
                )
                assertEquals(
                    expected.intOrNull("numerator"),
                    midi.timeSignatureEvents[index].numerator,
                    "$name: meter[$index].numerator",
                )
                assertEquals(
                    expected.intOrNull("denominator"),
                    midi.timeSignatureEvents[index].denominator,
                    "$name: meter[$index].denominator",
                )
            }

            // selectedTrack = 第一条可播放轨道经 selectTrack（默认策略）后的 MusicConfig JSON。
            val selectedIndex = midi.tracks.indexOfFirst { it.playable }
            if (selectedIndex >= 0) {
                val expectedSelected = case.objectOrEmpty("selectedTrack")
                assertTrue(expectedSelected.size > 0, "$name: 有可播放轨道时 golden 应给出 selectedTrack")
                val selected = midi.selectTrack(selectedIndex)
                assertEquals(
                    expectedSelected,
                    selected.toJson(),
                    "$name: selectTrack 生成的音乐配置应与 Dart 一致",
                )
            } else {
                assertFalse(
                    case.containsKey("selectedTrack"),
                    "$name: 没有可播放轨道时不应给出 selectedTrack",
                )
            }
        }
        assertEquals(4, checked, "9 个解析用例里应有 4 个成功用例（3 往返 + 1 running status）")
    }

    @Test
    fun errorCasesMatchDartMessages() {
        var checked = 0
        for (case in golden.arrayOrEmpty("parseCases").objects()) {
            val expectedError = case.get("error").asStringOrNull() ?: continue
            checked++
            val name = case.dartStringOr("name", "?")
            val error = assertFailsWith<MidiFormatException>("$name 应抛出 MidiFormatException") {
                MidiCodec.parse(hexToBytes(case.dartStringOr("hex", "")))
            }
            assertEquals(expectedError, error.message, "$name: 错误文案应与 Dart 一致")
        }
        assertEquals(5, checked, "golden 里应有 5 个错误文案用例")
    }

    @Test
    fun runningStatusSampleIsParsedLikeDart() {
        val case = golden.arrayOrEmpty("parseCases").objects()
            .first { it.dartStringOr("name", "") == "running_status_handcrafted" }
        val midi = MidiCodec.parse(hexToBytes(case.dartStringOr("hex", "")))
        assertEquals(1, midi.tracks.size)
        assertEquals(96, midi.ticksPerQuarter)
        assertEquals(-3, midi.keySignatureFifths)
        assertEquals("abc", midi.tracks.single().name)
        val notes = midi.tracks.single().notes
        assertEquals(2, notes.size)
        // running status 手工样本：60 在 0 起 192 tick；64 在 96 起 96 tick。
        assertEquals(60, notes[0].pitch)
        assertEquals(0, notes[0].startTick)
        assertEquals(192, notes[0].durationTicks)
        assertEquals(64, notes[1].pitch)
        assertEquals(96, notes[1].startTick)
        assertEquals(96, notes[1].durationTicks)
        assertTrue(midi.tracks.single().polyphonic)
    }

    @Test
    fun selectTrackRejectsUnplayableTrackWithDartMessage() {
        val midi = MidiCodec.parse(hexToBytes(
            golden.arrayOrEmpty("parseCases").objects()
                .first { it.dartStringOr("name", "") == "music_default_roundtrip" }
                .dartStringOr("hex", ""),
        ))
        val error = assertFailsWith<MidiFormatException> { midi.selectTrack(0) }
        assertEquals("请选择包含旋律音符的 MIDI 轨道", error.message)
        assertFailsWith<MidiFormatException> { midi.selectTrack(5) }
        assertFailsWith<MidiFormatException> { midi.selectTrack(-1) }
    }

    @Test
    fun parseHexHelperRoundtripsEveryGoldenHex() {
        // 明确 golden hex 的字节级解码（大小写/长度）不引入偏差。
        for (case in golden.arrayOrEmpty("writeCases").objects()) {
            val bytes = hexToBytes(case.dartStringOr("hex", ""))
            assertEquals(case.dartStringOr("hex", ""), toHex(bytes))
        }
        for (case in golden.arrayOrEmpty("parseCases").objects()) {
            val bytes = hexToBytes(case.dartStringOr("hex", ""))
            assertEquals(case.dartStringOr("hex", ""), toHex(bytes))
        }
    }

    @Test
    fun selectedTrackJsonShapeMatchesMusicConfig() {
        // selectedTrack 的键/顺序必须与 MusicConfig.toJson() 一致（golden 里是 Dart 的 toJson）。
        val selected = golden.arrayOrEmpty("parseCases").objects()
            .mapNotNull {
                val data = it.objectOrEmpty("selectedTrack")
                if (data.size == 0) null else data
            }
        assertTrue(selected.isNotEmpty())
        for (data in selected) {
            assertEquals(
                listOf(
                    "ticks_per_quarter",
                    "source_name",
                    "track_name",
                    "notes",
                    "overlap_mode",
                    "new_note_interrupts",
                    "key_signature_fifths",
                    "tempo_events",
                    "time_signature_events",
                ),
                data.keys(),
            )
        }
    }
}
