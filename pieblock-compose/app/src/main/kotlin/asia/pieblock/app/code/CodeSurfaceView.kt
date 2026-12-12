@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.code

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.ui.kit.CodeHighlighter
import asia.pieblock.ui.kit.CodeReveal
import asia.pieblock.ui.kit.CodeToken
import asia.pieblock.ui.kit.CodeTokenKind
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.MonoFontFamily

/**
 * 带行号、语法着色、逐行显现与搜索高亮的代码视图。
 *
 * 为什么不用 ui-kit 的 `CodePanel`：本页需要
 * 1. 汇编列表的 as251 语法着色（`CodePanel` 只认 C 词法）；
 * 2. 搜索命中的行内背景高亮与「跳到第 N 处命中」的滚动定位（`CodePanel` 的滚动是私有的）。
 * 因此这里复用 ui-kit 的 [CodeHighlighter] / [CodeReveal] / token 类型，
 * 自己实现行渲染与滚动；`CodePanel` 的默认配色口径保持一致（同色板同字体）。
 *
 * 使用 [LazyColumn] 虚拟化：一个步兵固件的列表文件通常有上千行，全量 Compose 会明显卡顿。
 *
 * @param lines 代码行（不含换行符）。
 * @param listing 是否为链接器列表文件（`.rst` 前 40 列是列表机信息）。
 * @param revealProgress 逐行显现进度 0..1。
 * @param search 当前搜索状态；命中行会加背景，当前命中行再加一层更明显的底色。
 */
@Composable
fun CodeSurfaceView(
    lines: List<String>,
    modifier: Modifier = Modifier,
    listing: Boolean = false,
    revealProgress: Float = 1f,
    search: SearchState = SearchState.EMPTY,
) {
    val scheme = MaterialTheme.colorScheme
    val tokens = remember(lines, listing) {
        if (listing) AsmHighlighter.tokenizeLines(lines) else CodeHighlighter.tokenizeLines(lines)
    }
    val matchesByLine = remember(search.matches) { CodeSearch.matchesOfLine(search) }
    val currentMatch = search.matches.getOrNull(search.currentIndex)
    val listState = rememberLazyListState()
    val horizontal = rememberScrollState()

    // 当前命中变化时把对应行滚进视野（与 Flutter 的 makeCenterIfInvisible 同一意图）。
    LaunchedEffect(search.currentIndex, search.query) {
        val line = search.currentLine ?: return@LaunchedEffect
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(line.coerceIn(0, lines.lastIndex))
        }
    }

    val gutterDigits = remember(lines) { CodeReveal.gutterDigits(lines.size) }
    val gutterWidth = (gutterDigits * 7.5f).dp + 20.dp
    val contentColumns = remember(lines) { lines.maxOfOrNull(::displayColumns) ?: 1 }
    val contentWidth = (contentColumns * 7.8f).dp + gutterWidth + 48.dp
    val lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        AppSizes.CodeLineHeight.toDp()
    }

    val codeStyle = remember {
        TextStyle(
            fontFamily = MonoFontFamily,
            fontSize = AppSizes.CodeFontSize,
            lineHeight = AppSizes.CodeLineHeight,
        )
    }
    val rowBackground = scheme.primary.copy(alpha = 0.08f)
    val matchBackground = scheme.primary.copy(alpha = 0.18f)
    val currentMatchBackground = scheme.primary.copy(alpha = 0.32f)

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
        Box(
            Modifier
                .fillMaxSize()
                .horizontalScroll(horizontal),
        ) {
            SelectionContainer {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(maxOf(contentWidth, 320.dp))
                        .padding(vertical = 10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(count = lines.size) { index ->
                        CodeLineRow(
                            index = index,
                            line = lines[index],
                            tokens = tokens.getOrElse(index) { emptyList() },
                            matches = matchesByLine[index].orEmpty(),
                            currentMatch = currentMatch,
                            revealAlpha = CodeReveal.lineAlpha(index, lines.size, revealProgress),
                            gutterWidth = gutterWidth,
                            lineHeight = lineHeight,
                            codeStyle = codeStyle,
                            scheme = scheme,
                            rowBackground = rowBackground,
                            matchBackground = matchBackground,
                            currentMatchBackground = currentMatchBackground,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeLineRow(
    index: Int,
    line: String,
    tokens: List<CodeToken>,
    matches: List<SearchMatch>,
    currentMatch: SearchMatch?,
    revealAlpha: Float,
    gutterWidth: Dp,
    lineHeight: Dp,
    codeStyle: TextStyle,
    scheme: ColorScheme,
    rowBackground: Color,
    matchBackground: Color,
    currentMatchBackground: Color,
) {
    val isCurrentLine = currentMatch?.lineIndex == index
    val rowModifier = Modifier
        .fillMaxWidth()
        .height(lineHeight)
        .alpha(revealAlpha)
        .background(if (isCurrentLine) rowBackground else Color.Transparent)
        .padding(horizontal = 12.dp)
    Row(modifier = rowModifier, verticalAlignment = Alignment.Top) {
        Text(
            text = (index + 1).toString(),
            modifier = Modifier.width(gutterWidth),
            style = codeStyle.copy(
                fontSize = 12.0.sp,
                color = scheme.onSurfaceVariant.copy(alpha = 0.35f),
            ),
            maxLines = 1,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = annotatedLine(line, tokens, matches, currentMatch, isCurrentLine, matchBackground, currentMatchBackground, scheme),
            style = codeStyle,
            softWrap = false,
            maxLines = 1,
        )
    }
}

/** 把一行 token 与搜索命中合成为一个 [AnnotatedString]。 */
private fun annotatedLine(
    line: String,
    tokens: List<CodeToken>,
    matches: List<SearchMatch>,
    currentMatch: SearchMatch?,
    isCurrentLine: Boolean,
    matchBackground: Color,
    currentMatchBackground: Color,
    scheme: ColorScheme,
): AnnotatedString = buildAnnotatedString {
    tokens.forEach { token ->
        withStyle(tokenSpanStyle(token.kind, scheme)) {
            append(token.text)
        }
    }
    matches.forEach { match ->
        val style = if (isCurrentLine && currentMatch === match) {
            SpanStyle(background = currentMatchBackground)
        } else {
            SpanStyle(background = matchBackground)
        }
        addStyle(style, match.start.coerceIn(0, line.length), match.end.coerceIn(0, line.length))
    }
}

/** token 类型到主题色（与 ui-kit `CodePanel` 的私有映射保持同一口径）。 */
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

/** 等宽列宽估算：CJK 注释按双列，其余按单列。 */
private fun displayColumns(line: String): Int = line.sumOf { character ->
    when {
        character == '\t' -> 4
        character.code >= 0x2E80 -> 2
        else -> 1
    }
}
