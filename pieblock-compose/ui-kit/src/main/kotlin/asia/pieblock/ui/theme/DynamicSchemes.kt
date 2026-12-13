@file:OptIn(com.materialkolor.InternalMaterialKolorApi::class)

package asia.pieblock.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.score.Score
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.max

/**
 * M3 动态色板风格。Expressive 为 M3E 风格，其余是 Material Color Utilities
 * 里常见的几种 scheme；所有风格都由同一个种子生成，角色语义自洽。
 */
enum class DynamicSchemeStyle(
    val wireName: String,
    val label: String,
    val description: String,
) {
    /** M3E：更活跃的色相旋转与彩度，主/次/第三色对比更强。 */
    Expressive("expressive", "表现", "M3E 风格：更强的色相变化与对比"),

    /** M3 默认：同色相、低彩度支持色，最稳妥。 */
    TonalSpot("tonal_spot", "柔和", "同色相、低彩度支持色，品牌感最稳"),

    /** 尽量保留种子色相与彩度。 */
    Fidelity("fidelity", "忠实", "尽量保留壁纸种子的原始色相"),

    /** 以种子色相为主，适合内容型应用。 */
    Content("content", "内容", "以壁纸主色为中心，适合内容浏览"),

    /** 黑白 + 灰阶，适合极简/无障碍场景。 */
    Monochrome("monochrome", "单色", "黑白灰阶，最克制"),
    ;

    companion object {
        /** 从设置文件稳定名解析；未知/缺失回退 M3E [Expressive]。 */
        fun fromWire(raw: String?): DynamicSchemeStyle =
            entries.firstOrNull { it.wireName == raw } ?: Expressive
    }
}

/**
 * 从任意 ARGB 种子生成 Material 3 色板（JVM 版 Material Color Utilities）。
 *
 * @param seedArgb 0xAARRGGBB 种子色（壁纸取色、系统强调色或用户自选）。
 * @param dark 深色/浅色。
 * @param style 动态 scheme 风格；默认 M3E Expressive。
 * @param contrastLevel -1.0（更柔和）… 1.0（更高对比），0 为标准。
 */
fun materialDynamicColorScheme(
    seedArgb: Int,
    dark: Boolean,
    style: DynamicSchemeStyle = DynamicSchemeStyle.Expressive,
    contrastLevel: Double = 0.0,
): ColorScheme {
    val source = Hct.fromInt(seedArgb)
    val spec = ColorSpec.SpecVersion.SPEC_2025
    val platform = DynamicScheme.Platform.PHONE
    val scheme = when (style) {
        DynamicSchemeStyle.Expressive ->
            SchemeExpressive(source, dark, contrastLevel, spec, platform)
        DynamicSchemeStyle.TonalSpot ->
            SchemeTonalSpot(source, dark, contrastLevel, spec, platform)
        DynamicSchemeStyle.Fidelity ->
            SchemeFidelity(source, dark, contrastLevel, spec, platform)
        DynamicSchemeStyle.Content ->
            SchemeContent(source, dark, contrastLevel, spec, platform)
        DynamicSchemeStyle.Monochrome ->
            SchemeMonochrome(source, dark, contrastLevel, spec, platform)
    }
    return scheme.toColorScheme(dark)
}

/**
 * 从一张壁纸/图片里提取种子色：缩小取样 → QuantizerCelebi → Score（过滤极端
 * 明暗/低彩度）→ 第一个得分色；失败回退出现次数最多的颜色。
 *
 * 纯 JVM，可在后台线程调用；对同一图片结果确定（MCU 的量化器不依赖随机源）。
 */
fun extractSeedArgb(
    image: BufferedImage,
    maxColors: Int = 128,
    desiredColors: Int = 5,
    maxSampleSide: Int = 128,
): Int? {
    if (image.width <= 0 || image.height <= 0) return null
    val step = max(1, max(image.width, image.height) / maxSampleSide)
    val pixels = ArrayList<Int>((image.width / step + 1) * (image.height / step + 1))
    var y = 0
    while (y < image.height) {
        var x = 0
        while (x < image.width) {
            val argb = image.getRGB(x, y)
            if ((argb ushr 24) == 0xFF) pixels.add(argb)
            x += step
        }
        y += step
    }
    if (pixels.isEmpty()) return null
    val quantized = QuantizerCelebi.quantize(pixels.toIntArray(), maxColors)
    if (quantized.isEmpty()) return null
    val scored = Score.score(quantized, desiredColors)
    return scored.firstOrNull() ?: quantized.maxByOrNull { it.value }?.key
}

/** 从图片字节（PNG/JPEG 等 ImageIO 支持的格式）提取种子色；解码失败返回 null。 */
fun extractSeedArgb(imageBytes: ByteArray, maxColors: Int = 128): Int? = try {
    ImageIO.read(ByteArrayInputStream(imageBytes))?.let { extractSeedArgb(it, maxColors = maxColors) }
} catch (_: Exception) {
    null
}

/** 把 MCU 的 ARGB int 转成 Compose Color（显式走 ARGB，避免 0 alpha 判定歧义）。 */
private fun Int.toComposeColor(): Color = Color(this)

