package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Staff firmware C 数据表发射测试：与 Dart `emitStaffFirmwareTables` 输出逐字节一致。
 *
 * 这份文本会被拼进音乐工程的 `main.c`（SDCC 构建），同一条字节序列也供主机对拍
 * fixture 使用，所以缩进/逗号/换行/十六进制大小写都必须完全一致。
 */
class StaffFirmwareCTest {
    private fun tinyConfig() = MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
            MusicNote(id = "b", pitch = 62, startTick = 1440, durationTicks = 480),
        ),
        keySignatureFifths = -2,
    )

    @Test
    fun emittedTablesMatchDartByteForByte() {
        val tinySong = buildStaffSong(tinyConfig())
        assertEquals(
            DartMusicReference.firmwareC("tiny"),
            emitStaffFirmwareTables(tinySong, prefix = "staff"),
            "tiny 场景（含休止、降号调）的 C 表应与 Dart 逐字节一致",
        )
        val restsSong = buildStaffSong(musicReferenceConfigs().getValue("rests"))
        assertEquals(
            DartMusicReference.firmwareC("rests"),
            emitStaffFirmwareTables(restsSong, prefix = "fixtureTwinkle"),
            "rests 场景（前缀不同）的 C 表应与 Dart 逐字节一致",
        )
        assertEquals(
            DartMusicReference.firmwareC("empty"),
            emitStaffFirmwareTables(buildStaffSong(MusicConfig()), prefix = "staff"),
            "空工程的哨兵表应与 Dart 逐字节一致",
        )
    }

    @Test
    fun commentCanBeDisabled() {
        val withComment = emitStaffFirmwareTables(buildStaffSong(twinkleConfig()), prefix = "staff")
        val withoutComment = emitStaffFirmwareTables(
            buildStaffSong(twinkleConfig()),
            prefix = "staff",
            includeComment = false,
        )
        assertTrue(withComment.startsWith("/* ---- 五线谱显示数据"))
        assertFalse(withoutComment.startsWith("/*"))
        assertTrue(withoutComment.startsWith("#define STAFF_EVENT_COUNT 14\n"))
        assertEquals(
            withComment.substringAfter('\n'),
            withoutComment,
            "关闭注释只应影响首行",
        )
    }

    @Test
    fun twinkleTablesHaveExpectedSections() {
        val tables = emitStaffFirmwareTables(buildStaffSong(twinkleConfig()), prefix = "staff")
        assertTrue(tables.contains("#define STAFF_EVENT_COUNT 14"))
        assertTrue(tables.contains("#define STAFF_GLYPH_COUNT 22"))
        assertTrue(tables.contains("#define STAFF_KEY_COUNT 0"))
        assertTrue(tables.contains("#define STAFF_EVENT_STORAGE 14"))
        assertTrue(tables.contains("static const uint16_t staffGlyphRows[] ="))
        assertTrue(tables.contains("static const StaffGlyph staffGlyphDescs[] ="))
        assertTrue(tables.contains("static const StaffGlyphSet staffGlyphSet ="))
        assertTrue(tables.contains("static const uint32_t staffTickDurations[] ="))
        assertTrue(tables.contains("static const uint32_t staffDurationsMs[] ="))
        assertTrue(tables.contains("static const uint8_t staffPitches[] ="))
        assertTrue(tables.contains("static const uint8_t staffFlags[] ="))
        assertTrue(tables.contains("static const int8_t staffSteps[] ="))
        assertTrue(tables.contains("static const int8_t staffKeyStepsTreble[] ="))
        assertTrue(tables.contains("static const int8_t staffKeyStepsBass[] ="))
        assertTrue(tables.contains("static const StaffSong staffSong ="))
        assertTrue(tables.contains("    &staffGlyphSet\n"))
    }

    @Test
    fun flagsPackAccidentalClefAndNoteValue() {
        val event = StaffEventData(
            tickDuration = 480,
            durationMs = 500,
            pitch = 60,
            step = 0,
            clef = 1,
            accidental = 2,
            noteValue = StaffNoteValue(8, 1, 6),
        )
        assertEquals(2 or (1 shl 2) or (6 shl 3), staffFirmwareFlags(event))
        // 边界：全音符、高音谱号、无临时记号
        assertEquals(0 shl 3, staffFirmwareFlags(event.copy(accidental = 0, clef = 0, noteValue = StaffNoteValue(1, 0, 0))))
        // 最大编码值不越界 uint8
        assertTrue(staffFirmwareFlags(event.copy(accidental = 3, clef = 1, noteValue = StaffNoteValue(16, 0, 7))) < 256)
    }

    @Test
    fun negativeKeyStepsEmitsSignedHexLiterals() {
        val tables = emitStaffFirmwareTables(
            buildStaffSong(twinkleConfig(fifths = -7)),
            prefix = "staff",
        )
        // 低音谱号降号调最后一个调号位置是 -1（G♭ 大调的 C♭），必须写成 "-0x01"。
        assertTrue(tables.contains("-0x01"), "负步数应写成 -0x01 形式")
        assertTrue(tables.contains("#define STAFF_KEY_COUNT 7"))
    }

    @Test
    fun emptyProjectEmitsSentinelRows() {
        val tables = emitStaffFirmwareTables(buildStaffSong(MusicConfig()), prefix = "staff")
        assertTrue(tables.contains("#define STAFF_EVENT_COUNT 0"))
        assertTrue(tables.contains("#define STAFF_EVENT_STORAGE 1"))
        assertTrue(tables.contains("static const uint32_t staffTickDurations[] =\n{\n    0UL\n};\n"))
        assertTrue(tables.contains("static const uint32_t staffDurationsMs[] =\n{\n    1UL\n};\n"))
    }

    @Test
    fun glyphRowCountAndDescriptorsAreConsistent() {
        val tables = emitStaffFirmwareTables(buildStaffSong(twinkleConfig()), prefix = "staff")
        val rowCount = Regex("0x[0-9A-F]{4}").findAll(
            tables.substringAfter("staffGlyphRows[] =\n{\n").substringBefore("};"),
        ).count()
        val expectedRows = staffGlyphList.sumOf { it.height }
        assertEquals(expectedRows, rowCount, "字形行数应等于所有字形高度之和")
        val descriptors = Regex("    \\{\\d+, \\d+, \\d+\\}")
            .findAll(tables.substringAfter("staffGlyphDescs[] =\n{\n").substringBefore("};"))
            .count()
        assertEquals(22, descriptors, "应有 22 个字形描述符")
    }
}
