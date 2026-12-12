package asia.pieblock.core.expression

/**
 * 表达式的值类型。整数按 C 的 `int32_t` 语义，有理数按 `float` 语义。
 *
 * 与 Dart `ExpressionType` 对齐；[wireName] 是 Dart `enum.name`（golden 里的 `integer`/`rational`）。
 */
enum class ExpressionType(val wireName: String) {
    Integer("integer"),
    Rational("rational"),
    ;

    /** 生成 C 代码时使用的类型名。 */
    val cType: String
        get() = if (this == Integer) "int32_t" else "float"

    companion object {
        @JvmStatic
        fun fromWireName(name: String): ExpressionType = when (name) {
            Integer.wireName -> Integer
            Rational.wireName -> Rational
            else -> throw IllegalArgumentException("未知的表达式类型：$name")
        }
    }
}