private fun DynamicScheme.toColorScheme(dark: Boolean): ColorScheme {
    val roles = M3Roles(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceTint = surfaceTint,
        inverseSurface = inverseSurface,
        inverseOnSurface = inverseOnSurface,
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = scrim,
        surfaceDim = surfaceDim,
        surfaceBright = surfaceBright,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        primaryFixed = primaryFixed,
        primaryFixedDim = primaryFixedDim,
        onPrimaryFixed = onPrimaryFixed,
        onPrimaryFixedVariant = onPrimaryFixedVariant,
        secondaryFixed = secondaryFixed,
        secondaryFixedDim = secondaryFixedDim,
        onSecondaryFixed = onSecondaryFixed,
        onSecondaryFixedVariant = onSecondaryFixedVariant,
        tertiaryFixed = tertiaryFixed,
        tertiaryFixedDim = tertiaryFixedDim,
        onTertiaryFixed = onTertiaryFixed,
        onTertiaryFixedVariant = onTertiaryFixedVariant,
    )
    val builder = if (dark) darkColorScheme() else lightColorScheme()
    return builder.copyWithRoles(roles)
}

/** 色板角色快照，避免 50 个命名参数在构造 ColorScheme 时写错顺序。 */
private data class M3Roles(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceTint: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val outline: Int,
    val outlineVariant: Int,
    val scrim: Int,
    val surfaceDim: Int,
    val surfaceBright: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val primaryFixed: Int,
    val primaryFixedDim: Int,
    val onPrimaryFixed: Int,
    val onPrimaryFixedVariant: Int,
    val secondaryFixed: Int,
    val secondaryFixedDim: Int,
    val onSecondaryFixed: Int,
    val onSecondaryFixedVariant: Int,
    val tertiaryFixed: Int,
    val tertiaryFixedDim: Int,
    val onTertiaryFixed: Int,
    val onTertiaryFixedVariant: Int,
)

private fun ColorScheme.copyWithRoles(r: M3Roles): ColorScheme = copy(
    primary = r.primary.toComposeColor(),
    onPrimary = r.onPrimary.toComposeColor(),
    primaryContainer = r.primaryContainer.toComposeColor(),
    onPrimaryContainer = r.onPrimaryContainer.toComposeColor(),
    inversePrimary = r.inversePrimary.toComposeColor(),
    secondary = r.secondary.toComposeColor(),
    onSecondary = r.onSecondary.toComposeColor(),
    secondaryContainer = r.secondaryContainer.toComposeColor(),
    onSecondaryContainer = r.onSecondaryContainer.toComposeColor(),
    tertiary = r.tertiary.toComposeColor(),
    onTertiary = r.onTertiary.toComposeColor(),
    tertiaryContainer = r.tertiaryContainer.toComposeColor(),
    onTertiaryContainer = r.onTertiaryContainer.toComposeColor(),
    error = r.error.toComposeColor(),
    onError = r.onError.toComposeColor(),
    errorContainer = r.errorContainer.toComposeColor(),
    onErrorContainer = r.onErrorContainer.toComposeColor(),
    background = r.background.toComposeColor(),
    onBackground = r.onBackground.toComposeColor(),
    surface = r.surface.toComposeColor(),
    onSurface = r.onSurface.toComposeColor(),
    surfaceVariant = r.surfaceVariant.toComposeColor(),
    onSurfaceVariant = r.onSurfaceVariant.toComposeColor(),
    surfaceTint = r.surfaceTint.toComposeColor(),
    inverseSurface = r.inverseSurface.toComposeColor(),
    inverseOnSurface = r.inverseOnSurface.toComposeColor(),
    outline = r.outline.toComposeColor(),
    outlineVariant = r.outlineVariant.toComposeColor(),
    scrim = r.scrim.toComposeColor(),
    surfaceDim = r.surfaceDim.toComposeColor(),
    surfaceBright = r.surfaceBright.toComposeColor(),
    surfaceContainerLowest = r.surfaceContainerLowest.toComposeColor(),
    surfaceContainerLow = r.surfaceContainerLow.toComposeColor(),
    surfaceContainer = r.surfaceContainer.toComposeColor(),
    surfaceContainerHigh = r.surfaceContainerHigh.toComposeColor(),
    surfaceContainerHighest = r.surfaceContainerHighest.toComposeColor(),
    primaryFixed = r.primaryFixed.toComposeColor(),
    primaryFixedDim = r.primaryFixedDim.toComposeColor(),
    onPrimaryFixed = r.onPrimaryFixed.toComposeColor(),
    onPrimaryFixedVariant = r.onPrimaryFixedVariant.toComposeColor(),
    secondaryFixed = r.secondaryFixed.toComposeColor(),
    secondaryFixedDim = r.secondaryFixedDim.toComposeColor(),
    onSecondaryFixed = r.onSecondaryFixed.toComposeColor(),
    onSecondaryFixedVariant = r.onSecondaryFixedVariant.toComposeColor(),
    tertiaryFixed = r.tertiaryFixed.toComposeColor(),
    tertiaryFixedDim = r.tertiaryFixedDim.toComposeColor(),
    onTertiaryFixed = r.onTertiaryFixed.toComposeColor(),
    onTertiaryFixedVariant = r.onTertiaryFixedVariant.toComposeColor(),
)
