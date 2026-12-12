package asia.pieblock.app.code

import asia.pieblock.ui.kit.CodeToken
import asia.pieblock.ui.kit.CodeTokenKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 列表文件（`main_*.rst`）解析与 as251 着色测试。 */
class ListingAndSearchTest {
    // ------------------------------------------------------------------ ListingParser

    @Test
    fun `listing line splits address bytes cycles asm line and body`() {
        val line = padPrefix("00FE12 7E 71 82   [12]    42") + "mov a,#0x82 ; main.c:66: 表达式"
        val parsed = ListingDocument.parseLine(line)
        assertEquals(40, parsed.prefixLength)
        assertEquals(0x00FE12, parsed.address)
        assertEquals("7E 71 82", parsed.machineBytes)
        assertEquals(12, parsed.cycles)
        assertEquals(42, parsed.asmLine)
        assertTrue(parsed.isInstruction)
        assertFalse(parsed.isComment)
        assertEquals("mov a,#0x82 ; main.c:66: 表达式", parsed.body)
    }

    @Test
    fun `comment anchor line exposes c source location`() {
        val line = padPrefix("") + "; main.c:66: dutyOfMotor[0] = baseSpeed;"
        val parsed = ListingDocument.parseLine(line)
        assertTrue(parsed.isComment)
        assertEquals(40, parsed.prefixLength)
        val anchor = assertNotNull(parsed.cAnchor)
        assertEquals("main.c", anchor.file)
        assertEquals(66, anchor.line)
        assertEquals("dutyOfMotor[0] = baseSpeed;", anchor.text)
        assertEquals("main.c:66", anchor.location)
    }

    @Test
    fun `comment anchor with absolute path keeps file name only`() {
        val line = padPrefix("") + ";\t/home/lou/program/PIE-Block/freertos/Sources/User/main.c:29: void main( void )"
        val anchor = assertNotNull(ListingDocument.parseLine(line).cAnchor)
        assertEquals("main.c", anchor.file)
        assertEquals(29, anchor.line)
        assertEquals("void main( void )", anchor.text)
    }

    @Test
    fun `flush left directive label equate and blank lines are classified`() {
        val directive = ListingDocument.parseLine(".globl _main")
        assertEquals(0, directive.prefixLength)
        assertTrue(directive.isDirective)
        assertFalse(directive.isLabel)

        val label = ListingDocument.parseLine("main::")
        assertTrue(label.isLabel)
        assertEquals(0, label.prefixLength)

        val equate = ListingDocument.parseLine("_P0 = 0x0080")
        assertTrue(equate.isEquate)

        val blank = ListingDocument.parseLine("")
        assertTrue(blank.isBlank)
        assertFalse(blank.isInstruction)
        assertNull(blank.cAnchor)
    }

    @Test
    fun `document summary counts instructions anchors and address range`() {
        val text = buildString {
            appendLine(padPrefix("") + "; main.c:10: int main(void) {")
            appendLine(padPrefix("00FE00 02 00 00   [4]    11") + "mov dptr,#0x0000")
            appendLine(padPrefix("") + "; 普通注释")
            appendLine(padPrefix("00FE03 90 43      [2]    12") + "mov a,#0x43")
            appendLine(padPrefix("") + "; main.c:11: return 0;")
            appendLine(padPrefix("00FF00 02 00 00   [4]    13") + "ljmp 0xfe0000")
        }
        val document = ListingDocument.parse(text)
        assertEquals(6, document.lineCount)
        assertEquals(3, document.instructionCount)
        assertEquals(2, document.cAnchorCount)
        val range = assertNotNull(document.addressRange)
        assertEquals(0x00FE00, range.first)
        assertEquals(0x00FF00, range.last)
        val summary = document.summary()
        assertTrue(summary.contains("6 行"), summary)
        assertTrue(summary.contains("3 条指令"), summary)
        assertTrue(summary.contains("2 条 C 锚点"), summary)
    }

    @Test
    fun `empty listing parses to empty document`() {
        assertEquals(ListingDocument.EMPTY, ListingDocument.parse(""))
        assertEquals(0, ListingDocument.EMPTY.instructionCount)
        assertEquals(null, ListingDocument.EMPTY.addressRange)
    }

    // ------------------------------------------------------------------ AsmHighlighter

    @Test
    fun `highlighter is lossless for listing and plain lines`() {
        val lines = listOf(
            padPrefix("00FE12 7E 71 82   [12]    42") + "mov a,#0x82 ; main.c:66: 表达式",
            padPrefix("") + "; 只有注释",
            ".module main",
            "main::",
            "_P0 = 0x0080",
            "        sjmp .",
            "",
        )
        val tokenized = AsmHighlighter.tokenizeLines(lines)
        assertEquals(lines.size, tokenized.size)
        tokenized.forEachIndexed { index, tokens ->
            assertEquals(lines[index], tokens.joinToString("") { it.text })
        }
    }

