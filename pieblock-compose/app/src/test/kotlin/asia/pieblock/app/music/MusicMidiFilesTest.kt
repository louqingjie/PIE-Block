package asia.pieblock.app.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.music.BuzzerPreview
import asia.pieblock.core.music.MidiCodec
import asia.pieblock.core.music.MidiFormatException
import asia.pieblock.core.music.musicEditorData
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MIDI 编解码 / WAV 试听 / 文件名逻辑的测试。
 *
 * 覆盖页面「导入 MIDI / 导出 MIDI / 导出 WAV」三个动作的数据层：
 * - `MidiCodec.write → parse → selectTrack` 往返；
 * - `BuzzerPreview.renderMusicPreviewWav` 的 WAV 头/采样/静音段；
 * - `MusicFiles` 的扩展名与默认文件名（纯逻辑，无文件 IO）。
 */
class MusicMidiFilesTest {
    private fun config(
        notes: List<MusicNote> = listOf(
            MusicNote("a", 60, 0, 480),
            MusicNote("b", 64, 480, 480),
            MusicNote("c", 67, 960, 960),
        ),
    ): MusicConfig = MusicConfig(
        ticksPerQuarter = 480,
        trackName = "Twinkle",
        keySignatureFifths = 1,
        notes = notes,
        tempoEvents = listOf(TempoEvent(0, 500_000)),
        timeSignatureEvents = listOf(TimeSignatureEvent(0, 4, 4)),
    )

    @Test
    fun midiRoundTripPreservesNotesAndMeta() {
        val source = config()
        val bytes = MidiCodec.write(source)
        assertTrue(bytes.size > 14)
        assertEquals("MThd", String(bytes, 0, 4, Charsets.US_ASCII))
        val parsed = MidiCodec.parse(bytes)
        assertEquals(0, parsed.format)
        assertEquals(480, parsed.ticksPerQuarter)
        assertEquals(1, parsed.tracks.size)
        assertEquals(1, parsed.keySignatureFifths)
        assertEquals(500_000, parsed.tempoEvents.first().microsecondsPerQuarter)
        assertEquals(4, parsed.timeSignatureEvents.first().numerator)
        assertEquals(4, parsed.timeSignatureEvents.first().denominator)

        val notes = parsed.tracks.first().notes.sortedWith(
            compareBy<asia.pieblock.core.music.MidiSourceNote> { it.startTick }.thenBy { it.pitch },
        )
        assertEquals(3, notes.size)
        assertEquals(listOf(0, 480, 960), notes.map { it.startTick })
        assertEquals(listOf(480, 480, 960), notes.map { it.durationTicks })
        assertEquals(listOf(60, 64, 67), notes.map { it.pitch })
        assertEquals("Twinkle", parsed.tracks.first().name)
    }

    @Test
    fun selectTrackBuildsMusicConfigWithOverlapSettings() {
        val parsed = MidiCodec.parse(MidiCodec.write(config()))
        val selected = parsed.selectTrack(
            index = 0,
            sourceName = "twinkle.mid",
            overlapMode = MusicOverlapMode.Lowest,
            newNoteInterrupts = false,
        )
        assertEquals(3, selected.notes.size)
        assertEquals("twinkle.mid", selected.sourceName)
        assertEquals("Twinkle", selected.trackName)
        assertEquals(MusicOverlapMode.Lowest, selected.overlapMode)
        assertFalse(selected.newNoteInterrupts)
        assertEquals(1, selected.keySignatureFifths)
        assertFailsWith<MidiFormatException> { parsed.selectTrack(index = 5) }
    }

    @Test
    fun trackPlayabilityAndPolyphonyDetection() {
        val parsed = MidiCodec.parse(
            MidiCodec.write(
                config(
                    listOf(
                        MusicNote("a", 60, 0, 960),
                        MusicNote("b", 64, 480, 960),
                    ),
                ),
            ),
        )
        val track = parsed.tracks.first()
        assertTrue(track.playable)
        assertTrue(track.polyphonic)
        assertEquals(2, track.melodicNoteCount)
        assertEquals(1440, track.endTick)
    }

