package asia.pieblock.ui.kit

/**
 * C 代码 token 的类型。
 *
 * 只描述「这一段是什么」，不携带颜色；配色由 `CodePanel` 在组合内把
 * 主题色映射到 `SpanStyle`。因此本文件是纯 Kotlin，可直接单元测试。
 */
enum class CodeTokenKind {
    /** 普通文本、空白、标点、普通变量名。 */
    Plain,

    /** C 关键字：控制语句与存储/限定符。 */
    Keyword,

    /** 类型名：基本类型、stdint 定宽类型、SDCC C251 的扩展关键字。 */
    TypeName,

    /** 预处理指令：`#include`、`#define` 等。 */
    Preprocessor,

    /** 字符串字面量（含转义）。 */
    StringLiteral,

    /** 字符字面量（含转义）。 */
    CharLiteral,

    /** 数字字面量：十进制、十六进制、浮点与后缀。 */
    Number,

    /** 行注释 / 块注释。 */
    Comment,

    /** 全大写宏名（例如 `PIE_MAX`）。 */
    Macro,
}

/**
 * 一段代码 token。
 *
 * @param text 原始文本（不做任何裁切，保证拼起来等于输入行）。
 * @param kind 语义类型。
 */
data class CodeToken(
    val text: String,
    val kind: CodeTokenKind = CodeTokenKind.Plain,
)

/**
 * 轻量 C 语法高亮器。
 *
 * 目标是为「生成代码预览」提供与编辑器一致的着色观感，不追求完整的
 * C 词法分析：注释、字符串、预处理、关键字、类型名、数字、宏、
 * 普通标识符七类已经足够覆盖 main.c 与 main.rst 的显示需求。
 *
 * 分词是**无损**的：一行 token 的 text 依次拼接后与原行完全一致；
 * 块注释可以跨行（[tokenizeLines] 会在行间携带注释状态）。
 */
object CodeHighlighter {
    /** C 关键字（控制语句 + 存储/限定符 + 跳转）。 */
    val keywords: Set<String> = linkedSetOf(
        "auto", "break", "case", "const", "continue", "default", "do", "else",
        "extern", "for", "goto", "if", "inline", "register", "restrict",
        "return", "sizeof", "static", "switch", "typedef", "volatile", "while",
    )

    /**
     * 类型名：C 基本类型、stdint 定宽类型，以及 SDCC C251 的扩展关键字
     * （`sbit` / `sfr` / `xdata` / `code` / `interrupt` 等）。
     */
    val types: Set<String> = linkedSetOf(
        "char", "double", "enum", "float", "int", "long", "short", "signed",
        "struct", "union", "unsigned", "void",
        "bool", "size_t",
        "uint8_t", "uint16_t", "uint32_t", "uint64_t",
        "int8_t", "int16_t", "int32_t", "int64_t",
        "sbit", "sfr", "sfr16", "bit", "code", "data", "idata", "xdata",
        "bdata", "interrupt", "using", "reentrant", "naked", "at",
    )

    /** 把一行代码切成 token；块注释不跨行时状态只在本行内成立。 */
    fun tokenize(line: String): List<CodeToken> = tokenizeLines(listOf(line)).first()

    /**
     * 把多行代码切成 token；块注释（斜杠星号开头的注释）可跨行。
     *
     * @param lines 已经按换行拆好的代码行。
     */
    fun tokenizeLines(lines: List<String>): List<List<CodeToken>> {
        var inBlockComment = false
        return lines.map { line ->
            val (tokens, openComment) = scanLine(line, inBlockComment)
            inBlockComment = openComment
            tokens
        }
    }

    /** 把整段代码切成 token：先按 `\n` 拆行，再逐行分词。 */
    fun tokenizeCode(code: String): List<List<CodeToken>> = tokenizeLines(CodeText.splitLines(code))

