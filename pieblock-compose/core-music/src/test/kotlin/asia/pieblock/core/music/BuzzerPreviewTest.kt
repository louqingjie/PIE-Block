package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.asStringOrNull
import asia.pieblock.core.model.intOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 蜂鸣器试听 WAV 测试（只生成字节，不播放）：
 * - 音乐预览（22.05kHz 方波）与调试提示音（48kHz 带限方波）都与 Dart 实现
 *   逐字节一致（参考数据里存 SHA-256 摘要 + WAV 头）；
 * - WAV 头字段/采样数/静音段/幅度边界单独断言，保证 UI 拿到的字节可直接播放。
 */
class BuzzerPreviewTest {
    // ---------------------------------------------------------------------
    // Dart 逐字节对拍
    // ---------------------------------------------------------------------

    @Test
    fun musicPreviewWavsMatchDartByteForByte() {
        for (name in listOf("twinkle_c", "rests", "tempo_change", "overlap_synthetic")) {
            val reference = DartMusicReference.musicWav(name)
            val config = musicReferenceConfigs().getValue(name)
            val wav = BuzzerPreview.renderMusicPreviewWav(config)
            val expected = reference.intOrNull("length")!!
            assertEquals(expected, wav.size, "$name: WAV 总字节数")
            assertEquals(reference.intOrNull("samples"), (wav.size - 44) / 2, "$name: 采样数")
            assertEquals(
                reference.intOrNull("segmentMsSum"),
                MusicTimeline.segments(config).sumOf { it.durationMs },
                "$name: 片段毫秒数之和",
            )
            assertEquals(
                reference.get("header").asStringOrNull(),
                toHex(wav.copyOfRange(0, 44)),
                "$name: WAV 头应与 Dart 逐字节一致",
            )
            assertEquals(
                reference.get("sha256").asStringOrNull(),
                DartMusicReference.sha256(wav),
                "$name: 整段 WAV 应与 Dart 逐字节一致",
            )
            val expectedSamples = reference.arrayOrEmpty("firstSamples").map { it.asIntOrNull()!! }
            assertEquals(expectedSamples, samples16(wav).take(expectedSamples.size), "$name: 前 16 个采样")
        }
    }

    @Test
    fun debugCueWavsMatchDartByteForByte() {
        for (step in 1..12) {
            val reference = DartMusicReference.debugWav(step)
            val wav = BuzzerPreview.renderDebugCueWav(DebugCues.step(step))
            assertEquals(reference.intOrNull("length")!!, wav.size, "step $step: WAV 总字节数")
            assertEquals(reference.intOrNull("samples"), (wav.size - 44) / 2, "step $step: 采样数")
            assertEquals(
                reference.get("header").asStringOrNull(),
                toHex(wav.copyOfRange(0, 44)),
                "step $step: WAV 头",
            )
            assertEquals(
                reference.get("sha256").asStringOrNull(),
                DartMusicReference.sha256(wav),
                "step $step: 整段 WAV 应与 Dart 逐字节一致",
            )
        }
        // 相邻步序的曲线不同、提示音随项数增长。
        assertTrue(stepWav(1).size < stepWav(2).size)
        assertTrue(stepWav(5).size > stepWav(4).size)
        assertEquals(stepWav(1).size, stepWav(6).size, "第 6 项与第 1 项同为 1 个音")
        assertTrue(DartMusicReference.sha256(stepWav(1)) != DartMusicReference.sha256(stepWav(6)))
    }

    private fun stepWav(step: Int): ByteArray = BuzzerPreview.renderDebugCueWav(DebugCues.step(step))

    // ---------------------------------------------------------------------
    // WAV 结构与采样语义
    // ---------------------------------------------------------------------

    @Test
    fun wavHeadersAreValidPcmMono16() {
        val music = BuzzerPreview.renderMusicPreviewWav(twinkleConfig())
        assertWav(music, sampleRate = 22050, expectedSamples = BuzzerPreview.musicPreviewSampleCount(twinkleConfig()))
        val cue = BuzzerPreview.renderDebugCueWav(DebugCues.step(3))
        assertWav(cue, sampleRate = 48000, expectedSamples = BuzzerPreview.debugCueSampleCount(DebugCues.step(3)))
        val tone = BuzzerPreview.renderSquareToneWav(69, 100)
        assertWav(tone, sampleRate = 22050, expectedSamples = 2205)
    }

    @Test
    fun emptyProjectProducesHeaderOnlyWav() {
        val wav = BuzzerPreview.renderMusicPreviewWav(MusicConfig())
        assertEquals(44, wav.size)
        assertWav(wav, sampleRate = 22050, expectedSamples = 0)
        assertEquals(0, BuzzerPreview.musicPreviewSampleCount(MusicConfig()))
    }

