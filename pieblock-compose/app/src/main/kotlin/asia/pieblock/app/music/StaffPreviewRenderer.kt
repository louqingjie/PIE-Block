package asia.pieblock.app.music

import asia.pieblock.core.music.STAFF_GLYPH_COUNT
import asia.pieblock.core.music.STAFF_SCREEN_HEIGHT
import asia.pieblock.core.music.STAFF_SCREEN_WIDTH
import asia.pieblock.core.music.STAFF_SPACE
import asia.pieblock.core.music.STAFF_TOP
import asia.pieblock.core.music.StaffEventData
import asia.pieblock.core.music.StaffGlyph
import asia.pieblock.core.music.StaffSongData
import asia.pieblock.core.music.bassClefGlyph
import asia.pieblock.core.music.digitGlyphs
import asia.pieblock.core.music.flatGlyph
import asia.pieblock.core.music.naturalGlyph
import asia.pieblock.core.music.noteHeadFilled
import asia.pieblock.core.music.noteHeadHollow
import asia.pieblock.core.music.restEighthGlyph
import asia.pieblock.core.music.restHalfGlyph
import asia.pieblock.core.music.restQuarterGlyph
import asia.pieblock.core.music.restSixteenthGlyph
import asia.pieblock.core.music.restWholeGlyph
import asia.pieblock.core.music.sharpGlyph
import asia.pieblock.core.music.staffBottomLineY
import asia.pieblock.core.music.staffClefChangeAt
import asia.pieblock.core.music.staffCursorX
import asia.pieblock.core.music.staffBarLineXs
import asia.pieblock.core.music.staffLayoutX
import asia.pieblock.core.music.staffNoteAreaStart
import asia.pieblock.core.music.staffPanelWidth
import asia.pieblock.core.music.staffStartTickOf
import asia.pieblock.core.music.staffStemUpForStep
import asia.pieblock.core.music.staffTimeDigitCount
import asia.pieblock.core.music.staffYForStep
import asia.pieblock.core.music.trebleClefGlyph
import kotlin.math.max

/**
 * 宿主侧 OLED 五线谱渲染器（128×64 单色位图）。
 *
 * 移植自 Dart `tool/staff_render.dart`（模拟器与固件逐帧同源的参考实现）：
 * 版面、字形、绘制顺序、禁区规则完全一致，唯一的差别是 Kotlin 侧只产出一份
 * 纯数据的 [StaffBitmap]，由 Compose `Canvas` 负责放大上屏——因此这里不需要
 * 任何图形库，也便于单元测试逐像素断言。
 *
 * 绘制顺序（与 Dart 一致）：
 * 1. 先画 5 条谱线；
 * 2. 画滚动区小节线与音符/休止符（固定区/隔离带内的字形整颗不画）；
 * 3. 最后清空左端固定区并重绘谱线 + 谱号/调号/拍号，保证滚动内容不侵入左端；
 * 4. 画播放头三角标记。
 */
