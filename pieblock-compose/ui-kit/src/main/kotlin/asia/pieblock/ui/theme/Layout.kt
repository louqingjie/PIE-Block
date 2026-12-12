package asia.pieblock.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 间距刻度（4dp 基准的八级渐进）。
 *
 * 页面/组件统一从这里取值，不要临时写 14.dp、18.dp 之类的散值；
 * 需要半档时用 Xxs(2dp)。
 */
object AppSpacing {
    val None: Dp = 0.dp

    /** 2dp —— 半档。 */
    val Xxs: Dp = 2.dp

    /** 4dp。 */
    val Xs: Dp = 4.dp

    /** 8dp。 */
    val Sm: Dp = 8.dp

    /** 12dp。 */
    val Md: Dp = 12.dp

    /** 16dp。 */
    val Lg: Dp = 16.dp

    /** 24dp。 */
    val Xl: Dp = 24.dp

    /** 32dp。 */
    val Xxl: Dp = 32.dp

    /** 48dp。 */
    val Xxxl: Dp = 48.dp

    /** 间距刻度列表，按从小到大排列；测试会断言其单调性。 */
    val scale: List<Dp> = listOf(None, Xxs, Xs, Sm, Md, Lg, Xl, Xxl, Xxxl)
}

/**
 * 通用控件尺寸令牌。
 *
 * 数值对齐 M3E 的默认档（small）：按钮高 40、图标 20、按下圆角 8；
 * 可点击目标最小 48（桌面鼠标下仍建议保持，便于触屏/触控板场景）。
 */
object AppSizes {
    /** 图标按钮的容器直径。 */
    val IconButton: Dp = 40.dp

    /** 最小可点击目标；小于它的图标按钮应在布局上补足留白。 */
    val MinTouchTarget: Dp = 48.dp

    /** 步骤栏序号徽章直径。 */
    val StepBadge: Dp = 28.dp

    /** 步骤栏序号徽章（大档）直径。 */
    val StepBadgeLarge: Dp = 30.dp

    /** 品牌标记默认直径。 */
    val BrandMark: Dp = 44.dp

    /** 代码面板默认字号。 */
    val CodeFontSize = 12.5.sp

    /** 代码面板默认行高。 */
    val CodeLineHeight = 19.sp

    /** 构建日志字号。 */
    val LogFontSize = 11.sp
}

/**
 * M3E 按钮尺寸令牌（默认 small 档），对齐 `md.comp.button.small`：
 * 容器高 40、图标 20、左右内边距 16、图标与文字间距 8，按下时圆角从
 * full 收缩到 corner-small(8dp)。
 */
object AppButtonMetrics {
    /** 按钮容器最小高度。 */
    val Height: Dp = 40.dp

    /** 按钮最小宽度（M3 触控目标宽度下限）。 */
    val MinWidth: Dp = 64.dp

    /** 按钮内图标尺寸。 */
    val IconSize: Dp = 20.dp

    /** 左右内边距。 */
    val HorizontalPadding: Dp = 16.dp

    /** 图标与文字间距。 */
    val IconLabelGap: Dp = 8.dp

    /** 静止时胶囊圆角（等于按钮高度一半）。 */
    val RestCorner: Dp = 20.dp

    /** 按下时收缩到的圆角。 */
    val PressedCorner: Dp = 8.dp

    /** 按下时缩放比例。 */
    const val PressedScale: Float = 0.965f

    /** 悬停时阴影高度。 */
    val HoverElevation: Dp = 2.dp
}

/**
 * 抬高（阴影/浮层）令牌。
 *
 * M3E 主要用表面色调表达层级，阴影只在交互反馈（hover 抬起）
 * 与浮层（菜单/对话框/悬浮工具栏）中使用。
 */
object AppElevation {
    /** 平铺，无阴影。 */
    val Flat: Dp = 0.dp

    /** 悬停抬起的轻微阴影。 */
    val Hover: Dp = 2.dp

    /** 卡片悬停时悬浮的高度。 */
    val Lift: Dp = 10.dp

    /** 浮层（菜单 / 对话框）阴影。 */
    val Overlay: Dp = 6.dp
}
