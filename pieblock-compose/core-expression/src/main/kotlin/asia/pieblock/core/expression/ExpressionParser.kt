package asia.pieblock.core.expression

/**
 * 单条表达式的词法/语法分析与类型推导，对应 Dart `ExpressionParser`。
 *
 * 语义（运算符优先级、诊断文案、UTF-16 偏移、整数/有理数类型推导）与
 * `packages/pieblock_core/lib/src/expression.dart` 逐字对齐。
 */
object ExpressionParser {
    /** 解析单条表达式；[variables] 提供当前作用域内的变量及类型。 */
    @JvmStatic
    @JvmOverloads
    fun parse(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
    ): ParsedExpression {
        val parser = Parser(source, variables)
        return try {
            ParsedExpression(parser.parseTop(), emptyList())
        } catch (error: SyntaxException) {
            ParsedExpression(
                null,
                listOf(
                    ExpressionDiagnostic(
                        message = error.message,
                        offset = error.offset,
                        code = error.code,
                    ),
                ),
            )
        }
    }
}

private class SyntaxException(
    override val message: String,
    val offset: Int,
    val code: ExpressionErrorCode,
) : RuntimeException(message)

private enum class FunctionKind { Abs, Min, Max, Sign, Sqrt, Atan2 }

private val functionKinds: Map<String, FunctionKind> = mapOf(
    "abs" to FunctionKind.Abs,
    "min" to FunctionKind.Min,
    "max" to FunctionKind.Max,
    "sign" to FunctionKind.Sign,
    "sqrt" to FunctionKind.Sqrt,
    "atan2" to FunctionKind.Atan2,
)

private val functionArity: Map<String, IntRange> = mapOf(
    "abs" to 1..1,
    "min" to 2..64,
    "max" to 2..64,
    "sign" to 1..1,
    "sqrt" to 1..1,
    "atan2" to 2..2,
)

