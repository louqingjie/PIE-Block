package asia.pieblock.app.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.music.STAFF_SCREEN_HEIGHT
import asia.pieblock.core.music.STAFF_TOP
import asia.pieblock.core.music.StaffGlyph
import asia.pieblock.core.music.bassClefGlyph
import asia.pieblock.core.music.buildStaffSong
import asia.pieblock.core.music.flatGlyph
import asia.pieblock.core.music.noteHeadFilled
import asia.pieblock.core.music.restQuarterGlyph
import asia.pieblock.core.music.sharpGlyph
import asia.pieblock.core.music.staffBottomLineY
import asia.pieblock.core.music.staffCursorX
import asia.pieblock.core.music.staffNoteAreaStart
import asia.pieblock.core.music.staffTimeDigitCount
import asia.pieblock.core.music.staffYForStep
import asia.pieblock.core.music.trebleClefGlyph
import asia.pieblock.core.music.digitGlyphs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * OLED 五线谱渲染器测试：验证「固定区/滚动区、谱号/调号/拍号、符头/休止符、
 * 小节线、播放头标记」这些逐像素结果，以及帧序列的确定性。
 */
class StaffPreviewTest {
    private fun config(
        notes: List<MusicNote>,
        fifths: Int = 0,
        meters: List<TimeSignatureEvent> = listOf(TimeSignatureEvent(0, 4, 4)),
        ticksPerQuarter: Int = 480,
    ): MusicConfig = MusicConfig(
        ticksPerQuarter = ticksPerQuarter,
        notes = notes,
        keySignatureFifths = fifths,
        timeSignatureEvents = meters,
    )

    private fun note(id: String, pitch: Int, start: Int, duration: Int) =
        MusicNote(id = id, pitch = pitch, startTick = start, durationTicks = duration)

    private fun noteAreaStart(song: asia.pieblock.core.music.StaffSongData): Int =
        staffNoteAreaStart(
            keyCount = song.keyCount,
            timeDigits = staffTimeDigitCount(song.timeNumerator, song.timeDenominator),
        )

    /**
     * 断言字形落在指定位置：只校验字形自身的墨点。
     *
     * 谱线会穿过字形包围盒（例如谱号跨五线、休止符压中线），字形里的空白格
     * 本来就可能被谱线点亮，所以不能把包围盒整体与点阵逐格相等比较。
     */
    private fun assertGlyphPixels(
        frame: StaffBitmap,
        glyph: StaffGlyph,
        x: Int,
        y: Int,
    ) {
        for (row in 0 until glyph.height) {
            for (col in 0 until glyph.width) {
                if (!glyph.isPixelSet(row, col)) continue
                assertTrue(
                    frame.pixel(x + col, y + row),
                    "字形墨点缺失：row=$row col=$col",
                )
            }
        }
    }

    @Test
    fun frameIsDeterministic() {
        val song = buildStaffSong(
            config(
                listOf(
                    note("a", 60, 0, 480),
                    note("b", 62, 480, 480),
                    note("c", 64, 960, 480),
                ),
            ),
        )
        val first = StaffPreviewRenderer.renderFrame(song, 0)
        val second = StaffPreviewRenderer.renderFrame(song, 0)
        assertTrue(first.contentEquals(second))
        assertEquals(128, first.width)
        assertEquals(64, first.height)
        // SSD1306 页格式：8 页 × 128 列 = 1024 字节。
        assertEquals(1024, first.bytes.size)
        assertTrue(first.litPixelCount() > 0)
    }

