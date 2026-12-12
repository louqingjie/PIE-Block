@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import asia.pieblock.ui.theme.AppCorner
import asia.pieblock.ui.theme.AppElevation
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.BrandColors
import asia.pieblock.ui.theme.PieBlockShapes
import asia.pieblock.ui.theme.ShapeToken
import asia.pieblock.ui.theme.SurfaceLevel
import asia.pieblock.ui.theme.defaultSpatialSpec
import asia.pieblock.ui.theme.pieBlockShape

/**
 * 卡片语气（与 Flutter `lib/src/design/app_card.dart` 的 `AppCardVariant` 对应）。
 *
 * - [Dense]：信息密集的表单/列表容器，停在 M3 的 Large 级（16dp）。
 * - [Hero]：首页动作卡等稀疏的英雄容器，用 Extra large（28dp）。
 * - [Block]：卡片内部的嵌套块，用 Medium（12dp）+ block 层级色。
 */
enum class ExpressiveCardVariant(val shapeToken: ShapeToken, val surface: SurfaceLevel) {
    /** 密集内容卡片。 */
    Dense(ShapeToken.Large, SurfaceLevel.Card),

    /** 英雄 / 稀疏内容卡片。 */
    Hero(ShapeToken.ExtraLarge, SurfaceLevel.Card),

    /** 嵌套块。 */
    Block(ShapeToken.Medium, SurfaceLevel.Block),
}

/** 指定 variant 在给定色板下的卡片填充色。纯函数。 */
fun expressiveCardColor(variant: ExpressiveCardVariant, colorScheme: ColorScheme): Color =
    variant.surface.colorOf(colorScheme)

/** 指定 variant 的默认形状。纯函数。 */
fun expressiveCardShape(variant: ExpressiveCardVariant): Shape = variant.shapeToken.toShape()

/** 指定 variant 的默认内容内边距。纯函数。 */
fun expressiveCardContentPadding(variant: ExpressiveCardVariant): PaddingValues = when (variant) {
    ExpressiveCardVariant.Dense -> PaddingValues(20.dp)
    ExpressiveCardVariant.Hero -> PaddingValues(24.dp)
    ExpressiveCardVariant.Block -> PaddingValues(16.dp)
}

/**
 * 通用卡片：悬停时轻微放大 + 抬起阴影，点击走官方 Surface 的 ripple。
 *
 * 非交互卡片传 `onClick = null`（此时不会响应鼠标、也不抬起）。默认颜色与
 * 形状来自 [ExpressiveCardVariant]；需要特殊配色时再传 `color`。
 *
 * @param onClick 可点击回调；null 表示纯展示卡片。
 * @param variant 卡片语气，决定默认形状/填充/内边距。
 * @param color 填充色；null 时用 variant 对应的表面层级色。
 * @param shape 形状；null 时用 variant 对应的圆角。
 * @param contentPadding 内边距；null 时用 variant 对应的默认值。
 */
@Composable
fun ExpressiveCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    variant: ExpressiveCardVariant = ExpressiveCardVariant.Dense,
    color: Color? = null,
    shape: Shape? = null,
    contentPadding: PaddingValues? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val clickable = onClick != null
    val lift by animateDpAsState(
        targetValue = if (hovered && clickable) AppElevation.Lift else 0.dp,
        animationSpec = defaultSpatialSpec(),
        label = "expressive-card-lift",
    )
    val scale by animateFloatAsState(
        targetValue = if (hovered && clickable) 1.008f else 1f,
        animationSpec = defaultSpatialSpec(),
        label = "expressive-card-scale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (hovered && clickable) {
            scheme.primary.copy(alpha = 0.45f)
        } else {
            scheme.outlineVariant.copy(alpha = 0.35f)
        },
        label = "expressive-card-border",
    )
    Surface(
        onClick = onClick ?: {},
        enabled = clickable,
        interactionSource = interaction,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = shape ?: expressiveCardShape(variant),
        color = color ?: expressiveCardColor(variant, scheme),
        shadowElevation = lift,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding ?: expressiveCardContentPadding(variant)),
            content = content,
        )
    }
}

/**
 * M3E 装饰形状底座：用 `MaterialShapes` 的形状画一块色块，可选内容居中。
 *
 * 抽象形状按 M3E 规范只用于装饰、不承载语义，因此容器默认清除无障碍语义；
 * 需要图标/文字有语义时请在外层另外加语义节点。
 *
 * @param shape 官方形状，默认九边 cookie。
 * @param color 色块颜色。
 * @param size 底座直径。
 * @param rotation 只旋转形状本身（旋转角度，单位度）。
 */
@Composable
fun ShapeBadge(
    modifier: Modifier = Modifier,
    shape: RoundedPolygon = PieBlockShapes.Cookie,
    color: Color = MaterialTheme.colorScheme.primaryContainer,
    size: Dp = AppSizes.BrandMark,
    rotation: Float = 0f,
    content: (@Composable () -> Unit)? = null,
) {
    val composed = shape.pieBlockShape()
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation }
            .clip(composed)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        content?.invoke()
    }
}

/**
 * 品牌标记：M3E cookie 形状 + 青蓝/珊瑚渐变。
 *
 * @param size 标记直径。
 * @param text 标记内的字母，默认 "P"。
 */
@Composable
fun PieBlockMark(
    modifier: Modifier = Modifier,
    size: Dp = AppSizes.BrandMark,
    text: String = "P",
) {
    val composed = PieBlockShapes.Cookie.pieBlockShape()
    Box(
        modifier = modifier
            .size(size)
            .clip(composed)
            .background(
                Brush.linearGradient(
                    listOf(BrandColors.CyanBright, BrandColors.CyanDeep, BrandColors.Coral),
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
