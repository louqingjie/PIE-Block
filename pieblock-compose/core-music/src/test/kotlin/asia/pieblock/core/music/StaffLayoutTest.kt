package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.intOrNull
import asia.pieblock.core.model.objectOrEmpty
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 五线谱版面（纯整数几何）测试：
 * 1. 与 Dart 参考数据对拍 `staffLayoutX` / `staffBarLineXs` / `staffStartTickOf`
 *    以及固定区/光标/谱线坐标；
 * 2. 移植 Dart `staff_layout.dart` 的边界行为（半值远离 0 的整除、拍号位数、
 *    最小推进量、越界下标）。
 */
class StaffLayoutTest {
    @Test
    fun layoutMatchesDartForEveryReferenceCase() {
        for ((name, config) in musicReferenceConfigs()) {
            val song = buildStaffSong(config)
            val layout = DartMusicReference.staffCase(name).objectOrEmpty("layout")
            val indexes = DartMusicReference.intList(layout, "indexes")
            assertTrue(indexes.isNotEmpty(), "$name: 参考数据应有可渲染帧")
            assertEquals(
                layout.intOrNull("noteAreaStart"),
                staffNoteAreaStart(song.keyCount, staffTimeDigitCount(song.timeNumerator, song.timeDenominator)),
                "$name: noteAreaStart",
            )
            assertEquals(
                layout.intOrNull("panelWidth"),
                staffPanelWidth(song.keyCount, staffTimeDigitCount(song.timeNumerator, song.timeDenominator)),
                "$name: panelWidth",
            )
            assertEquals(layout.intOrNull("cursorX"), staffCursorX(layout.intOrNull("noteAreaStart")!!), "$name: cursorX")
            assertEquals(
                layout.intOrNull("timeDigits"),
                staffTimeDigitCount(song.timeNumerator, song.timeDenominator),
                "$name: timeDigits",
            )
            assertEquals(layout.intOrNull("bottomLineY"), staffBottomLineY(), "$name: bottomLineY")

            val expectedYs = DartMusicReference.intList(layout, "ys")
            assertEquals(
                expectedYs,
                (-6..18).map { staffYForStep(it) },
                "$name: staffYForStep(-6…18)",
            )

            val expectedXs = layout.arrayOrEmpty("eventXs").map { item ->
                item.asArrayOrNull()!!.items.map { it.asIntOrNull()!! }
            }
            val expectedBars = layout.arrayOrEmpty("barLineXs").map { item ->
                item.asArrayOrNull()!!.items.map { it.asIntOrNull()!! }
            }
            val expectedTicks = DartMusicReference.intList(layout, "startTicks")
            for ((frame, index) in indexes.withIndex()) {
                assertEquals(expectedXs[frame], staffLayoutX(song, index), "$name: staffLayoutX($index)")
                assertEquals(
                    expectedBars[frame],
                    staffBarLineXs(song, index),
                    "$name: staffBarLineXs($index)",
                )
                assertEquals(expectedTicks[frame], staffStartTickOf(song, index), "$name: staffStartTickOf($index)")

                val frameData = staffFrame(song, index)
                assertEquals(index, frameData.index)
                assertEquals(expectedXs[frame], frameData.eventXs)
                assertEquals(expectedBars[frame], frameData.barLineXs)
                assertEquals(layout.intOrNull("noteAreaStart"), frameData.noteAreaStart)
                assertEquals(layout.intOrNull("panelWidth"), frameData.panelWidth)
                assertEquals(layout.intOrNull("cursorX"), frameData.cursorX)
                assertEquals(layout.intOrNull("timeDigits"), frameData.timeDigits)
                assertEquals(STAFF_TOP, frameData.topLineY)
                assertEquals(staffBottomLineY(), frameData.bottomLineY)
                assertEquals(expectedXs[frame][index], frameData.cursorX, "$name: 当前事件固定在光标处")
                assertEquals(song.events[index], frameData.currentEvent)
                assertEquals(staffClefChangeAt(song, index), frameData.currentClefChange)
                assertEquals(
                    if (song.events[index].clef == 1) song.keyStepsBass else song.keyStepsTreble,
                    frameData.currentKeySteps,
                )
                assertEquals(staffYForStep(song.events[index].step), frameData.currentY)
                for (eventIndex in song.events.indices) {
                    assertEquals(staffYForStep(song.events[eventIndex].step), frameData.yAt(eventIndex))
                }
            }
        }
    }

    @Test
    fun layoutConstantsMatchFirmware() {
        assertEquals(128, STAFF_SCREEN_WIDTH)
        assertEquals(64, STAFF_SCREEN_HEIGHT)
        assertEquals(6, STAFF_SPACE)
        assertEquals(14, STAFF_TOP)
        assertEquals(16, STAFF_PX_PER_QUARTER)
        assertEquals(38, staffBottomLineY(), "14 + 4×6")
        assertEquals(38, staffYForStep(0))
        assertEquals(32, staffYForStep(2))
        assertEquals(41, staffYForStep(-1), "负步数向下 3px/步")
        assertEquals(50, staffYForStep(-4))
    }

