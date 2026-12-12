package asia.pieblock.demo.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * PIE-Block 的品牌色：欢迎页的青蓝与珊瑚粉（与 Flutter 端
 * lib/src/design/app_theme.dart 的 AppBrand 保持一致），
 * 这里扩展成一套更适合 M3 Expressive 的明暗色板。
 */
object Branch {
    val Cyan = Color(0xFF02ACC0)
    val CyanDeep = Color(0xFF00696F)
    val CyanBright = Color(0xFF4DD8E3)
    val Coral = Color(0xFFEF685D)
}

/**
 * Light 色板：以青蓝为主色、珊瑚粉为次色，第三色用暖黄绿色，
 * 让 M3E 的“强调型”界面在浅色下也有情绪起伏。
 */
fun lightScheme(): ColorScheme = lightColorScheme(
    primary = Color(0xFF00696F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9CF1F8),
    onPrimaryContainer = Color(0xFF002023),
    inversePrimary = Color(0xFF4DD8E3),
    secondary = Color(0xFF9C4237),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDAD3),
    onSecondaryContainer = Color(0xFF3D0B08),
    tertiary = Color(0xFF5B5F00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE6EA7A),
    onTertiaryContainer = Color(0xFF1B1E00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6FAFA),
    onBackground = Color(0xFF171D1D),
    surface = Color(0xFFF6FAFA),
    onSurface = Color(0xFF171D1D),
    surfaceVariant = Color(0xFFDBE4E4),
    onSurfaceVariant = Color(0xFF3F4949),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F5),
    surfaceContainer = Color(0xFFEAEFEF),
    surfaceContainerHigh = Color(0xFFE4EAEA),
    surfaceContainerHighest = Color(0xFFDEE4E5),
    outline = Color(0xFF6F7979),
    outlineVariant = Color(0xFFBEC8C8),
    inverseSurface = Color(0xFF2B3232),
    inverseOnSurface = Color(0xFFECF1F2),
)

/**
 * Dark 色板：产品截图的主基调，表面带一点青绿偏色。
 */
fun darkScheme(): ColorScheme = darkColorScheme(
    primary = Branch.CyanBright,
    onPrimary = Color(0xFF00363B),
    primaryContainer = Color(0xFF004F55),
    onPrimaryContainer = Color(0xFF97F0F9),
    inversePrimary = Color(0xFF00696F),
    secondary = Color(0xFFFFB4A8),
    onSecondary = Color(0xFF5D160E),
    secondaryContainer = Color(0xFF7C2B21),
    onSecondaryContainer = Color(0xFFFFDAD3),
    tertiary = Color(0xFFD7DC6A),
    onTertiary = Color(0xFF2E3200),
    tertiaryContainer = Color(0xFF454900),
    onTertiaryContainer = Color(0xFFF2F78C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0A1011),
    onBackground = Color(0xFFDDE3E4),
    surface = Color(0xFF0A1011),
    onSurface = Color(0xFFDDE3E4),
    surfaceVariant = Color(0xFF3F4949),
    onSurfaceVariant = Color(0xFFBEC8C9),
    surfaceContainerLowest = Color(0xFF050A0B),
    surfaceContainerLow = Color(0xFF121A1B),
    surfaceContainer = Color(0xFF161F20),
    surfaceContainerHigh = Color(0xFF1F292A),
    surfaceContainerHighest = Color(0xFF2A3435),
    outline = Color(0xFF889394),
    outlineVariant = Color(0xFF3F4949),
    inverseSurface = Color(0xFFDDE3E4),
    inverseOnSurface = Color(0xFF2B3232),
)

/** M3E 的圆形/圆角刻度：沿用产品里 10 级 corner token。 */
val AppShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/** 代码区域用的字体族；没有打包等宽字体，交给系统等宽回退。 */
val MonoFamily: FontFamily get() = FontFamily.Monospace

/**
 * 全局主题。动效方案可在“表现型 / 标准型”之间切换，
 * 用于并排对比 M3E motion physics 与 M3 标准动效。
 */
@Composable
fun PieBlockTheme(
    dark: Boolean,
    expressiveMotion: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = if (dark) darkScheme() else lightScheme(),
        motionScheme = if (expressiveMotion) MotionScheme.expressive() else MotionScheme.standard(),
        shapes = AppShapes,
        typography = Typography(),
        content = content,
    )
}

/** 当前主题下的品牌高亮色（用于少量需要超出 ColorScheme 的插画/徽标）。 */
@Composable
fun accentCyan(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Branch.CyanBright else Branch.CyanDeep

/** 深色主题判定，UI 插画按此切换描边/渐变。 */
@Composable
fun isDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f
