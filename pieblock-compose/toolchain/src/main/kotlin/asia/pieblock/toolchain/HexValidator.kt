package asia.pieblock.toolchain

import java.io.File
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** 解析后的 HEX 字节镜像：地址 → 字节。地址用 `Long` 避免 32 位扩展地址溢出。 */
class HexImage(val bytes: Map<Long, Int>) {
    fun minAddress(): Long = bytes.keys.minOrNull()
        ?: throw IllegalStateException("HEX 镜像为空，没有最小地址")

    fun maxAddress(): Long = bytes.keys.maxOrNull()
        ?: throw IllegalStateException("HEX 镜像为空，没有最大地址")
}

/** HEX 校验结果；`ok=true` 时携带解析出的镜像。 */
data class HexValidationResult(
    val ok: Boolean,
    val message: String,
    val image: HexImage? = null,
)

/**
 * Intel HEX 解析与主控板应用区 / SDCC C251 链接布局校验。
 *
 * 文案逐字对齐 Dart `packages/pieblock_toolchain/lib/src/hex_validator.dart`，
 * golden 向量见 `tui/parity/golden/m2/m2.json` 的 `hexParse/hexValidate/mapValidate`。
 */
object IntelHexValidator {
    /** 主控板应用区起始（0xFE0000）。 */
    const val APPLICATION_BASE: Long = 0xFE0000
    const val VECTOR_BASE: Long = 0xFF0000
    const val VECTOR_LIMIT: Long = 0xFF1000
    const val XRAM_BASE: Long = 0x010000
    const val XRAM_LIMIT: Long = 0x012000
    const val IRAM_LIMIT: Long = 0x1000

    private val AREA_PATTERN = Regex(
        "^\\s*(HOME|GSINIT|GSFINAL|CSEG|CONST|XINIT|XISEG|DSEG|SSEG|PSEG|XSEG)\\s+" +
            "([0-9A-Fa-f]{8})\\s+([0-9A-Fa-f]{8})\\s+=",
        RegexOption.MULTILINE,
    )

    private val APPLICATION_SYMBOLS = listOf(
        "__sdcc_mcs251_reset_trampoline",
        "__sdcc_gsinit_startup",
        "_Default_Isr",
    )

    /** 读取并校验主控板应用区布局。 */
    fun validateApplication(path: String): HexValidationResult {
        val parsed = parse(path)
        if (!parsed.ok) return parsed
        val image = parsed.image ?: return failure("HEX 中没有数据")
        if (image.bytes.isEmpty()) return failure("HEX 中没有数据")
        val minimum = image.minAddress()
        val maximum = image.maxAddress()
        if (minimum < APPLICATION_BASE || maximum > 0xFF_FFFF) {
            return failure(
                "HEX 地址超出主控板应用区：0x${minimum.toString(16)}–0x${maximum.toString(16)}",
            )
        }
        if (image.bytes.keys.none { it < VECTOR_BASE }) {
            return failure("HEX 缺少 0xFE0000 用户代码区")
        }
        if (image.bytes.keys.none { it >= VECTOR_BASE }) {
            return failure("HEX 缺少 0xFF0000 向量或关键数据区")
        }
        if (image.bytes[VECTOR_BASE] != 0x02 ||
            !image.bytes.containsKey(VECTOR_BASE + 1) ||
            !image.bytes.containsKey(VECTOR_BASE + 2)
        ) {
            return failure("HEX 缺少完整的 0xFF0000 LJMP 复位向量")
        }
        return HexValidationResult(
            ok = true,
            message = "HEX 布局有效，共 ${image.bytes.size} 字节",
            image = image,
        )
    }