object StaffPreviewRenderer {
    /** 渲染一整帧（`index` 是播放头/选中事件下标）。 */
    fun renderFrame(song: StaffSongData, index: Int): StaffBitmap {
        require(song.events.isNotEmpty()) { "乐谱为空：该工程没有可显示的音符" }
        require(index in song.events.indices) { "事件下标越界：$index（共 ${song.events.size} 个事件）" }
        val frame = StaffBitmap()
        drawStaffLines(frame)
        drawBarLines(frame, song, index)
        val xs = staffLayoutX(song, index)
        val noteAreaStart = staffNoteAreaStart(
            keyCount = song.keyCount,
            timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator),
        )
        for (eventIndex in song.events.indices) {
            val x = xs[eventIndex]
            if (x < noteAreaStart - 24 || x > STAFF_SCREEN_WIDTH + 18) continue
            val event = song.events[eventIndex]
            // 音符/休止符必须完整落在禁区外：任何会被固定区/隔离带截断的音符不画。
            val leftExtent = if (event.isRest) 2 else if (event.accidental != 0) 7 else 3
            if (x - leftExtent < noteAreaStart) continue
            if (event.isRest) {
                drawRest(frame, event, x)
                continue
            }
            val y = staffYForStep(event.step)
            if (y < -2 || y > STAFF_SCREEN_HEIGHT + 1) continue
            if (staffClefChangeAt(song, eventIndex) && x - 16 >= noteAreaStart) {
                drawClef(frame, event.clef, x - 16)
            }
            drawNote(frame, event, x, y)
        }
        drawFixedPanel(frame, song, song.events[index].clef)
        drawCursorMarker(frame, song, index)
        return frame
    }

    /** 把全部事件渲染成帧序列（预览页“整曲缩略”/导出调试用）。 */
    fun renderAll(song: StaffSongData, maxFrames: Int = 0): List<StaffBitmap> {
        if (song.events.isEmpty()) return emptyList()
        val count = if (maxFrames in 1 until song.events.size) maxFrames else song.events.size
        return List(count) { index -> renderFrame(song, index) }
    }

    /**
     * 播放头 tick 落在哪个谱面事件上（返回事件下标；空乐谱返回 `null`）。
     *
     * 事件在谱面上首尾相接，所以按“最后一个起始 tick ≤ 目标 tick”查找；
     * 超过总时长时夹到最后一个事件。
     */
    fun frameIndexForTick(song: StaffSongData, tick: Int): Int? {
        if (song.events.isEmpty()) return null
        var result = 0
        for (index in song.events.indices) {
            if (staffStartTickOf(song, index) <= tick) result = index else break
        }
        return result
    }

    /** 乐谱总 tick 时长（最后一个事件结束的 tick）。 */
    fun totalTicks(song: StaffSongData): Int =
        if (song.events.isEmpty()) 0 else staffStartTickOf(song, song.events.size - 1) +
            song.events.last().tickDuration

    // ------------------------------------------------------------------
    // 谱线 / 固定区
    // ------------------------------------------------------------------

    private fun drawStaffLines(frame: StaffBitmap) {
        for (line in 0..4) {
            frame.hLine(0, STAFF_SCREEN_WIDTH - 1, STAFF_TOP + line * STAFF_SPACE)
        }
    }

    private fun drawBarLines(frame: StaffBitmap, song: StaffSongData, index: Int) {
        for (x in staffBarLineXs(song, index)) {
            frame.vLine(x, STAFF_TOP, staffBottomLineY())
        }
    }

    private fun drawFixedPanel(frame: StaffBitmap, song: StaffSongData, clef: Int) {
        val timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator)
        val noteAreaStart = staffNoteAreaStart(song.keyCount, timeDigits)
        frame.clearRect(0, 0, noteAreaStart, STAFF_SCREEN_HEIGHT)
        for (line in 0..4) {
            frame.hLine(0, noteAreaStart - 1, STAFF_TOP + line * STAFF_SPACE)
        }
        drawClef(frame, clef, 1)
        drawKeySignature(frame, song, clef)
        drawTimeSignature(frame, song, timeDigits)
    }

    /** 谱号：低音谱号的两个点夹住 F 线（第 2 条线），高音谱号上沿在顶线上方 2px。 */
    private fun drawClef(frame: StaffBitmap, clef: Int, x: Int) {
        if (clef == 1) {
            val fLine = STAFF_TOP + STAFF_SPACE
            blit(frame, bassClefGlyph, x, fLine - 4)
        } else {
            blit(frame, trebleClefGlyph, x, STAFF_TOP - 2)
        }
    }

    private fun drawKeySignature(frame: StaffBitmap, song: StaffSongData, clef: Int) {
        val count = song.keyCount
        if (count == 0) return
        val steps = if (clef == 1) song.keyStepsBass else song.keyStepsTreble
        val glyph = if (song.keyIsSharp) sharpGlyph else flatGlyph
        var x = 1 + 13 + 1
        for (index in 0 until minOf(count, steps.size)) {
            blitAccidental(frame, glyph, x, staffYForStep(steps[index]))
            x += 6
        }
    }

    private fun drawTimeSignature(frame: StaffBitmap, song: StaffSongData, timeDigits: Int) {
        val numerator = song.timeNumerator.toString()
        val denominator = song.timeDenominator.toString()
        val panelWidth = staffPanelWidth(song.keyCount, timeDigits)
        val width = 7 * timeDigits + (timeDigits - 1)
        var x = panelWidth - width - 1
        // 数字 7×8：上数字跨第 1–2 线，下数字跨第 3–4 线。
        val topY = STAFF_TOP + STAFF_SPACE - 4
        val bottomY = STAFF_TOP + 3 * STAFF_SPACE - 4
        for (char in numerator) {
            digitGlyphs[char.toString()]?.let { blit(frame, it, x, topY) }
            x += 7 + 1
        }
        x = panelWidth - width - 1
        for (char in denominator) {
            digitGlyphs[char.toString()]?.let { blit(frame, it, x, bottomY) }
            x += 7 + 1
        }
    }

    /** 播放位置的上方小三角（不给音符套方框，避免遮住符头/符干）。 */
    private fun drawCursorMarker(frame: StaffBitmap, song: StaffSongData, index: Int) {
        val noteAreaStart = staffNoteAreaStart(
            keyCount = song.keyCount,
            timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator),
        )
        val x = staffCursorX(noteAreaStart)
        val top = max(0, STAFF_TOP - 6)
        frame.hLine(x - 2, x + 2, top)
        frame.hLine(x - 1, x + 1, top + 1)
        frame.setPixel(x, top + 2)
    }

    // ------------------------------------------------------------------
    // 音符 / 休止符
    // ------------------------------------------------------------------

    private fun drawNote(frame: StaffBitmap, event: StaffEventData, x: Int, y: Int) {
        drawLedgerLines(frame, event.step, x)
        if (event.accidental != 0) {
            val glyph = accidentalGlyph(event.accidental)
            // 临时记号右沿统一落在 x-4，和符头（左沿 x-2）之间留 1px 空隙。
            blitAccidental(frame, glyph, x - glyph.width - 3, y)
        }
        val stemUp = staffStemUpForStep(event.step)
        val headLeft = x - 2
        val headTop = y - 1
        val noteValue = event.noteValue
        val head = if (noteValue.hollow) noteHeadHollow else noteHeadFilled
        blit(frame, head, headLeft, headTop)
        if (noteValue.dots > 0) {
            frame.setPixel(x + 3, y - if (noteValue.hollow) 1 else 0)
        }
        if (noteValue.hasStem) {
            val stemX = if (stemUp) headLeft + 3 else headLeft
            val stemTop = if (stemUp) headTop - 8 else headTop
            val stemBottom = if (stemUp) headTop else headTop + 3 + 8
            frame.vLine(stemX, stemTop, stemBottom)
            for (flag in 0 until noteValue.flagCount) {
                if (stemUp) {
                    drawFlagUp(frame, stemX, stemTop + flag * 3)
                } else {
                    drawFlagDown(frame, stemX, stemBottom - flag * 3)
                }
            }
        }
    }

    private fun drawLedgerLines(frame: StaffBitmap, step: Int, x: Int) {
        if (step > 8) {
            var lineStep = 10
            while (lineStep <= step) {
                frame.hLine(x - 3, x + 3, staffYForStep(lineStep))
                lineStep += 2
            }
        } else if (step < 0) {
            var lineStep = -2
            while (lineStep >= step) {
                frame.hLine(x - 3, x + 3, staffYForStep(lineStep))
                lineStep -= 2
            }
        }
    }

    private fun drawFlagUp(frame: StaffBitmap, stemX: Int, y: Int) {
        frame.setPixel(stemX + 1, y)
        frame.setPixel(stemX + 2, y + 1)
        frame.setPixel(stemX + 2, y + 2)
    }

    private fun drawFlagDown(frame: StaffBitmap, stemX: Int, y: Int) {
        frame.setPixel(stemX + 1, y)
        frame.setPixel(stemX + 2, y - 1)
        frame.setPixel(stemX + 2, y - 2)
    }

    private fun drawRest(frame: StaffBitmap, event: StaffEventData, x: Int) {
        val middleLineY = STAFF_TOP + 2 * STAFF_SPACE
        when (event.noteValue.denominator) {
            1 -> blit(frame, restWholeGlyph, x - 2, STAFF_TOP + STAFF_SPACE + 1)
            2 -> blit(frame, restHalfGlyph, x - 2, middleLineY - 2)
            4 -> blit(frame, restQuarterGlyph, x - 1, middleLineY - 3)
            8 -> blit(frame, restEighthGlyph, x, middleLineY - 2)
            16 -> blit(frame, restSixteenthGlyph, x, middleLineY - 3)
        }
    }

    // ------------------------------------------------------------------
    // 字形绘制
    // ------------------------------------------------------------------

    private fun blit(frame: StaffBitmap, glyph: StaffGlyph, x: Int, y: Int) {
        for (row in 0 until glyph.height) {
            val line = glyph.rows[row]
            for (col in line.indices) {
                if (line[col] == '#') frame.setPixel(x + col, y + row)
            }
        }
    }

    /**
     * 画升/降/还原号：先擦掉字形包围盒内的谱线像素，再落点阵。
     *
     * 升号中间的空心如果被谱线穿过会填成实心，看起来像“工/日”；擦除后两根
     * 竖线、两根横线与中间的洞都能看清。还原号同理。
     */
    private fun blitAccidental(frame: StaffBitmap, glyph: StaffGlyph, x: Int, centerY: Int) {
        val top = centerY - glyph.height / 2
        for (row in 0 until glyph.height) {
            val pixelY = top + row
            if (!isStaffLineRow(pixelY)) continue
            for (col in 0 until glyph.width) {
                if (glyph.rows[row][col] != '#') frame.setPixel(x + col, pixelY, false)
            }
        }
        blit(frame, glyph, x, top)
    }

    private fun isStaffLineRow(y: Int): Boolean =
        (0..4).any { y == STAFF_TOP + it * STAFF_SPACE }

    private fun accidentalGlyph(accidental: Int): StaffGlyph = when (accidental) {
        1 -> sharpGlyph
        2 -> flatGlyph
        else -> naturalGlyph
    }

    /** 字形表项数（调试/测试断言用；C 侧枚举顺序必须一致）。 */
    val glyphCount: Int get() = STAFF_GLYPH_COUNT
}

