package asia.pieblock.ui.kit

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.isPieBlockDark
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image as SkiaImage

/** W.PIE 词标的原始宽高比（500×192）。 */
private const val WORDMARK_ASPECT = 500f / 192f

/** 首都师范大学书法字标的宽高比（2353×388）。 */
private const val CNU_ASPECT = 2353f / 388f

/**
 * 官方 W.PIE 标识的透明词标资源（已去除背景/白底，由仓库
 * `assets/images/wpie-wordmark-*.png` 生成）。
 *
 * 深色主题使用白色单通道版本，浅色主题使用透明彩色版本；两者裁切与宽高比
 * 完全一致，切换主题时布局不跳动，也不需要底板遮挡。
 */
internal object WpieBrandAssets {
    private val cache = mutableMapOf<Boolean, ImageBitmap?>()

    fun wordmark(dark: Boolean): ImageBitmap? = cache.getOrPut(dark) {
        runCatching {
            val name = if (dark) "wpie-wordmark-dark.png" else "wpie-wordmark-light.png"
            val bytes = WpieBrandAssets::class.java
                .getResourceAsStream("/asia/pieblock/ui/kit/$name")
                ?.use { it.readBytes() }
                ?: return@runCatching null
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()
    }
}

/**
 * 首都师范大学书法字标资源：浅色主题用蓝色（`cnu-blue.png`），
 * 深色主题用白色（`cnu-white.png`）；两者同为 2353×388 透明图。
 */
internal object CnuBrandAssets {
    private val cache = mutableMapOf<Boolean, ImageBitmap?>()

    fun wordmark(dark: Boolean): ImageBitmap? = cache.getOrPut(dark) {
        runCatching {
            val name = if (dark) "cnu-white.png" else "cnu-blue.png"
            val bytes = CnuBrandAssets::class.java
                .getResourceAsStream("/asia/pieblock/ui/kit/$name")
                ?.use { it.readBytes() }
                ?: return@runCatching null
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()
    }
}

/**
 * 品牌词标：替换原来的「cookie + P」占位标记，用于顶栏、首页、向导步骤栏与关于对话框。
 *
 * @param height 词标显示高度；宽度按官方宽高比自动计算，避免挤压变形。
 * @param contentDescription 无障碍标签；装饰用途可传 `null`。
 */
@Composable
fun WpieWordmark(
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    contentDescription: String? = "首都师范大学学生创新实验室 W.PIE 标识",
) {
    val dark = isPieBlockDark()
    val bitmap = remember(dark) { WpieBrandAssets.wordmark(dark) }
    if (bitmap == null) {
        Text("W.PIE", style = MaterialTheme.typography.labelLargeEmphasized, modifier = modifier)
        return
    }
    Image(
        bitmap = bitmap,
        contentDescription = contentDescription,
        modifier = modifier.size(width = height * WORDMARK_ASPECT, height = height),
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.High,
    )
}

/**
 * 首都师范大学书法字标（简称「首师大」），用于关于对话框与首页页脚的机构署名。
 *
 * @param height 字标显示高度；宽度按官方 2353×388 宽高比自动计算。
 * @param contentDescription 无障碍标签；默认「首都师范大学」。
 */
@Composable
fun CnuWordmark(
    modifier: Modifier = Modifier,
    height: Dp = 20.dp,
    contentDescription: String? = "首都师范大学",
) {
    val dark = isPieBlockDark()
    val bitmap = remember(dark) { CnuBrandAssets.wordmark(dark) }
    if (bitmap == null) {
        Text("首都师范大学", style = MaterialTheme.typography.labelLargeEmphasized, modifier = modifier)
        return
    }
    Image(
        bitmap = bitmap,
        contentDescription = contentDescription,
        modifier = modifier.size(width = height * CNU_ASPECT, height = height),
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.High,
    )
}
