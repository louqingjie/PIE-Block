package asia.pieblock.core.music

import kotlin.math.ceil
import kotlin.math.max

/**
 * 五线谱版面：纯整数几何。
 *
 * Kotlin 主机侧（音乐编辑器 UI / 离线预览）与固件 C 渲染器必须使用同一套公式，
 * 与 Dart `staff_layout.dart` 逐函数对齐；主机对拍测试会逐字节比较两边的
 * 128×64 帧。UI 只负责把 [StaffFrame] 给出的坐标落到像素上。
 */

/** OLED 屏幕宽度（像素）。 */
const val STAFF_SCREEN_WIDTH: Int = 128

/** OLED 屏幕高度（像素）。 */
const val STAFF_SCREEN_HEIGHT: Int = 64

/** 谱线间距（像素）。 */
const val STAFF_SPACE: Int = 6

/** 谱表顶线 y。 */
const val STAFF_TOP: Int = 14

/** 滚动区每四分音符宽度（像素）。 */
const val STAFF_PX_PER_QUARTER: Int = 16

/** 音符之间的最小水平间距（像素）。 */
const val STAFF_MIN_NOTE_GAP: Int = 6

/** 固定区与滚动区之间的隔离带宽度（像素）。 */
const val STAFF_PANEL_GUTTER: Int = 6

/** 谱号宽度（像素）。 */
const val STAFF_CLEF_WIDTH: Int = 13

/** 拍号数字宽度（像素）。 */
const val STAFF_TIME_DIGIT_WIDTH: Int = 7

/** 谱表底线（最下面一条线）的 y。 */
fun staffBottomLineY(): Int = STAFF_TOP + 4 * STAFF_SPACE

/** 符头中心 / 调号符号中心 / 加线的 y（[step] 相对谱号底线）。 */
fun staffYForStep(step: Int): Int = staffBottomLineY() - (step * STAFF_SPACE) / 2

/**
 * 左端固定区宽度：谱号 + 调号 + 拍号。
 *
 * @param keyCount 调号升降号个数。
 * @param timeDigits 拍号数字位数（分子/分母取较大位数）。
 */
fun staffPanelWidth(keyCount: Int, timeDigits: Int): Int =
    1 +
        STAFF_CLEF_WIDTH +
        1 +
        6 * keyCount +
        2 +
        STAFF_TIME_DIGIT_WIDTH * timeDigits +
        (timeDigits - 1) +
        1

/** 滚动内容从这里开始：固定区外再留 6px 隔离带（只有谱线）。 */
fun staffNoteAreaStart(keyCount: Int, timeDigits: Int): Int =
    staffPanelWidth(keyCount, timeDigits) + STAFF_PANEL_GUTTER

/** 当前音符中心的 x；固定区/隔离带之后滚动区的 30%。 */
fun staffCursorX(noteAreaStart: Int): Int =
    noteAreaStart + ((STAFF_SCREEN_WIDTH - noteAreaStart) * 3 / 10)

/** 与 Dart `double.round()` 等价的「半值远离 0」整数除法。 */
fun staffRoundDiv(numerator: Int, denominator: Int): Int {
    if (denominator == 0) return 0
    var numeratorValue = numerator
    var denominatorValue = denominator
    if (denominatorValue < 0) {
        numeratorValue = -numeratorValue
        denominatorValue = -denominatorValue
    }
    return if (numeratorValue >= 0) {
        (numeratorValue + denominatorValue / 2) / denominatorValue
    } else {
        -((-numeratorValue + denominatorValue / 2) / denominatorValue)
    }
}

/** 拍号数字位数（分子/分母取较大位数）。 */
fun staffTimeDigitCount(numerator: Int, denominator: Int): Int {
    val numeratorDigits = numerator.toString().length
    val denominatorDigits = denominator.toString().length
    return max(numeratorDigits, denominatorDigits)
}

