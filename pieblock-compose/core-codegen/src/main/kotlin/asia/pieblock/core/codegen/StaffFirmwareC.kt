package asia.pieblock.core.codegen

import java.lang.StringBuilder

/**
 * 把 [StaffSongData] 发射成固件侧 C 数据表（主点阵 + SoA 事件表 + StaffSong）。
 *
 * 对齐 Dart `staff_firmware_c.dart`：代码生成器（`CodeGenerator.music`）和主机对拍
 * fixture 工具共用这一份发射逻辑，保证模拟器、固件、fixture 三边的数据完全一致。
 * C 结构体定义见 `stc32g_sdcc/libraries/boards/inc/StaffRender.h`。
 */

/** 字形在 C 侧枚举中的顺序必须与 [StaffGlyphId] 一致。 */
internal const val staffFirmwareGlyphCount: Int = 22

/** 事件 flags 布局：bit0-1 临时记号，bit2 谱号，bit3-7 时值编码。 */
internal fun staffFirmwareFlags(event: StaffEventData): Int =
    (event.accidental and 0x3) or
        ((event.clef and 0x1) shl 2) or
        ((event.noteValue.code and 0x1f) shl 3)

private fun hex(value: Int, width: Int): String =
    "0x" + value.toString(16).uppercase().padStart(width, '0')

private fun StringBuilder.rowsTable(name: String, values: List<Int>, perLine: Int = 12) {
    append("static const uint16_t $name[] =\n{\n")
    var i = 0
    while (i < values.size) {
        val end = minOf(i + perLine, values.size)
        append("    ")
        append(values.subList(i, end).joinToString(", ") { hex(it, 4) })
        if (end < values.size) append(',')
        append('\n')
        i += perLine
    }
    append("};\n")
}

private fun StringBuilder.u8Table(name: String, values: List<Int>, perLine: Int = 16) {
    append("static const uint8_t $name[] =\n{\n")
    var i = 0
    while (i < values.size) {
        val end = minOf(i + perLine, values.size)
        append("    ")
        append(values.subList(i, end).joinToString(", ") { hex(it, 2) })
        if (end < values.size) append(',')
        append('\n')
        i += perLine
    }
    append("};\n")
}

private fun StringBuilder.i8Table(name: String, values: List<Int>, perLine: Int = 16) {
    append("static const int8_t $name[] =\n{\n")
    var i = 0
    while (i < values.size) {
        val end = minOf(i + perLine, values.size)
        append("    ")
        append(
            values.subList(i, end).joinToString(", ") { value ->
                if (value < 0) "-${hex(-value, 2)}" else hex(value, 2)
            },
        )
        if (end < values.size) append(',')
        append('\n')
        i += perLine
    }
    append("};\n")
}

private fun StringBuilder.u32Table(name: String, values: List<Int>, perLine: Int = 8) {
    append("static const uint32_t $name[] =\n{\n")
    var i = 0
    while (i < values.size) {
        val end = minOf(i + perLine, values.size)
        append("    ")
        append(values.subList(i, end).joinToString(", ") { "${it}UL" })
        if (end < values.size) append(',')
        append('\n')
        i += perLine
    }
    append("};\n")
}

/** 发射 [song] 的完整 C 数据表。[prefix] 用于区分多个场景（如 `staff` / `fixtureTwinkle`）。 */
internal fun emitStaffFirmwareTables(
    song: StaffSongData,
    prefix: String,
    includeComment: Boolean = true,
): String {
    val glyphs = staffGlyphList
    val glyphRows = ArrayList<Int>()
    val descriptors = ArrayList<String>()
    for (glyph in glyphs) {
        val height = glyph.height
        val width = glyph.width
        val rowOffset = glyphRows.size
        glyphRows.addAll(glyph.rowBits)
        // 宽度为 0 的字形（理论上不存在）也给出合法描述符。
        descriptors.add("    {$width, $height, $rowOffset}")
    }
    val events = song.events
    val count = events.size
    val safeCount = if (count == 0) 1 else count
    val tickDurations = if (events.isEmpty()) {
        listOf(0)
    } else {
        events.map { it.tickDuration }
    }
    val durationsMs = if (events.isEmpty()) {
        listOf(1)
    } else {
        events.map { it.durationMs }
    }
    val pitches = if (events.isEmpty()) {
        listOf(0)
    } else {
        events.map { it.pitch }
    }
    val flags = if (events.isEmpty()) {
        listOf(0)
    } else {
        events.map { staffFirmwareFlags(it) }
    }
    val steps = if (events.isEmpty()) {
        listOf(0)
    } else {
        events.map { it.step }
    }
    val keyStepsTreble = if (song.keyStepsTreble.isEmpty()) listOf(0) else song.keyStepsTreble
    val keyStepsBass = if (song.keyStepsBass.isEmpty()) listOf(0) else song.keyStepsBass
    val prefixUpper = prefix.uppercase()

    val buffer = StringBuilder()
    if (includeComment) {
        buffer.append("/* ---- 五线谱显示数据（由 Pie-Block 代码生成器自动生成）---- */\n")
    }
    buffer.append("#define ${prefixUpper}_EVENT_COUNT $count\n")
    buffer.append("#define ${prefixUpper}_GLYPH_COUNT $staffFirmwareGlyphCount\n")
    buffer.append("#define ${prefixUpper}_KEY_COUNT ${song.keyCount}\n")
    buffer.append("#define ${prefixUpper}_EVENT_STORAGE $safeCount\n")
    buffer.append('\n')
    buffer.rowsTable("${prefix}GlyphRows", glyphRows)
    buffer.append('\n')
    buffer.append("static const StaffGlyph ${prefix}GlyphDescs[] =\n{\n")
    buffer.append(descriptors.joinToString(",\n"))
    buffer.append("\n};\n")
    buffer.append('\n')
    buffer.append(
        "static const StaffGlyphSet ${prefix}GlyphSet =\n" +
            "    {$staffFirmwareGlyphCount, ${prefix}GlyphRows, ${prefix}GlyphDescs};\n",
    )
    buffer.append('\n')
    buffer.u32Table("${prefix}TickDurations", tickDurations)
    buffer.append('\n')
    buffer.u32Table("${prefix}DurationsMs", durationsMs)
    buffer.append('\n')
    buffer.u8Table("${prefix}Pitches", pitches)
    buffer.append('\n')
    buffer.u8Table("${prefix}Flags", flags)
    buffer.append('\n')
    buffer.i8Table("${prefix}Steps", steps)
    buffer.append('\n')
    buffer.i8Table("${prefix}KeyStepsTreble", keyStepsTreble)
    buffer.append('\n')
    buffer.i8Table("${prefix}KeyStepsBass", keyStepsBass)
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
