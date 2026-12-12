package asia.pieblock.core.expression

/**
 * 表达式分析入口：解析 + 类型检查，并把调用方的字段路径附加到诊断上，
 * 便于 UI/codegen 直接定位 `modes.1.actions.2.expression` 之类的字段。
 */
object ExpressionAnalyzer {
    @JvmStatic
    @JvmOverloads
    fun analyze(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
        fieldPath: String? = null,
    ): ParsedExpression {
        val parsed = ExpressionParser.parse(source, variables)
        if (fieldPath == null || parsed.diagnostics.isEmpty()) return parsed
        return ParsedExpression(
            parsed.root,
            parsed.diagnostics.map { it.copy(fieldPath = fieldPath) },
        )
    }
}

/** 一次完整编译（解析 + C 表达式 + helper 源码）的结果。 */
data class CompiledExpression(
    val source: String,
    val root: ExpressionNode,
    val type: ExpressionType,
    val code: String,
    val helpers: Set<String>,
    val runtimeCode: String,
)

/**
 * 表达式编译入口：解析、生成 C 表达式与运行时 helper。
 *
 * [inputCode] / [variableCode] 把输入名/变量名映射成 C 代码（如 `INPUT_LX`/`VAR_speed`），
 * 与 Dart `ExpressionEmitter` 的构造参数一致。
 */
class ExpressionCompiler(
    private val inputCode: (String) -> String = { it },
    private val variableCode: (String) -> String = { it },
) {
    private val sharedEmitter = ExpressionEmitter(inputCode, variableCode)

    /** 共享 emitter 已用到的 helper（随 [emit]/[emitCast] 增长）。 */
    val helpers: Set<String> get() = sharedEmitter.helpers

    fun emit(node: ExpressionNode): String = sharedEmitter.emit(node)

    fun emitCast(node: ExpressionNode, target: ExpressionType): String =
        sharedEmitter.emitCast(node, target)

    /** 共享 emitter 已用到 helper 对应的运行时源码。 */
    fun runtimeCode(): String = ExpressionRuntime.code(sharedEmitter.helpers)

    /**
     * 编译单条表达式；解析失败时抛出 [ExpressionException]。
     */
    @JvmOverloads
    fun compile(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
    ): CompiledExpression {
        val parsed = ExpressionParser.parse(source, variables)
        val diagnostic = parsed.diagnostics.firstOrNull()
        if (diagnostic != null) throw ExpressionException(diagnostic)
        val root = parsed.root ?: throw ExpressionException(
            ExpressionDiagnostic("表达式不能为空", 0, ExpressionErrorCode.EMPTY_EXPRESSION),
        )
        // 每次编译用独立 emitter，避免上一次编译的 helpers 泄漏到这一次。
        val emitter = ExpressionEmitter(inputCode, variableCode)
        val code = emitter.emit(root)
        val usedHelpers: Set<String> = emitter.helpers.toSet()
        return CompiledExpression(
            source = source,
            root = root,
            type = root.type,
            code = code,
            helpers = usedHelpers,
            runtimeCode = ExpressionRuntime.code(usedHelpers),
        )
    }

    /** 编译单条表达式；失败时返回 null（便于 UI 预览）。 */
    @JvmOverloads
    fun compileOrNull(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
    ): CompiledExpression? = try {
        compile(source, variables)
    } catch (_: ExpressionException) {
        null
    }
}
