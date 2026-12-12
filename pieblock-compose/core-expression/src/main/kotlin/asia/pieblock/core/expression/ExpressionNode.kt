package asia.pieblock.core.expression

/** 表达式 AST 节点；[type] 是解析期推导出的值类型。 */
sealed class ExpressionNode {
    abstract val type: ExpressionType
}

final class ExpressionLiteral(
    val value: ExpressionValue,
) : ExpressionNode() {
    override val type: ExpressionType get() = value.type

    override fun toString(): String = "ExpressionLiteral($value)"
}

final class ExpressionInput(
    val name: String,
) : ExpressionNode() {
    override val type: ExpressionType get() = ExpressionType.Integer

    override fun toString(): String = "ExpressionInput($name)"
}

final class ExpressionVariable(
    val name: String,
    override val type: ExpressionType,
) : ExpressionNode() {
    override fun toString(): String = "ExpressionVariable($name, $type)"
}

final class ExpressionUnary(
    val operator: String,
    val operand: ExpressionNode,
    override val type: ExpressionType,
) : ExpressionNode() {
    override fun toString(): String = "ExpressionUnary($operator, $operand, $type)"
}

final class ExpressionBinary(
    val operator: String,
    val left: ExpressionNode,
    val right: ExpressionNode,
    override val type: ExpressionType,
) : ExpressionNode() {
    override fun toString(): String = "ExpressionBinary($operator, $left, $right, $type)"
}

final class ExpressionTernary(
    val condition: ExpressionNode,
    val whenTrue: ExpressionNode,
    val whenFalse: ExpressionNode,
    override val type: ExpressionType,
) : ExpressionNode() {
    override fun toString(): String =
        "ExpressionTernary($condition, $whenTrue, $whenFalse, $type)"
}

final class ExpressionCall(
    val name: String,
    val arguments: List<ExpressionNode>,
    override val type: ExpressionType,
) : ExpressionNode() {
    override fun toString(): String = "ExpressionCall($name, $arguments, $type)"
}

/** 解析结果：成功时 [root] 非空且没有诊断。 */
data class ParsedExpression(
    val root: ExpressionNode?,
    val diagnostics: List<ExpressionDiagnostic>,
) {
    val ok: Boolean get() = root != null && diagnostics.isEmpty()

    /** 成功时返回根节点，失败时抛出携带诊断的 [ExpressionException]。 */
    fun rootOrThrow(): ExpressionNode =
        root ?: throw ExpressionException(
            diagnostics.firstOrNull() ?: ExpressionDiagnostic("表达式不能为空", 0),
        )
}
