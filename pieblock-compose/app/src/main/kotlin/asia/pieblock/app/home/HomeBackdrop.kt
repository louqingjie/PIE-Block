@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 首页背景：品牌青蓝/珊瑚的极低对比度径向渐变 + 两个缓慢旋转的 M3E 装饰形状。
 *
 * 只在工作台使用：内容页需要干净的阅读背景；装饰形状按 M3E 规范不承载语义，
 * 也不参与命中测试（纯 Box 背景，不可点击）。
 */
@Composable
fun HomeBackdrop() {
    val transition = rememberInfiniteTransition(label = "home-backdrop")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(120_000, easing = LinearEasing)),
        label = "home-backdrop-rotation",
    )
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            scheme.primary.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        radius = 1100f,
                    ),
                ),
        )
        Box(
            Modifier
                .size(420.dp)
                .align(Alignment.TopEnd)
                .offset(x = 140.dp, y = (-120).dp)
                .graphicsLayer { rotationZ = rotation; alpha = 0.45f }
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(scheme.primary.copy(alpha = 0.045f)),
        )
        Box(
            Modifier
                .size(260.dp)
                .align(Alignment.BottomStart)
                .offset(x = (-90).dp, y = 110.dp)
                .graphicsLayer { rotationZ = -rotation * 0.6f; alpha = 0.5f }
                .clip(MaterialShapes.SoftBurst.toShape())
                .background(scheme.tertiary.copy(alpha = 0.05f)),
        )
    }
}
