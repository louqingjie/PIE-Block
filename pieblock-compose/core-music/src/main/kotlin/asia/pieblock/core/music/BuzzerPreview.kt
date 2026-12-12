package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/**
 * 蜂鸣器试听数据（WAV 字节，不播）。
 *
 * 这里只做**纯数据合成**：把音乐工程的单音裁决结果 / 调试提示音曲线渲染成
 * 16bit 单声道 WAV 字节。播放交给平台层（Flutter 的 SoLoud、Compose / 桌面
 * 的音频库），core-music 不依赖任何音频库：
 * - [renderMusicPreviewWav] —— 音乐编辑器「播放」用的方波预览（22.05kHz，
 *   与 Dart `lib/src/music_preview.dart` 的 `_renderMusicPreviewWav` 逐字节等价）；
 * - [renderDebugCueWav] —— 调试模式提示音试听（48kHz **带限**方波，与 Dart
 *   `lib/src/debug_cue_wav.dart` 逐字节等价）；
 * - [renderSquareToneWav] —— 单音试听（点卷帘/钢琴键时发声）。
 *
 * WAV 头格式固定：RIFF/WAVE、`fmt ` 16、PCM=1、单声道、16bit、`data` 长度 =
 * 采样数 × 2；所有多字节整数字段均为小端。
 */
object BuzzerPreview {
    /** 音乐方波预览的采样率（与 Dart 试听一致）。 */
    const val MUSIC_SAMPLE_RATE: Int = 22050

    /** 调试提示音 WAV 的采样率：48kHz 让高音区还留得住 3 次谐波。 */
    const val DEBUG_CUE_SAMPLE_RATE: Int = 48000

    /** 单个音的峰值幅度（调试提示音，与 Dart 常量一致）。 */
    const val AMPLITUDE: Int = 5200

    /** 音乐预览方波的峰值幅度（与 Dart `_renderMusicPreviewWav` 一致）。 */
    const val MUSIC_AMPLITUDE: Int = 5200

    /**
     * 音乐工程「播放」预览：按 [MusicTimeline.segments] 生成方波 WAV。
     *
     * 静音段（[MusicSegment.pitch] 为 `null`）写 0；有音段按
     * `440 × 2^((pitch-69)/12)` 计算频率、每采样翻转 ±5200。与 Dart 侧
     * `_renderMusicPreviewWav` 的字节完全一致（采样率 22050）。
     */
    fun renderMusicPreviewWav(config: MusicConfig): ByteArray {
        val segments = MusicTimeline.segments(config)
        val totalSamples = segments.sumOf { musicSampleCount(it.durationMs) }
        val output = ByteArray(HEADER_SIZE + totalSamples * 2)
        writeHeader(output, MUSIC_SAMPLE_RATE, totalSamples)
        var sample = 0
        for (segment in segments) {
            val count = musicSampleCount(segment.durationMs)
            val frequency = segment.pitch?.let { MusicTuning.frequencyForPitch(it) }
            for (index in 0 until count) {
                val value = if (frequency == null) {
                    0
                } else {
                    val phase = (index * frequency / MUSIC_SAMPLE_RATE) % 1.0
                    if (phase < 0.5) MUSIC_AMPLITUDE else -MUSIC_AMPLITUDE
                }
                writeSample(output, sample, value)
                sample++
            }
        }
        return output
    }

    /** 音乐预览 WAV 里的采样总数（UI 进度条/时长换算用）。 */
    fun musicPreviewSampleCount(config: MusicConfig): Int =
        MusicTimeline.segments(config).sumOf { musicSampleCount(it.durationMs) }

    /**
     * 调试提示音 WAV：把 [notes] 曲线渲染成 16bit 单声道 WAV（48kHz）。
     *
     * 刻意**不用朴素的 1-bit 方波**：高音区的音（4186Hz / 5274Hz）在每个采样率下
     * 只有 4~8 个采样/周期，朴素方波会凭空造出非谐波分量（实测 5274Hz 用
     * 22.05kHz 朴素方波会在 6.2kHz 处出现幅度 35% 的假分量），听起来就是破音。
     * 真机 PWM 按频率连续翻转没有这个问题，所以试听用**带限合成**：按奇次谐波
     * 求和（只取低于 Nyquist 的项），即理想方波的带限近似。
     *
     * 与 Dart `renderDebugCueWav`（`lib/src/debug_cue_wav.dart`）逐字节等价。
     */
    fun renderDebugCueWav(notes: List<DebugCueNote>): ByteArray {
        val totalSamples = notes.sumOf { debugCueSampleCount(it.durationMs) }
        val output = ByteArray(HEADER_SIZE + totalSamples * 2)
        writeHeader(output, DEBUG_CUE_SAMPLE_RATE, totalSamples)
        var sample = 0
        for (note in notes) {
            val count = debugCueSampleCount(note.durationMs)
            val frequency = note.frequencyHz
            if (frequency == null || frequency <= 0) {
                for (index in 0 until count) {
                    writeSample(output, sample, 0)
                    sample++
                }
                continue
            }
            // 每个音符内部相位从 0 开始，避免音与音之间出现相位跳变导致的咔哒声。
            for (value in bandLimitedSquare(frequency, count)) {
                writeSample(output, sample, value)
                sample++
            }
        }
        return output
    }

