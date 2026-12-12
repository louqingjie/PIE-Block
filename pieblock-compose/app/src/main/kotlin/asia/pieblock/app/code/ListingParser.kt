package asia.pieblock.app.code

/**
 * 列表文件里的一条 C 源码锚点（`; main.c:66: 表达式`）。
 *
 * SDCC 链接器 `ASlink >> -r` 产出的 `main_<序号>.rst` 会把生成的 C 代码以注释锚点
 * 插在对应指令之前，这里解析出来供汇编视图做「C 行 ↔ 汇编地址」的补充显示。
 *
 * @property file C 文件名（通常为 `main.c`）。
 * @property line C 源码行号（1 起）。
 * @property text 该行 C 源码文本（锚点后的部分）。
 */
data class ListingCAnchor(
    val file: String,
    val line: Int,
    val text: String,
) {
    /** `main.c:66` 形式的位置文案。 */
    val location: String
        get() = "$file:$line"
}

/**
 * 列表文件的一行。
 *
 * 链接器产出的 `.rst` 每行前 40 列是「地址 / 机器码字节 / 指令周期 `[n]` / asm 行号」，
 * 之后才是汇编正文；`.globl`、`.module` 这类行顶格书写，没有前缀。本类型把两部分
 * 拆开保存，正文保留原样（含行尾注释），供着色与搜索使用。
 *
 * @property raw 原始整行（不含换行符）。
 * @property prefixLength 列表前缀长度；无前缀为 0。
 * @property body 正文（`raw.substring(prefixLength)`，逐字符保留）。
 * @property address 地址（6 位十六进制解析成 Int）；无地址为 `null`。
 * @property machineBytes 机器码字节的原文（如 `7E 71 82`）；无字节为空串。
 * @property cycles 指令周期数（`[12]` 里的数字）；未给出为 `null`。
 * @property asmLine 汇编器行号（前缀末列的十进制数）；无前缀为 `null`。
 * @property isComment 正文以 `;` 开头（纯注释/锚点行）。
 * @property isDirective 正文是 `.xxx` 伪指令行。
 * @property isLabel 正文是顶格标号定义（`foo:` / `foo::`）。
 * @property isEquate 正文是等值定义（`name = value`）。
 * @property cAnchor 若该行是 C 源码锚点，保存解析结果。
 */
data class ListingLine(
    val raw: String,
    val prefixLength: Int = 0,
    val body: String = raw,
    val address: Int? = null,
    val machineBytes: String = "",
    val cycles: Int? = null,
    val asmLine: Int? = null,
    val isComment: Boolean = false,
    val isDirective: Boolean = false,
    val isLabel: Boolean = false,
    val isEquate: Boolean = false,
    val cAnchor: ListingCAnchor? = null,
) {
    /** 正文是否为空或纯空白。 */
    val isBlank: Boolean
        get() = body.isBlank()

    /** 是否是一条含机器码的指令行（列表统计用）。 */
    val isInstruction: Boolean
        get() = machineBytes.isNotEmpty() && !isComment && !isDirective
}

/**
 * 解析后的汇编列表（`main_<序号>.rst`）。
 *
 * [ListingDocument.parse] 只做纯文本处理，不读文件；页面拿到构建结果里的原文后
 * 直接调用即可。统计值用于构建产物面板里的「汇编列表」一行摘要。
 *
 * @property lines 逐行解析结果（空行保留，保证行号与原文一致）。
 * @property source 原始全文。
 */
