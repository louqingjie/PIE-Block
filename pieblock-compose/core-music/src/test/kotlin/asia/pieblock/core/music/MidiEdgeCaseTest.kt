package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.model.TempoEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MIDI 边界行为补测：golden 只覆盖 5 类错误文案，这里补齐其余错误分支、
 * 打击乐通道过滤、meta 缺省值与调号 clamp 等 Dart 行为。
 */
class MidiEdgeCaseTest {
    @Test
    fun headerLengthTooShortIsRejected() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(byteArrayOf(0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 5))
        }
        assertEquals("MIDI 文件头损坏", error.message)
    }

    @Test
    fun headerLengthBeyondFileIsDataLengthError() {
        // 头部字段齐全（14 字节）但 header_length 声明 100：跳过剩余头部时越界。
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header(headerLength = 100))
        }
        assertEquals("MIDI 数据长度越界", error.message)
    }

    @Test
    fun truncatedHeaderIsUnexpectedEnd() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(byteArrayOf(0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 100))
        }
        assertEquals("MIDI 文件意外结束", error.message, "头部字段尚未读完就到达文件末尾")
    }

    @Test
    fun damagedTrackBlockIsRejected() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header() + byteArrayOf(0x4e, 0x4f, 0x50, 0x45))
        }
        assertEquals("MIDI 轨道块损坏", error.message)
    }

    @Test
    fun trackLengthBeyondFileIsRejected() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header() + trackBlockHeader(4096))
        }
        assertEquals("MIDI 轨道长度越界", error.message)
    }

    @Test
    fun invalidRunningStatusIsRejected() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header() + trackBlock(byteArrayOf(0x00, 0x05)))
        }
        assertEquals("无效的 running status", error.message)
    }

    @Test
    fun vlqLongerThanFourBytesIsRejected() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(
                header() + trackBlock(byteArrayOf(0x81.toByte(), 0x81.toByte(), 0x81.toByte(), 0x81.toByte())),
            )
        }
        assertEquals("MIDI VLQ 超过四字节", error.message)
    }

    @Test
    fun truncatedTrackDataIsUnexpectedEnd() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header() + trackBlock(byteArrayOf(0x00, 0xff.toByte(), 0x03)))
        }
        assertEquals("MIDI 文件意外结束", error.message)
    }

    @Test
    fun metaTextLengthBeyondFileIsDataLengthError() {
        val error = assertFailsWith<MidiFormatException> {
            MidiCodec.parse(header() + trackBlock(byteArrayOf(0x00, 0xff.toByte(), 0x03, 0x05)))
        }
        assertEquals("MIDI 数据长度越界", error.message)
    }

    @Test
    fun drumChannelNotesAreNotMelodic() {
        // 轨道：ch9 打击乐 60（0→480），ch0 旋律 62（480→960）。
        val payload = byteArrayOf(
            0x00, 0x99.toByte(), 60, 100, // note on ch9
            0x83.toByte(), 0x60, 0x89.toByte(), 60, 0, // note off ch9
            0x00, 0x90.toByte(), 62, 100, // note on ch0（与上一事件同 tick）
            0x83.toByte(), 0x60, 0x80.toByte(), 62, 0, // note off ch0
            0x00, 0xff.toByte(), 0x2f, 0x00, // end of track
        )
        val midi = MidiCodec.parse(header() + trackBlock(payload))
        val track = midi.tracks.single()
        assertEquals(1, track.melodicNoteCount)
        assertTrue(track.playable)
        assertFalse(track.polyphonic, "只剩一个旋律音符，不算复音")
        assertEquals(960, track.endTick)
        assertEquals(2, track.notes.size, "打击乐音符仍保留在轨道数据里")
        val selected = midi.selectTrack(0)
        assertEquals(1, selected.notes.size)
        assertEquals(62, selected.notes.single().pitch)
        assertEquals(480, selected.notes.single().startTick)
    }

    @Test
    fun drumsOnlyTrackIsUnplayable() {
        val payload = byteArrayOf(
            0x00, 0x99.toByte(), 60, 100,
            0x83.toByte(), 0x60, 0x89.toByte(), 60, 0,
            0x00, 0xff.toByte(), 0x2f, 0x00,
        )
        val midi = MidiCodec.parse(header() + trackBlock(payload))
        assertFalse(midi.tracks.single().playable)
        val error = assertFailsWith<MidiFormatException> { midi.selectTrack(0) }
        assertEquals("请选择包含旋律音符的 MIDI 轨道", error.message)
    }

    @Test
    fun missingTempoAndMeterMetasUseDartDefaults() {
        val payload = byteArrayOf(
            0x00, 0x90.toByte(), 60, 100,
            0x83.toByte(), 0x60, 0x80.toByte(), 60, 0,
            0x00, 0xff.toByte(), 0x2f, 0x00,
        )
        val midi = MidiCodec.parse(header() + trackBlock(payload))
        assertTrue(midi.tempoEvents.isEmpty())
        assertTrue(midi.timeSignatureEvents.isEmpty())
        assertEquals("轨道 1", midi.tracks.single().name, "缺省轨名按 Dart 规则生成")
        val selected = midi.selectTrack(0)
        assertEquals(listOf(TempoEvent(tick = 0, microsecondsPerQuarter = 500_000)), selected.tempoEvents)
        assertEquals(
            listOf(TimeSignatureEvent(tick = 0, numerator = 4, denominator = 4)),
            selected.timeSignatureEvents,
        )
        assertEquals(0, selected.keySignatureFifths)
    }

    @Test
    fun writeClampsKeySignatureIntoValidRange() {
        val bytes = MidiCodec.write(
            MusicConfig(
                notes = listOf(MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480)),
                keySignatureFifths = 9,
            ),
        )
        assertEquals(7, MidiCodec.parse(bytes).keySignatureFifths)
        val negative = MidiCodec.write(
            MusicConfig(
                notes = listOf(MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480)),
                keySignatureFifths = -9,
            ),
        )
        assertEquals(-7, MidiCodec.parse(negative).keySignatureFifths)
    }

    @Test
    fun programChangeAndSystemMessagesAreSkipped() {
        val payload = byteArrayOf(
            0x00, 0xc0.toByte(), 0x05, // program change：只有 1 个数据字节
            0x00, 0xf1.toByte(), 0x00, // MTC quarter frame：1 个数据字节
            0x00, 0xf2.toByte(), 0x01, 0x02, // song position：2 个数据字节
            0x00, 0xf3.toByte(), 0x03, // song select：1 个数据字节
            0x00, 0xf8.toByte(), // timing clock（无数据字节）
            0x00, 0x90.toByte(), 60, 100,
            0x83.toByte(), 0x60, 0x80.toByte(), 60, 0,
            0x00, 0xff.toByte(), 0x2f, 0x00,
        )
        val midi = MidiCodec.parse(header() + trackBlock(payload))
        assertEquals(1, midi.tracks.single().notes.size)
        assertEquals(480, midi.tracks.single().notes.single().durationTicks)
    }

    @Test
    fun duplicateTempoAndMeterEventsDedupeByTickLastWins() {
        // 手工构造两条 0x51 / 0x58 meta：同 tick 后者覆盖前者，结果按 tick 升序。
        val payload = byteArrayOf(
            0x00, 0xff.toByte(), 0x51, 0x03, 0x07, 0xa1.toByte(), 0x20, // 500000 @0
            0x00, 0xff.toByte(), 0x51, 0x03, 0x0f, 0x42, 0x40, // 1000000 @0（覆盖）
            0x00, 0xff.toByte(), 0x51, 0x03, 0x03, 0xd0.toByte(), 0x90.toByte(), // 250000 @0（继续覆盖）
            0x00, 0xff.toByte(), 0x58, 0x04, 0x03, 0x02, 0x18, 0x08, // 3/4 @0
            0x00, 0xff.toByte(), 0x2f, 0x00,
        )
        val midi = MidiCodec.parse(header() + trackBlock(payload))
        assertEquals(listOf(TempoEvent(tick = 0, microsecondsPerQuarter = 250_000)), midi.tempoEvents)
        assertEquals(listOf(TimeSignatureEvent(tick = 0, numerator = 3, denominator = 4)), midi.timeSignatureEvents)
    }

    // ---------------------------------------------------------------------

    private fun header(headerLength: Int = 6, format: Int = 0, trackCount: Int = 1, division: Int = 480): ByteArray =
        byteArrayOf(
            0x4d, 0x54, 0x68, 0x64,
            ((headerLength ushr 24) and 0xff).toByte(),
            ((headerLength ushr 16) and 0xff).toByte(),
            ((headerLength ushr 8) and 0xff).toByte(),
            (headerLength and 0xff).toByte(),
            ((format ushr 8) and 0xff).toByte(),
            (format and 0xff).toByte(),
            ((trackCount ushr 8) and 0xff).toByte(),
            (trackCount and 0xff).toByte(),
            ((division ushr 8) and 0xff).toByte(),
            (division and 0xff).toByte(),
        )

    private fun trackBlockHeader(length: Int): ByteArray = byteArrayOf(
        0x4d, 0x54, 0x72, 0x6b,
        ((length ushr 24) and 0xff).toByte(),
        ((length ushr 16) and 0xff).toByte(),
        ((length ushr 8) and 0xff).toByte(),
        (length and 0xff).toByte(),
    )

    private fun trackBlock(payload: ByteArray): ByteArray =
        trackBlockHeader(payload.size) + payload
}