    /** 调试提示音 WAV 里的采样总数。 */
    fun debugCueSampleCount(notes: List<DebugCueNote>): Int =
        notes.sumOf { debugCueSampleCount(it.durationMs) }

    /**
     * 单音试听：一段 [durationMs] 的方波（音高 [pitch]，1…127）。
     *
     * 音乐编辑器点击钢琴键/卷帘音符时的「试听」可直接用这份字节；采样率与
     * 音乐预览相同（22.05kHz），平台层拿到 WAV 就能播。
     */
    fun renderSquareToneWav(pitch: Int, durationMs: Int): ByteArray {
        require(pitch in 1..127) { "试听音高越界：$pitch（应为 1…127）" }
        require(durationMs > 0) { "试听时长必须为正：$durationMs" }
        val count = musicSampleCount(durationMs)
        val output = ByteArray(HEADER_SIZE + count * 2)
        writeHeader(output, MUSIC_SAMPLE_RATE, count)
        val frequency = MusicTuning.frequencyForPitch(pitch)
        for (index in 0 until count) {
            val phase = (index * frequency / MUSIC_SAMPLE_RATE) % 1.0
            writeSample(output, index, if (phase < 0.5) MUSIC_AMPLITUDE else -MUSIC_AMPLITUDE)
        }
        return output
    }

    /** 某个毫秒时长在 22.05kHz 音乐预览下的采样数（与 Dart `durationMs * sr / 1000).round()` 一致）。 */
    private fun musicSampleCount(durationMs: Int): Int =
        dartRound(durationMs.toDouble() * MUSIC_SAMPLE_RATE / 1000.0).toInt()

    /** 某个毫秒时长在 48kHz 提示音下的采样数。 */
    private fun debugCueSampleCount(durationMs: Int): Int =
        dartRound(durationMs.toDouble() * DEBUG_CUE_SAMPLE_RATE / 1000.0).toInt()

    /**
     * 带限方波：频率 [frequency] Hz，[length] 个采样，只含低于 Nyquist 的奇次谐波。
     *
     * 与 Dart `_bandLimitedSquare` 的公式一致：奇次谐波按 `1/k` 加权求和，再乘
     * `4/π × 幅度` 把奇次谐波和还原成方波幅度（基波电平与旧版方波一致）。
     */
    private fun bandLimitedSquare(frequency: Int, length: Int): IntArray {
        val harmonics = ArrayList<Int>()
        var k = 1
        while (k * frequency * 2 < DEBUG_CUE_SAMPLE_RATE) {
            harmonics.add(k)
            k += 2
        }
        val buffer = DoubleArray(length)
        for (harmonic in harmonics) {
            val step = 2 * Math.PI * harmonic * frequency / DEBUG_CUE_SAMPLE_RATE
            val weight = 1.0 / harmonic
            for (index in 0 until length) {
                buffer[index] += sin(step * index) * weight
            }
        }
        // 4/π 把奇次谐波和还原成方波幅度，保证基波电平与旧版一致。
        val scale = 4 / Math.PI * AMPLITUDE
        val result = IntArray(length)
        for (index in 0 until length) {
            val value = dartRound(buffer[index] * scale)
            result[index] = when {
                value > 32767L -> 32767
                value < -32768L -> -32768
                else -> value.toInt()
            }
        }
        return result
    }

    /** WAV 头长度（固定 44 字节）。 */
    const val HEADER_SIZE: Int = 44

    private fun writeHeader(output: ByteArray, sampleRate: Int, totalSamples: Int) {
        val dataSize = totalSamples * 2
        ascii(output, 0, "RIFF")
        putU32(output, 4, 36 + dataSize)
        ascii(output, 8, "WAVE")
        ascii(output, 12, "fmt ")
        putU32(output, 16, 16)
        putU16(output, 20, 1)
        putU16(output, 22, 1)
        putU32(output, 24, sampleRate)
        putU32(output, 28, sampleRate * 2)
        putU16(output, 32, 2)
        putU16(output, 34, 16)
        ascii(output, 36, "data")
        putU32(output, 40, dataSize)
    }

    private fun writeSample(output: ByteArray, index: Int, value: Int) {
        val offset = HEADER_SIZE + index * 2
        output[offset] = (value and 0xff).toByte()
        output[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun ascii(output: ByteArray, offset: Int, value: String) {
        for (index in value.indices) {
            output[offset + index] = value[index].code.toByte()
        }
    }

    private fun putU16(output: ByteArray, offset: Int, value: Int) {
        output[offset] = (value and 0xff).toByte()
        output[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun putU32(output: ByteArray, offset: Int, value: Int) {
        output[offset] = (value and 0xff).toByte()
        output[offset + 1] = ((value ushr 8) and 0xff).toByte()
        output[offset + 2] = ((value ushr 16) and 0xff).toByte()
        output[offset + 3] = ((value ushr 24) and 0xff).toByte()
    }

    /** Dart `double.round()`：四舍五入，恰好 .5 时远离 0。 */
    private fun dartRound(value: Double): Long =
        if (value >= 0) {
            floor(value + 0.5).toLong()
        } else {
            ceil(value - 0.5).toLong()
        }
}