data class ListingDocument(
    val lines: List<ListingLine>,
    val source: String,
) {
    val lineCount: Int
        get() = lines.size

    /** 指令行数（带机器码的正文行）。 */
    val instructionCount: Int
        get() = lines.count { it.isInstruction }

    /** C 源码锚点数。 */
    val cAnchorCount: Int
        get() = lines.count { it.cAnchor != null }

    /** 有效地址范围（最小/最大地址）；没有地址时为 `null`。 */
    val addressRange: IntRange?
        get() {
            val addresses = lines.mapNotNull { it.address }
            if (addresses.isEmpty()) return null
            return addresses.min()..addresses.max()
        }

    /** 汇编器行号范围（列表首末行号）；无前缀时为 `null`。 */
    val asmLineRange: IntRange?
        get() {
            val numbers = lines.mapNotNull { it.asmLine }
            if (numbers.isEmpty()) return null
            return numbers.min()..numbers.max()
        }

    /** 面板摘要：`1,240 行 · 86 指令 · 12 条 C 锚点`。 */
    fun summary(): String {
        val parts = ArrayList<String>(3)
        parts.add("$lineCount 行")
        if (instructionCount > 0) parts.add("$instructionCount 条指令")
        if (cAnchorCount > 0) parts.add("$cAnchorCount 条 C 锚点")
        val address = addressRange
        if (address != null) {
            parts.add(
                "0x" + address.first.toString(16).uppercase() + "–0x" +
                    address.last.toString(16).uppercase(),
            )
        }
        return parts.joinToString(" · ")
    }

    companion object {
        /** 空文档。 */
        val EMPTY: ListingDocument = ListingDocument(emptyList(), "")

        /**
         * 解析 `.rst` 列表原文；`\r\n` 归一化为 `\n` 后再按行拆分。
         *
         * 这个函数保证不抛异常：无法识别的行按「正文=整行、无前缀」处理。
         */
        fun parse(text: String): ListingDocument {
            if (text.isEmpty()) return EMPTY
            val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
            val rawLines = normalized.split('\n').let { lines ->
                // 工具链写出的列表以换行结尾；统计/行号以「实际行」为准，不把末尾空行算一行。
                if (lines.isNotEmpty() && lines.last().isEmpty()) lines.dropLast(1) else lines
            }
            return ListingDocument(rawLines.map(::parseLine), text)
        }

        /** 解析单行；页面/测试可直接调用。 */
        fun parseLine(raw: String): ListingLine {
            val prefixLength = listingPrefixEnd(raw)
            val body = raw.substring(prefixLength)
            val isComment = body.startsWith(";")
            val trimmed = body.trim()
            val isDirective = trimmed.startsWith(".") && !trimmed.startsWith("..")
            val isLabel = LISTING_LABEL.matches(trimmed)
            val isEquate = LISTING_EQUATE.matches(trimmed)
            val cAnchor = if (isComment) parseCAnchor(body) else null
            val prefix = raw.substring(0, prefixLength)
            val prefixTokens = if (prefix.isBlank()) emptyList() else prefix.trim().split(WHITESPACE)
            // 列表最后一列是汇编器行号（十进制）；机器码字节列排除它，避免把 "42" 当成字节。
            val asmLineToken = prefixTokens.lastOrNull()?.let { DECIMAL.matchEntire(it) }
            val asmLine = asmLineToken?.groupValues?.get(1)?.toIntOrNull()
            val dataTokens = if (asmLineToken != null) prefixTokens.dropLast(1) else prefixTokens
            val address = dataTokens.firstOrNull { HEX_ADDRESS.matches(it) }?.toIntOrNull(16)
            val machineBytes = dataTokens.filter { HEX_BYTE.matches(it) }.joinToString(" ")
            return ListingLine(
                raw = raw,
                prefixLength = prefixLength,
                body = body,
                address = address,
                machineBytes = machineBytes,
                cycles = parseCycles(prefix),
                asmLine = asmLine,
                isComment = isComment,
                isDirective = isDirective,
                isLabel = isLabel,
                isEquate = isEquate,
                cAnchor = cAnchor,
            )
        }

        /**
         * 正文起始偏移：有列表前缀时固定为 40，否则为 0
         * （与 Flutter `listingPrefixEnd` 的判定一致）。
         */
        fun listingPrefixEnd(line: String): Int {
            if (line.length < PREFIX_LENGTH) return 0
            return if (PREFIX_PATTERN.matches(line.substring(0, PREFIX_LENGTH))) PREFIX_LENGTH else 0
        }

        private const val PREFIX_LENGTH = 40

        /** 列表前 40 列只由空格、十六进制字符与方括号组成。 */
        private val PREFIX_PATTERN = Regex("""^[ 0-9A-Fa-f\[\]]{40}""")

        private val LISTING_LABEL = Regex("""^[A-Za-z_.$][\w.$]*::?$""")

        private val LISTING_EQUATE = Regex("""^[A-Za-z_][\w.$]*\s*=\s*.*$""")

        private val C_ANCHOR = Regex(
            pattern = """;\s*(?:(?:[^;:]*?)(?:[/\\])(?=[A-Za-z0-9_.-]+\.c:))?([A-Za-z0-9_.-]+\.c):(\d+):(.*)""",
        )

        private val HEX_ADDRESS = Regex("""^[0-9A-Fa-f]{6}${'$'}""")
        private val HEX_BYTE = Regex("""^[0-9A-Fa-f]{2}${'$'}""")
        private val CYCLES = Regex("""\[(\d+)]""")
        private val DECIMAL = Regex("""^(\d+)${'$'}""")

        private fun parseCycles(prefix: String): Int? =
            CYCLES.find(prefix)?.groupValues?.get(1)?.toIntOrNull()

        private fun parseCAnchor(body: String): ListingCAnchor? {
            val match = C_ANCHOR.find(body) ?: return null
            return ListingCAnchor(
                file = match.groupValues[1],
                line = match.groupValues[2].toIntOrNull() ?: return null,
                text = match.groupValues[3].trim(),
            )
        }

        private val WHITESPACE = Regex("""[\t ]+""")
    }
}
