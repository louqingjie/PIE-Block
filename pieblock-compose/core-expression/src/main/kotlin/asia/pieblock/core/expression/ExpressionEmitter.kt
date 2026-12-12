package asia.pieblock.core.expression

/**
 * C 表达式代码发射器，对应 Dart `ExpressionEmitter`。
 *
 * [inputCode] / [variableCode] 把表达式里的输入名/变量名映射成 C 里实际读取的代码
 * （例如 `INPUT_LX` / `VAR_speed`）；[helpers] 记录实际用到的运行时 helper，
 * 交给 [ExpressionRuntime.code] 生成 helper 源码。
 */
class ExpressionEmitter(
    private val inputCode: (String) -> String,
    private val variableCode: (String) -> String,
) {
    /** 已用到的 helper（`div_i`、`sqrt_f` 等，按 Dart 的 record 名字）。 */
    val helpers: MutableSet<String> = linkedSetOf()

    fun emit(node: ExpressionNode): String = emitNode(node)

    /** 按目标类型发射；类型一致时直接返回，否则插入 Dart 同款转换。 */
    fun emitCast(node: ExpressionNode, target: ExpressionType): String = cast(node, target)

    private fun cast(node: ExpressionNode, target: ExpressionType): String {
        val code = emitNode(node)
        if (node.type == target) return code
        return "(( ${target.cType})($code))"
    }

    private fun emitNode(node: ExpressionNode): String = when (node) {
        is ExpressionLiteral -> when (node.type) {
            ExpressionType.Integer -> "((int32_t)${node.value.toLong()}L)"
            ExpressionType.Rational -> "((float)${formatDartDouble(node.value.toDouble())})"
        }

        is ExpressionInput -> "((int32_t)(${inputCode(node.name)}))"
        is ExpressionVariable -> "((${node.type.cType})(${variableCode(node.name)}))"
        is ExpressionUnary -> emitUnary(node)
        is ExpressionBinary -> emitBinary(node)
        is ExpressionTernary -> emitTernary(node)
        is ExpressionCall -> emitCall(node.name, node.arguments, node.type)
    }

    private fun emitUnary(node: ExpressionUnary): String {
        val operand = emitNode(node.operand)
        if (node.operator == "!") return "((int32_t)!($operand))"
        val cast = if (node.type == ExpressionType.Integer) "-((int32_t)" else "-((float)"
        return "($cast$operand))"
    }

    private fun emitBinary(node: ExpressionBinary): String {
        val operator = node.operator
        if (operator == "&&" || operator == "||") {
            return "((int32_t)((( ${emitNode(node.left)}) != 0) $operator " +
                "((${emitNode(node.right)}) != 0)))"
        }
        if (operator in comparisonOperators) {
            val castType = if (node.type == ExpressionType.Rational) "float" else "int32_t"
            return "((int32_t)(($castType)(${emitNode(node.left)}) $operator " +
                "($castType)(${emitNode(node.right)})))"
        }
        if (node.type == ExpressionType.Integer) {
            val a = "((int32_t)(${emitNode(node.left)}))"
            val b = "((int32_t)(${emitNode(node.right)}))"
            return when (operator) {
                "+" -> "(($a) + ($b))"
                "-" -> "(($a) - ($b))"
                "*" -> "(($a) * ($b))"
                "/" -> helperCall("div_i", "$a, $b")
                "%" -> helperCall("mod_i", "$a, $b")
                else -> "0"
            }
        }
        val af = "((float)(${emitNode(node.left)}))"
        val bf = "((float)(${emitNode(node.right)}))"
        return when (operator) {
            "+" -> "(($af) + ($bf))"
            "-" -> "(($af) - ($bf))"
            "*" -> "(($af) * ($bf))"
            "/" -> helperCall("div_f", "$af, $bf")
            else -> "0.0f"
        }
    }

    private fun emitTernary(node: ExpressionTernary): String {
        val type = node.type
        return "(((${emitNode(node.condition)}) != 0) ? (${cast(node.whenTrue, type)}) : " +
            "(${cast(node.whenFalse, type)}))"
    }

    private fun emitCall(
        name: String,
        arguments: List<ExpressionNode>,
        type: ExpressionType,
    ): String = when (name) {
        "abs" -> helperCall(
            if (type == ExpressionType.Integer) "abs_i" else "abs_f",
            cast(arguments[0], type),
        )

        "min", "max" -> {
            var current = cast(arguments[0], type)
            var index = 1
            while (index < arguments.size) {
                val next = cast(arguments[index], type)
                val helper = if (type == ExpressionType.Integer) "${name}_i" else "${name}_f"
                current = helperCall(helper, "$current, $next")
                index++
            }
            current
        }

        "sign" -> {
            val argumentType = arguments[0].type
            helperCall(
                if (argumentType == ExpressionType.Integer) "sign_i" else "sign_f",
                emitNode(arguments[0]),
            )
        }

        "sqrt" -> helperCall("sqrt_f", "((float)(${emitNode(arguments[0])}))")
        "atan2" -> helperCall(
            "atan2_f",
            "((float)(${emitNode(arguments[0])})), ((float)(${emitNode(arguments[1])}))",
        )

        else -> "0"
    }

    private fun helperCall(record: String, arguments: String): String {
        helpers.add(record)
        val helperName = when (record) {
            "div_i" -> "pb_div_i"
            "mod_i" -> "pb_mod_i"
            "div_f" -> "pb_div_f"
            "abs_i" -> "pb_abs_i"
            "abs_f" -> "pb_abs_f"
            "min_i" -> "pb_min_i"
            "min_f" -> "pb_min_f"
            "max_i" -> "pb_max_i"
            "max_f" -> "pb_max_f"
            "sign_i" -> "pb_sign_i"
            "sign_f" -> "pb_sign_f"
            "sqrt_f" -> "pb_sqrt"
            "atan2_f" -> "pb_atan2"
            else -> "pb_$record"
        }
        return "$helperName($arguments)"
    }

    private companion object {
        val comparisonOperators = setOf("==", "!=", "<", "<=", ">", ">=")
    }
}
