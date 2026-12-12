package asia.pieblock.core.model

/**
 * 确定性 JSON 值模型、解析器与写出器。
 *
 * 为什么要自己实现，而不是用 kotlinx-serialization 的树模型：`ProjectDocument.toJson()`
 * 必须与 Dart `JsonEncoder.withIndent('  ')` 逐字节一致（键顺序、`": "` 分隔、空容器写成
 * `[]`/`{}`、`null` 原样写出、数字形态保留整型/浮点、字符串转义规则）。用例来自
 * `golden/projects.json`：其中 `migratedFormat23Json` 是 Dart 侧输出的原文。
 *
 * 解析语义也与 `dart:convert` 对齐：整数字面量解析为 [JsonInteger]，带小数点或指数的
 * 字面量解析为 [JsonDecimal]（因为 Dart `num` 区分 `int` 与 `double`，写回时形态不同）。
 */
sealed interface JsonValue

/** JSON `null`。 */
data object JsonNull : JsonValue

/** JSON 布尔值。 */
data class JsonBoolean(val value: Boolean) : JsonValue

/** JSON 字符串。 */
data class JsonString(val value: String) : JsonValue

/** JSON 整数（对应 Dart `int`）。 */
data class JsonInteger(val value: Long) : JsonValue

/** JSON 浮点数（对应 Dart `double`；整数值也写成 `5.0` 形态）。 */
data class JsonDecimal(val value: Double) : JsonValue

/** JSON 数组。 */
data class JsonArray(val items: List<JsonValue>) : JsonValue

/**
 * JSON 对象；保留键的插入顺序（写出顺序即插入顺序，与 Dart `Map` 一致）。
 *
 * 通过 [builder] 构造，或由 [JsonParser] 解析得到。相等性按键值集合比较（忽略顺序），
 * 便于测试里做语义断言。
 */
class JsonObject internal constructor(
    private val entries: LinkedHashMap<String, JsonValue>,
) : JsonValue {
    val size: Int get() = entries.size

    fun isEmpty(): Boolean = entries.isEmpty()

    operator fun get(key: String): JsonValue? = entries[key]

    fun containsKey(key: String): Boolean = entries.containsKey(key)

    /** 键顺序（插入顺序）。 */
    fun keys(): List<String> = entries.keys.toList()

    /** 键值对（插入顺序）。 */
    fun entries(): List<Pair<String, JsonValue>> = entries.map { it.key to it.value }

    override fun equals(other: Any?): Boolean = other is JsonObject && entries == other.entries

    override fun hashCode(): Int = entries.hashCode()

    override fun toString(): String = JsonWriter.write(this)

    companion object {
        val EMPTY: JsonObject = JsonObject(LinkedHashMap())

        fun builder(): JsonObjectBuilder = JsonObjectBuilder()
    }
}

/**
 * [JsonObject] 的构造器；`put` 系列默认把 `null` 写成 JSON `null`（对齐 Dart 直接写
 * `'key': null` 的 map 字面量），需要在 `null` 时整键省略时用 [putIfNotNull]。
 */
class JsonObjectBuilder internal constructor() {
    private val entries = LinkedHashMap<String, JsonValue>()

    fun put(key: String, value: JsonValue) {
        entries[key] = value
    }

    fun put(key: String, value: String?) {
        entries[key] = value?.let(::JsonString) ?: JsonNull
    }

    fun put(key: String, value: Boolean?) {
        entries[key] = value?.let(::JsonBoolean) ?: JsonNull
    }

    fun put(key: String, value: Long?) {
        entries[key] = value?.let(::JsonInteger) ?: JsonNull
    }

    fun put(key: String, value: Int?) {
        entries[key] = value?.let { JsonInteger(it.toLong()) } ?: JsonNull
    }

    /** 写入实现了 [WireEnum] 的枚举（`null` 写成 JSON `null`）。 */
    fun put(key: String, value: WireEnum?) {
        entries[key] = value?.let { JsonString(it.wireName) } ?: JsonNull
    }

    /** 仅在非 `null` 时写入（Dart `if (value != null) 'key': value`）。 */
    fun putIfNotNull(key: String, value: JsonValue?) {
        if (value != null) entries[key] = value
    }

    /** 写入可空的 [JsonValue]：`null` 写成 JSON `null`（Dart `'key': nullableValue`）。 */
    fun putNullable(key: String, value: JsonValue?) {
        entries[key] = value ?: JsonNull
    }

    fun putIfNotNull(key: String, value: String?) {
        if (value != null) entries[key] = JsonString(value)
    }

    /** 仅在 [condition] 为真时写入。 */
    fun putIf(condition: Boolean, key: String, value: JsonValue) {
        if (condition) entries[key] = value
    }

    fun putObject(key: String, build: JsonObjectBuilder.() -> Unit) {
        entries[key] = jsonObject(build)
    }