/** 事件 i 与 i-1 之间是否换谱号（i=0 时为 false）。 */
fun staffClefChangeAt(song: StaffSongData, index: Int): Boolean =
    index > 0 && index <= song.events.lastIndex &&
        song.events[index].clef != song.events[index - 1].clef

/** 事件在滚动区排布时的最小推进量（像素）。 */
fun staffAdvanceFor(event: StaffEventData, clefChange: Boolean): Int {
    var width = if (event.isRest) 7 else STAFF_MIN_NOTE_GAP
    if (event.accidental != 0) width += 4
    if (clefChange) width += 16
    return width
}

/**
 * 计算每一帧中所有事件的符头中心 x（整数像素）。
 *
 * 当前事件固定在光标处，其余先按 tick 比例排布，再按最小间距前/后扫描，
 * 防止 16 分音符符头重叠。公式与固件 `StaffRender.c` 完全一致。
 *
 * @param index 当前播放/选中事件下标（0 ≤ index < song.events.size）。
 */
fun staffLayoutX(song: StaffSongData, index: Int): List<Int> {
    require(index in song.events.indices) { "事件下标越界：$index（共 ${song.events.size} 个事件）" }
    val keyCount = song.keyCount
    val timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator)
    val noteAreaStart = staffNoteAreaStart(keyCount = keyCount, timeDigits = timeDigits)
    val cursorX = staffCursorX(noteAreaStart)
    val playTick = startTickOf(song, index)
    val xs = IntArray(song.events.size)
    for (i in song.events.indices) {
        val delta = startTickOf(song, i) - playTick
        xs[i] = cursorX + staffRoundDiv(delta * STAFF_PX_PER_QUARTER, song.ticksPerQuarter)
    }
    xs[index] = cursorX
    var previous = cursorX
    for (i in index + 1 until song.events.size) {
        val minimum = previous + staffAdvanceFor(song.events[i], clefChange = staffClefChangeAt(song, i))
        if (xs[i] < minimum) xs[i] = minimum
        previous = xs[i]
    }
    previous = cursorX
    for (i in index - 1 downTo 0) {
        val maximum = previous - staffAdvanceFor(song.events[i + 1], clefChange = staffClefChangeAt(song, i + 1))
        if (xs[i] > maximum) xs[i] = maximum
        previous = xs[i]
    }
    return xs.toList()
}

private fun startTickOf(song: StaffSongData, index: Int): Int {
    var tick = 0
    for (i in 0 until index) {
        tick += song.events[i].tickDuration
    }
    return tick
}

/** 当前事件在整首曲子中的起始 tick（外部调试/测试用）。 */
fun staffStartTickOf(song: StaffSongData, index: Int): Int = startTickOf(song, index)

/**
 * 可见的小节线 x 列表；与固件同一公式（只返回落在滚动区内的线）。
 *
 * UI 直接把这些 x 画成竖直的小节线即可。
 */
fun staffBarLineXs(song: StaffSongData, index: Int): List<Int> {
    val barTicks = song.barTicks
    if (barTicks <= 0) return emptyList()
    val keyCount = song.keyCount
    val timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator)
    val noteAreaStart = staffNoteAreaStart(keyCount = keyCount, timeDigits = timeDigits)
    val cursorX = staffCursorX(noteAreaStart)
    val playTick = startTickOf(song, index)
    val result = ArrayList<Int>()
    val firstBar = playTick / barTicks
    val maxTick = playTick +
        ceil((STAFF_SCREEN_WIDTH.toDouble() / STAFF_PX_PER_QUARTER) * song.ticksPerQuarter).toInt()
    var bar = firstBar
    while (true) {
        val tick = bar * barTicks
        if (tick < barTicks) {
            bar++
            continue
        }
        if (tick > maxTick) break
        val x = cursorX +
            staffRoundDiv((tick - playTick) * STAFF_PX_PER_QUARTER, song.ticksPerQuarter)
        if (x >= noteAreaStart && x < STAFF_SCREEN_WIDTH) result.add(x)
        bar++
    }
    return result
}