    @Test
    fun musicPreviewUsesNaiveSquareWave() {
        val wav = BuzzerPreview.renderSquareToneWav(69, 100)
        val samples = samples16(wav)
        assertEquals(5200, samples[0], "A4 从相位 0 开始，第一个采样为正峰值")
        // 22050 / 440 = 50.11 采样一个周期：第 25 个采样仍在正半周，第 26 个进入负半周。
        assertEquals(5200, samples[25])
        assertEquals(-5200, samples[26])
        assertTrue(samples.all { it == 5200 || it == -5200 }, "单音试听是纯方波")
    }

    @Test
    fun debugCueIsBandLimitedNotNaiveSquare() {
        val samples = samples16(stepWav(1))
        assertEquals(0, samples[0], "相位从 0 开始")
        assertTrue(samples.any { it != 5200 && it != -5200 && it != 0 }, "带限合成会产生非 ±振幅的采样")
        val maxValue = samples.maxOf { Math.abs(it) }
        assertTrue(maxValue in 5000..12_000, "峰值应在幅度附近（含 Gibbs 过冲），实际 $maxValue")
        assertTrue(maxValue < 32767, "不能削顶")
        // 响度与旧版方波接近：基波幅度 5200×4/π ≈ 6620，峰值应显著高于 5200。
        assertTrue(maxValue > 5200)
    }

    @Test
    fun debugCueGapIsSilent() {
        val wav = stepWav(2) // 220ms 音 + 140ms 静音 + 220ms 音
        val samples = samples16(wav)
        val gapStart = 220 * 48
        val gapSamples = 140 * 48
        assertTrue(samples.subList(gapStart, gapStart + gapSamples).all { it == 0 }, "音之间的间隔必须是纯静音")
        assertTrue(samples.subList(0, gapStart).any { it != 0 }, "第一个音应有波形")
        assertTrue(samples.subList(gapStart + gapSamples, samples.size).any { it != 0 }, "第二个音应有波形")
    }

    @Test
    fun sampleCountsFollowDurations() {
        assertEquals(176_400, BuzzerPreview.musicPreviewSampleCount(twinkleConfig()), "8000ms @22.05kHz")
        val config = MusicConfig(ticksPerQuarter = 480, notes = listOf(MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480)))
        assertEquals(11025, BuzzerPreview.musicPreviewSampleCount(config), "500ms @22.05kHz = 11025 采样")
        val notes = listOf(DebugCueNote(1047, 220))
        assertEquals(10560, BuzzerPreview.debugCueSampleCount(notes), "220ms @48kHz = 10560 采样")
        assertEquals(44 + 11025 * 2, BuzzerPreview.renderMusicPreviewWav(config).size)
        assertEquals(44 + 10560 * 2, BuzzerPreview.renderDebugCueWav(notes).size)
    }

    @Test
    fun squareToneValidatesPitchAndDuration() {
        assertFailsWith<IllegalArgumentException> { BuzzerPreview.renderSquareToneWav(0, 100) }
        assertFailsWith<IllegalArgumentException> { BuzzerPreview.renderSquareToneWav(128, 100) }
        assertFailsWith<IllegalArgumentException> { BuzzerPreview.renderSquareToneWav(60, 0) }
    }

    // ---------------------------------------------------------------------

    private fun assertWav(wav: ByteArray, sampleRate: Int, expectedSamples: Int) {
        assertEquals(44 + expectedSamples * 2, wav.size, "WAV 总长度 = 头 + 采样×2")
        assertEquals(44 + expectedSamples * 2 - 8, int32Le(wav, 4), "RIFF chunk 长度")
        assertEquals("RIFF", ascii(wav, 0, 4))
        assertEquals("WAVE", ascii(wav, 8, 4))
        assertEquals("fmt ", ascii(wav, 12, 4))
        assertEquals(16, int32Le(wav, 16), "fmt chunk 长度")
        assertEquals(1, int16Le(wav, 20), "PCM 格式")
        assertEquals(1, int16Le(wav, 22), "单声道")
        assertEquals(sampleRate, int32Le(wav, 24), "采样率")
        assertEquals(sampleRate * 2, int32Le(wav, 28), "字节率")
        assertEquals(2, int16Le(wav, 32), "块对齐")
        assertEquals(16, int16Le(wav, 34), "位深")
        assertEquals("data", ascii(wav, 36, 4))
        assertEquals(expectedSamples * 2, int32Le(wav, 40), "data 长度")
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
        String(bytes.copyOfRange(offset, offset + length), Charsets.US_ASCII)

    private fun int16Le(bytes: ByteArray, offset: Int): Int {
        val raw = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
        return if (raw >= 0x8000) raw - 0x10000 else raw
    }

    private fun int32Le(bytes: ByteArray, offset: Int): Int {
        var value = 0
        for (index in 0 until 4) {
            value = value or ((bytes[offset + index].toInt() and 0xff) shl (8 * index))
        }
        return value
    }

    private fun samples16(wav: ByteArray): List<Int> {
        val count = (wav.size - 44) / 2
        return (0 until count).map { int16Le(wav, 44 + it * 2) }
    }
}
