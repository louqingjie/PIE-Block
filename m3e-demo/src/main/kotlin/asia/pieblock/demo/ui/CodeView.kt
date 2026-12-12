@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package asia.pieblock.demo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.demo.theme.MonoFamily

private val cKeywords = setOf(
    "void", "uint8_t", "uint16_t", "uint32_t", "int8_t", "int16_t", "int32_t",
    "int", "char", "unsigned", "static", "volatile", "const", "if", "else",
    "for", "while", "return", "break", "continue", "struct", "typedef", "switch", "case",
)

private val tokenRegex = Regex(
    """\s+|//.*|"(?:[^"\\]|\\.)*"|#\w+|[A-Za-z_]\w*|\d+(?:\.\d+)?|.""",
    RegexOption.DOT_MATCHES_ALL,
)

private val numberRegex = Regex("""^\d[\d.]*$""")

/**
 * 轻量 C 语法着色：关键字 / 预处理 / 字符串 / 注释 / 数字 / 宏名，
 * 只为 Demo 的观感服务，不接管真正的代码编辑器。
 */
@Composable
fun highlightCodeLine(line: String): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    val keywordColor = scheme.primary
    val macroColor = scheme.tertiary
    val stringColor = scheme.secondary
    val commentColor = scheme.onSurfaceVariant.copy(alpha = 0.65f)
    val numberColor = scheme.tertiary
    val defaultColor = scheme.onSurface

    return buildAnnotatedString {
        tokenRegex.findAll(line).forEach { match ->
            val token = match.value
            when {
                token.isBlank() -> append(token)
                token.startsWith("//") -> withStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)) {
                    append(token)
                }
                token.startsWith("\"") -> withStyle(SpanStyle(color = stringColor)) { append(token) }
                token.startsWith("#") -> withStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)) {
                    append(token)
                }
                token in cKeywords -> withStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)) {
                    append(token)
                }
                numberRegex.matches(token) -> withStyle(SpanStyle(color = numberColor)) { append(token) }
                token.length > 1 && token.all { it.isUpperCase() || it.isDigit() || it == '_' } ->
                    withStyle(SpanStyle(color = macroColor)) { append(token) }
                else -> withStyle(SpanStyle(color = defaultColor)) { append(token) }
            }
        }
    }
}

/**
 * 代码面板：行号 + 语法着色 + 生成时的逐行显现。
 * revealProgress 由上层动画驱动，0 表示还没生成，1 表示全部出现。
 */
@Composable
fun CodePanel(
    lines: List<String>,
    modifier: Modifier = Modifier,
    revealProgress: Float = 1f,
    showLineNumbers: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerLowest)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.4f), MaterialTheme.shapes.large),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(vertical = 12.dp),
        ) {
            lines.forEachIndexed { index, line ->
                val lineAlpha = (revealProgress * lines.size - index).coerceIn(0f, 1f)
                if (lineAlpha <= 0f) {
                    Spacer(Modifier.width(0.dp))
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .then(
                                if (index == 0) Modifier
                                else Modifier,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showLineNumbers) {
                            Text(
                                text = (index + 1).toString(),
                                modifier = Modifier.widthIn(min = 34.dp),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonoFamily,
                                    fontSize = 12.sp,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.35f * lineAlpha),
                                ),
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(
                            highlightCodeLine(line),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = MonoFamily,
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                            ),
                            modifier = Modifier.padding(vertical = 0.5.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 伪汇编列表：地址 + 机器码 + 助记符，用于演示 C / 汇编切换。 */
fun asmLines(): List<String> {
    return listOf(
        "; main.rst - SDCC C251 链接后列表（节选）",
        "                              000000  _PIE_Chassis_Update:",
        "   000000 74 01                 MOV     A, #0x01",
        "   000002 75 80 24              MOV     0x80, #0x24",
        "   000005 B4 90 01              MOV     0x90, #0x01",
        "   000008 E5 82                 MOV     A, 0x82",
        "   00000A 24 FF                 ADD     A, #0xFF",
        "   00000C F5 90                 MOV     0x90, A",
        "   00000E 75 A0 24              MOV     0xA0, #0x24",
        "   000011 90 89 02              MOV     DPTR, #0x0289",
        "   000014 E0                    MOVX    A, @DPTR",
        "   000015 F5 A1                 MOV     0xA1, A",
        "                              000017  _PIE_Feeder_Tick:",
        "   000017 85 80 2A              MOV     0x80, 0x2A",
        "   00001A 60 02                 JZ      00001E",
        "   00001C 02 00 30              LJMP    0030",
        "   00001F 75 A2 D8              MOV     0xA2, #0xD8",
    )
}