    @Test
    fun musicPreviewWavHeaderAndSamples() {
        val cfg = config()
        val data = musicEditorData(cfg)
        val wav = BuzzerPreview.renderMusicPreviewWav(cfg)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        assertEquals(22_050, readIntLe(wav, 24))
        assertEquals(1, readShortLe(wav, 22))
        assertEquals(16, readShortLe(wav, 34))
        val dataSize = readIntLe(wav, 40)
        assertEquals(wav.size - BuzzerPreview.HEADER_SIZE, dataSize)
        val sampleCount = BuzzerPreview.musicPreviewSampleCount(cfg)
        assertEquals(sampleCount * 2, dataSize)
        // 与 musicEditorData 的毫秒时长一致（22050Hz 下的 round 采样数）。
        val expectedSamples = data.segments.sumOf { segment ->
            (segment.durationMs.toDouble() * 22_050 / 1000.0).let { Math.round(it) }.toInt()
        }
        assertEquals(expectedSamples, sampleCount)
        // 方波幅度为 ±5200：第一个有声采样的低字节是 0x50。
        val firstSoundingSample = findFirstNonZeroSample(wav)
        assertTrue(firstSoundingSample >= 0)
        assertEquals(5200, readShortLe(wav, BuzzerPreview.HEADER_SIZE + firstSoundingSample * 2))
    }

    @Test
    fun musicPreviewWavStartsWithSilenceBeforeFirstNote() {
        val cfg = config(listOf(MusicNote("late", 60, 480, 480)))
        val wav = BuzzerPreview.renderMusicPreviewWav(cfg)
        // 前 500ms（11025 个采样）是静音：第一段是 pitch == null 的休止。
        assertEquals(0, readShortLe(wav, BuzzerPreview.HEADER_SIZE))
        assertEquals(0, readShortLe(wav, BuzzerPreview.HEADER_SIZE + 11_024 * 2))
        assertEquals(5200, readShortLe(wav, BuzzerPreview.HEADER_SIZE + 11_025 * 2))
    }

    @Test
    fun emptyMusicPreviewWavHasHeaderOnly() {
        val wav = BuzzerPreview.renderMusicPreviewWav(config(emptyList()))
        assertEquals(BuzzerPreview.HEADER_SIZE, wav.size)
        assertEquals(0, readIntLe(wav, 40))
    }

    @Test
    fun squareToneWavMatchesPitchAmplitude() {
        val wav = BuzzerPreview.renderSquareToneWav(pitch = 69, durationMs = 100)
        assertEquals(22_050, readIntLe(wav, 24))
        val samples = (100.0 * 22_050 / 1000.0).let { Math.round(it) }.toInt()
        assertEquals(samples * 2, readIntLe(wav, 40))
        assertEquals(5200, readShortLe(wav, BuzzerPreview.HEADER_SIZE))
    }

    @Test
    fun musicFilesExtensionNormalisation() {
        assertEquals(
            Path.of("/tmp/demo.mid"),
            MusicFiles.normalizeMidiExtension(Path.of("/tmp/demo")),
        )
        assertEquals(
            Path.of("/tmp/demo.midi"),
            MusicFiles.normalizeMidiExtension(Path.of("/tmp/demo.midi")),
        )
        assertEquals(
            Path.of("/tmp/demo.MID"),
            MusicFiles.normalizeMidiExtension(Path.of("/tmp/demo.MID")),
        )
        assertTrue(MusicFiles.hasMidiExtension(Path.of("a.mid")))
        assertTrue(MusicFiles.hasMidiExtension(Path.of("a.MIDI")))
        assertFalse(MusicFiles.hasMidiExtension(Path.of("a.wav")))
        assertEquals(
            Path.of("/tmp/demo.wav"),
            MusicFiles.normalizeWavExtension(Path.of("/tmp/demo")),
        )
        assertEquals(
            Path.of("/tmp/demo.WAV"),
            MusicFiles.normalizeWavExtension(Path.of("/tmp/demo.WAV")),
        )
    }

    @Test
    fun suggestedFileNamesSanitizePathCharacters() {
        assertEquals("pieblock_music", MusicFiles.suggestedMidiName(null))
        assertEquals("pieblock_music", MusicFiles.suggestedMidiName("   "))
        assertEquals("Twinkle", MusicFiles.suggestedMidiName("Twinkle"))
        assertEquals("a_b_c_d", MusicFiles.suggestedMidiName("a/b\\c:d"))
        assertEquals("pieblock_music", MusicFiles.suggestedWavName(null))
        assertEquals("song", MusicFiles.suggestedWavName("song"))
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun readShortLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun findFirstNonZeroSample(wav: ByteArray): Int {
        var index = 0
        while (BuzzerPreview.HEADER_SIZE + index * 2 + 1 < wav.size) {
            if (readShortLe(wav, BuzzerPreview.HEADER_SIZE + index * 2) != 0) return index
            index++
        }
        return -1
    }
}
