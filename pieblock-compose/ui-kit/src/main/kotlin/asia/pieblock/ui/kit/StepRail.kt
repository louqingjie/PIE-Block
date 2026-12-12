@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.AppSizes
import kotlin.jvm.JvmName

/** 步骤在步骤栏里的视觉状态。 */
enum class StepRailState {
    /** 当前步骤。 */
    Current,

    /** 已完成（在当前步骤之前）。 */
    Completed,

    /** 已解锁、可点但未完成。 */
    Available,

    /** 未解锁，不可点击。 */
    Locked,
}

/**
 * 计算某一步的状态。纯函数，便于测试；步骤栏与紧凑选择器共用。
 *
 * @param index 目标步骤下标（0 起）。
 * @param current 当前步骤下标；`-1` 表示尚未选择。
 * @param maxVisited 已解锁到的最大步骤下标。
 */
fun stepRailState(index: Int, current: Int, maxVisited: Int = current): StepRailState = when {
    current < 0 -> if (index <= maxVisited) StepRailState.Available else StepRailState.Locked
    index == current -> StepRailState.Current
    index < current -> StepRailState.Completed
    index <= maxVisited -> StepRailState.Available
    else -> StepRailState.Locked
}

/**
 * 步骤栏的一项。
 *
 * @param title 步骤标题。
 * @param subtitle 步骤说明（可选）。
 * @param enabled 业务上是否允许点击（被校验阻断的步骤可传 false）。
 */
data class StepRailStep(
    val title: String,
    val subtitle: String? = null,
    val enabled: Boolean = true,
)

/**
 * 可复用步骤栏（纵向）：当前项胶囊高亮 + 完成项对勾弹入。
 *
 * 只依赖 [StepRailStep] 与下标，不依赖任何业务模型或 AppState；向导页
 * 直接传标题数组与当前步骤即可。
 *
 * @param steps 步骤列表。
 * @param current 当前步骤下标。
 * @param onSelect 点击已完成/已解锁步骤的回调。
 * @param maxVisited 已解锁到的最大步骤下标；默认等于 [current]。
 * @param header 栏顶部说明文字；null 表示不显示。
 * @param footer 栏底部插槽（品牌标记、帮助按钮等）。
 */
@Composable
fun StepRail(
    steps: List<StepRailStep>,
    current: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisited: Int = current,
    header: String? = "配置步骤",
    footer: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(0.dp),
            )
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        if (header != null) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        steps.forEachIndexed { index, step ->
            val state = stepRailState(index, current, maxVisited)
            StepRailItem(
                index = index,
                step = step,
                state = state,
                onClick = {
                    if (step.enabled && state != StepRailState.Locked) onSelect(index)
                },
            )
        }
        Spacer(Modifier.weight(1f))
        footer?.invoke()
    }
}

/**
 * [StepRail] 的标题数组重载。
 *
 * @param steps 步骤标题列表。
 */
@Composable
@JvmName("StepRailFromTitles")
fun StepRail(
    steps: List<String>,
    current: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisited: Int = current,
    header: String? = "配置步骤",
    footer: (@Composable () -> Unit)? = null,
) {
    StepRail(
        steps = steps.map { StepRailStep(title = it) },
        current = current,
        onSelect = onSelect,
        modifier = modifier,
        maxVisited = maxVisited,
        header = header,
        footer = footer,
    )
}

@Composable
private fun StepRailItem(
    index: Int,
    step: StepRailStep,
    state: StepRailState,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val selected = state == StepRailState.Current
    val container by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else Color.Transparent,
        label = "step-rail-item-bg",
    )
    val contentColor = when (state) {
        StepRailState.Current -> scheme.onPrimaryContainer
        StepRailState.Completed, StepRailState.Available -> scheme.onSurface
        StepRailState.Locked -> scheme.onSurface.copy(alpha = 0.38f)
    }
    val clickable = step.enabled && state != StepRailState.Locked
    Surface(
        onClick = onClick,
        enabled = clickable,
        shape = RoundedCornerShape(100),
        color = container,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepBadge(index = index, state = state)
            Column(Modifier.weight(1f)) {
                Text(
                    text = step.title,
                    style = if (selected) {
                        MaterialTheme.typography.titleSmallEmphasized
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    maxLines = 1,
                )
                if (step.subtitle != null && selected) {
                    Text(
                        text = step.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepBadge(index: Int, state: StepRailState) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when (state) {
            StepRailState.Current -> scheme.primary
            StepRailState.Completed -> scheme.primaryContainer
            StepRailState.Available, StepRailState.Locked -> Color.Transparent
        },
        label = "step-badge-bg",
    )
    val content = when (state) {
        StepRailState.Current -> scheme.onPrimary
        StepRailState.Completed -> scheme.onPrimaryContainer
        StepRailState.Available -> scheme.onSurfaceVariant
        StepRailState.Locked -> scheme.onSurface.copy(alpha = 0.38f)
    }
    val outline = when (state) {
        StepRailState.Available -> scheme.outline
        StepRailState.Locked -> scheme.outlineVariant
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .size(AppSizes.StepBadge)
            .clip(RoundedCornerShape(100))
            .background(container)
            .border(
                width = if (container == Color.Transparent) 1.5.dp else 0.dp,
                color = outline,
                shape = RoundedCornerShape(100),
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = state == StepRailState.Completed,
            transitionSpec = {
                (scaleIn(initialScale = 0.5f, animationSpec = spring(dampingRatio = 0.7f, stiffness = 620f)) +
                    fadeIn(animationSpec = tween(160))) togetherWith
                    (scaleOut(targetScale = 0.6f, animationSpec = tween(140)) +
                        fadeOut(animationSpec = tween(140)))
            },
            label = "step-badge-content",
        ) { done ->
            if (done) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = content,
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = content,
                )
            }
        }
    }
}

/**
 * 紧凑步骤条（横向）：窄窗口 / 移动端用，一行内横向滚动展示全部步骤。
 *
 * @param steps 步骤列表。
 * @param current 当前步骤下标。
 * @param onSelect 点击回调。
 * @param maxVisited 已解锁到的最大步骤下标。
 */
@Composable
fun CompactStepBar(
    steps: List<StepRailStep>,
    current: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisited: Int = current,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { index, step ->
            val state = stepRailState(index, current, maxVisited)
            val selected = state == StepRailState.Current
            val container = when (state) {
                StepRailState.Current -> scheme.primary
                StepRailState.Completed -> scheme.primaryContainer
                StepRailState.Available -> scheme.surfaceContainerHigh
                StepRailState.Locked -> Color.Transparent
            }
            val content = when (state) {
                StepRailState.Current -> scheme.onPrimary
                StepRailState.Completed -> scheme.onPrimaryContainer
                StepRailState.Available -> scheme.onSurfaceVariant
                StepRailState.Locked -> scheme.onSurface.copy(alpha = 0.38f)
            }
            Surface(
                onClick = {
                    if (step.enabled && state != StepRailState.Locked) onSelect(index)
                },
                enabled = step.enabled && state != StepRailState.Locked,
                shape = RoundedCornerShape(100),
                color = container,
                contentColor = content,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state == StepRailState.Completed) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * [CompactStepBar] 的标题数组重载。
 *
 * @param steps 步骤标题列表。
 */
@Composable
@JvmName("CompactStepBarFromTitles")
fun CompactStepBar(
    steps: List<String>,
    current: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisited: Int = current,
) {
    CompactStepBar(
        steps = steps.map { StepRailStep(title = it) },
        current = current,
        onSelect = onSelect,
        modifier = modifier,
        maxVisited = maxVisited,
    )
}
