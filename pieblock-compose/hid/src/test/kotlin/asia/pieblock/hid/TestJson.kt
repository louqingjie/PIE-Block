package asia.pieblock.hid

/**
 * 极简 JSON 解析器（仅测试用）。
 *
 * hid 模块按约定不新增第三方依赖（`build.gradle.kts` 由根协调者维护），而 golden
 * `m2.json` 只是标准 JSON 子集（对象/数组/字符串/整数/布尔/null），因此测试里
 * 自带一个递归下降解析器，避免为了读 golden 引入序列化库。
 */
internal object TestJson {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        require(parser.position == text.length) {
            "JSON 尾部存在多余内容（位置 ${parser.position}/${text.length}）"
        }
        return value
    }

    fun asMap(value: Any?): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?> ?: error("期望 JSON 对象，实际为 $value")
    }

    fun asList(value: Any?): List<Any?> {
        @Suppress("UNCHECKED_CAST")
        return value as? List<Any?> ?: error("期望 JSON 数组，实际为 $value")
    }

    fun asString(value: Any?): String =
        value as? String ?: error("期望 JSON 字符串，实际为 $value")

    fun asStringOrNull(value: Any?): String? = value as? String

    fun asLong(value: Any?): Long =
        value as? Long ?: error("期望 JSON 整数，实际为 $value")

    fun asLongOrNull(value: Any?): Long? = value as? Long

    fun asInt(value: Any?): Int = asLong(value).toInt()

    fun asBoolean(value: Any?): Boolean =
        value as? Boolean ?: error("期望 JSON 布尔值，实际为 $value")

    fun encodeHex(bytes: ByteArray): String {
        val builder = StringBuilder(bytes.size * 2)
        for (value in bytes) {
            builder.append((value.toInt() and 0xff).toString(16).padStart(2, '0'))
        }
        return builder.toString()
    }

    fun decodeHex(text: String): ByteArray {
        require(text.length % 2 == 0) { "十六进制字符串长度必须为偶数：$text" }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private class Parser(private val text: String) {
        var position = 0

        fun parseValue(): Any? {
            skipWhitespace()
            require(position < text.length) { "JSON 意外结束" }
            return when (val character = text[position]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> if (character == '-' || character.isDigit()) {
                    parseNumber()
                } else {
                    error("JSON 非法字符 '$character'（位置 $position）")
                }
            }
        }

        fun skipWhitespace() {
            while (position < text.length && text[position].isWhitespace()) position++
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (position < text.length && text[position] == '}') {
                position++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                map[key] = parseValue()
                skipWhitespace()
                when {
                    position < text.length && text[position] == ',' -> position++
                    position < text.length && text[position] == '}' -> {
                        position++
                        return map
                    }

                    else -> error("JSON 对象缺少 ',' 或 '}'（位置 $position）")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (position < text.length && text[position] == ']') {
                position++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when {
                    position < text.length && text[position] == ',' -> position++
                    position < text.length && text[position] == ']' -> {
                        position++
                        return list
                    }

                    else -> error("JSON 数组缺少 ',' 或 ']'（位置 $position）")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val builder = StringBuilder()
            while (position < text.length) {
                when (val character = text[position]) {
                    '"' -> {
                        position++
                        return builder.toString()
                    }

                    '\\' -> {
                        position++
                        require(position < text.length) { "JSON 字符串转义意外结束" }
                        when (val escaped = text[position]) {
                            '"', '\\', '/' -> builder.append(escaped)
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                require(position + 4 < text.length) { "JSON \\u 转义不完整" }
                                val code = text.substring(position + 1, position + 5).toInt(16)
                                builder.append(code.toChar())
                                position += 4
                            }

                            else -> error("JSON 非法转义 '\\$escaped'")
                        }
                        position++
                    }

                    else -> {
                        builder.append(character)
                        position++
                    }
                }
            }
            error("JSON 字符串未闭合")
        }

        private fun parseNumber(): Long {
            val start = position
            if (position < text.length && text[position] == '-') position++
            while (position < text.length && text[position].isDigit()) position++
            if (position < text.length && (text[position] == '.' || text[position] == 'e' || text[position] == 'E')) {
                error("golden 只使用整数（位置 $start）")
            }
            return text.substring(start, position).toLong()
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            require(text.startsWith(literal, position)) {
                "JSON 期望字面量 $literal（位置 $position）"
            }
            position += literal.length
            return value
        }

        private fun expect(character: Char) {
            require(position < text.length && text[position] == character) {
                "JSON 期望 '$character'（位置 $position）"
            }
            position++
        }
    }
}