    @Test
    fun `listing prefix is dimmed and body gets semantic colors`() {
        val line = padPrefix("00FE12 7E 71 82   [12]    42") + "mov a,#0x82 ; 说明"
        val tokens = AsmHighlighter.tokenizeLine(line, listing = true)
        val prefix = tokens.first()
        assertEquals(40, prefix.text.length)
        assertEquals(CodeTokenKind.Comment, prefix.kind)
        assertTrue(tokens.any { it.kind == CodeTokenKind.Keyword && it.text == "mov" }, tokens.toString())
        assertTrue(tokens.any { it.kind == CodeTokenKind.TypeName && it.text == "a" }, tokens.toString())
        assertTrue(tokens.any { it.kind == CodeTokenKind.Number && it.text == "0x82" }, tokens.toString())
        val comment = tokens.last()
        assertEquals(CodeTokenKind.Comment, comment.kind)
        assertTrue(comment.text.startsWith(";"), comment.text)
    }

    @Test
    fun `plain assembly mode does not strip a prefix`() {
        val tokens = AsmHighlighter.tokenizeLine("mov a,#0x01", listing = false)
        assertEquals("mov a,#0x01", tokens.joinToString("") { it.text })
        assertEquals(CodeTokenKind.Keyword, tokens.first().kind)
    }

    @Test
    fun `directive label and macro word kinds`() {
        val directive = AsmHighlighter.tokenizeLine(".globl _MAIN", listing = false)
        assertEquals(CodeTokenKind.Preprocessor, directive.first().kind)
        assertTrue(directive.any { it.kind == CodeTokenKind.Macro && it.text == "_MAIN" })

        val label = AsmHighlighter.tokenizeLine("main_loop::", listing = false)
        assertEquals(CodeTokenKind.Macro, label.first().kind)

        val register = AsmHighlighter.tokenizeLine("    mov dptr,#0x00c8", listing = false)
        assertTrue(register.any { it.kind == CodeTokenKind.TypeName && it.text == "dptr" })
        assertTrue(register.any { it.kind == CodeTokenKind.Number && it.text == "0x00c8" })
    }

    // ------------------------------------------------------------------ CodeSearch

    @Test
    fun `search is literal case insensitive and reports every hit`() {
        val lines = listOf(
            "int main(void) {",
            "    PWM_Init(BUZZER_CH, 500, 0);",
            "    // buzzer disabled",
            "    Beep(220, 300);",
        )
        val state = CodeSearch.search(lines, "BUZZER")
        assertEquals(2, state.matches.size)
        assertEquals(1, state.matches[0].lineIndex)
        assertEquals(2, state.matches[1].lineIndex)
        assertEquals(0, state.currentIndex)
        assertEquals("1 / 2", state.counter)
        assertTrue(state.active)
        assertEquals(state.matches[0].lineIndex, state.currentLine)
    }

    @Test
    fun `search handles repeated hits on one line and empty query`() {
        val state = CodeSearch.search(listOf("aaa", "baa"), "aa")
        assertEquals(3, state.matches.size)
        assertEquals(0, state.matches[0].start)
        assertEquals(1, state.matches[1].start)
        assertEquals(1, state.matches[2].lineIndex)
        assertEquals(SearchState.EMPTY, CodeSearch.search(listOf("aaa"), ""))
    }

    @Test
    fun `next and previous wrap around`() {
        val state = CodeSearch.search(listOf("a", "b", "a"), "a")
        val next = CodeSearch.next(state)
        assertEquals(1, next.currentIndex)
        val wrapped = CodeSearch.next(next)
        assertEquals(0, wrapped.currentIndex)
        val previous = CodeSearch.previous(wrapped)
        assertEquals(1, previous.currentIndex)
        assertEquals(2, CodeSearch.select(state, 99).matches.size)
        assertEquals(1, CodeSearch.select(state, -1).currentIndex)
    }

    @Test
    fun `refocus keeps nearest match when query changes`() {
        val state = CodeSearch.search(listOf("aaa", "bbb", "aab"), "aa")
        assertEquals(3, state.matches.size)
        val refocused = CodeSearch.refocus(state, previousLine = 2, previousColumn = 0)
        assertEquals(2, refocused.matches[refocused.currentIndex].lineIndex)
        val fallback = CodeSearch.refocus(state, previousLine = 1, previousColumn = 0)
        assertEquals(0, fallback.matches[fallback.currentIndex].lineIndex)
        val nearest = CodeSearch.refocus(state.copy(currentIndex = -1), previousLine = 99, previousColumn = 0)
        assertEquals(2, nearest.matches[nearest.currentIndex].lineIndex)
    }

    private fun padPrefix(prefix: String): String = prefix.padEnd(40, ' ')
}