    @Test
    fun roundDivMatchesDartDoubleRound() {
        assertEquals(0, staffRoundDiv(0, 10))
        assertEquals(1, staffRoundDiv(6, 10))
        assertEquals(1, staffRoundDiv(5, 10), "半值远离 0（5/10 → 1）")
        assertEquals(2, staffRoundDiv(15, 10))
        assertEquals(-1, staffRoundDiv(-5, 10), "负数半值远离 0（-5/10 → -1）")
        assertEquals(-2, staffRoundDiv(-15, 10))
        assertEquals(0, staffRoundDiv(7, 0), "分母为 0 时返回 0")
        assertEquals(4, staffRoundDiv(-7, -2), "负分母先翻转符号：7/2 半值进位 → 4")
    }

    @Test
    fun timeDigitCountUsesMaxDigits() {
        assertEquals(1, staffTimeDigitCount(4, 4))
        assertEquals(1, staffTimeDigitCount(3, 4))
        assertEquals(2, staffTimeDigitCount(12, 4))
        assertEquals(2, staffTimeDigitCount(4, 16))
        assertEquals(3, staffTimeDigitCount(128, 256))
    }

    @Test
    fun panelGeometryGrowsWithKeyAndTimeDigits() {
        val cMajor = staffPanelWidth(keyCount = 0, timeDigits = 1)
        val gMajor = staffPanelWidth(keyCount = 1, timeDigits = 1)
        assertEquals(cMajor + 6, gMajor, "每个升降号占 6px")
        assertEquals(cMajor, 1 + 13 + 1 + 0 + 2 + 7 + 0 + 1)
        assertEquals(cMajor + 8, staffPanelWidth(keyCount = 0, timeDigits = 2), "每多一位数字 +7px，并多 1px 分隔")
        assertEquals(STAFF_PANEL_GUTTER, staffNoteAreaStart(keyCount = 0, timeDigits = 1) - staffPanelWidth(keyCount = 0, timeDigits = 1), "滚动区起点 = 固定区 + 隔离带")
    }

    @Test
    fun cursorSitsAtThirtyPercentOfNoteArea() {
        for (keyCount in 0..7) {
            for (timeDigits in 1..3) {
                val start = staffNoteAreaStart(keyCount, timeDigits)
                val expected = start + ((STAFF_SCREEN_WIDTH - start) * 3 / 10)
                assertEquals(expected, staffCursorX(start))
                assertTrue(staffCursorX(start) > start, "光标必须在滚动区内")
                assertTrue(staffCursorX(start) < STAFF_SCREEN_WIDTH)
            }
        }
    }

    @Test
    fun advanceWidthsFollowEventShape() {
        val song = buildStaffSong(twinkleConfig())
        assertEquals(6, staffAdvanceFor(song.events.first(), clefChange = false))
        val rest = StaffEventData(
            tickDuration = 480,
            durationMs = 500,
            pitch = 0,
            step = 0,
            clef = 0,
            accidental = 0,
            noteValue = StaffNoteValue(4, 0, 3),
        )
        assertEquals(7, staffAdvanceFor(rest, clefChange = false))
        val accidental = song.events.first().copy(accidental = 1)
        assertEquals(10, staffAdvanceFor(accidental, clefChange = false))
        assertEquals(6 + 16, staffAdvanceFor(song.events.first(), clefChange = true))
        assertEquals(7 + 16, staffAdvanceFor(rest, clefChange = true))
    }

    @Test
    fun layoutXKeepsMinimumGapTowardsBothDirections() {
        val song = buildStaffSong(twinkleConfig())
        val middle = song.events.size / 2
        val xs = staffLayoutX(song, middle)
        assertEquals(staffCursorX(staffNoteAreaStart(song.keyCount, 1)), xs[middle])
        for (pair in 0 until xs.size - 1) {
            val gap = xs[pair + 1] - xs[pair]
            val advance = staffAdvanceFor(
                song.events[pair + 1],
                clefChange = staffClefChangeAt(song, pair + 1),
            )
            assertTrue(gap >= advance, "相邻符头间距 $gap 应不小于 $advance（第 ${pair + 1} 个）")
        }
    }

    @Test
    fun clefChangeAndStartTickHelpers() {
        assertEquals(false, staffClefChangeAt(buildStaffSong(twinkleConfig()), 0), "首个事件没有换谱号")
        val bass = buildStaffSong(
            MusicConfig(
                ticksPerQuarter = 480,
                notes = listOf(
                    MusicNote(id = "a", pitch = 43, startTick = 0, durationTicks = 480),
                    MusicNote(id = "b", pitch = 43, startTick = 480, durationTicks = 480),
                    MusicNote(id = "c", pitch = 72, startTick = 960, durationTicks = 480),
                ),
            ),
        )
        assertTrue(
            bass.events.indices.count { staffClefChangeAt(bass, it) } >= 1,
            "跨音域应至少发生一次换谱号",
        )
        assertFailsWith<IllegalArgumentException> { staffLayoutX(bass, -1) }
        assertFailsWith<IllegalArgumentException> { staffLayoutX(bass, bass.events.size) }
        assertFailsWith<IllegalArgumentException> { staffFrame(bass, bass.events.size) }
        assertEquals(0, staffStartTickOf(bass, 0))
        assertEquals(480, staffStartTickOf(bass, 1))
        assertEquals(960, staffStartTickOf(bass, 2))
    }
}
