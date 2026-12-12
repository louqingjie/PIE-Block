package asia.pieblock.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 语义状态色调。
 *
 * M3 的 `ColorScheme` 没有 warning / success 角色，这里给出成对的
 * 可访问色（content / container / onContainer），替换裸 orange / green，
 * 保证深浅色下都有足够对比度。
 */
enum class StatusTone {
    /** 中性：等待、未开始、只读。 */
    Neutral,

    /** 信息 / 进行中：与 primary 同族。 */
    Info,

    /** 成功：HEX 校验通过、烧录完成。 */
    Success,

    /** 警告：可继续但有风险。 */
    Warning,

    /** 错误：阻断操作的失败。 */
    Error,
}

/** 一组状态色：容器色、容器上的前景色、裸前景色。 */
@Immutable
data class StatusToneColors(
    val content: Color,
    val container: Color,
    val onContainer: Color,
)

/** 深色主题判定：背景亮度低于 0.5 视为深色。纯函数，可在测试里直接断言。 */
fun ColorScheme.isDarkScheme(): Boolean = background.luminance() < 0.5f

/**
 * 取指定语义状态在给定色板下的成对颜色。
 *
 * 纯函数（不做组合），便于测试对比度；组件内请用 `Theme.statusColors(tone)`。
 */
fun statusToneColors(tone: StatusTone, colorScheme: ColorScheme): StatusToneColors {
    val dark = colorScheme.isDarkScheme()
    return when (tone) {
        StatusTone.Neutral -> StatusToneColors(
            content = colorScheme.onSurfaceVariant,
            container = colorScheme.surfaceContainerHigh,
            onContainer = colorScheme.onSurfaceVariant,
        )
        StatusTone.Info -> StatusToneColors(
            content = colorScheme.primary,
            container = colorScheme.primaryContainer,
            onContainer = colorScheme.onPrimaryContainer,
        )
        StatusTone.Success -> if (dark) {
            StatusToneColors(
                content = Color(0xFF7FD99A),
                container = Color(0xFF17351F),
                onContainer = Color(0xFFD7F5DD),
            )
        } else {
            StatusToneColors(
                content = Color(0xFF1B5E20),
                container = Color(0xFFD7F5DD),
                onContainer = Color(0xFF0B2E11),
            )
        }
        StatusTone.Warning -> if (dark) {
            StatusToneColors(
                content = Color(0xFFFFB74D),
                container = Color(0xFF3E2A00),
                onContainer = Color(0xFFFFE0B2),
            )
        } else {
            StatusToneColors(
                content = Color(0xFF8A4B00),
                container = Color(0xFFFFE0B2),
                onContainer = Color(0xFF2E1500),
            )
        }
        StatusTone.Error -> StatusToneColors(
            content = colorScheme.error,
            container = colorScheme.errorContainer,
            onContainer = colorScheme.onErrorContainer,
        )
    }
}

/** WCAG 2.1 相对对比度（1.0–21.0）。供测试与可访问性自查使用。 */
internal fun wcagContrast(foreground: Color, background: Color): Float {
    val a = foreground.luminance()
    val b = background.luminance()
    val brighter = if (a >= b) a else b
    val darker = if (a >= b) b else a
    return (brighter + 0.05f) / (darker + 0.05f)
}
