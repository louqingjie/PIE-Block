package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 五线谱字形表测试：枚举顺序/尺寸/位掩码必须与 Dart `staff_glyphs.dart` 和
 * C 侧 `StaffRender.h` 一致。
 */
class StaffGlyphsTest {
    @Test
    fun glyphListOrderMatchesFirmwareEnum() {
        assertEquals(22, staffGlyphList.size)
        assertEquals(22, STAFF_GLYPH_COUNT)
        assertEquals(22, STAFF_FIRMWARE_GLYPH_COUNT)
        val expectedOrder = listOf(
            "trebleClef",
            "bassClef",
            "sharp",
            "flat",
            "natural",
            "noteHeadFilled",
            "noteHeadHollow",
            "restWhole",
            "restHalf",
            "restQuarter",
            "restEighth",
            "restSixteenth",
            "digit0",
            "digit1",
            "digit2",
            "digit3",
            "digit4",
            "digit5",
            "digit6",
            "digit7",
            "digit8",
            "digit9",
        )
        assertEquals(expectedOrder, StaffGlyphId.entries.map { it.name })
        for (id in StaffGlyphId.entries) {
            assertEquals(staffGlyphList[id.ordinal], staffGlyph(id), "${id.name} 编号访问")
            assertEquals(staffGlyphById(id), staffGlyph(id))
        }
    }

    @Test
    fun glyphShapesMatchDart() {
        assertEquals(13, trebleClefGlyph.width)
        assertEquals(27, trebleClefGlyph.height)
        assertEquals(12, bassClefGlyph.width)
        assertEquals(12, bassClefGlyph.height)
        assertEquals(5, sharpGlyph.width)
        assertEquals(7, sharpGlyph.height)
        assertEquals(4, flatGlyph.width)
        assertEquals(7, flatGlyph.height)
        assertEquals(3, naturalGlyph.width)
        assertEquals(".##.", noteHeadFilled.rows.first())
        assertEquals(".##.", noteHeadHollow.rows.first())
        assertEquals(5, restWholeGlyph.width)
        assertEquals(2, restWholeGlyph.height)
        assertEquals(2, restEighthGlyph.width)
        assertEquals(7, digitGlyphs.getValue("0").width)
        assertEquals(8, digitGlyphs.getValue("9").height)
    }

    @Test
    fun glyphsOnlyContainValidRasterCharacters() {
        for (glyph in staffGlyphList) {
            assertTrue(glyph.width <= 16, "行宽不得超过 uint16_t 掩码上限")
            assertTrue(glyph.height > 0)
            for (row in glyph.rows) {
                assertEquals(glyph.width, row.length, "每一行宽度必须一致")
                assertTrue(row.all { it == '#' || it == '.' }, "只允许 # 和 .")
            }
        }
    }

    @Test
    fun rowBitsFollowLeftToRightBitOrder() {
        // sharp 第一行 ".#.#." → bit1 | bit3 = 0x0A
        assertEquals(listOf(0x0A, 0x0A, 0x1F, 0x0A, 0x1F, 0x0A, 0x0A), sharpGlyph.rowBits)
        // 实心符头 ".##.", "####", ".##." → 0x0006, 0x000F, 0x0006
        assertEquals(listOf(0x6, 0xF, 0x6), noteHeadFilled.rowBits)
        // 降号 "#..." 行 → bit0
        assertEquals(0x1, flatGlyph.rowBits.first())
        // 位掩码可逆：逐个重建行字符串。
        for (glyph in staffGlyphList) {
            val bits = glyph.rowBits
            for (row in glyph.rows.indices) {
                val rebuilt = CharArray(glyph.width) { col ->
                    if ((bits[row] shr col) and 1 == 1) '#' else '.'
                }
                assertEquals(glyph.rows[row], String(rebuilt))
            }
        }
    }

    @Test
    fun pixelLookupMatchesRows() {
        for (glyph in staffGlyphList) {
            for (row in -1..glyph.height) {
                for (col in -1..glyph.width) {
                    val expected = row in glyph.rows.indices &&
                        col in glyph.rows[row].indices &&
                        glyph.rows[row][col] == '#'
                    assertEquals(expected, glyph.isPixelSet(row, col))
                }
            }
        }
        val custom = StaffGlyph.of(".#", "#.")
        assertEquals(2, custom.width)
        assertEquals(2, custom.height)
    }
}