/**
 * 128×64 的 1bit 位图（SSD1306 页格式：`bytes[(y/8)*width + x]`，bit0 = 页内最上行）。
 *
 * 与 Dart `tool/oled_staff_spec.dart` 的 `Bitmap` 完全同构：同一帧的字节序列可以
 * 直接与固件/模拟器对拍。坐标越界的写入会被静默忽略，方便渲染器做边缘裁剪。
 */
class StaffBitmap(
    val width: Int = STAFF_SCREEN_WIDTH,
    val height: Int = STAFF_SCREEN_HEIGHT,
) {
    /** 页格式字节（8 页 × width 列）。 */
    val bytes: ByteArray = ByteArray(width * ((height + 7) / 8))

    /** 点亮 [x],[y]（`on=false` 表示擦除）；越界静默忽略。 */
    fun setPixel(x: Int, y: Int, on: Boolean = true) {
        if (x < 0 || y < 0 || x >= width || y >= height) return
        val index = (y shr 3) * width + x
        val mask = 1 shl (y and 7)
        bytes[index] = if (on) {
            (bytes[index].toInt() and 0xff or mask).toByte()
        } else {
            (bytes[index].toInt() and 0xff and mask.inv()).toByte()
        }
    }

    /** 读取像素；越界返回 false。 */
    fun pixel(x: Int, y: Int): Boolean {
        if (x < 0 || y < 0 || x >= width || y >= height) return false
        return (bytes[(y shr 3) * width + x].toInt() and (1 shl (y and 7))) != 0
    }

    /** 画一条水平线（含端点）。 */
    fun hLine(x1: Int, x2: Int, y: Int) {
        for (x in minOf(x1, x2)..maxOf(x1, x2)) setPixel(x, y)
    }

    /** 画一条竖直线（含端点）。 */
    fun vLine(x: Int, y1: Int, y2: Int) {
        for (y in minOf(y1, y2)..maxOf(y1, y2)) setPixel(x, y)
    }

    /** 把矩形区域清成“不着墨”（左端固定区/禁止区重绘用）。 */
    fun clearRect(x: Int, y: Int, w: Int, h: Int) {
        for (yy in y until y + h) {
            for (xx in x until x + w) setPixel(xx, yy, false)
        }
    }

    /** 点亮的像素总数（测试/缩略图统计用）。 */
    fun litPixelCount(): Int {
        var count = 0
        for (y in 0 until height) {
            for (x in 0 until width) if (pixel(x, y)) count++
        }
        return count
    }

    /** 内容是否完全一致（确定性断言用）。 */
    fun contentEquals(other: StaffBitmap): Boolean =
        width == other.width && height == other.height && bytes.contentEquals(other.bytes)
}

/** 一行上连续点亮的像素段（`[startX, endX]` 闭区间），供 Canvas 高效绘制。 */
data class StaffPixelRun(val y: Int, val startX: Int, val endX: Int)

/**
 * 把位图拆成水平连续段：Compose 只画这些段，比逐像素画 8192 个方块快得多。
 */
fun StaffBitmap.pixelRuns(): List<StaffPixelRun> {
    val runs = ArrayList<StaffPixelRun>()
    for (y in 0 until height) {
        var x = 0
        while (x < width) {
            if (!pixel(x, y)) {
                x++
                continue
            }
            val start = x
            while (x < width && pixel(x, y)) x++
            runs.add(StaffPixelRun(y = y, startX = start, endX = x - 1))
        }
    }
    return runs
}
