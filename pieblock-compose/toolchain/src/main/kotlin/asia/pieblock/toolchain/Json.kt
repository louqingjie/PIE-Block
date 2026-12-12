package asia.pieblock.toolchain

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * 极简 JSON 解析/序列化（模块内部使用）。
 *
 * `toolchain` 模块按《ARCHITECTURE.md》的约定不引入第三方依赖，也不由本模块维护
 * `build.gradle.kts`，因此这里实现最小可用的 JSON 支持：解析 `build_manifest.json`、
 * `bundle_manifest.json`、`artifact.json` 与测试 golden 快照，并生成与 Dart
 * `JsonEncoder.withIndent('  ')` 等价的产物元数据。
 *
 * 值模型：`Map<String, Any?>`（插入顺序）、`List<Any?>`、`String`、整数 `Long`、
 * 浮点 `Double`、`Boolean`、`null`。
 */
internal object Json {
    fun parse(text: String): Any? = Parser(text).parseDocument()

    fun parseFile(path: String): Any? =
        parse(String(Files.readAllBytes(Path.of(path)), StandardCharsets.UTF_8))

    /** 序列化为紧凑或缩进两格（pretty）的 JSON 文本。 */
    fun stringify(value: Any?, pretty: Boolean = true): String {
        val builder = StringBuilder()
        val indent = if (pretty) 2 else 0
        writeValue(builder, value, indent, 0)
        return builder.toString()
    }

    private fun writeValue(builder: StringBuilder, value: Any?, indent: Int, depth: Int) {
        when (value) {
            null -> builder.append("null")
            is Boolean -> builder.append(if (value) "true" else "false")
            is String -> writeString(builder, value)
            is Byte, is Short, is Int, is Long -> builder.append((value as Number).toLong().toString())
            is Float, is Double -> {
                val number = (value as Number).toDouble()
                if (number.isNaN() || number.isInfinite()) {
                    throw IllegalArgumentException("JSON 不支持非有限浮点数：$number")
                }
                if (number == number.toLong().toDouble()) {
                    builder.append(number.toLong().toString()).append(".0")
                } else {
                    builder.append(number.toString())
                }
            }
            is Map<*, *> -> writeObject(builder, value, indent, depth)
            is Iterable<*> -> writeArray(builder, value, indent, depth)
            is Array<*> -> writeArray(builder, value.toList(), indent, depth)
            else -> throw IllegalArgumentException("JSON 无法序列化类型：${value::class.java.name}")
        }
    }

    private fun writeObject(builder: StringBuilder, value: Map<*, *>, indent: Int, depth: Int) {
        if (value.isEmpty()) {
            builder.append("{}")
            return
        }
        builder.append('{')
        var first = true
        for ((key, item) in value.entries) {
            if (!first) builder.append(',')
            first = false
            if (indent > 0) {
                builder.append('\n')
                repeat((depth + 1) * indent) { builder.append(' ') }
            }
            writeString(builder, key as? String ?: key.toString())
            builder.append(':')
            if (indent > 0) builder.append(' ')
            writeValue(builder, item, indent, depth + 1)
        }
        if (indent > 0) {
            builder.append('\n')
            repeat(depth * indent) { builder.append(' ') }
        }
        builder.append('}')
    }

    private fun writeArray(builder: StringBuilder, value: Iterable<*>, indent: Int, depth: Int) {
        val items = value.toList()
        if (items.isEmpty()) {
            builder.append("[]")
            return
        }
        builder.append('[')
        var first = true
        for (item in items) {
            if (!first) builder.append(',')
            first = false
            if (indent > 0) {
                builder.append('\n')
                repeat((depth + 1) * indent) { builder.append(' ') }
            }
            writeValue(builder, item, indent, depth + 1)
        }
        if (indent > 0) {
            builder.append('\n')
            repeat(depth * indent) { builder.append(' ') }
        }
        builder.append(']')
    }

    private fun writeString(builder: StringBuilder, text: String) {
        builder.append('"')
        for (character in text) {
            when (character) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> {
                    if (character.code < 0x20) {
                        builder.append("\\u").append(String.format("%04x", character.code))
                    } else {
                        builder.append(character)
                    }
                }
            }
        }
        builder.append('"')
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun parseDocument(): Any? {
            val value = parseValue()
            skipWhitespace()
            if (index != text.length) {
                throw error("JSON 文档末尾存在多余内容")
            }
            return value
        }

        private fun error(message: String): IllegalArgumentException =
            IllegalArgumentException("$message（位置 $index）")

