package asia.pieblock.ui.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodeHighlightTest {
    private fun kinds(line: String): List<CodeTokenKind> =
        CodeHighlighter.tokenize(line).map { it.kind }

    private fun lossless(line: String) {
        assertEquals(line, CodeHighlighter.tokenize(line).joinToString("") { it.text })
    }

    @Test
    fun keywordsAndTypesAreDistinguished() {
        val tokens = CodeHighlighter.tokenize("return value;")
        assertEquals(
            listOf(
                CodeToken("return", CodeTokenKind.Keyword),
                CodeToken(" ", CodeTokenKind.Plain),
                CodeToken("value", CodeTokenKind.Plain),
                CodeToken(";", CodeTokenKind.Plain),
            ),
            tokens,
        )
        assertEquals(CodeTokenKind.TypeName, CodeHighlighter.tokenize("uint8_t").single().kind)
        assertEquals(CodeTokenKind.TypeName, CodeHighlighter.tokenize("void").single().kind)
        assertEquals(CodeTokenKind.Keyword, CodeHighlighter.tokenize("static").single().kind)
    }

    @Test
    fun identifierWithKeywordPrefixStaysPlain() {
        assertEquals(CodeTokenKind.Plain, CodeHighlighter.tokenize("returnValue").single().kind)
        assertEquals(CodeTokenKind.Plain, CodeHighlighter.tokenize("int32_variable").single().kind)
        assertEquals(CodeTokenKind.TypeName, CodeHighlighter.tokenize("int32_t").single().kind)
    }

    @Test
    fun macroNamesAreUppercaseOnly() {
        val tokens = CodeHighlighter.tokenize("PIE_MAX > PIE_MIN")
        assertEquals(CodeTokenKind.Macro, tokens[0].kind)
        assertEquals("PIE_MAX", tokens[0].text)
        assertEquals(CodeTokenKind.Macro, tokens[4].kind)
        // 单个大写字母是普通标识符（太短，不足以判断为宏）。
        assertEquals(CodeTokenKind.Plain, CodeHighlighter.tokenize("A").single().kind)
        // 混合大小写不是宏。
        assertEquals(CodeTokenKind.Plain, CodeHighlighter.tokenize("PieMax").single().kind)
    }

    @Test
    fun preprocessorDirectiveIsSingleToken() {
        val tokens = CodeHighlighter.tokenize("#include <stdio.h>")
        assertEquals(CodeToken("#include", CodeTokenKind.Preprocessor), tokens.first())
        assertEquals(" ", tokens[1].text)
        assertEquals("<stdio.h>", tokens.drop(2).joinToString("") { it.text })
        // 行中的 # 不算预处理（C 里只在行首有效）。
        assertEquals(CodeTokenKind.Plain, CodeHighlighter.tokenize("a # b").last().kind)
    }

    @Test
    fun stringsAndCharsKeepEscapes() {
        val line = """printf("a \"b\" c");"""
        val tokens = CodeHighlighter.tokenize(line)
        val stringToken = tokens.first { it.kind == CodeTokenKind.StringLiteral }
        assertEquals("\"a \\\"b\\\" c\"", stringToken.text)
        assertEquals(line, tokens.joinToString("") { it.text })

        val charTokens = CodeHighlighter.tokenize("""'\n'""")
        assertEquals(1, charTokens.size)
        assertEquals(CodeTokenKind.CharLiteral, charTokens.single().kind)
        assertEquals("""'\n'""", charTokens.single().text)
    }

    @Test
    fun lineCommentRunsToEndOfLine() {
        val tokens = CodeHighlighter.tokenize("int x; // note")
        assertEquals(CodeTokenKind.Comment, tokens.last().kind)
        assertEquals("// note", tokens.last().text)
        assertEquals(CodeTokenKind.TypeName, tokens.first().kind)
    }

    @Test
    fun blockCommentCanSpanLines() {
        val lines = listOf("int a; /* start", "still comment */ return;")
        val tokens = CodeHighlighter.tokenizeLines(lines)
        assertEquals(2, tokens.size)
        assertEquals(CodeTokenKind.Comment, tokens[0].last().kind)
        assertEquals("/* start", tokens[0].last().text)
        assertEquals(CodeToken("still comment */", CodeTokenKind.Comment), tokens[1].first())
        assertEquals(CodeTokenKind.Keyword, tokens[1][2].kind)
        assertEquals(CodeTokenKind.Comment, CodeHighlighter.tokenize("/* a */ x").first().kind)
    }

    @Test
    fun unterminatedBlockCommentSwallowsRestOfFile() {
        val tokens = CodeHighlighter.tokenizeLines(listOf("int a;", "/* never closed", "int b;"))
        assertEquals(CodeTokenKind.Comment, tokens[2].single().kind)
        assertEquals("int b;", tokens[2].single().text)
    }

    @Test
    fun numbersIncludeHexFloatAndSuffixes() {
        listOf("0x1F", "12.5e-3", "100U", "0b1010", ".5f").forEach { literal ->
            assertEquals(CodeTokenKind.Number, CodeHighlighter.tokenize(literal).single().kind, literal)
        }
        val tokens = CodeHighlighter.tokenize("if (speed > 0x80) {")
        assertTrue(tokens.any { it.kind == CodeTokenKind.Number && it.text == "0x80" })
    }

    @Test
    fun whitespaceAndEmptyLinesArePreserved() {
        assertEquals(listOf(CodeToken("\t  ", CodeTokenKind.Plain)), CodeHighlighter.tokenize("\t  "))
        assertTrue(CodeHighlighter.tokenize("").isEmpty())
    }

    @Test
    fun tokenizationIsLosslessForRealisticCode() {
        val sample = """
            #include "pie_config.h"

            /* 主循环：底盘 + 云台 */
            void PIE_Chassis_Update(void) {
                static uint16_t tick = 0;
                if (speed > 0x80) {
                    tick = tick + 1; // 注释
                }
                printf("tick=%u\n", tick);
            }
        """.trimIndent()
        val lines = CodeText.splitLines(sample)
        val tokens = CodeHighlighter.tokenizeCode(sample)
        assertEquals(lines.size, tokens.size)
        lines.forEachIndexed { index, line ->
            lossless(line)
            assertEquals(line, tokens[index].joinToString("") { it.text })
        }
    }

    @Test
    fun splitLinesKeepsTrailingEmptyLine() {
        assertEquals(listOf("a", "b"), CodeText.splitLines("a\nb"))
        assertEquals(listOf("a", ""), CodeText.splitLines("a\n"))
        assertEquals(listOf(""), CodeText.splitLines(""))
    }
}
