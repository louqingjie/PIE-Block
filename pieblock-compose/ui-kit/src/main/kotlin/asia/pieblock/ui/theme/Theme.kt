package asia.pieblock.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * PIE-Block 全局主题（Material 3 Expressive）。
 *
 * 一次性装配品牌色板、十级形状、字体与动效方案；页面只声明内容，
 * 不再重复写圆角 / 动效曲线。桌面端默认深色（对齐产品截图），但
 * 通过 [dark] 参数切换为浅色。
 *
 * @param dark 是否使用深色色板；默认跟随系统。
 * @param expressiveMotion 动效方案：true 为 M3E 表现型（物理弹簧），
 *   false 为 M3 标准型，可在设置页实时切换对比。
 * @param content 主题内容。
 */
@Composable
fun PieBlockTheme(
    dark: Boolean = isSystemInDarkTheme(),
    expressiveMotion: Boolean = true,
    colorScheme: ColorScheme? = null,
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = colorScheme ?: if (dark) pieBlockDarkColorScheme() else pieBlockLightColorScheme(),
        motionScheme = if (expressiveMotion) MotionScheme.expressive() else MotionScheme.standard(),
        shapes = AppShapes,
        typography = pieBlockTypography(),
        content = content,
    )
}

/** 当前主题的色板；等价于 `MaterialTheme.colorScheme`，便于组件内部简写。 */
@Composable
fun pieBlockColorScheme(): ColorScheme = MaterialTheme.colorScheme

/** 当前是否深色主题（按背景亮度判定，不依赖额外状态）。 */
@Composable
fun isPieBlockDark(): Boolean = MaterialTheme.colorScheme.isDarkScheme()

/**
 * 当前主题的品牌强调色：深色主题用青蓝亮色档，浅色主题用青蓝深色档。
 * 仅用于少量需要超出 `ColorScheme` 的插画 / 徽标 / 渐变。
 */
@Composable
fun brandAccent(): Color = if (isPieBlockDark()) BrandColors.CyanBright else BrandColors.CyanDeep
