package asia.pieblock.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * PIE-Block 品牌色。
 *
 * 与 Flutter 端 `lib/src/design/app_theme.dart` 的 `AppBrand` / `Branch` 保持一致：
 * 品牌主色是青蓝 `#02ACC0`，次色是珊瑚 `#EF685D`。主题的 primary 由青蓝派生、
 * secondary 由珊瑚派生，不做动态取色，避免主色被旋转到与品牌无关的色相。
 *
 * 纯数据对象，可在单元测试里直接断言；不要在组件里散写十六进制色值。
 */
object BrandColors {
    /** 品牌青蓝（品牌主色，用于渐变、插画与强调）。 */
    val Cyan: Color = Color(0xFF02ACC0)

    /** 青蓝在浅色主题下的深色档（用作 `inversePrimary` 与浅色画布上的重音）。 */
    val CyanDeep: Color = Color(0xFF00696F)

    /** 青蓝在深色主题下的亮色档（深色主题 primary）。 */
    val CyanBright: Color = Color(0xFF4DD8E3)

    /** 品牌珊瑚（品牌次色）。 */
    val Coral: Color = Color(0xFFEF685D)

    /** 青蓝上的可读前景色。 */
    val OnCyan: Color = Color(0xFF00363D)

    /** 珊瑚上的可读前景色。 */
    val OnCoral: Color = Color(0xFF3D0B08)
}

/**
 * 浅色主题色板。
 *
 * 以青蓝为 primary、珊瑚为 secondary、暖黄绿为 tertiary。表面层级显式指定
 * `surfaceContainerLowest…Highest`（M3 的容器阶梯），页面分层只靠表面色调差
 * 表达，不再叠加阴影。`surfaceDim` / `surfaceBright` 与固定色（fixed）角色也
 * 一并补齐，保证 `ColorScheme` 的所有角色都来自同一套色板。
 */
fun pieBlockLightColorScheme(): ColorScheme = lightColorScheme(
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
    surfaceTint = Color(0xFF00696F),
    inverseSurface = Color(0xFF2B3232),
    inverseOnSurface = Color(0xFFECF1F2),
    surfaceDim = Color(0xFFD5DBDB),
    surfaceBright = Color(0xFFFAFDFD),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F5),
    surfaceContainer = Color(0xFFEAEFEF),
    surfaceContainerHigh = Color(0xFFE4EAEA),
    surfaceContainerHighest = Color(0xFFDEE4E5),
    outline = Color(0xFF6F7979),
    outlineVariant = Color(0xFFBEC8C8),
    scrim = Color(0xFF000000),
    primaryFixed = Color(0xFF9CF1F8),
    primaryFixedDim = Color(0xFF4DD8E3),
    onPrimaryFixed = Color(0xFF002023),
    onPrimaryFixedVariant = Color(0xFF00696F),
    secondaryFixed = Color(0xFFFFDAD3),
    secondaryFixedDim = Color(0xFFFFB4A8),
    onSecondaryFixed = Color(0xFF3D0B08),
    onSecondaryFixedVariant = Color(0xFF9C4237),
    tertiaryFixed = Color(0xFFE6EA7A),
    tertiaryFixedDim = Color(0xFFD7DC6A),
    onTertiaryFixed = Color(0xFF1B1E00),
    onTertiaryFixedVariant = Color(0xFF5B5F00),
)

/**
 * 深色主题色板：产品截图的主基调，表面带一点青绿偏色。
 *
 * 与浅色色板共用同一套品牌色映射；深色下 primary 用青蓝亮色档，
 * 容器层级越往里越亮，保证在深色画布上仍有可感知的层级差。
 */
fun pieBlockDarkColorScheme(): ColorScheme = darkColorScheme(
    primary = Color(0xFF4DD8E3),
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
    surfaceTint = Color(0xFF4DD8E3),
    inverseSurface = Color(0xFFDDE3E4),
    inverseOnSurface = Color(0xFF2B3232),
    surfaceDim = Color(0xFF050A0B),
    surfaceBright = Color(0xFF333D3E),
    surfaceContainerLowest = Color(0xFF050A0B),
    surfaceContainerLow = Color(0xFF121A1B),
    surfaceContainer = Color(0xFF161F20),
    surfaceContainerHigh = Color(0xFF1F292A),
    surfaceContainerHighest = Color(0xFF2A3435),
    outline = Color(0xFF889394),
    outlineVariant = Color(0xFF3F4949),
    scrim = Color(0xFF000000),
    primaryFixed = Color(0xFF9CF1F8),
    primaryFixedDim = Color(0xFF4DD8E3),
    onPrimaryFixed = Color(0xFF002023),
    onPrimaryFixedVariant = Color(0xFF00696F),
    secondaryFixed = Color(0xFFFFDAD3),
    secondaryFixedDim = Color(0xFFFFB4A8),
    onSecondaryFixed = Color(0xFF3D0B08),
    onSecondaryFixedVariant = Color(0xFF9C4237),
    tertiaryFixed = Color(0xFFE6EA7A),
    tertiaryFixedDim = Color(0xFFD7DC6A),
    onTertiaryFixed = Color(0xFF1B1E00),
    onTertiaryFixedVariant = Color(0xFF5B5F00),
)
