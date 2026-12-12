package asia.pieblock.cli

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonNull
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import asia.pieblock.core.model.JsonWriter

/**
 * Dart `jsonEncode` 的紧凑写出器：无缩进、键值之间 `":"`、元素之间 `","`、
 * 非 ASCII 字符原样输出（不做 `\u` 转义）。
 *
 * 为什么不用 core-model 的 [JsonWriter]：那个写出器对齐的是
 * `JsonEncoder.withIndent('  ')`（工程文件格式），validate/propose/describe 的
 * 单行 JSON 需要的是紧凑形态。字符串转义规则与 Dart `_JsonStringifier`
 * 一致：只转义 `"`、`\` 与 < 0x20 的控制字符（`\b` `\f` `\n` `\r` `\t` 用短转义，
 * 其余写成 `\u00XX`，十六进制小写）。
 */
internal object CompactJson {
    fun encode(value: JsonValue): String {
        val builder = StringBuilder()
        write(builder, value)
        return builder.toString()
    }

    private fun write(builder: StringBuilder, value: JsonValue) {
        when (value) {
            JsonNull -> builder.append("null")
            is JsonBoolean -> builder.append(if (value.value) "true" else "false")
            is JsonString -> writeString(builder, value.value)
            is JsonInteger -> builder.append(value.value)
            // Dart `double.toString()` 的 JSON 形态（core-model 已按 Dart 规则实现）。
            is JsonDecimal -> builder.append(JsonWriter.formatDartDouble(value.value))
            is JsonArray -> {
                builder.append('[')
                value.items.forEachIndexed { index, item ->
                    if (index > 0) builder.append(',')
                    write(builder, item)
                }
                builder.append(']')
            }
            is JsonObject -> {
                builder.append('{')
                value.entries().forEachIndexed { index, (key, item) ->
                    if (index > 0) builder.append(',')
                    writeString(builder, key)
                    builder.append(':')
                    write(builder, item)
                }
                builder.append('}')
            }
        }
    }

    private fun writeString(builder: StringBuilder, value: String) {
        builder.append('"')
        for (character in value) {
            when (character) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> if (character < ' ') {
                    builder.append("\\u00")
                    builder.append(character.code.toString(16).padStart(2, '0'))
                } else {
                    builder.append(character)
                }
            }
        }
        builder.append('"')
    }
}
