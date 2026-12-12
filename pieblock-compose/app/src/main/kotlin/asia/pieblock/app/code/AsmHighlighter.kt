package asia.pieblock.app.code

import asia.pieblock.ui.kit.CodeToken
import asia.pieblock.ui.kit.CodeTokenKind
import asia.pieblock.ui.kit.CodeHighlighter

/**
 * SDCC AS251（MCS-251）汇编列表的轻量语法着色器。
 *
 * ui-kit 的 [CodeHighlighter] 只覆盖 C 词法，而「生成代码」页要显示链接器产出的
 * `main_<序号>.rst` 列表文件：它每行前 40 列是地址/机器码/周期/行号，正文才是
 * as251 汇编。本对象按行无损分词，token 的 `text` 依次拼接后与原行完全一致，
 * 因而可在同一套 [CodePanel] 渲染管线（行号、逐行显现、搜索）里复用。
 *
 * 词表只收录生成器实际产出的指令/寄存器/伪指令/段名，目标是「读起来像 IDE 的
 * 列表窗口」，不做完整汇编器语法分析。
 */
object AsmHighlighter {
    /** MCS-251 指令族（外加 `call` / `pushw` 两个汇编器书写别名）。 */
    val mnemonics: Set<String> = setOf(
        "add", "addc", "sub", "subb", "cmp", "inc", "dec", "mul", "div", "da",
        "anl", "orl", "xrl", "clr", "cpl", "setb", "rl", "rlc", "rr", "rrc",
        "sll", "sra", "srl", "swap", "mov", "movc", "movh", "movs", "movx", "movz",
        "xch", "xchd", "push", "pop", "cjne", "djnz", "jb", "jbc", "jnb", "jc",
        "jnc", "jz", "jnz", "je", "jne", "jg", "jle", "jsg", "jsge", "jsl",
        "jsle", "acall", "ajmp", "lcall", "ljmp", "ecall", "ejmp", "jmp", "sjmp",
        "ret", "reti", "eret", "nop", "esc", "trap", "call", "pushw",
    )

    /** 编译器使用的地址空间/段名。 */
    val segments: Set<String> = setOf(
        "code", "data", "edata", "idata", "xdata", "bit", "home", "gsinit",
        "gsinit0", "gsinit1", "gsinit2", "gsinit3", "gsinit4", "gsinit5", "gsfinal",
        "cseg", "cabs", "const", "xinit", "dseg", "dabs", "iseg", "iabs",
        "xseg", "xiseg", "xabs", "pseg", "sseg", "bseg", "rseg",
        "reg_bank_0", "reg_bank_1", "reg_bank_2", "reg_bank_3", "bit_bank",
        "rel", "ovr", "abs", "pag", "con", "noload",
    )

    /** asxxxx 伪指令。 */
    val directives: Set<String> = setOf(
        ".area", ".globl", ".module", ".optsdcc", ".db", ".byte", ".dw", ".ds",
        ".dsb", ".dsw", ".org", ".ascii", ".asciz", ".equ", ".set", ".even",
        ".if", ".ifdef", ".ifndef", ".else", ".endif", ".macro", ".endm",
        ".include", ".end", ".list", ".nolist", ".page", ".radix", ".title",
        ".sbttl", ".error",
    )

    /** 寄存器与 SFR 的常见写法（含 `ar0`–`ar7`、`wr0`–`wr15`、`dr0`–`dr15`）。 */
    val registers: Set<String> = buildRegisters()

    private fun buildRegisters(): Set<String> {
        val names = linkedSetOf(
            "a", "acc", "b", "ab", "c", "cy", "pc", "dptr", "dpl", "dph",
            "dpx", "dpxl", "sp", "spx", "psw", "psw1", "ie", "ip", "scon",
            "sbuf", "tcon", "tmod", "tl0", "tl1", "th0", "th1", "t2con",
            "t2mod", "rcap2l", "rcap2h", "auxr", "auxr2", "p0", "p1", "p2",
            "p3", "p4", "p5", "p6", "p7", "ea", "es", "et0", "et1", "ex0",
            "ex1", "tr0", "tr1", "tf0", "tf1", "it0", "it1", "ie0", "ie1",
            "ri", "ti", "ren", "sm0", "sm1", "sm2", "tb8", "rb8", "smod",
        )
        for (index in 0..7) {
            names.add("r$index")
            names.add("ar$index")
            names.add("b$index")
        }
        for (index in 0..15) {
            names.add("wr$index")
            names.add("dr$index")
        }
        return names
    }

    /**
     * 把一整段汇编文本切成 token（先按 `\n` 拆行）。
     *
     * @param listing 是否为链接器列表文件（前 40 列为列表机信息）；纯汇编传 false。
     */
    fun tokenizeCode(code: String, listing: Boolean = true): List<List<CodeToken>> {
        val lines = code.split('\n')
        return lines.map { tokenizeLine(it, listing = listing) }
    }

    /** 把多行汇编切成 token，行数与输入一致。 */
    fun tokenizeLines(lines: List<String>, listing: Boolean = true): List<List<CodeToken>> =
        lines.map { tokenizeLine(it, listing = listing) }

