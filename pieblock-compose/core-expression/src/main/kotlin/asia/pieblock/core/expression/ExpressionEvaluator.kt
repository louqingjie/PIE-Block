package asia.pieblock.core.expression

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 表达式求值（UI 试算与单元测试用），对应 Dart `ExpressionEvaluator`。
 *
 * 语义与生成的 C 保持一致：除零 → 0、负数开方 → 0、`%` 用 Dart 的欧几里得取模
 * （结果非负）、`~/`（C 的 `/`）向零截断。
 */
object ExpressionEvaluator {
    @JvmStatic
    @JvmOverloads
    fun evaluate(
        node: ExpressionNode,
        inputs: Map<String, ExpressionValue> = emptyMap(),
        variables: Map<String, ExpressionValue> = emptyMap(),
    ): ExpressionValue = when (node) {
        is ExpressionLiteral -> node.value
        is ExpressionInput -> inputs[node.name] ?: ExpressionValue.ZERO
        is ExpressionVariable -> variables[node.name] ?: ExpressionValue.ZERO
        is ExpressionUnary -> evaluateUnary(node, inputs, variables)
        is ExpressionBinary -> evaluateBinary(node, inputs, variables)
        is ExpressionTernary -> {
            val condition = evaluate(node.condition, inputs, variables)
            evaluate(if (condition.isZero()) node.whenFalse else node.whenTrue, inputs, variables)
        }

        is ExpressionCall -> evaluateCall(node, inputs, variables)
    }

    private fun evaluateUnary(
        node: ExpressionUnary,
        inputs: Map<String, ExpressionValue>,
        variables: Map<String, ExpressionValue>,
    ): ExpressionValue {
        val value = evaluate(node.operand, inputs, variables)
        if (node.operator == "!") {
            return ExpressionValue.IntegerValue(if (value.isZero()) 1L else 0L)
        }
        return if (node.type == ExpressionType.Integer) {
            ExpressionValue.IntegerValue(-value.toLong())
        } else {
            ExpressionValue.RationalValue(-value.toDouble())
        }
    }

    private fun evaluateBinary(
        node: ExpressionBinary,
        inputs: Map<String, ExpressionValue>,
        variables: Map<String, ExpressionValue>,
    ): ExpressionValue {
        val a = evaluate(node.left, inputs, variables)
        val b = evaluate(node.right, inputs, variables)
        val operator = node.operator
        if (operator == "&&") {
            if (a.isZero()) return ExpressionValue.IntegerValue(0L)
            return ExpressionValue.IntegerValue(if (b.isZero()) 0L else 1L)
        }
        if (operator == "||") {
            if (!a.isZero()) return ExpressionValue.IntegerValue(1L)
            return ExpressionValue.IntegerValue(if (b.isZero()) 0L else 1L)
        }
        if (operator in comparisonOperators) {
            return ExpressionValue.IntegerValue(if (compare(a, b, operator)) 1L else 0L)
        }
        if (node.type == ExpressionType.Integer) {
            val ai = a.toLong()
            val bi = b.toLong()
            return when (operator) {
                "+" -> ExpressionValue.IntegerValue(ai + bi)
                "-" -> ExpressionValue.IntegerValue(ai - bi)
                "*" -> ExpressionValue.IntegerValue(ai * bi)
                "/" -> ExpressionValue.IntegerValue(if (bi == 0L) 0L else ai / bi)
                "%" -> ExpressionValue.IntegerValue(dartModulo(ai, bi))
                else -> ExpressionValue.IntegerValue(0L)
            }
        }
        val af = a.toDouble()
        val bf = b.toDouble()
        return when (operator) {
            "+" -> ExpressionValue.RationalValue(af + bf)
            "-" -> ExpressionValue.RationalValue(af - bf)
            "*" -> ExpressionValue.RationalValue(af * bf)
            "/" -> ExpressionValue.RationalValue(if (bf == 0.0) 0.0 else af / bf)
            else -> ExpressionValue.RationalValue(0.0)
        }
    }

    private fun evaluateCall(
        node: ExpressionCall,
        inputs: Map<String, ExpressionValue>,
        variables: Map<String, ExpressionValue>,
    ): ExpressionValue {
        val values = node.arguments.map { evaluate(it, inputs, variables) }
        return when (node.name) {
            "abs" -> if (node.type == ExpressionType.Integer) {
                ExpressionValue.IntegerValue(abs(values[0].toLong()))
            } else {
                ExpressionValue.RationalValue(abs(values[0].toDouble()))
            }

            "min" -> evaluateMinMax(values, node.type, min = true)
            "max" -> evaluateMinMax(values, node.type, min = false)
            "sign" -> {
                val value = values[0].toDouble()
                ExpressionValue.IntegerValue(
                    if (value > 0.0) 1L else if (value < 0.0) -1L else 0L,
                )
            }

            "sqrt" -> {
                val value = values[0].toDouble()
                ExpressionValue.RationalValue(if (value <= 0.0) 0.0 else sqrt(value))
            }

            "atan2" -> {
                val y = values[0].toDouble()
                val x = values[1].toDouble()
                ExpressionValue.RationalValue(if (x == 0.0 && y == 0.0) 0.0 else atan2(y, x))
            }

            else -> ExpressionValue.IntegerValue(0L)
        }
    }

    private fun evaluateMinMax(
        values: List<ExpressionValue>,
        type: ExpressionType,
        min: Boolean,
    ): ExpressionValue {
        if (type == ExpressionType.Integer) {
            val integers = values.map { it.toLong() }
            val result = integers.reduce { acc, value -> if (min) minOf(acc, value) else maxOf(acc, value) }
            return ExpressionValue.IntegerValue(result)
        }
        val doubles = values.map { it.toDouble() }
        val result = doubles.reduce { acc, value -> if (min) minOf(acc, value) else maxOf(acc, value) }
        return ExpressionValue.RationalValue(result)
    }

    private fun compare(a: ExpressionValue, b: ExpressionValue, operator: String): Boolean {
        if (a is ExpressionValue.IntegerValue && b is ExpressionValue.IntegerValue) {
            val x = a.value
            val y = b.value
            return when (operator) {
                "==" -> x == y
                "!=" -> x != y
                "<" -> x < y
                "<=" -> x <= y
                ">" -> x > y
                else -> x >= y
            }
        }
        val x = a.toDouble()
        val y = b.toDouble()
        return when (operator) {
            "==" -> x == y
            "!=" -> x != y
            "<" -> x < y
            "<=" -> x <= y
            ">" -> x > y
            else -> x >= y
        }
    }

    /** Dart `%`：欧几里得取模，结果始终非负；除数 0 → 0。 */
    private fun dartModulo(a: Long, b: Long): Long {
        if (b == 0L) return 0L
        val remainder = a % b
        return if (remainder < 0L) remainder + abs(b) else remainder
    }

    private val comparisonOperators = setOf("==", "!=", "<", "<=", ">", ">=")
}
