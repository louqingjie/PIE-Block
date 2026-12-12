package asia.pieblock.core.expression

/**
 * 表达式解析/类型检查错误码。`id` 稳定、机器可读，供 codegen / 校验器 / UI 分类引用。
 */
enum class ExpressionErrorCode(val id: String) {
    /** 兜底：手工构造的诊断。 */
    SYNTAX("syntax"),
    EMPTY_EXPRESSION("empty_expression"),
    TRAILING_CHARACTERS("trailing_characters"),
    INCOMPLETE_EXPRESSION("incomplete_expression"),
    MISSING_TOKEN("missing_token"),
    UNRECOGNIZED_CHARACTER("unrecognized_character"),
    UNDEFINED_VARIABLE("undefined_variable"),
    MALFORMED_NUMBER("malformed_number"),
    INTEGER_OUT_OF_RANGE("integer_out_of_range"),
    INTEGER_OUT_OF_INT32_RANGE("integer_out_of_int32_range"),
    UNSUPPORTED_FUNCTION("unsupported_function"),
    FUNCTION_ARITY("function_arity"),
    MODULO_REQUIRES_INTEGER("modulo_requires_integer"),
    DIVISION_BY_ZERO("division_by_zero"),
    MODULO_BY_ZERO("modulo_by_zero"),
    SQRT_NEGATIVE("sqrt_negative"),
}

/**
 * 表达式解析/类型检查诊断。
 *
 * [message] / [offset] 与 Dart `ExpressionDiagnostic` 逐字对齐（`offset` 是原字符串中的
 * UTF-16（Dart 字符）偏移，便于 UI 标记）；[code] / [fieldPath] 是 Kotlin 侧扩展字段，
 * 供 codegen、校验器与 UI 直接引用，不参与 Dart golden 的逐字对比。
 */
data class ExpressionDiagnostic(
    val message: String,
    val offset: Int,
    val code: ExpressionErrorCode = ExpressionErrorCode.SYNTAX,
    val fieldPath: String? = null,
) {
    fun withFieldPath(path: String?): ExpressionDiagnostic = copy(fieldPath = path)
}

/** 解析/编译失败时抛出；[diagnostic] 保留与 Dart 一致的文案与偏移。 */
class ExpressionException(
    val diagnostic: ExpressionDiagnostic,
) : IllegalArgumentException(diagnostic.message)
