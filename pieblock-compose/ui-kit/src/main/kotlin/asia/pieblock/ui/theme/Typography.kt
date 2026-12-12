package asia.pieblock.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * 中文回退字体族（系统字体名，仅作文档与排查依据）。
 *
 * Compose Desktop 的 `FontFamily.Default` 由 Skia 的系统字体管理器解析，
 * Linux 上经 fontconfig 回退到 Noto Sans CJK SC；macOS 回退到 PingFang SC、
 * Windows 回退到 Microsoft YaHei / Noto Sans SC。因此 ui-kit 不打包中文字体，
 * 避免每个构建物都背上几十 MB 的授权字体，同时保证缺字体时也能显示中文。
 */
val CjkFontFallbacks: List<String> = listOf(
    "Noto Sans CJK SC",
    "Noto Sans SC",
    "Source Han Sans SC",
    "Microsoft YaHei",
    "PingFang SC",
)

/** 等宽字体族：代码面板、构建日志与地址/指纹等需要对齐的文本。 */
val MonoFontFamily: FontFamily get() = FontFamily.Monospace

/**
 * 代码文本样式：等宽 + 稳定的行高，保证行号与代码逐行对齐。
 *
 * @param fontSize 字号，默认 12.5sp（代码面板的默认档）。
 * @param lineHeight 行高，默认 19sp。
 */
fun codeTextStyle(
    fontSize: TextUnit = 12.5.sp,
    lineHeight: TextUnit = 19.sp,
): TextStyle = TextStyle(
    fontFamily = MonoFontFamily,
    fontSize = fontSize,
    lineHeight = lineHeight,
)

/**
 * 全局 `Typography`。
 *
 * 正文族用 `FontFamily.Default`（系统默认无衬线 + 上文的 CJK 回退），
 * M3E 的 15 个 emphasized 字级直接使用 Material3 1.13.0 的默认值。
 * 代码/日志请改用 [MonoFontFamily] / [codeTextStyle]。
 */
fun pieBlockTypography(): Typography = Typography(fontFamily = FontFamily.Default)
