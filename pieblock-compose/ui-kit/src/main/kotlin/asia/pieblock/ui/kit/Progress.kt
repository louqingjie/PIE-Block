@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.PieBlockShapes
import asia.pieblock.ui.theme.pieBlockShape

/**
 * M3E 波浪进度条封装。
 *
 * @param progress 0..1 的确定进度；null 表示不确定进度（波浪流动）。
 * @param height 进度条高度；M3E 默认视觉高度 16dp。
 * @param color 波浪色，默认 primary。
 * @param trackColor 平轨色，默认 surfaceContainerHigh。
 * @param contentDescription 无障碍描述（例如「编译进度」）。
 */
@Composable
fun WavyProgress(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 16.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentDescription: String? = null,
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .then(semanticsModifier),
    ) {
        if (progress == null) {
            LinearWavyProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = color,
                trackColor = trackColor,
            )
        } else {
            LinearWavyProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize(),
                color = color,
                trackColor = trackColor,
            )
        }
    }
}

/**
 * 官方 M3E LoadingIndicator 封装。
 *
 * 非 contained 形态在任意底色上形变流动；contained 形态会画一个 cookie
 * 形状的容器底座，适合放在卡片/对话框里作为局部加载。
 *
 * @param contained 是否使用带容器的形态。
 * @param size 指示器尺寸（非 contained 建议 ≥ 24dp，contained 建议 ≥ 40dp）。
 * @param color 指示器颜色。
 * @param containerColor contained 形态的容器色。
 */
@Composable
fun LoadingSpinner(
    modifier: Modifier = Modifier,
    contained: Boolean = false,
    size: Dp = if (contained) 44.dp else 24.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
) {
    if (contained) {
        Box(
            modifier = modifier
                .size(size)
                .clip(PieBlockShapes.Cookie.pieBlockShape())
                .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            LoadingIndicator(
                modifier = Modifier.size(size * 0.55f),
                color = color,
            )
        }
    } else {
        LoadingIndicator(
            modifier = modifier.size(size),
            color = color,
        )
    }
}