/**
 * 一帧的画面数据：UI 渲染五线谱时需要的全部坐标（纯整数像素）。
 *
 * 用法（Kotlin/Compose 风格的骨架）：
 * ```kotlin
 * val frame = staffFrame(song, playIndex)
 * // 1) 5 条谱线：y = frame.topLineY + line * STAFF_SPACE
 * // 2) 左端固定区：谱号 + 调号（frame.keyStepsTreble/Bass）+ 拍号数字
 * // 3) 滚动区音符：把 frame.eventXs[i] / staffYForStep(event.step) 作为中心点
 * //    2px 左/1px 上偏置画符头，按 event.noteValue.hasStem / hollow / flagCount 画符干与符尾
 * // 4) 小节线：frame.barLineXs
 * // 5) 光标：frame.cursorX 处的竖线
 * ```
 */
data class StaffFrame(
    val song: StaffSongData,
    /** 当前事件下标（播放头/选中音符）。 */
    val index: Int,
    /** 全部事件的符头中心 x（与 `song.events` 一一对应）。 */
    val eventXs: List<Int>,
    /** 可见小节线 x。 */
    val barLineXs: List<Int>,
    /** 固定区宽度（谱号 + 调号 + 拍号）。 */
    val panelWidth: Int,
    /** 滚动区起点 x（固定区 + 隔离带）。 */
    val noteAreaStart: Int,
    /** 当前音符中心的 x。 */
    val cursorX: Int,
    /** 拍号数字位数。 */
    val timeDigits: Int,
) {
    /** 谱表顶线 y（5 条谱线依次 + [STAFF_SPACE]）。 */
    val topLineY: Int get() = STAFF_TOP

    /** 谱表底线 y。 */
    val bottomLineY: Int get() = staffBottomLineY()

    /** 当前事件（播放头所在音符/休止符）。 */
    val currentEvent: StaffEventData get() = song.events[index]

    /** 当前事件是否需要画换谱号符号（在 `cursorX - 16` 处）。 */
    val currentClefChange: Boolean get() = staffClefChangeAt(song, index)

    /** 当前事件的符头/休止符中心 y（休止符按 step=0 计算）。 */
    val currentY: Int get() = staffYForStep(currentEvent.step)

    /** 调号在谱表上的步数（当前事件用的谱号侧）。 */
    val currentKeySteps: List<Int>
        get() = if (currentEvent.clef == 1) song.keyStepsBass else song.keyStepsTreble

    /** 该帧里事件 [eventIndex] 的谱号是否与前一事件不同（需在 `x - 16` 画换谱号）。 */
    fun clefChangeAt(eventIndex: Int): Boolean = staffClefChangeAt(song, eventIndex)

    /** 该帧里事件 [eventIndex] 的符头中心 y。 */
    fun yAt(eventIndex: Int): Int = staffYForStep(song.events[eventIndex].step)
}

/**
 * 组装一帧的版面数据（供音乐编辑器 UI / 离线预览直接渲染）。
 *
 * @param index 当前播放头/选中事件下标。
 */
fun staffFrame(song: StaffSongData, index: Int): StaffFrame {
    require(index in song.events.indices) { "事件下标越界：$index（共 ${song.events.size} 个事件）" }
    val timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator)
    val panelWidth = staffPanelWidth(keyCount = song.keyCount, timeDigits = timeDigits)
    val noteAreaStart = staffNoteAreaStart(keyCount = song.keyCount, timeDigits = timeDigits)
    return StaffFrame(
        song = song,
        index = index,
        eventXs = staffLayoutX(song, index),
        barLineXs = staffBarLineXs(song, index),
        panelWidth = panelWidth,
        noteAreaStart = noteAreaStart,
        cursorX = staffCursorX(noteAreaStart),
        timeDigits = timeDigits,
    )
}
