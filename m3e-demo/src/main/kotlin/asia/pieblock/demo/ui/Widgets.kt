@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package asia.pieblock.demo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.toShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.demo.theme.defaultSpatial
import asia.pieblock.demo.theme.defaultSpatialFor
import asia.pieblock.demo.theme.fastSpatial
import asia.pieblock.demo.theme.fastSpatialFor

enum class ButtonVariant { Filled, Tonal, Outlined, Text }

/** 记录交互状态的小工具。 */
@Composable
fun rememberInteraction(): MutableInteractionSource = remember { MutableInteractionSource() }

/**
 * M3E 按钮：按下时胶囊容器向 8dp 圆角收缩（官方 press 形变语义），
 * 同时带一个很轻的压缩感；圆角与缩放都走当前 MotionScheme。
 */
@Composable
fun ExpressiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Filled,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
) {
    val interaction = rememberInteraction()
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 8.dp else 20.dp,
        animationSpec = fastSpatialFor(),
        label = "button-corner",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = fastSpatial(),
        label = "button-scale",
    )
    val shape = RoundedCornerShape(corner)
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (variant) {
        ButtonVariant.Filled -> scheme.primary to scheme.onPrimary
        ButtonVariant.Tonal -> scheme.secondaryContainer to scheme.onSecondaryContainer
        ButtonVariant.Outlined -> Color.Transparent to scheme.onSurfaceVariant
        ButtonVariant.Text -> Color.Transparent to scheme.onSurfaceVariant
    }
    val border = if (variant == ButtonVariant.Outlined) {
        BorderStroke(1.dp, if (hovered) scheme.outline else scheme.outlineVariant)
    } else {
        null
    }
    val alpha = if (enabled) 1f else 0.38f
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        },
        shape = shape,
        color = if (hovered && !pressed && variant == ButtonVariant.Text) scheme.surfaceContainerHigh else container,
        contentColor = content,
        border = border,
        shadowElevation = if (hovered && enabled && !pressed && variant != ButtonVariant.Text) 2.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(contentPadding).height(20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingIcon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            trailingIcon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
    }
}

/**
 * 通用卡片：hover 时轻微放大 + 抬起阴影，点击走官方 Surface 的 ripple。
 * 非交互卡片也可以传 onClick = null。
 */
@Composable
fun ExpressiveCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = MaterialTheme.shapes.large,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = rememberInteraction()
    val hovered by interaction.collectIsHoveredAsState()
    val lift by animateDpAsState(
        targetValue = if (hovered && onClick != null) 10.dp else 0.dp,
        animationSpec = defaultSpatialFor(),
        label = "card-lift",
    )
    val scale by animateFloatAsState(
        targetValue = if (hovered && onClick != null) 1.008f else 1f,
        animationSpec = defaultSpatial(),
        label = "card-hover-scale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (hovered && onClick != null) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        },
        label = "card-border",
    )
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        interactionSource = interaction,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = shape,
        color = color,
        shadowElevation = lift,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** 圆形/胶囊图标按钮，hover 时底色浮起。 */
@Composable
fun IconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    shape: Shape = CircleShape,
    size: Dp = 40.dp,
) {
    val interaction = rememberInteraction()
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (hovered) {
            if (containerColor == Color.Transparent) MaterialTheme.colorScheme.surfaceContainerHigh else containerColor
        } else {
            containerColor
        },
        label = "icon-button-bg",
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.size(size),
        shape = shape,
        color = bg,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/** 品牌徽标：M3E cookie 形状 + 青蓝渐变。 */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    text: String = "P",
) {
    val shape = androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF4DD8E3), Color(0xFF007E8C), Color(0xFFEF685D)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color(0xFF04191C),
            fontSize = (size.value * 0.44f).sp,
            fontWeight = FontWeight.Black,
        )
    }
}

/** 小标签：胶囊底 + 单行文字。 */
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
        leading?.let { Icon(it, contentDescription = null, modifier = Modifier.size(14.dp), tint = contentColor) }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
        )
    }
}

/** 分区标题（M3E emphasized 字重）。 */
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
        Column {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized)
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/** 状态徽章：保存中 / 已保存 / 失败，文字切换带动画。 */
@Composable
fun StatusBadge(
    status: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = status,
            transitionSpec = {
                (fadeIn(animationSpec = androidx.compose.animation.core.tween(180)) +
                    androidx.compose.animation.scaleIn(initialScale = 0.7f)) togetherWith
                    (fadeOut(animationSpec = androidx.compose.animation.core.tween(120)) +
                        androidx.compose.animation.scaleOut(targetScale = 0.7f))
            },
            label = "status-badge",
        ) { text ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = content)
                Text(text, style = MaterialTheme.typography.labelMedium, color = content)
            }
        }
    }
}

/** M3E 风格的字段：filled 容器 + 浮动 label + 官方 focus 动效。 */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    supporting: String? = null,
    singleLine: Boolean = true,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        suffix = suffix?.let { { Text(it, style = MaterialTheme.typography.labelMedium) } },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = singleLine,
        shape = MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
            unfocusedIndicatorColor = Color.Transparent,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/** 滑块 + 实时值气泡。M3E 的滑块本身带 thumb 尺寸/形状动效。 */
@Composable
fun ValueSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    format: (Float) -> String = { it.toInt().toString() },
    supporting: String? = null,
) {
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLargeEmphasized,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(100))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    format(value),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
        )
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f),
            )
        }
    }
}

/** 开关设置行。 */
@Composable
fun ToggleSettingRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLargeEmphasized)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 细分割线。 */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outlineVariant) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color.copy(alpha = 0.5f)),
    )
}

/** 竖向小间距。 */
@Composable
fun VGap(size: Dp) = Spacer(Modifier.height(size))

/** 横向小间距。 */
@Composable
fun HGap(size: Dp) = Spacer(Modifier.width(size))

/** M3E 动效方案切换：表现型 / 标准型，切换时 MaterialTheme.motionScheme 即时替换。 */
@Composable
fun MotionSchemeSwitch(expressive: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MotionSchemeOption("表现", selected = expressive) { onChange(true) }
        MotionSchemeOption("标准", selected = !expressive) { onChange(false) }
    }
}

@Composable
private fun MotionSchemeOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(100))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
