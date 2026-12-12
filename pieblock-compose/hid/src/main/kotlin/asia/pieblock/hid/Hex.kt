package asia.pieblock.hid

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * HEX 镜像：地址 → 字节值（与 Dart `pieblock_toolchain` 的 `HexImage` 等价）。
 *
 * hid 模块按 `ARCHITECTURE.md` 约定不依赖 `toolchain` 模块，这里内置一份最小
 * 实现；后续接线时可由调用方注入 toolchain 版的校验器（见 `HidFlasher`）。
 */
class HexImage(bytes: Map<Int, Int>) {
    /** 解析结果（保持插入顺序，便于与 Dart 逐项对照）。 */
    val bytes: Map<Int, Int> = LinkedHashMap(bytes)

    val minAddress: Int
        get() = bytes.keys.min()

    val maxAddress: Int
        get() = bytes.keys.max()

    override fun toString(): String = "HexImage(${bytes.size} 字节)"
}

/** HEX 校验结果（Dart `HexValidationResult`）。 */
class HexValidationResult(
    val ok: Boolean,
    val message: String,
    val image: HexImage? = null,
)

/**
 * Intel HEX 解析与应用区布局校验（Dart `IntelHexValidator` 的等价实现）。
 *
 * 逐字对齐 Dart 的错误文案；`validateApplication` 供 `HidFlasher.start()` 的
 * 「校验固件」阶段使用。
 */
object IntelHexValidator {
    const val APPLICATION_BASE = 0xfe0000
    const val VECTOR_BASE = 0xff0000
    const val MAX_ADDRESS = 0xffffff

    /**
     * 校验主控板应用区布局（Dart `validateApplication`）：
     * 有数据、地址落在 0xFE0000–0xFFFFFF、含用户代码区、含向量区、且
     * 0xFF0000 是完整的 LJMP 复位向量（`02 00 00`）。
     */
    fun validateApplication(path: Path): HexValidationResult {
        val parsed = parse(path)
        if (!parsed.ok) return parsed
        val image = parsed.image!!
        if (image.bytes.isEmpty()) {
            return HexValidationResult(false, "HEX 中没有数据")
        }
        if (image.minAddress < APPLICATION_BASE || image.maxAddress > MAX_ADDRESS) {
            return HexValidationResult(
                false,
                "HEX 地址超出主控板应用区：0x${image.minAddress.toString(16)}–0x${image.maxAddress.toString(16)}",
            )
        }
        if (!image.bytes.keys.any { address -> address < VECTOR_BASE }) {
            return HexValidationResult(false, "HEX 缺少 0xFE0000 用户代码区")
        }
        if (!image.bytes.keys.any { address -> address >= VECTOR_BASE }) {
            return HexValidationResult(false, "HEX 缺少 0xFF0000 向量或关键数据区")
        }
        val vector = image.bytes[VECTOR_BASE]
        if (vector == null || vector != 0x02 ||
            !image.bytes.containsKey(VECTOR_BASE + 1) ||
            !image.bytes.containsKey(VECTOR_BASE + 2)
        ) {
            return HexValidationResult(false, "HEX 缺少完整的 0xFF0000 LJMP 复位向量")
        }
        return HexValidationResult(true, "HEX 布局有效，共 ${image.bytes.size} 字节", image)
    }

    /** 解析 Intel HEX 文件（Dart `parse`），支持记录类型 0/1/2/3/4/5。 */
    fun parse(path: Path): HexValidationResult {
        if (!Files.exists(path)) {
            return HexValidationResult(false, "HEX 文件不存在")
        }
        val lines = Files.readAllLines(path, StandardCharsets.UTF_8)
        val image = LinkedHashMap<Int, Int>()
        var upper = 0
        for ((lineIndex, rawLine) in lines.withIndex()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (!line.startsWith(":") || (line.length - 1) % 2 != 0) {
                return HexValidationResult(false, "HEX 第 ${lineIndex + 1} 行格式无效")
            }
            val values = ArrayList<Int>((line.length - 1) / 2)
            var position = 1
            while (position < line.length) {
                val pair = line.substring(position, position + 2)
                val value = pair.toIntOrNull(radix = 16)
                    ?: return HexValidationResult(false, "HEX 第 ${lineIndex + 1} 行包含非法十六进制字符")
                values.add(value)
                position += 2
            }
            if (values.size < 5 || values.size != values[0] + 5) {
                return HexValidationResult(false, "HEX 第 ${lineIndex + 1} 行长度错误")
            }
            val sum = values.fold(0) { accumulator, value -> (accumulator + value) and 0xff }
            if (sum != 0) {
                return HexValidationResult(false, "HEX 第 ${lineIndex + 1} 行校验和错误")
            }
            val count = values[0]
            val address = (values[1] shl 8) or values[2]
            val type = values[3]
            when (type) {
                0 -> for (index in 0 until count) {
                    image[upper + address + index] = values[4 + index]
                }

                2 -> upper = ((values[4] shl 8) or values[5]) shl 4
                4 -> upper = ((values[4] shl 8) or values[5]) shl 16
                1, 3, 5 -> Unit
                else -> return HexValidationResult(
                    false,
                    "HEX 第 ${lineIndex + 1} 行记录类型不受支持",
                )
            }
        }
        return HexValidationResult(true, "HEX 解析成功", HexImage(image))
    }
}