    fun putArray(key: String, items: List<JsonValue>) {
        entries[key] = JsonArray(items)
    }

    fun build(): JsonObject = JsonObject(LinkedHashMap(entries))
}

/** Dart `{'k': v, ...}` 字面量风格的构造器。 */
fun jsonObject(build: JsonObjectBuilder.() -> Unit): JsonObject = JsonObjectBuilder().apply(build).build()

fun jsonArray(vararg items: JsonValue): JsonArray = JsonArray(items.toList())

/** 字符串稳定名的枚举；存档里的值就是 [wireName]（Dart `enum.name`）。 */
interface WireEnum {
    val wireName: String
}

/** 按 Dart `enumValue(values, raw, fallback)` 语义解析枚举（未知值回退）。 */
fun <T : WireEnum> wireEnumOr(raw: JsonValue?, values: List<T>, fallback: T): T =
    wireEnumOrNull(raw, values) ?: fallback

/** 按 Dart `nullableEnumValue(values, raw)` 语义解析枚举（未知值返回 `null`）。 */
fun <T : WireEnum> wireEnumOrNull(raw: JsonValue?, values: List<T>): T? {
    val text = raw.asStringOrNull() ?: return null
    return values.firstOrNull { it.wireName == text }
}

// ---------------------------------------------------------------------------
// 读取辅助：对齐 Dart 对存档字段的宽容解析（`(num?)?.toInt()`、`?.toString()` 等）。
// ---------------------------------------------------------------------------

fun JsonValue?.asObjectOrNull(): JsonObject? = this as? JsonObject

fun JsonValue?.asArrayOrNull(): JsonArray? = this as? JsonArray

fun JsonValue?.asStringOrNull(): String? = (this as? JsonString)?.value

fun JsonValue?.asBooleanOrNull(): Boolean? = (this as? JsonBoolean)?.value

/** Dart `(value as num?)?.toInt()`：整数原样，浮点向零截断，其它类型为 `null`。 */
fun JsonValue?.asIntOrNull(): Int? = when (this) {
    is JsonInteger -> value.toInt()
    is JsonDecimal -> if (value.isFinite()) value.toInt() else null
    else -> null
}

/** Dart `(value as num?)?.toInt()` 的 `Long` 版本（解析阶段保留更大范围）。 */
fun JsonValue?.asLongOrNull(): Long? = when (this) {
    is JsonInteger -> value
    is JsonDecimal -> if (value.isFinite()) value.toLong() else null
    else -> null
}

/** Dart `value?.toString()`：接收者为 `null` 时返回 `null`，JSON `null` 时为 `"null"`。 */
fun JsonValue?.dartToString(): String? = when (this) {
    null -> null
    JsonNull -> "null"
    is JsonBoolean -> if (value) "true" else "false"
    is JsonString -> value
    is JsonInteger -> value.toString()
    is JsonDecimal -> JsonWriter.formatDartDouble(value)
    is JsonArray -> items.joinToString(separator = ", ", prefix = "[", postfix = "]") {
        it.dartToString() ?: "null"
    }
    is JsonObject -> entries().joinToString(separator = ", ", prefix = "{", postfix = "}") { (key, value) ->
        "$key: ${value.dartToString() ?: "null"}"
    }
}

/** Dart `value?.toString()` 的「JSON null 视为缺失」版本（用于 `j['id']?.toString()`）。 */
fun JsonValue?.dartStringOrNull(): String? = if (this == null || this is JsonNull) null else dartToString()

/** 对象字段按 `(num?)?.toInt()` 读取。 */
fun JsonObject.intOrNull(key: String): Int? = get(key).asIntOrNull()

/** 对象字段按 `as bool?` 读取。 */
fun JsonObject.boolOrNull(key: String): Boolean? = get(key).asBooleanOrNull()

/** 对象字段按 `j['key']?.toString()` 读取（JSON `null` 视为缺失）。 */
fun JsonObject.dartStringOrNull(key: String): String? = get(key).dartStringOrNull()

/** 对象字段按 `?.toString()` 读取，缺失时用 [fallback]。 */
fun JsonObject.dartStringOr(key: String, fallback: String): String = dartStringOrNull(key) ?: fallback

/** 对象字段按 `as Map? ?? {}` 读取。 */
fun JsonObject.objectOrEmpty(key: String): JsonObject = get(key).asObjectOrNull() ?: JsonObject.EMPTY

/** 对象字段按 `as List? ?? const []` 读取。 */
fun JsonObject.arrayOrEmpty(key: String): List<JsonValue> = get(key).asArrayOrNull()?.items ?: emptyList()

/** 数组元素里的对象（Dart `if (raw is Map)` / `.filterMap` 语义）。 */
fun List<JsonValue>.objects(): List<JsonObject> = mapNotNull { it.asObjectOrNull() }

