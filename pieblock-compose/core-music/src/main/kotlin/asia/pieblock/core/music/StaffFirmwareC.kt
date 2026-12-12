package asia.pieblock.core.music

/**
 * 把 [StaffSongData] 发射成固件侧 C 数据表（主点阵 + SoA 事件表 + StaffSong）。
 *
 * 代码生成器（`_music` 模板）与主机对拍 fixture 工具共用这一份发射逻辑，保证
 * 模拟器、固件、fixture 三边的数据完全一致。C 结构体定义见
 * `stc32g_sdcc/libraries/boards/inc/StaffRender.h`。
 *
 * 输出必须与 Dart `staff_firmware_c.dart` 逐字节一致（缩进、逗号、换行、十六进制
 * 大小写都不能变），否则固件 golden 对拍会失败。
 */

/** 字形在 C 侧枚举中的顺序必须与 [StaffGlyphId] 一致。 */
const val STAFF_FIRMWARE_GLYPH_COUNT: Int = STAFF_GLYPH_COUNT

/** 事件 flags 布局：bit0-1 临时记号，bit2 谱号，bit3-7 时值编码。 */
fun staffFirmwareFlags(event: StaffEventData): Int =
    (event.accidental and 0x3) or
        ((event.clef and 0x1) shl 2) or
        ((event.noteValue.code and 0x1f) shl 3)

private fun hex(value: Int, width: Int): String =
    "0x" + value.toString(16).uppercase().padStart(width, '0')

private fun rowsTable(name: String, values: List<Int>, perLine: Int = 12): String {
    val buffer = StringBuilder("static const uint16_t $name[] =\n{\n")
    var index = 0
    while (index < values.size) {
        val end = minOf(index + perLine, values.size)
        buffer.append("    ")
        buffer.append(values.subList(index, end).joinToString(", ") { hex(it, 4) })
        if (end < values.size) buffer.append(',')
        buffer.append('\n')
        index = end
    }
    buffer.append("};\n")
    return buffer.toString()
}

private fun u8Table(name: String, values: List<Int>, perLine: Int = 16): String {
    val buffer = StringBuilder("static const uint8_t $name[] =\n{\n")
    var index = 0
    while (index < values.size) {
        val end = minOf(index + perLine, values.size)
        buffer.append("    ")
        buffer.append(values.subList(index, end).joinToString(", ") { hex(it, 2) })
        if (end < values.size) buffer.append(',')
        buffer.append('\n')
        index = end
    }
    buffer.append("};\n")
    return buffer.toString()
}

private fun i8Table(name: String, values: List<Int>, perLine: Int = 16): String {
    val buffer = StringBuilder("static const int8_t $name[] =\n{\n")
    var index = 0
    while (index < values.size) {
        val end = minOf(index + perLine, values.size)
        buffer.append("    ")
        buffer.append(
            values.subList(index, end).joinToString(", ") { value ->
                if (value < 0) "-${hex(-value, 2)}" else hex(value, 2)
            },
        )
        if (end < values.size) buffer.append(',')
        buffer.append('\n')
        index = end
    }
    buffer.append("};\n")
    return buffer.toString()
}

private fun u32Table(name: String, values: List<Int>, perLine: Int = 8): String {
    val buffer = StringBuilder("static const uint32_t $name[] =\n{\n")
    var index = 0
    while (index < values.size) {
        val end = minOf(index + perLine, values.size)
        buffer.append("    ")
        buffer.append(values.subList(index, end).joinToString(", ") { "${it}UL" })
        if (end < values.size) buffer.append(',')
        buffer.append('\n')
        index = end
    }
    buffer.append("};\n")
    return buffer.toString()
}

/**
 * 发射 [song] 的完整 C 数据表。
 *
 * @param prefix 前缀，用于区分多个场景（如 `staff` / `fixtureTwinkle`）。
 * @param includeComment 是否在开头写入生成注释。
 */
