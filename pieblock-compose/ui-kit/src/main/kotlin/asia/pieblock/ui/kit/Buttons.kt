@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.AppButtonMetrics
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.fastSpatialSpec

/**
 * Expressive 按钮的语气（variant）。
 *
 * 对应 M3 的四种按钮角色：Filled（主操作用凸起）、Tonal（次主操作）、
 * Outlined（低强调但保留边界）、Text（最低强调）。
 */
enum class ExpressiveButtonVariant {
    /** 主操作：primary 容器 + onPrimary 前景。 */
    Filled,

    /** 次主操作：secondaryContainer 容器。 */
    Tonal,

    /** 描边操作：透明容器 + outlineVariant 描边。 */
    Outlined,

    /** 纯文字操作：透明容器，悬停时浮起底色。 */
    Text,
}

/** `ButtonVariant` 是 [ExpressiveButtonVariant] 的别名，保持与 m3e-demo 一致的调用名。 */
typealias ButtonVariant = ExpressiveButtonVariant

/** 一组按钮颜色：容器色、前景色、悬停容器色与（可选）描边色。 */
@Immutable
data class ExpressiveButtonColors(
    val containerColor: Color,
    val contentColor: Color,
    val hoverContainerColor: Color,
    val borderColor: Color? = null,
)

/**
 * 取指定 variant 在给定色板下的按钮配色。纯函数，可测试；组件内请用
 * [ExpressiveButtonDefaults.colors]。
 */
fun expressiveButtonColors(
    variant: ExpressiveButtonVariant,
    colorScheme: androidx.compose.material3.ColorScheme,
): ExpressiveButtonColors = when (variant) {
    ExpressiveButtonVariant.Filled -> ExpressiveButtonColors(
        containerColor = colorScheme.primary,
        contentColor = colorScheme.onPrimary,
        hoverContainerColor = colorScheme.primary,
    )
    ExpressiveButtonVariant.Tonal -> ExpressiveButtonColors(
        containerColor = colorScheme.secondaryContainer,
        contentColor = colorScheme.onSecondaryContainer,
        hoverContainerColor = colorScheme.secondaryContainer,
    )
    ExpressiveButtonVariant.Outlined -> ExpressiveButtonColors(
        containerColor = Color.Transparent,
        contentColor = colorScheme.onSurfaceVariant,
        hoverContainerColor = colorScheme.surfaceContainerHigh,
        borderColor = colorScheme.outlineVariant,
    )
    ExpressiveButtonVariant.Text -> ExpressiveButtonColors(
        containerColor = Color.Transparent,
        contentColor = colorScheme.onSurfaceVariant,
        hoverContainerColor = colorScheme.surfaceContainerHigh,
    )
}

/** 按钮默认值工厂；后续新增 variant 时只改这一处。 */
object ExpressiveButtonDefaults {
    /** 当前主题下指定 variant 的按钮配色。 */
    @Composable
    fun colors(variant: ExpressiveButtonVariant): ExpressiveButtonColors =
        expressiveButtonColors(variant, MaterialTheme.colorScheme)
}

/**
 * M3E 主按钮：按下时胶囊容器向 8dp 圆角收缩（官方 press 形变语义），
 * 同时带很轻的压缩感；圆角与缩放都走当前 MotionScheme 的 fast spatial 规格。
 *
 * @param text 按钮文字（单行，超长省略）。
 * @param onClick 点击回调。
 * @param variant 语气，默认 Filled。
 * @param enabled 是否可点击；禁用时整体 38% 透明度。
 * @param loading 加载中：显示官方 LoadingIndicator 并临时禁用点击。
 * @param leadingIcon 前置图标。
 * @param trailingIcon 后置图标。
 * @param contentPadding 内容内边距；默认对齐 M3E small 按钮的 16×10。
 */