// ---------------------------------------------------------------------------
// 解析器
// ---------------------------------------------------------------------------

/** 工程文件不是有效 JSON 或结构不符合约定。文案面向最终用户（CLI 直接打印）。 */
class ProjectFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 递归下降 JSON 解析器；语义对齐 `dart:convert` 的 `jsonDecode`。
 *
 * 解析失败抛 [ProjectFormatException]（Dart 侧为 `FormatException`，CLI 退出码 3）。
 */
object JsonParser {
    fun parse(text: String): JsonValue = JsonReader(text).parseDocument()

    /** 解析并断言根节点是对象（工程文件的读取入口）。 */
    fun parseObject(text: String): JsonObject {
        val value = parse(text)
        return value.asObjectOrNull() ?: throw ProjectFormatException("项目文件不是有效的 JSON 对象")
    }
}

private class JsonReader(private val text: String) {
    private var index = 0

    fun parseDocument(): JsonValue {
        val value = readValue()
        skipWhitespace()
        if (index < text.length) {
            fail("多余的字符 '${text[index]}'")
        }
        return value
    }

    private fun readValue(): JsonValue {
        skipWhitespace()
        if (index >= text.length) fail("文件意外结束")
        return when (val c = text[index]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> JsonString(readString())
            't' -> readLiteral("true", JsonBoolean(true))
            'f' -> readLiteral("false", JsonBoolean(false))
            'n' -> readLiteral("null", JsonNull)
            else -> if (c == '-' || c in '0'..'9') readNumber() else fail("非法字符 '$c'")
        }
    }

    private fun readObject(): JsonObject {
        index++ // '{'
        val entries = LinkedHashMap<String, JsonValue>()
        skipWhitespace()
        if (peek() == '}') {
            index++
            return JsonObject(entries)
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail("对象键必须是字符串")
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            entries[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                '}' -> {
                    index++
                    return JsonObject(entries)
                }
                else -> fail("对象里缺少 ',' 或 '}'")
            }
        }
    }

    private fun readArray(): JsonArray {
        index++ // '['
        val items = ArrayList<JsonValue>()
        skipWhitespace()
        if (peek() == ']') {
            index++
            return JsonArray(items)
        }
        while (true) {
            items.add(readValue())
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                ']' -> {
                    index++
                    return JsonArray(items)
                }
                else -> fail("数组里缺少 ',' 或 ']'")
            }
        }
    }

    private fun readString(): String {
        index++ // '"'
        val builder = StringBuilder()
        while (true) {
            if (index >= text.length) fail("字符串没有正常结束")
            val c = text[index]
            when {
                c == '"' -> {
                    index++
                    return builder.toString()
                }
                c == '\\' -> {
                    index++
                    if (index >= text.length) fail("转义序列没有正常结束")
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
                            if (index + 4 >= text.length) fail("\\u 转义缺少数字")
                            val code = text.substring(index + 1, index + 5).toIntOrNull(16)
                                ?: fail("\\u 转义不是十六进制")
                            index += 4
                            builder.appendCodePoint(code)
                        }
                        else -> fail("未知转义 '\\$escape'")
                    }
                    index++
                }
                c < ' ' -> fail("字符串里出现未转义的控制字符")
                else -> {
                    builder.append(c)
                    index++
                }
            }
        }
    }

    private fun readNumber(): JsonValue {
        val start = index
        if (peek() == '-') index++
        var digitsBeforePoint = 0
        while (true) {
            val c = peek()
            if (c in '0'..'9') {
                index++
                digitsBeforePoint++
            } else {
                break
            }
        }
        if (digitsBeforePoint == 0) fail("数字缺少整数部分")
        var isDecimal = false
        if (peek() == '.') {
            isDecimal = true
            index++
            var digitsAfterPoint = 0
            while (true) {
                val c = peek()
                if (c in '0'..'9') {
                    index++
                    digitsAfterPoint++
                } else {
                    break
                }
            }
            if (digitsAfterPoint == 0) fail("小数点后缺少数字")
        }
        if (peek() == 'e' || peek() == 'E') {
            isDecimal = true
            index++
            if (peek() == '+' || peek() == '-') index++
            var exponentDigits = 0
            while (true) {
                val c = peek()
                if (c in '0'..'9') {
                    index++
                    exponentDigits++
                } else {
                    break
                }
            }
            if (exponentDigits == 0) fail("指数缺少数字")
        }
        val literal = text.substring(start, index)
        if (!isDecimal) {
            literal.toLongOrNull()?.let { return JsonInteger(it) }
        }
        return JsonDecimal(literal.toDouble())
    }

    private fun readLiteral(literal: String, value: JsonValue): JsonValue {
        if (!text.startsWith(literal, index)) fail("非法字面量")
        index += literal.length
        return value
    }

    private fun expect(expected: Char) {
        if (peek() != expected) fail("缺少 '$expected'")
        index++
    }

    private fun peek(): Char = if (index < text.length) text[index] else '\u0000'

    private fun skipWhitespace() {
        while (index < text.length && text[index].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) {
            index++
        }
    }

    private fun fail(message: String): Nothing =
        throw ProjectFormatException("项目文件不是有效的 JSON（第 ${index + 1} 个字符附近）：$message")
}

