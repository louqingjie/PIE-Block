package asia.pieblock.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 表面层级：page → card → block → inset。
 *
 * 直接取 M3 的 surface 容器阶梯（surface → surfaceContainer →
 * surfaceContainerHigh → surfaceContainerHighest），对应 Flutter
 * `lib/src/design/app_theme.dart` 的 `AppSurface`。浅色下越往里越深、
 * 深色下越往里越亮；相邻层级保持色阶差，保证容器在画布上可感知。
 */
enum class SurfaceLevel {
    /** 应用画布 / 窗口背景。 */
    Page,

    /** 页面内的主内容卡。 */
    Card,

    /** 卡片内部或对话框里的嵌套块。 */
    Block,

    /** 最内层凹槽（输入框底、连接按钮组底）。 */
    Inset,
    ;

    /** 再往里一层的表面。 */
    val next: SurfaceLevel
        get() = when (this) {
            Page -> Card
            Card -> Block
            Block, Inset -> Inset
        }

    /** 当前表面层级在指定色板下的填充色。 */
    fun colorOf(colorScheme: ColorScheme): Color = when (this) {
        Page -> colorScheme.surface
        Card -> colorScheme.surfaceContainer
        Block -> colorScheme.surfaceContainerHigh
        Inset -> colorScheme.surfaceContainerHighest
    }
}