    @Test
    fun staffLinesSpanFixedPanelAndNoteArea() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val start = noteAreaStart(song)
        for (line in 0..4) {
            val y = STAFF_TOP + line * 6
            for (x in 0 until start) {
                assertTrue(frame.pixel(x, y), "固定区谱线缺失：x=$x y=$y")
            }
        }
        // 滚动区音符附近也有谱线（音符不会覆盖整行）。
        assertTrue(frame.pixel(120, STAFF_TOP))
        assertTrue(frame.pixel(120, staffBottomLineY()))
    }

    @Test
    fun trebleClefIsDrawnAtFixedPosition() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        assertGlyphPixels(frame, trebleClefGlyph, x = 1, y = STAFF_TOP - 2)
    }

    @Test
    fun bassClefSelectedForLowNotes() {
        val song = buildStaffSong(
            config(listOf(note("low", 30, 0, 480))), // F#1：自动分配低音谱号
        )
        assertEquals(1, song.events.first().clef)
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val fLine = STAFF_TOP + 6
        assertGlyphPixels(frame, bassClefGlyph, x = 1, y = fLine - 4)
    }

    @Test
    fun keySignatureDrawsSharpInPanel() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480)), fifths = 1))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        assertEquals(1, song.keyCount)
        // 调号升号从谱号右侧 15px 开始，中心落在 keyStepsTreble 对应的线/间。
        val y = staffYForStep(song.keyStepsTreble.first())
        val top = y - sharpGlyph.height / 2
        // 升号 row 0（".#.#."）的第二个 # 像素在 (x+1, top)。
        assertTrue(frame.pixel(15 + 1, top))
    }

    @Test
    fun flatKeySignatureDrawsFlat() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480)), fifths = -1))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val y = staffYForStep(song.keyStepsTreble.first())
        val top = y - flatGlyph.height / 2
        assertGlyphPixels(frame, flatGlyph, x = 15, y = top)
    }

    @Test
    fun timeSignatureDigitsAreDrawn() {
        val song = buildStaffSong(
            config(
                listOf(note("a", 60, 0, 480)),
                meters = listOf(TimeSignatureEvent(0, 3, 4)),
            ),
        )
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val timeDigits = staffTimeDigitCount(3, 4)
        val panelWidth = asia.pieblock.core.music.staffPanelWidth(song.keyCount, timeDigits)
        val width = 7 * timeDigits + (timeDigits - 1)
        val x = panelWidth - width - 1
        val topY = STAFF_TOP + 6 - 4
        val bottomY = STAFF_TOP + 18 - 4
        assertGlyphPixels(frame, digitGlyphs.getValue("3"), x, topY)
        assertGlyphPixels(frame, digitGlyphs.getValue("4"), x, bottomY)
    }

    @Test
    fun noteHeadAndStemAreDrawnAtCursor() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val start = noteAreaStart(song)
        val cursorX = staffCursorX(start)
        val event = song.events.first()
        val y = staffYForStep(event.step)
        assertGlyphPixels(frame, noteHeadFilled, x = cursorX - 2, y = y - 1)
        // 符干：C4 在高音谱号里低于中线，符干向上，落在符头右侧并向上延伸 8px。
        assertTrue(event.noteValue.hasStem)
        assertTrue(frame.pixel(cursorX + 1, y - 1), "符干下端点缺失")
        assertTrue(frame.pixel(cursorX + 1, y - 5), "符干中段缺失")
    }

    @Test
    fun restGlyphIsDrawnForLeadingSilence() {
        val song = buildStaffSong(config(listOf(note("a", 60, 480, 480))))
        val first = song.events.first()
        assertTrue(first.isRest)
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val start = noteAreaStart(song)
        val cursorX = staffCursorX(start)
        val middleLineY = STAFF_TOP + 2 * 6
        // 四分休止符：x-1、middleLineY-3，点阵逐像素一致（该区域在固定区之外）。
        assertGlyphPixels(frame, restQuarterGlyph, x = cursorX - 1, y = middleLineY - 3)
    }

    @Test
    fun barLinesAreDrawn() {
        val song = buildStaffSong(
            config(
                listOf(
                    note("a", 60, 0, 480),
                    note("b", 62, 1920, 480),
                ),
            ),
        )
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val start = noteAreaStart(song)
        val bars = asia.pieblock.core.music.staffBarLineXs(song, 0)
        assertTrue(bars.isNotEmpty())
        for (x in bars) {
            if (x < start) continue
            assertTrue(frame.pixel(x, STAFF_TOP), "小节线缺失：x=$x")
            assertTrue(frame.pixel(x, staffBottomLineY()))
        }
    }

    @Test
    fun cursorMarkerIsDrawn() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val cursorX = staffCursorX(noteAreaStart(song))
        val top = STAFF_TOP - 6
        assertTrue(frame.pixel(cursorX, top))
        assertTrue(frame.pixel(cursorX, top + 2))
    }

    @Test
    fun accidentalIsDrawnLeftOfNoteHead() {
        val song = buildStaffSong(
            config(listOf(note("a", 66, 0, 480))), // F#4：C 大调需要临时升号
        )
        val event = buildStaffSong(config(listOf(note("a", 66, 0, 480)))).events.first()
        assertEquals(1, event.accidental)
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val cursorX = staffCursorX(noteAreaStart(song))
        val y = staffYForStep(event.step)
        val glyphX = cursorX - sharpGlyph.width - 3
        val top = y - sharpGlyph.height / 2
        // 升号横线行（row 2 = "#####"）不在谱线行，逐像素应完整可见。
        for (col in 0 until sharpGlyph.width) {
            assertTrue(frame.pixel(glyphX + col, top + 2), "升号横线缺失：col=$col")
        }
    }

    @Test
    fun frameIndexForTickMapsEventStartsAndClamps() {
        val song = buildStaffSong(
            config(
                listOf(
                    note("a", 60, 0, 480),
                    note("b", 62, 480, 480),
                    note("c", 64, 960, 960),
                ),
            ),
        )
        assertEquals(3, song.events.size)
        assertEquals(0, StaffPreviewRenderer.frameIndexForTick(song, 0))
        assertEquals(0, StaffPreviewRenderer.frameIndexForTick(song, 100))
        assertEquals(1, StaffPreviewRenderer.frameIndexForTick(song, 480))
        assertEquals(2, StaffPreviewRenderer.frameIndexForTick(song, 960))
        assertEquals(2, StaffPreviewRenderer.frameIndexForTick(song, 99_999))
        assertEquals(1920, StaffPreviewRenderer.totalTicks(song))
    }

    @Test
    fun emptySongCannotRenderFrame() {
        val song = buildStaffSong(config(emptyList()))
        assertTrue(song.events.isEmpty())
        assertEquals(null, StaffPreviewRenderer.frameIndexForTick(song, 0))
        assertEquals(emptyList(), StaffPreviewRenderer.renderAll(song))
        assertEquals(0, StaffPreviewRenderer.totalTicks(song))
        assertFailsWith<IllegalArgumentException> {
            StaffPreviewRenderer.renderFrame(song, 0)
        }
    }

    @Test
    fun outOfRangeIndexIsRejected() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        assertFailsWith<IllegalArgumentException> {
            StaffPreviewRenderer.renderFrame(song, 5)
        }
    }

    @Test
    fun renderAllCoversEveryEventAndHonoursLimit() {
        val song = buildStaffSong(
            config(listOf(note("a", 60, 0, 240), note("b", 62, 240, 240), note("c", 64, 480, 240))),
        )
        assertEquals(3, StaffPreviewRenderer.renderAll(song).size)
        assertEquals(2, StaffPreviewRenderer.renderAll(song, maxFrames = 2).size)
    }

    @Test
    fun pixelRunsCoverEveryLitPixel() {
        val song = buildStaffSong(config(listOf(note("a", 60, 0, 480))))
        val frame = StaffPreviewRenderer.renderFrame(song, 0)
        val runs = frame.pixelRuns()
        var lit = 0
        for (run in runs) lit += run.endX - run.startX + 1
        assertEquals(frame.litPixelCount(), lit)
        var previousY = -1
        for (run in runs) {
            assertTrue(run.startX <= run.endX)
            assertTrue(run.y >= previousY)
            previousY = run.y
        }
    }

    @Test
    fun bitmapSupportsEraseAndBoundsChecks() {
        val bitmap = StaffBitmap()
        bitmap.setPixel(3, 9)
        assertTrue(bitmap.pixel(3, 9))
        bitmap.setPixel(3, 9, on = false)
        assertTrue(!bitmap.pixel(3, 9))
        bitmap.setPixel(-1, 0)
        bitmap.setPixel(0, -1)
        bitmap.setPixel(128, 0)
        bitmap.setPixel(0, 64)
        assertTrue(!bitmap.pixel(-1, 0))
        assertEquals(0, bitmap.litPixelCount())
    }
}