    /** 解析 HEX 文本（不校验应用区布局）。 */
    fun parse(path: String): HexValidationResult {
        val file = File(path)
        if (!file.isFile) return failure("HEX 文件不存在")
        val text = decodeLenient(file.readBytes())
        val image = HashMap<Long, Int>()
        var upper = 0L
        val lines = text.split('\n')
        for ((lineIndex, rawLine) in lines.withIndex()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (!line.startsWith(':') || (line.length - 1) % 2 != 0) {
                return failure("HEX 第 ${lineIndex + 1} 行格式无效")
            }
            val values = ArrayList<Int>()
            var invalidHex = false
            var position = 1
            while (position < line.length) {
                val value = line.substring(position, position + 2).toIntOrNull(16)
                if (value == null) {
                    invalidHex = true
                    break
                }
                values.add(value)
                position += 2
            }
            if (invalidHex) return failure("HEX 第 ${lineIndex + 1} 行包含非法十六进制字符")
            if (values.size < 5 || values.size != values[0] + 5) {
                return failure("HEX 第 ${lineIndex + 1} 行长度错误")
            }
            if (values.fold(0) { sum, value -> (sum + value) and 0xFF } != 0) {
                return failure("HEX 第 ${lineIndex + 1} 行校验和错误")
            }
            val count = values[0]
            val address = ((values[1] shl 8) or values[2]).toLong()
            when (val recordType = values[3]) {
                0 -> {
                    for (index in 0 until count) {
                        image[upper + address + index] = values[4 + index]
                    }
                }
                2, 4 -> {
                    // 与 Dart 版一致，扩展地址记录应带 2 字节段/线性地址；记录被截断时
                    // 按长度错误处理（Dart 会抛 RangeError，这里归为同一行格式错误）。
                    if (values.size < 6) return failure("HEX 第 ${lineIndex + 1} 行长度错误")
                    val extended = ((values[4] shl 8) or values[5]).toLong()
                    upper = if (recordType == 2) extended shl 4 else extended shl 16
                }
                1, 3, 5 -> Unit // EOF / 起始地址记录：只校验格式与校验和
                else -> return failure("HEX 第 ${lineIndex + 1} 行记录类型不受支持")
            }
        }
        return HexValidationResult(ok = true, message = "HEX 解析成功", image = HexImage(image))
    }

    /** 校验 SDCC C251 后端产出的 HEX/MAP 链接布局（替代旧 `check_layout.py`）。 */
    fun validateSdccLayout(hexPath: String, mapPath: String): HexValidationResult {
        val parsed = validateApplication(hexPath)
        if (!parsed.ok) return parsed
        val image = parsed.image ?: return failure("HEX 中没有数据")
        for (address in VECTOR_BASE until VECTOR_BASE + 3) {
            if (!image.bytes.containsKey(address)) return failure("复位向量 0xFF0000 不完整")
        }
        val first = image.bytes[VECTOR_BASE]
        if (first != 0x02) {
            val value = first ?: 0
            return failure("复位向量首字节为 0x${value.toString(16).padStart(2, '0')}，应为 LJMP 0x02")
        }
        if (image.bytes.keys.any { it >= VECTOR_LIMIT }) {
            return failure("向量区数据越过 0xFF1000")
        }

        val mapFile = File(mapPath)
        if (!mapFile.isFile) return failure("缺少 SDCC MAP 文件")
        // 宽松解码：Windows 链接器按 ANSI 代码页写 "Files Linked" 段，中文用户名会
        // 产生 GBK 字节，严格 UTF-8 会直接抛异常。
        val mapText = readToolOutputText(mapPath)
        for (match in AREA_PATTERN.findAll(mapText)) {
            val name = match.groupValues[1]
            val start = match.groupValues[2].toLongOrNull(16) ?: continue
            val length = match.groupValues[3].toLongOrNull(16) ?: continue
            val end = start + length
            val error: String? = when {
                name == "HOME" -> {
                    if (start != VECTOR_BASE || end > VECTOR_LIMIT) "HOME 超出向量区" else null
                }
                name in setOf("GSINIT", "GSFINAL", "CSEG", "CONST", "XINIT") -> {
                    if (length > 0 &&
                        !(start >= APPLICATION_BASE && start < VECTOR_BASE && end <= VECTOR_BASE)
                    ) {
                        "$name 超出用户程序区"
                    } else {
                        null
                    }
                }
                name in setOf("XSEG", "XISEG") -> {
                    if (length > 0 && !(start >= XRAM_BASE && end <= XRAM_LIMIT)) {
                        "$name 超出 STC32G XRAM"
                    } else {
                        null
                    }
                }
                else -> {
                    if (length > 0 && !(start >= 0 && end <= IRAM_LIMIT)) {
                        "$name 超出 STC32G EDATA"
                    } else {
                        null
                    }
                }
            }
            if (error != null) {
                return failure("$error：0x${start.toString(16).padStart(8, '0')}–0x${end.toString(16).padStart(8, '0')}")
            }
        }
        for (symbol in APPLICATION_SYMBOLS) {
            if (!mapText.contains(symbol)) return failure("MAP 缺少启动或向量符号：$symbol")
        }
        return HexValidationResult(
            ok = true,
            message = "SDCC HEX/MAP 布局校验通过，共 ${image.bytes.size} 字节",
            image = image,
        )
    }

    private fun failure(message: String): HexValidationResult =
        HexValidationResult(ok = false, message = message, image = null)

    private fun decodeLenient(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    }
}