@Composable
fun ExpressiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ExpressiveButtonVariant = ExpressiveButtonVariant.Filled,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = AppButtonMetrics.HorizontalPadding,
        vertical = 10.dp,
    ),
) {
    val scheme = MaterialTheme.colorScheme
    val colors = expressiveButtonColors(variant, scheme)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) AppButtonMetrics.PressedCorner else AppButtonMetrics.RestCorner,
        animationSpec = fastSpatialSpec(),
        label = "expressive-button-corner",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) AppButtonMetrics.PressedScale else 1f,
        animationSpec = fastSpatialSpec(),
        label = "expressive-button-scale",
    )
    val interactive = enabled && !loading
    val border: BorderStroke? = if (variant == ExpressiveButtonVariant.Outlined) {
        BorderStroke(1.dp, if (hovered) scheme.outline else colors.borderColor ?: scheme.outlineVariant)
    } else {
        null
    }
    val container = if (hovered && !pressed) colors.hoverContainerColor else colors.containerColor
    Surface(
        onClick = onClick,
        enabled = interactive,
        interactionSource = interaction,
        modifier = modifier
            .defaultMinSize(
                minWidth = AppButtonMetrics.MinWidth,
                minHeight = AppButtonMetrics.Height,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.38f
            },
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = colors.contentColor,
        border = border,
        shadowElevation = if (hovered && interactive && !pressed && variant != ExpressiveButtonVariant.Text) {
            AppButtonMetrics.HoverElevation
        } else {
            0.dp
        },
    ) {
        Row(
            modifier = Modifier.padding(contentPadding).height(AppButtonMetrics.IconSize),
            horizontalArrangement = Arrangement.spacedBy(AppButtonMetrics.IconLabelGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                loading -> CircularProgressIndicator(
                    modifier = Modifier.size(AppButtonMetrics.IconSize),
                    color = colors.contentColor,
                    strokeWidth = 2.dp,
                )
                leadingIcon != null -> Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(AppButtonMetrics.IconSize),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            trailingIcon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(AppButtonMetrics.IconSize),
                )
            }
        }
    }
}

/**
 * 圆形 / 胶囊图标按钮，悬停时底色从 `surfaceContainerHigh` 浮起。
 *
 * @param icon 图标。
 * @param contentDescription 无障碍描述。
 * @param containerColor 静止容器色；默认透明。
 * @param contentColor 图标颜色。
 * @param shape 容器形状；默认圆形。
 * @param size 容器直径；默认 40dp（M3E small 档）。
 */
@Composable
fun IconActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    shape: Shape = CircleShape,
    size: Dp = AppSizes.IconButton,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background = when {
        !enabled -> Color.Transparent
        hovered && containerColor == Color.Transparent -> scheme.surfaceContainerHigh
        else -> containerColor
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.size(size),
        shape = shape,
        color = background,
        contentColor = if (enabled) contentColor else scheme.onSurface.copy(alpha = 0.38f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(size * 0.5f),
            )
        }
    }
}

/**
 * M3E 动效方案切换：表现型 / 标准型。
 *
 * 切换后 `MaterialTheme.motionScheme` 会即时替换，所有依赖 motionScheme
 * 的组件动效下一帧重算；用于设置页与「动效实验室」并排对比。
 */
@Composable
fun MotionSchemeSwitch(
    expressive: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    expressiveLabel: String = "表现",
    standardLabel: String = "标准",
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MotionSchemeOption(expressiveLabel, selected = expressive) { onChange(true) }
        MotionSchemeOption(standardLabel, selected = !expressive) { onChange(false) }
    }
}

/**
 * 导航胶囊（顶部栏的页面切换）：选中项用 primaryContainer 底。
 *
 * 只负责外观与点击，导航目标/路由由 app 持有。
 *
 * @param text 页面名。
 * @param selected 是否当前页。
 * @param onSelect 点击回调。
 * @param leadingIcon 可选前置图标。
 */
@Composable
fun NavPill(
    text: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingIcon?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun MotionSchemeOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/** 连接按钮组的一段：值、标签、可选图标与可用状态。 */
@Immutable
data class ConnectedSegment<T>(
    val value: T,
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
)

/**
 * M3E 的 connected button group（互斥分段选择）。
 *
 * 外圈全圆、内圈按位置取官方 connected 形状，选中项形变为完整胶囊；
 * 所有形状与间距来自官方 `ButtonGroupDefaults`，不手写仿制。
 * 用于「C 代码 / 汇编」切换、方向选择、工具组等。
 *
 * @param segments 分段列表。
 * @param selected 当前选中值。
 * @param onSelect 选中回调（点击已选中项不会触发）。
 */
@Composable
fun <T> ConnectedButtonGroup(
    segments: List<ConnectedSegment<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        segments.forEachIndexed { index, segment ->
            val shapes = when {
                segments.size <= 1 -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                index == segments.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = segment.value == selected,
                onCheckedChange = { checked -> if (checked) onSelect(segment.value) },
                enabled = segment.enabled,
                modifier = Modifier.heightIn(min = 34.dp),
                shapes = shapes,
                colors = ToggleButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    segment.icon?.let {
                        Icon(
                            imageVector = it,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (segment.label.isNotEmpty()) {
                        Text(
                            text = segment.label,
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
