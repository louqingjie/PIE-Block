package asia.pieblock.app.platform

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import asia.pieblock.ui.theme.materialDynamicColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Compose 版动态主题：把 `AppSettings` 的配色来源/风格/种子解析成 `ColorScheme`。
 *
 * 品牌/自选/系统色可以同步算；壁纸模式读文件 + MCU 量化，放到 IO 线程。首帧先
 * 用品牌色板占位，解析完成后切换，避免主题初始化时卡住窗口。
 *
 * @param settings 当前设置。
 * @param dark 是否深色。
 * @param revision 外部刷新信号（[asia.pieblock.app.shell.AppController.refreshDynamicTheme]）。
 */
@Composable
fun rememberResolvedTheme(
    settings: AppSettings,
    dark: Boolean,
    revision: Int = 0,
): ResolvedDynamicTheme {
    val resolver = remember { DynamicThemeResolver() }
    val fallback = remember(dark, settings.colorStyle, settings.colorContrast) {
        ResolvedDynamicTheme(
            seed = ThemeSeed(BRAND_THEME_SEED_ARGB, "品牌青蓝"),
            scheme = materialDynamicColorScheme(
                BRAND_THEME_SEED_ARGB,
                dark,
                settings.colorStyle,
                settings.colorContrast,
            ),
        )
    }
    var resolved by remember { mutableStateOf(fallback) }
    var localRevision by remember { mutableStateOf(0) }

    LaunchedEffect(settings, dark, revision, localRevision) {
        resolved = withContext(Dispatchers.IO) { resolver.resolve(settings, dark) }
    }

    // 壁纸模式：每 15 秒检查一次壁纸/系统设置签名，变化时重新取色。
    LaunchedEffect(settings.colorSource) {
        if (settings.colorSource != ColorSourcePreference.Wallpaper) return@LaunchedEffect
        var signature = withContext(Dispatchers.IO) { resolver.signature() }
        while (true) {
            delay(15_000)
            val next = withContext(Dispatchers.IO) { resolver.signature() }
            if (next != signature) {
                signature = next
                localRevision++
            }
        }
    }

    return resolved
}

/** 便捷：只取色板（不关心解析来源）。 */
@Composable
fun rememberDynamicColorScheme(
    settings: AppSettings,
    dark: Boolean,
    revision: Int = 0,
): ColorScheme = rememberResolvedTheme(settings, dark, revision).scheme
