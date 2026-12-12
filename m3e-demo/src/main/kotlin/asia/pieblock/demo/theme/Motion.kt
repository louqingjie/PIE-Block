package asia.pieblock.demo.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 直接从官方 MotionScheme 拿动画规格。这是本次 Demo 的核心论点：
 * Flutter 端 AppMotion 用曲线近似 M3E 的 spring token（见 app_theme.dart 注释），
 * Compose 这边由官方主题统一下发物理弹簧，不需要自己维护曲线/时长表。
 */
@Composable
fun defaultSpatial(): FiniteAnimationSpec<Float> =
    MaterialTheme.motionScheme.defaultSpatialSpec()

@Composable
fun fastSpatial(): FiniteAnimationSpec<Float> =
    MaterialTheme.motionScheme.fastSpatialSpec()

@Composable
fun defaultEffects(): FiniteAnimationSpec<Float> =
    MaterialTheme.motionScheme.defaultEffectsSpec()

@Composable
fun fastEffects(): FiniteAnimationSpec<Float> =
    MaterialTheme.motionScheme.fastEffectsSpec()

@Composable
fun <T> defaultSpatialFor(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.defaultSpatialSpec()

@Composable
fun <T> fastSpatialFor(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.fastSpatialSpec()

/** 叠加入场的动效：列表/卡片逐个从下方浮起。 */
@Composable
fun Staggered(
    index: Int,
    modifier: Modifier = Modifier,
    travel: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index * 45).toLong())
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "stagger-alpha",
    )
    val offsetY by animateDpAsState(
        targetValue = if (visible) 0.dp else travel,
        animationSpec = defaultSpatialFor(),
        label = "stagger-offset",
    )
    Box(modifier.offset(y = offsetY).alpha(alpha)) {
        content()
    }
}

/** 给“重播”按钮用的非弹簧回弹规格：让演示更可控。 */
@Composable
fun playbackSpec(): FiniteAnimationSpec<Float> =
    spring(dampingRatio = 0.55f, stiffness = 260f)
