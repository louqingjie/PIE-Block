package asia.pieblock.ui.theme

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
 * 动效令牌：直接从官方 `MotionScheme` 取动画规格。
 *
 * M3E 的动效是物理弹簧而不是固定曲线/时长表；官方主题会统一下发
 * spatial / effects 两套、fast / default / slow 三档规格。组件只声明
 * "这是空间位移还是透明度变化、要多快"，不自己维护曲线常量。
 */
@Composable
fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.defaultSpatialSpec()

/** 快速空间动效：按下形变、小幅位移。 */
@Composable
fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.fastSpatialSpec()

/** 慢速空间动效：大面积布局过渡。 */
@Composable
fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.slowSpatialSpec()

/** 默认效果动效：颜色、透明度。 */
@Composable
fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.defaultEffectsSpec()

/** 快速效果动效：hover 颜色、ripple。 */
@Composable
fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.fastEffectsSpec()

/** 慢速效果动效：主题切换等整体过渡。 */
@Composable
fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> =
    MaterialTheme.motionScheme.slowEffectsSpec()

/** 给「重播」这类演示按钮用的非弹簧回弹规格，让动作更可控。 */
@Composable
fun <T> playbackSpringSpec(): FiniteAnimationSpec<T> =
    spring(dampingRatio = 0.55f, stiffness = 260f)

/** 交错入场的级联延迟：第 [index] 个元素比前一个晚 [stepMillis] 毫秒。纯函数，可测试。 */
fun staggerDelayMillis(index: Int, stepMillis: Long = 45L): Long =
    if (index <= 0) 0L else index * stepMillis

/**
 * 交错入场容器：列表 / 卡片按 index 逐个从下方浮起并淡入。
 *
 * 位移用当前主题的 spatial spring，透明度用固定短 tween；级联间隔默认
 * 45ms（见 [staggerDelayMillis]），整体不会让人等太久。
 *
 * @param index 元素在列表中的序号，从 0 开始。
 * @param travel 入场时从下方多少距离开始上浮。
 * @param stepMillis 级联间隔毫秒数。
 */
@Composable
fun Staggered(
    index: Int,
    modifier: Modifier = Modifier,
    travel: Dp = 18.dp,
    stepMillis: Long = 45L,
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(index, stepMillis) {
        delay(staggerDelayMillis(index, stepMillis))
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "stagger-alpha",
    )
    val offsetY by animateDpAsState(
        targetValue = if (visible) 0.dp else travel,
        animationSpec = defaultSpatialSpec(),
        label = "stagger-offset-y",
    )
    Box(modifier.offset(y = offsetY).alpha(alpha)) {
        content()
    }
}