// ---------------------------------------------------------------------------
// 写出器
// ---------------------------------------------------------------------------

/**
 * 确定性写出器：与 Dart `JsonEncoder.withIndent('  ')` 输出逐字节一致。
 *
 * - 2 空格缩进、键与值之间 `": "`、元素之间 `",\n"`；
 * - 空数组/空对象写成 `[]` / `{}`；
 * - 末尾**不带**换行（工程文件保存时由仓库层追加 `\n`）。
 */
object JsonWriter {
    private const val INDENT = "  "

    fun write(value: JsonValue): String {
        val out = StringBuilder()
        writeValue(out, value, 0)
        return out.toString()
    }

    private fun writeValue(out: StringBuilder, value: JsonValue, depth: Int) {
        when (value) {
            JsonNull -> out.append("null")
            is JsonBoolean -> out.append(if (value.value) "true" else "false")
            is JsonString -> writeString(out, value.value)
            is JsonInteger -> out.append(value.value)
            is JsonDecimal -> out.append(formatDartDouble(value.value))
            is JsonArray -> writeArray(out, value, depth)
            is JsonObject -> writeObject(out, value, depth)
        }
    }

    private fun writeArray(out: StringBuilder, array: JsonArray, depth: Int) {
        if (array.items.isEmpty()) {
            out.append("[]")
            return
        }
        out.append("[\n")
        array.items.forEachIndexed { index, item ->
            appendIndent(out, depth + 1)
            writeValue(out, item, depth + 1)
            if (index != array.items.lastIndex) out.append(',')
            out.append('\n')
        }
        appendIndent(out, depth)
        out.append(']')
    }

    private fun writeObject(out: StringBuilder, obj: JsonObject, depth: Int) {
        if (obj.isEmpty()) {
            out.append("{}")
            return
        }
        out.append("{\n")
        val entries = obj.entries()
        entries.forEachIndexed { index, (key, item) ->
            appendIndent(out, depth + 1)
            writeString(out, key)
            out.append(": ")
            writeValue(out, item, depth + 1)
            if (index != entries.lastIndex) out.append(',')
            out.append('\n')
        }
        appendIndent(out, depth)
        out.append('}')
    }

    private fun appendIndent(out: StringBuilder, depth: Int) {
        repeat(depth) { out.append(INDENT) }
    }

    /** 字符串转义规则对齐 Dart `_JsonStringifier`：只转义 `"`、`\` 与 < 0x20 控制字符。 */
    internal fun writeString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch < ' ') {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }

    /**
     * 浮点数形态对齐 Dart `double.toString()`：
     * - 最短往返数字（由 JVM `Double.toString()` 提供，再做排版）；
     * - `1e-6 <= |v| < 1e21` 用十进制写法且整数值带 `.0`；
     * - 其余用指数写法（`1e-7`、`1e+21`，正指数带 `+`）。
     */
    fun formatDartDouble(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0.0) "Infinity" else "-Infinity"
        if (value == 0.0) return if (1.0 / value < 0.0) "-0.0" else "0.0"
        val decimal = java.math.BigDecimal(value.toString()).stripTrailingZeros()
        val negative = decimal.signum() < 0
        val digits = decimal.unscaledValue().abs().toString()
        // value = 0.digits × 10^(exponent + 1)，即最高位的十进制指数。
        val exponent = digits.length - 1 - decimal.scale()
        val builder = StringBuilder()
        if (negative) builder.append('-')
        if (exponent >= 21 || exponent <= -7) {
            builder.append(digits[0])
            if (digits.length > 1) {
                builder.append('.').append(digits, 1, digits.length)
            }
            builder.append('e')
            if (exponent >= 0) builder.append('+') else builder.append('-')
            builder.append(kotlin.math.abs(exponent))
            return builder.toString()
        }
        if (exponent >= 0) {
            val integerDigits = exponent + 1
            if (digits.length <= integerDigits) {
                builder.append(digits)
                repeat(integerDigits - digits.length) { builder.append('0') }
                builder.append(".0")
            } else {
                builder.append(digits, 0, integerDigits)
                builder.append('.')
                builder.append(digits, integerDigits, digits.length)
            }
        } else {
            builder.append("0.")
            repeat(-exponent - 1) { builder.append('0') }
            builder.append(digits)
        }
        return builder.toString()
    }
}
