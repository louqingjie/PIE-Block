@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package asia.pieblock.demo.ui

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 左侧分步导航：当前项胶囊形变 + 完成项对勾弹入。 */
@Composable
fun StepRail(
    steps: List<String>,
    current: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
            )
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Text(
            "配置步骤",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
        steps.forEachIndexed { index, title ->
            val selected = index == current
            val completed = index < current
            val container by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                label = "rail-item-bg",
            )
            Surface(
                onClick = { onSelect(index) },
                shape = CircleShape,
                color = container,
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepBadge(index = index, current = selected, completed = completed)
                    Text(
                        title,
                        style = if (selected) {
                            MaterialTheme.typography.titleSmallEmphasized
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(
                        Brush.linearGradient(
                            listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "W",
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontWeight = FontWeight.Black),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                )
            }
            Column {
                Text("W.PIE", style = MaterialTheme.typography.labelLargeEmphasized)
                Text(
                    "首都师范大学",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StepBadge(index: Int, current: Boolean, completed: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when {
            current -> scheme.primary
            completed -> scheme.primaryContainer
            else -> Color.Transparent
        },
        label = "badge-bg",
    )
    val content = when {
        current -> scheme.onPrimary
        completed -> scheme.onPrimaryContainer
        else -> scheme.onSurfaceVariant
    }
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(container)
            .border(
                width = if (!current && !completed) 1.dp else 0.dp,
                color = if (!current && !completed) scheme.outlineVariant else Color.Transparent,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = completed,
            transitionSpec = {
                (scaleIn(initialScale = 0.5f, animationSpec = spring(dampingRatio = 0.7f, stiffness = 620f)) +
                    fadeIn(animationSpec = tween(160))) togetherWith
                    (scaleOut(targetScale = 0.6f, animationSpec = tween(140)) + fadeOut(animationSpec = tween(140)))
            },
            label = "badge-content",
        ) { done ->
            if (done) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = content,
                )
            } else {
                Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = content,
                )
            }
        }
    }
}
