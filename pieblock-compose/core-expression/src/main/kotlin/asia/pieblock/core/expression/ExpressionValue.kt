package asia.pieblock.core.expression

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * 表达式求值/字面量的数值，保留整数与有理数两种形态以匹配 Dart `num`。
 *
 * 整数分支用 [Long]（Dart VM int 为 64 位），有理数分支用 [Double]（Dart double）。
 */
sealed class ExpressionValue {
    abstract val type: ExpressionType

    /** 按 Dart `num.toInt()` 语义截断（向零取整）。 */
    abstract fun toLong(): Long

    abstract fun toDouble(): Double

    /** Dart `num.toString()`（golden 的 `eval` 字段）。 */
    abstract fun toDartString(): String

    fun negated(): ExpressionValue = when (this) {
        is IntegerValue -> IntegerValue(-value)
        is RationalValue -> RationalValue(-value)
    }

    /** 数值是否等于 0（Dart `num == 0` 语义，`-0.0` 也算 0）。 */
    fun isZero(): Boolean = toDouble() == 0.0

    data class IntegerValue(val value: Long) : ExpressionValue() {
        override val type: ExpressionType get() = ExpressionType.Integer

        override fun toLong(): Long = value

        override fun toDouble(): Double = value.toDouble()

        override fun toDartString(): String = value.toString()
    }

    data class RationalValue(val value: Double) : ExpressionValue() {
        override val type: ExpressionType get() = ExpressionType.Rational

        override fun toLong(): Long = value.toLong()

        override fun toDouble(): Double = value

        override fun toDartString(): String = formatDartDouble(value)
    }

    companion object {
        @JvmField
        val ZERO: ExpressionValue = IntegerValue(0L)

        @JvmStatic
        fun of(value: Long): ExpressionValue = IntegerValue(value)

        @JvmStatic
        fun of(value: Double): ExpressionValue = RationalValue(value)
    }
}

/**
 * Dart `double.toString()` 的逐字节等价实现。
 *
 * Dart 规则：最短可往返十进数字；十进制指数 `-6 <= e < 21` 用普通写法（整数补 `.0`），
 * 否则用 `1.5e-7` / `1e+21` 形式的指数写法。用 `BigDecimal` 求最短往返表示，
 * 与 Dart 3.x 的输出对齐（已用 6 万个随机 double 对拍验证）。
 */
fun formatDartDouble(value: Double): String {
    if (value.isNaN()) return "NaN"
    if (value.isInfinite()) return if (value < 0.0) "-Infinity" else "Infinity"
    if (value == 0.0) return if (value.toRawBits() != 0L) "-0.0" else "0.0"

    val negative = value < 0.0
    val magnitude = kotlin.math.abs(value)
    val exact = BigDecimal(magnitude)
    var chosen: BigDecimal? = null
    for (precision in 1..17) {
        val nearest = exact.round(MathContext(precision, RoundingMode.HALF_EVEN))
        val floor = exact.round(MathContext(precision, RoundingMode.FLOOR))
        val ceiling = exact.round(MathContext(precision, RoundingMode.CEILING))
        var best: BigDecimal? = null
        for (candidate in listOf(nearest, floor, ceiling)) {
            val clean = candidate.stripTrailingZeros()
            if (clean.signum() == 0 || clean.precision() > precision) continue
            if (clean.toDouble() != magnitude) continue
            if (best == null || clean.precision() < best.precision()) {
                best = clean
                continue
            }
            if (clean.precision() == best.precision()) {
                val distance = clean.subtract(exact).abs().compareTo(best.subtract(exact).abs())
                val cleanEven = !clean.unscaledValue().testBit(0)
                if (distance < 0 || (distance == 0 && cleanEven)) best = clean
            }
        }
        if (best != null) {
            chosen = best
            break
        }
    }
    val picked = chosen ?: exact.round(MathContext(17, RoundingMode.HALF_EVEN)).stripTrailingZeros()
    val digits = picked.unscaledValue().abs().toString()
    val exponent = digits.length - picked.scale() - 1
    val builder = StringBuilder()
    if (negative) builder.append('-')
    when {
        exponent >= 21 || exponent < -6 -> {
            builder.append(digits[0])
            if (digits.length > 1) {
                builder.append('.')
                builder.append(digits, 1, digits.length)
            }
            builder.append('e')
            if (exponent >= 0) builder.append('+')
            builder.append(exponent)
        }

        exponent < 0 -> {
            builder.append("0.")
            repeat(-exponent - 1) { builder.append('0') }
            builder.append(digits)
        }

        exponent >= digits.length - 1 -> {
            builder.append(digits)
            repeat(exponent - (digits.length - 1)) { builder.append('0') }
            builder.append(".0")
        }

        else -> {
            builder.append(digits, 0, exponent + 1)
            builder.append('.')
            builder.append(digits, exponent + 1, digits.length)
        }
    }
    return builder.toString()
}
