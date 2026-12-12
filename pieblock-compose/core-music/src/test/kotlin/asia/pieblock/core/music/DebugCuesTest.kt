package asia.pieblock.core.music

import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.intOrNull
import asia.pieblock.core.model.objectOrEmpty
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 调试提示音曲线测试：常量/步序数据与 Dart 参考逐项一致，并覆盖
 * 「个数即序号 + 八度进位」的边界行为。
 */
class DebugCuesTest {
    private val reference = DartMusicReference.root.objectOrEmpty("debugCues")

    @Test
    fun constantsMatchDart() {
        assertEquals(reference.intOrNull("zoneSpan"), DebugCues.zoneSpan)
        assertEquals(reference.intOrNull("unitMs"), DebugCues.unitMs)
        assertEquals(reference.intOrNull("gapMs"), DebugCues.gapMs)
        assertEquals(reference.intOrNull("sectionGapMs"), DebugCues.sectionGapMs)
        val constants = reference.objectOrEmpty("constants")
        assertEquals(constants.intOrNull("noteC5"), DebugCues.noteC5)
        assertEquals(constants.intOrNull("noteE5"), DebugCues.noteE5)
        assertEquals(constants.intOrNull("noteG5"), DebugCues.noteG5)
        assertEquals(constants.intOrNull("noteC6"), DebugCues.noteC6)
        assertEquals(constants.intOrNull("noteE6"), DebugCues.noteE6)
        assertEquals(constants.intOrNull("noteG6"), DebugCues.noteG6)
        assertEquals(constants.intOrNull("noteC7"), DebugCues.noteC7)
        assertEquals(constants.intOrNull("noteE7"), DebugCues.noteE7)
        assertEquals(DartMusicReference.intList(constants, "ascentLow"), DebugCues.ascentLow)
        assertEquals(DartMusicReference.intList(constants, "ascentHigh"), DebugCues.ascentHigh)
        assertEquals(DebugCues.ascentLow, DebugCues.ascent(false))
        assertEquals(DebugCues.ascentHigh, DebugCues.ascent(true))
    }

    @Test
    fun stepCurvesMatchDartForEveryIndex() {
        for (step in 1..12) {
            assertEquals(
                DartMusicReference.debugCueStep(step),
                DebugCues.step(step),
                "DebugCues.step($step) 应与 Dart 一致",
            )
        }
    }

    @Test
    fun stepUsesTimingPatternFromDartTests() {
        val step1 = DebugCues.step(1)
        assertEquals(1, step1.size, "第 1 项：1 个音")
        assertEquals(DebugCues.noteC6, step1.single().frequencyHz)
        assertEquals(DebugCues.unitMs, step1.single().durationMs)

        val step5 = DebugCues.step(5)
        assertEquals(9, step5.size, "第 5 项：5 个音 + 4 个间隔")
        assertEquals(listOf(DebugCues.noteC6, DebugCues.noteE6, DebugCues.noteG6, DebugCues.noteC7, DebugCues.noteE7), step5.filter { it.frequencyHz != null }.map { it.frequencyHz })

        assertEquals(2 * DebugCues.unitMs + DebugCues.gapMs, DebugCues.durationMs(DebugCues.step(2)))
        assertEquals(DebugCues.noteC7, DebugCues.step(6).first().frequencyHz, "第 6 项起换高八度音区")
        assertEquals(DebugCues.noteC7, DebugCues.step(10).first().frequencyHz)
        assertEquals(5, DebugCues.step(10).count { it.frequencyHz != null })
    }

    @Test
    fun stepIndexIsClampedRatherThanThrowing() {
        assertEquals(DebugCues.step(1), DebugCues.step(0), "index<1 按第一项处理")
        assertEquals(DebugCues.step(1), DebugCues.step(-5))
        // 超过 10 项继续按音区循环（高音区音型反复），不抛异常。
        assertEquals(1, DebugCues.step(11).count { it.frequencyHz != null }, "11 = 5×2+1 → 音型第 1 个")
        assertEquals(DebugCues.noteC7, DebugCues.step(11).first().frequencyHz)
        assertEquals(5, DebugCues.step(20).count { it.frequencyHz != null }, "20 = 5×3+5 → 音型第 5 个")
        assertTrue(DebugCues.step(12345).isNotEmpty())
    }

    @Test
    fun everyStepCurveHasAlternatingGaps() {
        for (step in 1..20) {
            val notes = DebugCues.step(step)
            for ((index, note) in notes.withIndex()) {
                if (index == notes.size - 1) {
                    assertTrue(note.frequencyHz != null, "最后一段必须发声（第 $step 项）")
                } else if (index % 2 == 1) {
                    assertEquals(null, note.frequencyHz, "奇偶交替的间隔应为静音（第 $step 项）")
                    assertEquals(DebugCues.gapMs, note.durationMs)
                } else {
                    assertTrue(note.frequencyHz != null, "音之间的间隔前应是发声（第 $step 项）")
                    assertEquals(DebugCues.unitMs, note.durationMs)
                }
            }
        }
    }

    @Test
    fun durationSumsNoteDurations() {
        assertEquals(0, DebugCues.durationMs(emptyList()))
        assertEquals(DebugCues.unitMs, DebugCues.durationMs(DebugCues.step(1)))
        assertEquals(5 * DebugCues.unitMs + 4 * DebugCues.gapMs, DebugCues.durationMs(DebugCues.step(5)))
        // 第 10 项仍是一个音区内的 5 个音（个数即序号，音区进位后重新从 1 数）。
        assertEquals(
            5 * DebugCues.unitMs + 4 * DebugCues.gapMs,
            DebugCues.durationMs(DebugCues.step(10)),
        )
        val custom = listOf(DebugCueNote(1000, 10), DebugCueNote(null, 20), DebugCueNote(2000, 30))
        assertEquals(60, DebugCues.durationMs(custom))
    }
}
