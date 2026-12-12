@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.MonoFontFamily
import kotlin.math.ceil

/**
 * 代码显现（reveal）计算。
 *
 * 生成代码时上层把 [revealProgress] 从 0 动画到 1，这里把它换算成
 * 「每一行出现到什么程度」，纯函数便于测试边界。
 */
object CodeReveal {
    /**
     * 第 [index] 行的出现程度（0..1）。
     *
     * 约定：`progress * lineCount` 越过某行的下标时该行开始出现；
     * 进度为 0 时全部不可见，为 1 时最后一行也完全可见。
     */
    fun lineAlpha(index: Int, lineCount: Int, revealProgress: Float): Float {
        if (lineCount <= 0 || index < 0 || index >= lineCount) return 0f
        val progress = revealProgress.coerceIn(0f, 1f)
        return (progress * lineCount - index).coerceIn(0f, 1f)
    }

    /** 当前进度下「已经出现」的行数（向上取整，最大等于 [lineCount]）。 */
    fun visibleLineCount(lineCount: Int, revealProgress: Float): Int {
        if (lineCount <= 0) return 0
        val progress = revealProgress.coerceIn(0f, 1f)
        return ceil((progress * lineCount).toDouble()).toInt().coerceIn(0, lineCount)
    }

    /** 行号栏最小位数：至少 1 位，随总行数增长。 */
    fun gutterDigits(lineCount: Int): Int =
        if (lineCount <= 0) 1 else lineCount.toString().length
}

/** 把单行 token 映射成主题色 `AnnotatedString`。 */
@Composable
private fun tokensToAnnotatedString(tokens: List<CodeToken>): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    return buildAnnotatedString {
        tokens.forEach { token ->
            withStyle(tokenSpanStyle(token.kind, scheme)) {
                append(token.text)
            }
        }
    }
}

/** token 类型到主题色的映射；纯逻辑集中在 [tokenSpanStyle]。 */
private fun tokenSpanStyle(kind: CodeTokenKind, scheme: ColorScheme): SpanStyle = when (kind) {
    CodeTokenKind.Plain -> SpanStyle(color = scheme.onSurface)
    CodeTokenKind.Keyword -> SpanStyle(color = scheme.primary, fontWeight = FontWeight.SemiBold)
    CodeTokenKind.TypeName -> SpanStyle(color = scheme.tertiary)
    CodeTokenKind.Preprocessor -> SpanStyle(color = scheme.primary, fontWeight = FontWeight.SemiBold)
    CodeTokenKind.StringLiteral, CodeTokenKind.CharLiteral -> SpanStyle(color = scheme.secondary)
    CodeTokenKind.Number -> SpanStyle(color = scheme.tertiary)
    CodeTokenKind.Comment -> SpanStyle(
        color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
        fontStyle = FontStyle.Italic,
    )
    CodeTokenKind.Macro -> SpanStyle(color = scheme.tertiary, fontWeight = FontWeight.Medium)
}

/**
 * 代码面板：行号 + C 语法着色 + 逐行显现 + 可选中复制。
 *
 * 只读展示，不接管编辑；适合生成代码预览、汇编列表与日志片段。
 *
 * @param lines 代码行（不含换行符）。
 * @param revealProgress 显现进度 0..1；默认 1 表示全部可见。
 * @param showLineNumbers 是否显示行号栏。
 * @param fontSize 代码字号；默认 12.5sp。
 * @param lineHeight 代码行高；默认 19sp。
 */
@Composable
fun CodePanel(
    lines: List<String>,
    modifier: Modifier = Modifier,
    revealProgress: Float = 1f,
    showLineNumbers: Boolean = true,
    fontSize: TextUnit = AppSizes.CodeFontSize,
    lineHeight: TextUnit = AppSizes.CodeLineHeight,
) {
    val scheme = MaterialTheme.colorScheme
    val tokens = remember(lines) { CodeHighlighter.tokenizeLines(lines) }
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val codeStyle = TextStyle(
        fontFamily = MonoFontFamily,
        fontSize = fontSize,
        lineHeight = lineHeight,
    )
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerLowest)
            .border(
                width = 1.dp,
                color = scheme.outlineVariant.copy(alpha = 0.4f),
                shape = MaterialTheme.shapes.large,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScroll)
                .horizontalScroll(horizontalScroll)
                .padding(vertical = 12.dp),
        ) {
            SelectionContainer {
                Column {
                    lines.forEachIndexed { index, line ->
                        CodeLine(
                            lineNumber = index + 1,
                            tokens = tokens.getOrElse(index) { emptyList() },
                            alpha = CodeReveal.lineAlpha(index, lines.size, revealProgress),
                            showLineNumbers = showLineNumbers,
                            codeStyle = codeStyle,
                        )
                    }
                }
            }
        }
    }
}

/**
 * [CodePanel] 的字符串重载：内部按 `\n` 拆行。
 *
 * @param code 完整代码文本。
 */
@Composable
fun CodePanel(
    code: String,
    modifier: Modifier = Modifier,
    revealProgress: Float = 1f,
    showLineNumbers: Boolean = true,
    fontSize: TextUnit = AppSizes.CodeFontSize,
    lineHeight: TextUnit = AppSizes.CodeLineHeight,
) {
    CodePanel(
        lines = remember(code) { CodeText.splitLines(code) },
        modifier = modifier,
        revealProgress = revealProgress,
        showLineNumbers = showLineNumbers,
        fontSize = fontSize,
        lineHeight = lineHeight,
    )
}

@Composable
private fun CodeLine(
    lineNumber: Int,
    tokens: List<CodeToken>,
    alpha: Float,
    showLineNumbers: Boolean,
    codeStyle: TextStyle,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .alpha(alpha),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLineNumbers) {
            Text(
                text = lineNumber.toString(),
                modifier = Modifier.widthIn(min = 34.dp),
                style = codeStyle.copy(
                    fontSize = 12.0.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                ),
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = tokensToAnnotatedString(tokens),
            style = codeStyle,
            modifier = Modifier.padding(vertical = 0.5.dp),
        )
    }
}