    /**
     * 单行分词：列表前缀、正文、行尾注释分别着弱色/语义色，保证无损。
     */
    fun tokenizeLine(line: String, listing: Boolean = true): List<CodeToken> {
        val tokens = ArrayList<CodeToken>(8)
        val prefixLength = if (listing) ListingDocument.listingPrefixEnd(line) else 0
        if (prefixLength > 0) {
            // 列表机信息整体弱化，避免 6 位地址、7E 字节与 [12] 被当成数字/关键字。
            tokens.add(CodeToken(line.substring(0, prefixLength), CodeTokenKind.Comment))
        }
        if (line.length <= prefixLength) {
            if (prefixLength == 0 && line.isNotEmpty()) {
                tokens.clear()
                tokens.add(CodeToken(line, CodeTokenKind.Plain))
            }
            return tokens
        }
        val body = line.substring(prefixLength)
        tokenizeBody(body, tokens)
        return tokens
    }

    private fun tokenizeBody(body: String, tokens: MutableList<CodeToken>) {
        var index = 0
        val length = body.length

        fun flushPlain(start: Int, end: Int) {
            if (end > start) tokens.add(CodeToken(body.substring(start, end), CodeTokenKind.Plain))
        }

        while (index < length) {
            val ch = body[index]
            when {
                ch == ';' -> {
                    tokens.add(CodeToken(body.substring(index), CodeTokenKind.Comment))
                    return
                }
                ch == '\t' || ch == ' ' -> {
                    val start = index
                    while (index < length && (body[index] == '\t' || body[index] == ' ')) index++
                    flushPlain(start, index)
                }
                ch == '"' || ch == '\'' -> {
                    val end = scanQuoted(body, index, ch)
                    tokens.add(
                        CodeToken(
                            body.substring(index, end),
                            if (ch == '"') CodeTokenKind.StringLiteral else CodeTokenKind.CharLiteral,
                        ),
                    )
                    index = end
                }
                ch == '.' && index + 1 < length && (body[index + 1].isLetter() || body[index + 1] == '_') -> {
                    var end = index + 1
                    while (end < length && (body[end].isLetterOrDigit() || body[end] == '_')) end++
                    val word = body.substring(index, end)
                    tokens.add(CodeToken(word, CodeTokenKind.Preprocessor))
                    index = end
                }
                ch.isDigit() || (ch == '#' || ch == '@' || ch == '#' && index + 1 < length) -> {
                    val start = index
                    if (body[index] == '#' || body[index] == '@') {
                        // 立即数前缀与寻址记号本身归普通文本，随后的数字单独着色。
                        index++
                        flushPlain(start, index)
                    } else {
                        index = scanNumber(body, index)
                        tokens.add(CodeToken(body.substring(start, index), CodeTokenKind.Number))
                    }
                }
                ch == '0' && index + 1 < length && (body[index + 1] == 'x' || body[index + 1] == 'X') -> {
                    val start = index
                    index = scanNumber(body, index)
                    tokens.add(CodeToken(body.substring(start, index), CodeTokenKind.Number))
                }
                ch.isLetter() || ch == '_' || ch == '$' -> {
                    val start = index
                    index++
                    while (index < length && isIdentifierChar(body[index])) index++
                    val word = body.substring(start, index)
                    tokens.add(CodeToken(word, kindOfWord(word, start == 0)))
                }
                else -> {
                    tokens.add(CodeToken(ch.toString(), CodeTokenKind.Plain))
                    index++
                }
            }
        }
    }

    private fun kindOfWord(word: String, atLineStart: Boolean): CodeTokenKind {
        val lower = word.lowercase()
        val followedByColon = false // 标号由调用方按位置识别，这里只做词法着色。
        return when {
            atLineStart && isLabelWord(word) && !mnemonics.contains(lower) -> CodeTokenKind.Macro
            lower in directives -> CodeTokenKind.Preprocessor
            lower in mnemonics -> CodeTokenKind.Keyword
            lower in registers -> CodeTokenKind.TypeName
            lower in segments -> CodeTokenKind.TypeName
            isMacroName(word) -> CodeTokenKind.Macro
            isLabelWord(word) && followedByColon -> CodeTokenKind.Macro
            else -> CodeTokenKind.Plain
        }
    }

    /** 顶格且形如 `name:` 的词由外部拼接的标号规则着色；这里用宽松判定避免误伤指令。 */
    private fun isLabelWord(word: String): Boolean =
        word.isNotEmpty() && word.first().let { it.isLetter() || it == '_' || it == '.' || it == '$' }

    /** 全大写（可含数字/下划线）且至少两个字符的标识符视为宏名/SFR 符号。 */
    private fun isMacroName(word: String): Boolean =
        word.length >= 2 &&
            word.any { it.isLetter() } &&
            word.all { it.isUpperCase() || it.isDigit() || it == '_' || it == '.' || it == '$' }

    private fun isIdentifierChar(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == '_' || ch == '.' || ch == '$' || ch == '?'

    private fun scanNumber(body: String, start: Int): Int {
        var index = start
        val length = body.length
        if (index < length && body[index] == '0' &&
            index + 1 < length && (body[index + 1] == 'x' || body[index + 1] == 'X')
        ) {
            index += 2
            while (index < length && (body[index].isLetterOrDigit())) index++
            return index
        }
        while (index < length && (body[index].isLetterOrDigit() || body[index] == '.')) index++
        return index
    }

    /** 从开引号扫到闭引号（处理反斜杠转义）；未闭合时吞到行尾。 */
    private fun scanQuoted(body: String, start: Int, quote: Char): Int {
        var index = start + 1
        while (index < body.length) {
            when (body[index]) {
                '\\' -> index += 2
                quote -> return index + 1
                else -> index++
            }
        }
        return body.length
    }
}