    private fun scanLine(line: String, startsInBlockComment: Boolean): Pair<List<CodeToken>, Boolean> {
        val tokens = ArrayList<CodeToken>(line.length / 3 + 1)
        var inBlockComment = startsInBlockComment
        var index = 0
        val length = line.length

        fun emit(text: String, kind: CodeTokenKind) {
            if (text.isNotEmpty()) tokens.add(CodeToken(text, kind))
        }

        while (index < length) {
            if (inBlockComment) {
                val close = line.indexOf("*/", index)
                if (close < 0) {
                    emit(line.substring(index), CodeTokenKind.Comment)
                    return tokens to true
                }
                emit(line.substring(index, close + 2), CodeTokenKind.Comment)
                index = close + 2
                inBlockComment = false
                continue
            }
            val ch = line[index]
            when {
                ch.isWhitespace() -> {
                    val start = index
                    while (index < length && line[index].isWhitespace()) index++
                    emit(line.substring(start, index), CodeTokenKind.Plain)
                }
                ch == '/' && index + 1 < length && line[index + 1] == '/' -> {
                    emit(line.substring(index), CodeTokenKind.Comment)
                    index = length
                }
                ch == '/' && index + 1 < length && line[index + 1] == '*' -> {
                    val close = line.indexOf("*/", index + 2)
                    if (close < 0) {
                        emit(line.substring(index), CodeTokenKind.Comment)
                        inBlockComment = true
                        index = length
                    } else {
                        emit(line.substring(index, close + 2), CodeTokenKind.Comment)
                        index = close + 2
                    }
                }
                ch == '"' -> {
                    val end = scanQuoted(line, index, '"')
                    emit(line.substring(index, end), CodeTokenKind.StringLiteral)
                    index = end
                }
                ch == '\'' -> {
                    val end = scanQuoted(line, index, '\'')
                    emit(line.substring(index, end), CodeTokenKind.CharLiteral)
                    index = end
                }
                ch == '#' && line.substring(0, index).isBlank() -> {
                    var end = index + 1
                    while (end < length && (line[end].isLetterOrDigit() || line[end] == '_')) end++
                    emit(line.substring(index, end), CodeTokenKind.Preprocessor)
                    index = end
                }
                ch.isDigit() || (ch == '.' && index + 1 < length && line[index + 1].isDigit()) -> {
                    val start = index
                    index++
                    while (index < length) {
                        val next = line[index]
                        if (next.isLetterOrDigit() || next == '.' || next == '_') {
                            index++
                        } else if (
                            (next == '+' || next == '-') &&
                            (line[index - 1] == 'e' || line[index - 1] == 'E' ||
                                line[index - 1] == 'p' || line[index - 1] == 'P')
                        ) {
                            index++
                        } else {
                            break
                        }
                    }
                    emit(line.substring(start, index), CodeTokenKind.Number)
                }
                ch.isLetter() || ch == '_' -> {
                    val start = index
                    index++
                    while (index < length && (line[index].isLetterOrDigit() || line[index] == '_')) index++
                    val word = line.substring(start, index)
                    val kind = when {
                        word in keywords -> CodeTokenKind.Keyword
                        word in types -> CodeTokenKind.TypeName
                        isMacroName(word) -> CodeTokenKind.Macro
                        else -> CodeTokenKind.Plain
                    }
                    emit(word, kind)
                }
                else -> {
                    emit(ch.toString(), CodeTokenKind.Plain)
                    index++
                }
            }
        }
        return tokens to inBlockComment
    }

    /** 从开引号扫到闭引号（处理 `\\` 转义）；未闭合时吞到行尾。 */
    private fun scanQuoted(line: String, start: Int, quote: Char): Int {
        var index = start + 1
        while (index < line.length) {
            when (line[index]) {
                '\\' -> index += 2
                quote -> return index + 1
                else -> index++
            }
        }
        return line.length
    }

    /** 全大写（可含数字/下划线）且至少两个字符的标识符视为宏名。 */
    private fun isMacroName(word: String): Boolean =
        word.length >= 2 &&
            word.any { it.isLetter() } &&
            word.all { it.isUpperCase() || it.isDigit() || it == '_' }
}

/** 代码文本工具：拆行约定与展示口径。 */
object CodeText {
    /** 按 `\n` 拆行；保留末尾空行（与文本编辑器一致）。 */
    fun splitLines(code: String): List<String> = code.split('\n')
}
