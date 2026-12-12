package asia.pieblock.core.codegen

/**
 * 调试模式提示音曲谱（对齐 Dart `debug_cues.dart`）。
 *
 * 固件生成器与 Flutter 端试听共用同一份数据：一条上行音型贯穿全局，
 * 步序层用「上行音型的前 N 个音」表示第 N 项（个数即序号），超过 5 用八度进位。
 * 代码生成只用到音高与时长常量，[DebugCues.step] 保留给 UI/试听复用。
 */
internal class DebugCueNote(val frequencyHz: Int?, val durationMs: Int)

internal object DebugCues {
    /** 单个音区覆盖的项数：即上行音型的音数，也是每项上行音的个数上限。 */
    const val zoneSpan: Int = 5

    const val noteC5: Int = 523
    const val noteE5: Int = 659
    const val noteG5: Int = 784
    const val noteC6: Int = 1047
    const val noteE6: Int = 1319
    const val noteG6: Int = 1568
    const val noteC7: Int = 2093
    const val noteE7: Int = 2637

    /** 上行音型（低音区）：C6-E6-G6-C7-E7。 */
    val ascentLow: List<Int> = listOf(noteC6, noteE6, noteG6, noteC7, noteE7)

    /** 上行音型（高音区）：整组升高一个八度。 */
    val ascentHigh: List<Int> = listOf(noteC7, noteE7, 3136, 4186, 5274)

    /** 按音区取上行音型。 */
    fun ascent(high: Boolean): List<Int> = if (high) ascentHigh else ascentLow

    /** 步序码单元（一个音的发声时长）。 */
    const val unitMs: Int = 220

    /** 步序码内部各音之间的间隔。 */
    const val gapMs: Int = 140

    /** 分区停顿：步序音与随后的测试动作之间的静默。 */
    const val sectionGapMs: Int = 300

    /**
     * 第 [index] 项的步序提示（[index] 从 1 开始）。
     *
     * 用「上行音型的前 N 个音」表示第 N 项：个数即序号；音区（八度）负责进位。
     * [index] 超出 1~10 时按最后一段处理，不抛异常。
     */
    fun step(index: Int): List<DebugCueNote> {
        val offset = if (index < 1) 0 else index - 1
        val count = offset % zoneSpan + 1
        val high = offset / zoneSpan != 0
        val motif = ascent(high).take(count)
        val notes = ArrayList<DebugCueNote>()
        for (i in motif.indices) {
            notes.add(DebugCueNote(motif[i], unitMs))
            if (i + 1 < motif.size) notes.add(DebugCueNote(null, gapMs))
        }
        return notes
    }

    /** 曲线总时长（毫秒）。 */
    fun durationMs(notes: Iterable<DebugCueNote>): Int = notes.sumOf { it.durationMs }
}