private class Parser(
    private val source: String,
    private val variables: Map<String, ExpressionType>,
) {
    private var index: Int = 0

    private val atEnd: Boolean get() = index >= source.length

    fun parseTop(): ExpressionNode {
        skipWhitespace()
        if (atEnd) fail("表达式不能为空", ExpressionErrorCode.EMPTY_EXPRESSION)
        val node = parseTernary()
        skipWhitespace()
        if (!atEnd) fail("表达式末尾有多余字符", ExpressionErrorCode.TRAILING_CHARACTERS)
        return node
    }

    private fun skipWhitespace() {
        while (!atEnd) {
            val code = source[index].code
            if (code == 0x20 || code == 0x09 || code == 0x0A || code == 0x0D) {
                index++
            } else {
                return
            }
        }
    }

    /** Dart `String.startsWith(token, index)`：索引超出范围时返回 false。 */
    private fun startsWithAt(token: String): Boolean {
        if (index + token.length > source.length) return false
        for (offset in token.indices) {
            if (source[index + offset] != token[offset]) return false
        }
        return true
    }

    private fun match(token: String): Boolean {
        skipWhitespace()
        if (startsWithAt(token)) {
            index += token.length
            return true
        }
        return false
    }

    private fun expect(token: String) {
        if (!match(token)) fail("缺少 \"$token\"", ExpressionErrorCode.MISSING_TOKEN)
    }

    private fun fail(message: String, code: ExpressionErrorCode): Nothing {
        throw SyntaxException(message, index, code)
    }

    private fun parseTernary(): ExpressionNode {
        val condition = parseLogicalOr()
        if (!match("?")) return condition
        val whenTrue = parseTernary()
        expect(":")
        val whenFalse = parseTernary()
        return ExpressionTernary(condition, whenTrue, whenFalse, unify(whenTrue.type, whenFalse.type))
    }

    private fun parseLogicalOr(): ExpressionNode {
        var left = parseLogicalAnd()
        while (match("||")) {
            left = ExpressionBinary("||", left, parseLogicalAnd(), ExpressionType.Integer)
        }
        return left
    }

    private fun parseLogicalAnd(): ExpressionNode {
        var left = parseEquality()
        while (match("&&")) {
            left = ExpressionBinary("&&", left, parseEquality(), ExpressionType.Integer)
        }
        return left
    }

    private fun parseEquality(): ExpressionNode {
        var left = parseRelational()
        while (true) {
            if (match("==")) {
                left = ExpressionBinary("==", left, parseRelational(), ExpressionType.Integer)
            } else if (match("!=")) {
                left = ExpressionBinary("!=", left, parseRelational(), ExpressionType.Integer)
            } else {
                return left
            }
        }
    }

    private fun parseRelational(): ExpressionNode {
        var left = parseAdditive()
        while (true) {
            val operator = when {
                match("<=") -> "<="
                match(">=") -> ">="
                match("<") -> "<"
                match(">") -> ">"
                else -> return left
            }
            left = ExpressionBinary(operator, left, parseAdditive(), ExpressionType.Integer)
        }
    }

    private fun parseAdditive(): ExpressionNode {
        var left = parseMultiplicative()
        while (true) {
            val operator = when {
                match("+") -> "+"
                match("-") -> "-"
                else -> return left
            }
            val right = parseMultiplicative()
            left = ExpressionBinary(operator, left, right, unify(left.type, right.type))
        }
    }

    private fun parseMultiplicative(): ExpressionNode {
        var left = parseUnary()
        while (true) {
            when {
                match("*") -> {
                    val right = parseUnary()
                    left = ExpressionBinary("*", left, right, unify(left.type, right.type))
                }

                match("/") -> {
                    val right = parseUnary()
                    checkConstantDivisor(right, "除法", ExpressionErrorCode.DIVISION_BY_ZERO)
                    left = ExpressionBinary("/", left, right, unify(left.type, right.type))
                }

                match("%") -> {
                    val right = parseUnary()
                    if (left.type != ExpressionType.Integer || right.type != ExpressionType.Integer) {
                        fail("取模运算只支持整数", ExpressionErrorCode.MODULO_REQUIRES_INTEGER)
                    }
                    checkConstantDivisor(right, "取模", ExpressionErrorCode.MODULO_BY_ZERO)
                    left = ExpressionBinary("%", left, right, ExpressionType.Integer)
                }

                else -> return left
            }
        }
    }

    private fun parseUnary(): ExpressionNode {
        if (match("-")) {
            val operand = parseUnary()
            return ExpressionUnary("-", operand, operand.type)
        }
        if (match("!")) {
            return ExpressionUnary("!", parseUnary(), ExpressionType.Integer)
        }
        if (match("+")) return parseUnary()
        return parsePrimary()
    }

    private fun parsePrimary(): ExpressionNode {
        skipWhitespace()
        if (atEnd) fail("表达式不完整", ExpressionErrorCode.INCOMPLETE_EXPRESSION)
        if (source[index] == '(') {
            index++
            val node = parseTernary()
            expect(")")
            return node
        }
        val code = source[index].code
        if (code in 0x30..0x39 || source[index] == '.') return parseNumber()
        if (isIdentifierStart(code)) {
            val name = parseIdentifier()
            skipWhitespace()
            if (match("(")) return parseCall(name)
            expressionConstants[name]?.let { return ExpressionLiteral(ExpressionValue.RationalValue(it)) }
            if (isBuiltinInput(name)) return ExpressionInput(name)
            variables[name]?.let { return ExpressionVariable(name, it) }
            fail("未定义变量 \"$name\"", ExpressionErrorCode.UNDEFINED_VARIABLE)
        }
        fail("无法识别的字符 \"${source[index]}\"", ExpressionErrorCode.UNRECOGNIZED_CHARACTER)
    }

    private fun parseNumber(): ExpressionNode {
        skipWhitespace()
        val start = index
        var seenDot = false
        var seenExponent = false
        while (!atEnd) {
            val code = source[index].code
            val isDigit = code in 0x30..0x39
            if (isDigit) {
                index++
            } else if (code == 0x2E && !seenDot && !seenExponent) {
                seenDot = true
                index++
            } else if ((code == 0x65 || code == 0x45) && !seenExponent) {
                seenExponent = true
                index++
                if (!atEnd && (source[index] == '+' || source[index] == '-')) index++
            } else {
                break
            }
        }
        val text = source.substring(start, index)
        if (text.isEmpty() || text == ".") fail("数字格式不正确", ExpressionErrorCode.MALFORMED_NUMBER)
        if (seenDot || seenExponent) {
            val value = text.toDoubleOrNull()
            if (value == null || !value.isFinite()) {
                fail("数字格式不正确", ExpressionErrorCode.MALFORMED_NUMBER)
            }
            return ExpressionLiteral(ExpressionValue.RationalValue(value))
        }
        val value = text.toLongOrNull()
            ?: fail("整数超出范围", ExpressionErrorCode.INTEGER_OUT_OF_RANGE)
        if (value > 0x7FFFFFFFL || value < -0x80000000L) {
            fail("整数超出 int32 范围", ExpressionErrorCode.INTEGER_OUT_OF_INT32_RANGE)
        }
        return ExpressionLiteral(ExpressionValue.IntegerValue(value))
    }

    private fun parseIdentifier(): String {
        val start = index
        index++
        while (!atEnd && isIdentifierPart(source[index].code)) index++
        return source.substring(start, index)
    }

    private fun parseCall(name: String): ExpressionNode {
        val kind = functionKinds[name]
            ?: fail("不支持的函数 \"$name\"", ExpressionErrorCode.UNSUPPORTED_FUNCTION)
        val arguments = ArrayList<ExpressionNode>()
        skipWhitespace()
        if (!match(")")) {
            while (true) {
                arguments.add(parseTernary())
                if (match(")")) break
                expect(",")
            }
        }
        val arity = functionArity.getValue(name)
        if (arguments.size < arity.first || arguments.size > arity.last) {
            val arityText =
                if (arity.first == arity.last) "${arity.first}" else "${arity.first}–${arity.last}"
            fail("函数 $name 需要 $arityText 个参数", ExpressionErrorCode.FUNCTION_ARITY)
        }
        val resultType = when (kind) {
            FunctionKind.Abs -> arguments[0].type
            FunctionKind.Min, FunctionKind.Max -> arguments.map { it.type }.reduce(::unify)
            FunctionKind.Sign -> ExpressionType.Integer
            FunctionKind.Sqrt, FunctionKind.Atan2 -> ExpressionType.Rational
        }
        if (kind == FunctionKind.Sqrt) {
            val constant = constantValue(arguments[0])
            if ((constant?.toDouble() ?: 0.0) < 0.0) {
                fail("sqrt 的参数不能为负数", ExpressionErrorCode.SQRT_NEGATIVE)
            }
        }
        return ExpressionCall(name, arguments.toList(), resultType)
    }

    private fun checkConstantDivisor(
        divisor: ExpressionNode,
        label: String,
        code: ExpressionErrorCode,
    ) {
        val constant = constantValue(divisor) ?: return
        if (constant.isZero()) fail("$label 的除数不能为 0", code)
    }

    private fun constantValue(node: ExpressionNode): ExpressionValue? = when (node) {
        is ExpressionLiteral -> node.value
        is ExpressionUnary -> if (node.operator == "-") constantValue(node.operand)?.negated() else null
        else -> null
    }

    private fun isIdentifierStart(code: Int): Boolean =
        (code >= 0x41 && code <= 0x5A) || (code >= 0x61 && code <= 0x7A) || code == 0x5F

    private fun isIdentifierPart(code: Int): Boolean =
        isIdentifierStart(code) || (code >= 0x30 && code <= 0x39)

    private fun unify(a: ExpressionType, b: ExpressionType): ExpressionType =
        if (a == ExpressionType.Rational || b == ExpressionType.Rational) {
            ExpressionType.Rational
        } else {
            ExpressionType.Integer
        }
}
