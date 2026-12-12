@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors

/**
 * 小标签：胶囊底 + 单行文字，可选前置图标。
 *
 * @param text 标签文字。
 * @param container 底色。
 * @param contentColor 文字/图标颜色。
 * @param leading 前置图标。
 */
@Composable
fun PillTag(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = contentColor,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
        )
    }
}

/**
 * 分区标题：M3E emphasized 字级 + 可选副标题与尾部插槽。
 *
 * @param title 标题。
 * @param subtitle 副标题（可选）。
 * @param trailing 尾部插槽（例如「共 4 个」标签或操作按钮）。
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized)
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * 页面标题：比 [SectionHeader] 更高一级的 headline，用于向导/设置页顶部。
 *
 * @param title 页面标题。
 * @param description 页面说明（可选）。
 * @param trailing 尾部插槽（保存状态、主题切换等）。
 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMediumEmphasized)
            if (description != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/** 状态徽章的默认图标：成功对勾、警告三角、错误/信息相应图标。 */
private fun defaultStatusIcon(tone: StatusTone): ImageVector? = when (tone) {
    StatusTone.Success -> Icons.Default.Check
    StatusTone.Warning -> Icons.Default.Warning
    StatusTone.Error -> Icons.Default.Warning
    StatusTone.Info, StatusTone.Neutral -> Icons.Default.Info
}

/**
 * 状态徽章：胶囊底色 + 图标 + 文字，文字切换时有淡入缩放动画。
 *
 * 颜色来自 [statusToneColors]，深/浅色主题均已保证对比度（见测试）。
 *
 * @param label 状态文字（例如「正在保存」「已保存」「烧录失败」）。
 * @param tone 语义色调。
 * @param icon 图标；null 时按 tone 取默认图标。
 * @param animated 是否需要文字切换动画；列表里大量徽章时可关掉。
 */
@Composable
fun StatusBadge(
    label: String,
    tone: StatusTone = StatusTone.Neutral,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    animated: Boolean = true,
) {
    val colors = statusToneColors(tone, MaterialTheme.colorScheme)
    val resolvedIcon = icon ?: defaultStatusIcon(tone)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(colors.container)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (animated) {
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    (fadeIn(animationSpec = tween(180)) + scaleIn(initialScale = 0.7f)) togetherWith
                        (fadeOut(animationSpec = tween(120)) + scaleOut(targetScale = 0.7f))
                },
                label = "status-badge-label",
            ) { text ->
                StatusBadgeContent(text, resolvedIcon, colors.onContainer)
            }
        } else {
            StatusBadgeContent(label, resolvedIcon, colors.onContainer)
        }
    }
}

@Composable
private fun StatusBadgeContent(text: String, icon: ImageVector?, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = color,
            )
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/**
 * 细分割线。
 *
 * @param color 线色；默认 outlineVariant。
 * @param alpha 透明度；默认 0.5（M3 的 divider 观感）。
 */
@Composable
fun Hairline(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
    alpha: Float = 0.5f,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color.copy(alpha = alpha)),
    )
}

/**
 * 内联提示条：图标 + 一行说明，按状态色着色。
 *
 * 用于「该字段有风险」「检查未通过」这类页面内提示；需要阻断操作时
 * 使用 [AppDialog]。
 *
 * @param text 提示文字。
 * @param tone 语义色调。
 * @param icon 图标；null 时按 tone 取默认图标。
 */
@Composable
fun InlineNote(
    text: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.Info,
    icon: ImageVector? = null,
) {
    val colors = statusToneColors(tone, MaterialTheme.colorScheme)
    val resolvedIcon = icon ?: defaultStatusIcon(tone)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.container)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        resolvedIcon?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.onContainer,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onContainer,
        )
    }
}

/**
 * 键值行：左侧标签、右侧值（默认等宽字体），用于构建产物信息。
 *
 * @param label 标签。
 * @param value 值。
 * @param mono 值是否使用等宽字体（地址、指纹、尺寸建议打开）。
 */
@Composable
fun KeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) MonoFontFamily else MaterialTheme.typography.bodySmall.fontFamily,
                fontWeight = if (mono) FontWeight.Medium else FontWeight.Normal,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
