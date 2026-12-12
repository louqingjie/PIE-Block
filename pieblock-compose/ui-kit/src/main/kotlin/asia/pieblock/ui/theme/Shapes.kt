@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Shapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon

/**
 * M3 / M3E 的十级圆角刻度。
 *
 * 数值与 Flutter `lib/src/design/app_theme.dart` 的 `AppCorner` 以及
 * Material 3 的 corner radius scale 一致：0 / 4 / 8 / 12 / 16 / 20 /
 * 28 / 32 / 48 / full。页面不要再自行写 8 / 10 / 14 / 18 这类不一致的圆角。
 */
enum class ShapeToken(val corner: Dp) {
    /** 直角。 */
    None(0.dp),

    /** 4dp —— chips、tiny 元素。 */
    ExtraSmall(4.dp),

    /** 8dp —— 小控件、按钮按下形态。 */
    Small(8.dp),

    /** 12dp —— 输入框、嵌套块。 */
    Medium(12.dp),

    /** 16dp —— 主卡片（M3 `large`）。 */
    Large(16.dp),

    /** 20dp —— M3E 的 large increased。 */
    LargeIncreased(20.dp),

    /** 28dp —— 英雄卡片、对话框（M3 `extraLarge`）。 */
    ExtraLarge(28.dp),

    /** 32dp —— M3E 的 extra large increased。 */
    ExtraLargeIncreased(32.dp),

    /** 48dp —— 页面级大容器。 */
    ExtraExtraLarge(48.dp),

    /** 完整胶囊 / 圆形。 */
    Full(1000.dp),
    ;

    /** 当前圆角在 Compose 里的 `Shape` 表示。 */
    fun toShape(): Shape = when (this) {
        None -> RoundedCornerShape(0.dp)
        Full -> CircleShape
        else -> RoundedCornerShape(corner)
    }
}

/**
 * 命名圆角常量：与 Flutter 端 `AppCorner` 的命名保持一致，
 * 让迁移时可以直接照抄（`AppCorner.Lg` ↔ `AppCorner.lg`）。
 */
object AppCorner {
    val None: Dp = ShapeToken.None.corner
    val Xs: Dp = ShapeToken.ExtraSmall.corner
    val Sm: Dp = ShapeToken.Small.corner
    val Md: Dp = ShapeToken.Medium.corner
    val Lg: Dp = ShapeToken.Large.corner
    val LgIncreased: Dp = ShapeToken.LargeIncreased.corner
    val Xl: Dp = ShapeToken.ExtraLarge.corner
    val XlIncreased: Dp = ShapeToken.ExtraLargeIncreased.corner
    val Xxl: Dp = ShapeToken.ExtraExtraLarge.corner
    val Full: Dp = ShapeToken.Full.corner

    /** 十级圆角列表，按从小到大排列；测试会断言其单调性。 */
    val levels: List<Dp> = ShapeToken.entries.map { it.corner }

    /** 任意圆角值转 `Shape`。 */
    fun shapeOf(corner: Dp): Shape =
        if (corner.value >= 1000f) CircleShape else RoundedCornerShape(corner)
}

/**
 * 全局 `Shapes`：把十级圆角映射到 Material3 的形状槽位。
 *
 * M3 的 `Shapes` 槽位只有 8 个，这里选与 Flutter 端相近的档位：
 * extraSmall=4、small=8、medium=12、large=16、largeIncreased=20、
 * extraLarge=28、extraLargeIncreased=32、extraExtraLarge=48。
 */
val AppShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(AppCorner.Xs),
    small = RoundedCornerShape(AppCorner.Sm),
    medium = RoundedCornerShape(AppCorner.Md),
    large = RoundedCornerShape(AppCorner.Lg),
    largeIncreased = RoundedCornerShape(AppCorner.LgIncreased),
    extraLarge = RoundedCornerShape(AppCorner.Xl),
    extraLargeIncreased = RoundedCornerShape(AppCorner.XlIncreased),
    extraExtraLarge = RoundedCornerShape(AppCorner.Xxl),
)

/**
 * M3E 装饰形状（来自官方 `MaterialShapes` 的 34 种形状）。
 *
 * 按 M3E 的规范，这些抽象形状只用于装饰、不承载语义，不参与布局与
 * 命中测试；`ShapeBadge` 会默认把它们从读屏树里排除。
 */
object PieBlockShapes {
    /** 九边 cookie，品牌标记与成功态装饰。 */
    val Cookie: RoundedPolygon get() = MaterialShapes.Cookie9Sided

    /** 爆炸形，失败 / 警告装饰。 */
    val Burst: RoundedPolygon get() = MaterialShapes.Burst

    /** 胶囊，进度与徽章装饰。 */
    val Pill: RoundedPolygon get() = MaterialShapes.Pill

    /** 四叶草，成功 / 完成装饰。 */
    val Clover: RoundedPolygon get() = MaterialShapes.Clover4Leaf

    /** 全部内置装饰形状，供形状实验室与随机插画使用。 */
    val decorative: List<RoundedPolygon>
        get() = listOf(Cookie, Burst, Pill, Clover)
}

/** 把官方 `RoundedPolygon` 转成 Compose `Shape`；必须在组合内调用。 */
@Composable
fun RoundedPolygon.pieBlockShape(): Shape = toShape()
