package asia.pieblock.core.expression

/**
 * 表达式运行时 helper 代码生成，对应 Dart `ExpressionRuntime`。
 *
 * 只包含实际用到的 helper，并按 Dart 的固定顺序输出，保持旧配置的 C 输出不变。
 */
object ExpressionRuntime {
    /** Dart `_orderedHelpers`：输出顺序。 */
    @JvmField
    val orderedHelpers: List<String> = listOf(
        "clamp_i",
        "clamp_f",
        "servo_duty",
        "div_i",
        "mod_i",
        "div_f",
        "abs_i",
        "abs_f",
        "min_i",
        "min_f",
        "max_i",
        "max_f",
        "sign_i",
        "sign_f",
        "sqrt_f",
        "atan2_f",
    )

    /** 全部 helper 名字。 */
    @JvmField
    val allHelperNames: Set<String> = orderedHelpers.toSet()

    /** 生成 helper 代码；[helpers] 为空时返回空字符串。 */
    @JvmStatic
    fun code(helpers: Set<String>): String {
        val used = orderedHelpers.filter { helpers.contains(it) }
        if (used.isEmpty()) return ""
        val builder = StringBuilder()
        if (helpers.contains("sqrt_f") || helpers.contains("atan2_f")) {
            builder.append(MATH_HEADER)
        }
        for (name in used) {
            builder.append(helperSource(name))
            // Dart 侧每个 helper 用 `writeln` 追加，因此多出一个空行。
            builder.append('\n')
        }
        return builder.toString()
    }

    private fun helperSource(name: String): String = when (name) {
        "clamp_i" -> CLAMP_I
        "clamp_f" -> CLAMP_F
        "servo_duty" -> SERVO_DUTY
        "div_i" -> DIV_I
        "mod_i" -> MOD_I
        "div_f" -> DIV_F
        "abs_i" -> ABS_I
        "abs_f" -> ABS_F
        "min_i" -> MIN_I
        "min_f" -> MIN_F
        "max_i" -> MAX_I
        "max_f" -> MAX_F
        "sign_i" -> SIGN_I
        "sign_f" -> SIGN_F
        "sqrt_f" -> SQRT_F
        "atan2_f" -> ATAN2_F
        else -> ""
    }

    private const val MATH_HEADER = """#if defined(__SDCC)
#include <math.h>
#define PB_ATAN2 atan2f
#define PB_SQRT sqrtf
#else
#include "MATH.H"
#define PB_ATAN2 atan2
#define PB_SQRT sqrt
#endif
"""

    private const val CLAMP_I = """static int32_t pb_clamp_i(int32_t value, int32_t min, int32_t max)
{
    if (value < min) return min;
    if (value > max) return max;
    return value;
}
"""

    private const val CLAMP_F = """static float pb_clamp_f(float value, float min, float max)
{
    if (value < min) return min;
    if (value > max) return max;
    return value;
}
"""

    private const val SERVO_DUTY = """static int pb_servo_duty(float angle)
{
    if (angle < -90.0f) angle = -90.0f;
    if (angle > 90.0f) angle = 90.0f;
    return (int)(750.0f + angle * 5.5555556f);
}
"""

    private const val DIV_I = """static int32_t pb_div_i(int32_t a, int32_t b)
{
    return b == 0 ? 0 : a / b;
}
"""

    private const val MOD_I = """static int32_t pb_mod_i(int32_t a, int32_t b)
{
    return b == 0 ? 0 : a % b;
}
"""

    private const val DIV_F = """static float pb_div_f(float a, float b)
{
    return b == 0.0f ? 0.0f : a / b;
}
"""

    private const val ABS_I = """static int32_t pb_abs_i(int32_t value)
{
    return value < 0 ? -value : value;
}
"""

    private const val ABS_F = """static float pb_abs_f(float value)
{
    return value < 0.0f ? -value : value;
}
"""

    private const val MIN_I = """static int32_t pb_min_i(int32_t a, int32_t b)
{
    return a < b ? a : b;
}
"""

    private const val MIN_F = """static float pb_min_f(float a, float b)
{
    return a < b ? a : b;
}
"""

    private const val MAX_I = """static int32_t pb_max_i(int32_t a, int32_t b)
{
    return a > b ? a : b;
}
"""

    private const val MAX_F = """static float pb_max_f(float a, float b)
{
    return a > b ? a : b;
}
"""

    private const val SIGN_I = """static int32_t pb_sign_i(int32_t value)
{
    return value > 0 ? 1 : (value < 0 ? -1 : 0);
}
"""

    private const val SIGN_F = """static int32_t pb_sign_f(float value)
{
    return value > 0.0f ? 1 : (value < 0.0f ? -1 : 0);
}
"""

    private const val SQRT_F = """static float pb_sqrt(float value)
{
    return value <= 0.0f ? 0.0f : (float)PB_SQRT(value);
}
"""

    private const val ATAN2_F = """static float pb_atan2(float y, float x)
{
    if (x == 0.0f && y == 0.0f) return 0.0f;
    return (float)PB_ATAN2(y, x);
}
"""
}