fun emitStaffFirmwareTables(
    song: StaffSongData,
    prefix: String,
    includeComment: Boolean = true,
): String {
    val glyphRows = ArrayList<Int>()
    val descriptors = ArrayList<String>()
    for (glyph in staffGlyphList) {
        val height = glyph.height
        val width = glyph.width
        val rowOffset = glyphRows.size
        glyphRows.addAll(glyph.rowBits)
        descriptors.add("    {$width, $height, $rowOffset}")
    }
    val events = song.events
    val count = events.size
    val safeCount = if (count == 0) 1 else count
    val tickDurations = if (events.isEmpty()) listOf(0) else events.map { it.tickDuration }
    val durationsMs = if (events.isEmpty()) listOf(1) else events.map { it.durationMs }
    val pitches = if (events.isEmpty()) listOf(0) else events.map { it.pitch }
    val flags = if (events.isEmpty()) listOf(0) else events.map { staffFirmwareFlags(it) }
    val steps = if (events.isEmpty()) listOf(0) else events.map { it.step }
    val keyStepsTreble = song.keyStepsTreble.ifEmpty { listOf(0) }
    val keyStepsBass = song.keyStepsBass.ifEmpty { listOf(0) }
    val upperPrefix = prefix.uppercase()

    val buffer = StringBuilder()
    if (includeComment) {
        buffer.append("/* ---- 五线谱显示数据（由 Pie-Block 代码生成器自动生成）---- */\n")
    }
    buffer.append("#define ${upperPrefix}_EVENT_COUNT $count\n")
    buffer.append("#define ${upperPrefix}_GLYPH_COUNT $STAFF_FIRMWARE_GLYPH_COUNT\n")
    buffer.append("#define ${upperPrefix}_KEY_COUNT ${song.keyCount}\n")
    buffer.append("#define ${upperPrefix}_EVENT_STORAGE $safeCount\n")
    buffer.append('\n')
    buffer.append(rowsTable("${prefix}GlyphRows", glyphRows))
    buffer.append('\n')
    buffer.append("static const StaffGlyph ${prefix}GlyphDescs[] =\n{\n")
    buffer.append(descriptors.joinToString(",\n"))
    buffer.append("\n};\n")
    buffer.append('\n')
    buffer.append(
        "static const StaffGlyphSet ${prefix}GlyphSet =\n" +
            "    {$STAFF_FIRMWARE_GLYPH_COUNT, ${prefix}GlyphRows, ${prefix}GlyphDescs};\n",
    )
    buffer.append('\n')
    buffer.append(u32Table("${prefix}TickDurations", tickDurations))
    buffer.append('\n')
    buffer.append(u32Table("${prefix}DurationsMs", durationsMs))
    buffer.append('\n')
    buffer.append(u8Table("${prefix}Pitches", pitches))
    buffer.append('\n')
    buffer.append(u8Table("${prefix}Flags", flags))
    buffer.append('\n')
    buffer.append(i8Table("${prefix}Steps", steps))
    buffer.append('\n')
    buffer.append(i8Table("${prefix}KeyStepsTreble", keyStepsTreble))
    buffer.append('\n')
    buffer.append(i8Table("${prefix}KeyStepsBass", keyStepsBass))
    buffer.append('\n')
    buffer.append("static const StaffSong ${prefix}Song =\n")
    buffer.append("{\n")
    buffer.append("    $count,\n")
    buffer.append("    ${song.ticksPerQuarter},\n")
    buffer.append("    ${song.timeNumerator},\n")
    buffer.append("    ${song.timeDenominator},\n")
    buffer.append("    ${song.keyCount},\n")
    buffer.append("    ${if (song.keyIsSharp) 1 else 0},\n")
    buffer.append("    ${prefix}TickDurations,\n")
    buffer.append("    ${prefix}DurationsMs,\n")
    buffer.append("    ${prefix}Pitches,\n")
    buffer.append("    ${prefix}Steps,\n")
    buffer.append("    ${prefix}Flags,\n")
    buffer.append("    ${prefix}KeyStepsTreble,\n")
    buffer.append("    ${prefix}KeyStepsBass,\n")
    buffer.append("    &${prefix}GlyphSet\n")
    buffer.append("};\n")
    return buffer.toString()
}