        private fun skipWhitespace() {
            while (index < text.length) {
                when (text[index]) {
                    ' ', '\t', '\n', '\r' -> index++
                    else -> return
                }
            }
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (index >= text.length) throw error("JSON 意外结束")
            return when (val character = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> {
                    expectLiteral("true"); true
                }
                'f' -> {
                    expectLiteral("false"); false
                }
                'n' -> {
                    expectLiteral("null"); null
                }
                else -> {
                    if (character == '-' || character in '0'..'9') parseNumber() else throw error("JSON 非法字符 '$character'")
                }
            }
        }

        private fun expectLiteral(literal: String) {
            if (!text.startsWith(literal, index)) throw error("JSON 非法字面量，应为 $literal")
            index += literal.length
        }

        private fun parseObject(): Map<String, Any?> {
            index++ // '{'
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                if (index >= text.length || text[index] != '"') throw error("JSON 对象键必须是字符串")
                val key = parseString()
                skipWhitespace()
                if (index >= text.length || text[index] != ':') throw error("JSON 对象键后缺少 ':'")
                index++
                result[key] = parseValue()
                skipWhitespace()
                if (index >= text.length) throw error("JSON 对象意外结束")
                when (text[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return result
                    }
                    else -> throw error("JSON 对象成员后缺少 ',' 或 '}'")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            index++ // '['
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (index < text.length && text[index] == ']') {
                index++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (index >= text.length) throw error("JSON 数组意外结束")
                when (text[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return result
                    }
                    else -> throw error("JSON 数组元素后缺少 ',' 或 ']'")
                }
            }
        }

        private fun parseString(): String {
            index++ // '"'
            val builder = StringBuilder()
            while (index < text.length) {
                when (val character = text[index]) {
                    '"' -> {
                        index++
                        return builder.toString()
                    }
                    '\\' -> {
                        index++
                        if (index >= text.length) throw error("JSON 转义序列意外结束")
                        when (val escape = text[index]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 >= text.length) throw error("JSON \\u 转义缺少十六进制位")
                                val digits = text.substring(index + 1, index + 5)
                                val code = digits.toIntOrNull(16) ?: throw error("JSON \\u 转义非法")
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> throw error("JSON 非法转义 '\\\\$escape'")
                        }
                        index++
                    }
                    else -> {
                        if (character.code < 0x20) throw error("JSON 字符串包含控制字符")
                        builder.append(character)
                        index++
                    }
                }
            }
            throw error("JSON 字符串未闭合")
        }

        private fun parseNumber(): Any {
            val start = index
            if (index < text.length && text[index] == '-') index++
            while (index < text.length && text[index] in '0'..'9') index++
            var floating = false
            if (index < text.length && text[index] == '.') {
                floating = true
                index++
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                floating = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index] in '0'..'9') index++
            }
            val token = text.substring(start, index)
            if (token.isEmpty() || token == "-") throw error("JSON 非法数字")
            if (floating) return token.toDoubleOrNull() ?: throw error("JSON 非法数字 '$token'")
            return token.toLongOrNull() ?: token.toDoubleOrNull() ?: throw error("JSON 非法数字 '$token'")
        }
    }
}

internal fun Any?.jsonObject(context: String): Map<String, Any?> {
    val map = this as? Map<*, *>
        ?: throw IllegalArgumentException("$context 不是 JSON 对象")
    @Suppress("UNCHECKED_CAST")
    return map as Map<String, Any?>
}

internal fun Any?.jsonList(context: String): List<Any?> =
    this as? List<*>
        ?: throw IllegalArgumentException("$context 不是 JSON 数组")

internal fun Map<String, Any?>.requiredString(key: String, context: String): String =
    this[key] as? String ?: throw IllegalArgumentException("$context 缺少字符串字段 $key")

internal fun Map<String, Any?>.optionalString(key: String): String? = this[key] as? String

internal fun Map<String, Any?>.requiredLong(key: String, context: String): Long =
    (this[key] as? Number)?.toLong() ?: throw IllegalArgumentException("$context 缺少整数字段 $key")

internal fun Map<String, Any?>.optionalLong(key: String): Long? = (this[key] as? Number)?.toLong()

internal fun Map<String, Any?>.requiredObject(key: String, context: String): Map<String, Any?> =
    this[key].jsonObject("$context 字段 $key")

internal fun Map<String, Any?>.optionalObject(key: String): Map<String, Any?>? =
    this[key]?.jsonObject("字段 $key")

internal fun Map<String, Any?>.requiredList(key: String, context: String): List<Any?> =
    this[key].jsonList("$context 字段 $key")
