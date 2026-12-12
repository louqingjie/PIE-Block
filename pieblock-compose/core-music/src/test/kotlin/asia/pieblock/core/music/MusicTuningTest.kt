package asia.pieblock.core.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 12 平均律频率换算测试：与 Dart `_music` 生成器（`440 × 2^((note-69)/12)`）
 * 和试听 WAV 共用同一公式，固件频率表必须与 Dart 逐项一致。
 */
class MusicTuningTest {
    @Test
    fun referencePitchFrequencies() {
        assertEquals(440.0, MusicTuning.frequencyForPitch(69), 0.0, "A4 = 440Hz")
        assertEquals(880.0, MusicTuning.frequencyForPitch(81), 0.0, "A5 = 880Hz")
        assertEquals(220.0, MusicTuning.frequencyForPitch(57), 0.0, "A3 = 220Hz")
        assertEquals(
            261.6255653005986,
            MusicTuning.frequencyForPitch(60),
            "C4 = 261.6255653005986Hz（与 Dart math.pow 结果一致）",
        )
        assertTrue(MusicTuning.frequencyForPitch(1) > 0)
        assertTrue(MusicTuning.frequencyForPitch(127) > 12_000)
        assertEquals(440, MusicTuning.roundedFrequencyForPitch(69))
        assertEquals(262, MusicTuning.roundedFrequencyForPitch(60))
    }

    @Test
    fun buzzerFrequencyTableMatchesDart() {
        val expected = DartMusicReference.frequencyTable()
        assertEquals(128, expected.size)
        val actual = MusicTuning.buzzerFrequencyTable()
        assertEquals(128, actual.size)
        for (pitch in 0..127) {
            assertEquals(
                expected[pitch],
                actual[pitch],
                "musicFrequencies[$pitch] 应与 Dart 生成器一致",
            )
        }
        // 0 号项是休止符哨兵（固件播放时不会用到，但表格里写 1000Hz）。
        assertEquals(1000, actual[0])
        assertEquals(440, actual[69])
        assertEquals(12544, actual[127])
    }

    @Test
    fun hzAliasMatchesFrequency() {
        for (pitch in 0..127) {
            assertEquals(MusicTuning.frequencyForPitch(pitch), MusicTuning.hz(pitch), 0.0)
        }
    }
}
