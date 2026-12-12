package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 自定义 JSON 解析/写出的单元测试。
 *
 * 期望值全部来自 Dart 实测口径（`JsonEncoder.withIndent('  ')` 与 `jsonDecode`），
 * 保证工程文件的逐字节兼容。
 */
class JsonTest {
    @Test
    fun numbersKeepIntegerAndDecimalShape() {
        val value = JsonParser.parse("""{"int":5,"decimal":5.0,"exp":1e3,"neg":-2.5}""")
        val obj = assertIs<JsonObject>(value)
        assertIs<JsonInteger>(obj["int"])
        assertIs<JsonDecimal>(obj["decimal"])
        assertIs<JsonDecimal>(obj["exp"])
        assertIs<JsonDecimal>(obj["neg"])
        assertEquals(
            """
            {
              "int": 5,
              "decimal": 5.0,
              "exp": 1000.0,
              "neg": -2.5
            }
            """.trimIndent(),
            JsonWriter.write(value),
        )
    }

    @Test
    fun dartDoubleFormattingMatchesDartToString() {
        // 期望值来自 Dart: `jsonEncode(<num>)`（double 走 `double.toString()`）。
        val cases = mapOf(
            5.0 to "5.0",
            0.5 to "0.5",
            1.5 to "1.5",
            2.25 to "2.25",
            100.0 to "100.0",
            45.5 to "45.5",
            0.1 to "0.1",
            123456789.0 to "123456789.0",
            -5.0 to "-5.0",
            1e20 to "100000000000000000000.0",
            1.2345678901234568e20 to "123456789012345680000.0",
            1e21 to "1e+21",
            1e-6 to "0.000001",
            1e-7 to "1e-7",
            1.234e-7 to "1.234e-7",
            0.0 to "0.0",
            -0.0 to "-0.0",
        )
        for ((value, expected) in cases) {
            assertEquals(expected, JsonWriter.formatDartDouble(value), "double $value")
        }
    }

    @Test
    fun stringsEscapeLikeDartJsonEncoder() {
        val source = "a\"b\\c\nd\te\u0001f\u007f\u0080g\u2028h\u2029i😀j中文↑←\b\u000C\r\u001f"
        val value = JsonObject.builder().apply { put("k", source) }.build()
        val written = JsonWriter.write(value)
        assertTrue(written.startsWith("{\n  \"k\": \""), written)
        // 只转义 " \ 与 < 0x20 控制字符；DEL（0x7f）、U+2028、CJK、emoji 原样写出。
        assertTrue(written.contains("a\\\"b\\\\c\\nd\\te\\u0001f\u007f\u0080g\u2028h\u2029i😀j中文↑←"), written)
        assertTrue(written.contains("\\b\\f\\r\\u001f"), written)
        // 转义后的文本可被重新解析回原字符串。
        val parsed = JsonParser.parseObject(written)
        assertEquals(source, parsed["k"].asStringOrNull())
    }

    @Test
    fun unicodeEscapesAreDecoded() {
        val parsed = JsonParser.parseObject("""{"a":"\u4e2d\u6587","b":"\ud83d\ude00"}""")
        assertEquals("中文", parsed["a"].asStringOrNull())
        assertEquals("😀", parsed["b"].asStringOrNull())
    }

    @Test
    fun emptyContainersAndNullsMatchDartFormatting() {
        val value = JsonParser.parse("""{"empty_list":[],"empty_map":{},"null_value":null,"nested":[1,{"a":null}]}""")
        assertEquals(
            """
            {
              "empty_list": [],
              "empty_map": {},
              "null_value": null,
              "nested": [
                1,
                {
                  "a": null
                }
              ]
            }
            """.trimIndent(),
            JsonWriter.write(value),
        )
    }

    @Test
    fun objectPreservesInsertionOrder() {
        val obj = jsonObject {
            put("z", 1)
            put("a", 2)
            put("m", 3)
        }
        assertEquals(listOf("z", "a", "m"), obj.keys())
        assertEquals("{\n  \"z\": 1,\n  \"a\": 2,\n  \"m\": 3\n}", JsonWriter.write(obj))
    }

    @Test
    fun objectEqualityIgnoresOrderButKeepsValues() {
        val first = JsonParser.parseObject("""{"a":1,"b":[true,null],"c":{"d":"x"}}""")
        val second = JsonParser.parseObject("""{"c":{"d":"x"},"b":[true,null],"a":1}""")
        assertEquals(first, second)
        assertTrue(first != JsonParser.parseObject("""{"a":2,"b":[true,null],"c":{"d":"x"}}"""))
    }

    @Test
    fun rejectMalformedJson() {
        for (text in listOf("{", "[1,]", "{\"a\" 1}", "abc", "{}x", "\"unterminated", "{\"a\":1,}", "[,1]")) {
            assertFailsWith<ProjectFormatException>("text=$text") { JsonParser.parse(text) }
        }
    }

    @Test
    fun parseObjectRequiresJsonObject() {
        val error = assertFailsWith<ProjectFormatException> { JsonParser.parseObject("[1]") }
        assertEquals("项目文件不是有效的 JSON 对象", error.message)
        assertEquals("项目文件不是有效的 JSON 对象", assertFailsWith<ProjectFormatException> { JsonParser.parseObject("3") }.message)
    }

    @Test
    fun numbersOutOfLongRangeFallBackToDecimalLikeDartDecoder() {
        val parsed = assertIs<JsonObject>(JsonParser.parse("""{"huge":123456789012345678901234567890}"""))
        assertIs<JsonDecimal>(parsed["huge"])
    }

    @Test
    fun intConversionTruncatesLikeDartToInt() {
        val obj = JsonParser.parseObject("""{"a":3.9,"b":-2.7,"c":"3","d":null,"e":5}""")
        assertEquals(3, obj.intOrNull("a"))
        assertEquals(-2, obj.intOrNull("b"))
        assertEquals(null, obj.intOrNull("c"))
        assertEquals(null, obj.intOrNull("d"))
        assertEquals(5, obj.intOrNull("e"))
        assertEquals(null, obj.intOrNull("missing"))
    }

    @Test
    fun dartToStringSemantics() {
        val obj = JsonParser.parseObject("""{"id":123456789,"none":null,"flag":true,"text":"x","arr":[1,2]}""")
        assertEquals("123456789", obj.dartStringOrNull("id"))
        // Dart `j['none']?.toString()` 因值为 null 得到 null（不是字符串 "null"）。
        assertEquals(null, obj.dartStringOrNull("none"))
        assertEquals("true", obj.dartStringOrNull("flag"))
        assertEquals("x", obj.dartStringOrNull("text"))
        assertEquals("[1, 2]", obj.dartStringOrNull("arr"))
        assertEquals(null, obj.dartStringOrNull("missing"))
    }

    @Test
    fun boolAndStringReadersAreStrict() {
        val obj = JsonParser.parseObject("""{"s":"true","b":true,"n":1}""")
        assertEquals(null, obj.boolOrNull("s"))
        assertEquals(true, obj.boolOrNull("b"))
        assertEquals(null, obj.boolOrNull("n"))
        assertEquals("true", obj.dartStringOrNull("s"))
    }
}
