package asia.pieblock.app.platform

import androidx.compose.material3.ColorScheme
import asia.pieblock.ui.theme.DynamicSchemeStyle
import asia.pieblock.ui.theme.extractSeedArgb
import asia.pieblock.ui.theme.materialDynamicColorScheme
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一次动态配色的种子来源与解析结果（设置页用来展示「当前从哪取色」）。 */
data class ThemeSeed(
    val argb: Int,
    val sourceLabel: String,
    val detail: String? = null,
) {
    /** `#RRGGBB` 形式，便于设置页/日志展示。 */
    val hex: String
        get() = colorSeedToHex(argb)
}

/** 解析完成的动态色板。 */
data class ResolvedDynamicTheme(
    val seed: ThemeSeed,
    val scheme: ColorScheme,
)

/**
 * 桌面主题环境抽象（可注入用于测试）。
 *
 * Material You 在 Android 由系统直接把壁纸算成 `system_accent*` 调色板；
 * 桌面端没有这个系统 API，因此这里自己做「壁纸路径 → 图像字节 → MCU 取种」。
 */
interface ThemeEnvironment {
    /** 当前桌面壁纸文件；取不到返回 `null`。 */
    fun wallpaperPath(): Path?

    /** 操作系统强调色（ARGB）；取不到返回 `null`。 */
    fun systemAccentArgb(): Int?

    /** 壁纸/强调色的轻量签名，用于轮询检测变化。 */
    fun signature(): String
}

/**
 * 动态配色解析器：品牌 / 壁纸 / 系统色 / 自选四种来源，统一生成 M3 色板。
 *
 * 壁纸模式取色失败时依次回退：系统强调色 → 品牌青蓝；任何模式下都保证返回
 * 一个可用色板，不会把主题留在半初始化状态。
 */
class DynamicThemeResolver(
    private val env: ThemeEnvironment = DesktopThemeEnvironment,
) {
    private var cachedWallpaperSignature: String? = null
    private var cachedWallpaperSeed: Int? = null

    /**
     * 解析当前设置对应的色板。该函数可能读壁纸文件/执行系统命令，调用方应在
     * IO 线程执行（[rememberResolvedTheme] 已处理）。
     */
    fun resolve(settings: AppSettings, dark: Boolean): ResolvedDynamicTheme {
        val seed = resolveSeed(settings)
        val scheme = materialDynamicColorScheme(
            seedArgb = seed.argb,
            dark = dark,
            style = settings.colorStyle,
            contrastLevel = settings.colorContrast,
        )
        return ResolvedDynamicTheme(seed, scheme)
    }

    /** 解析种子本身（设置页展示当前取色来源时用）。 */
    fun resolveSeed(settings: AppSettings): ThemeSeed = when (settings.colorSource) {
        ColorSourcePreference.Brand -> ThemeSeed(
            argb = BRAND_THEME_SEED_ARGB,
            sourceLabel = "品牌青蓝",
            detail = "用于生成整套 M3 色板；珊瑚仅保留在品牌插画",
        )
        ColorSourcePreference.Seed -> ThemeSeed(
            argb = settings.colorSeedArgb,
            sourceLabel = "自选颜色",
            detail = colorSeedToHex(settings.colorSeedArgb),
        )
        ColorSourcePreference.SystemAccent -> {
            val accent = env.systemAccentArgb()
            if (accent != null) {
                ThemeSeed(accent, "系统强调色", colorSeedToHex(accent))
            } else {
                ThemeSeed(BRAND_THEME_SEED_ARGB, "品牌青蓝", "系统强调色不可用，已回退品牌")
            }
        }
        ColorSourcePreference.Wallpaper -> {
            val path = env.wallpaperPath()
            val wallpaperSeed = path?.let { loadWallpaperSeed(it) }
            if (wallpaperSeed != null) {
                ThemeSeed(wallpaperSeed, "桌面壁纸", path!!.fileName.toString())
            } else {
                val accent = env.systemAccentArgb()
                if (accent != null) {
                    ThemeSeed(accent, "系统强调色", "壁纸不可读，已回退系统强调色")
                } else {
                    ThemeSeed(BRAND_THEME_SEED_ARGB, "品牌青蓝", "壁纸与系统强调色都不可用，已回退品牌")
                }
            }
        }
    }

    /** 壁纸/系统设置是否变化（用于设置页轮询刷新）。 */
    fun signature(): String = env.signature()

    private fun loadWallpaperSeed(path: Path): Int? {
        return try {
            val signature = "$path:${Files.getLastModifiedTime(path).toMillis()}:${Files.size(path)}"
            if (signature == cachedWallpaperSignature) return cachedWallpaperSeed
            val seed = extractSeedArgb(Files.readAllBytes(path))
            cachedWallpaperSignature = signature
            cachedWallpaperSeed = seed
            seed
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * 桌面端系统集成（Windows / Linux / macOS，全部 best-effort，失败返回 null）。
 *
 * 用系统命令而不是额外原生依赖：这些信息本来就是低频读取，命令开销可忽略；
 * 也避免把平台相关的 JNA 绑定塞进主题层。
 */
object DesktopThemeEnvironment : ThemeEnvironment {
    override fun wallpaperPath(): Path? {
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("win") -> windowsWallpaperPath()
            os.contains("mac") -> macWallpaperPath()
            else -> linuxWallpaperPath()
        }
    }

    override fun systemAccentArgb(): Int? {
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("win") -> windowsAccentArgb()
            os.contains("mac") -> macAccentArgb()
            else -> linuxAccentArgb()
        }
    }

    override fun signature(): String {
        val wallpaper = runCatching {
            wallpaperPath()?.let {
                "$it:${Files.getLastModifiedTime(it).toMillis()}:${Files.size(it)}"
            }
        }.getOrNull()
        val accent = runCatching { systemAccentArgb() }.getOrNull()
        return "${wallpaper ?: "no-wallpaper"}|${accent ?: "no-accent"}"
    }

    // ------------------------------------------------------------------
    // Windows
    // ------------------------------------------------------------------

    private fun windowsWallpaperPath(): Path? {
        val key = "HKCU\\Control Panel\\Desktop"
        val output = runCapture("reg", "query", key, "/v", "WallPaper")
        val raw = output
            ?.lineSequence()
            ?.mapNotNull { line ->
                val trimmed = line.trim()
                val marker = "REG_SZ"
                val index = trimmed.indexOf(marker)
                if (index < 0) null else trimmed.substring(index + marker.length).trim()
            }
            ?.firstOrNull { it.isNotBlank() }
        val path = raw?.let { runCatching { Path.of(it) }.getOrNull() }
        if (path != null && Files.isRegularFile(path)) return path

        // 幻灯片模式：Windows 把当前帧缓存在 TranscodedWallpaper。
        val appData = System.getenv("APPDATA") ?: return null
        val transcoded = Path.of(appData, "Microsoft", "Windows", "Themes", "TranscodedWallpaper")
        return transcoded.takeIf { Files.isRegularFile(it) }
    }

    private fun windowsAccentArgb(): Int? {
        val output = runCapture(
            "reg", "query", "HKCU\\Software\\Microsoft\\Windows\\DWM", "/v", "AccentColor",
        ) ?: return null
        val raw = output.lineSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                val marker = "REG_DWORD"
                val index = trimmed.indexOf(marker)
                if (index < 0) null else trimmed.substring(index + marker.length).trim()
            }
            .firstOrNull { it.startsWith("0x") }
            ?: return null
        val abgr = raw.removePrefix("0x").toLongOrNull(16)?.toInt() ?: return null
        // DWM 存的是 AABBGGRR，转成 AARRGGBB。
        val a = (abgr ushr 24) and 0xFF
        val b = (abgr ushr 16) and 0xFF
        val g = (abgr ushr 8) and 0xFF
        val r = abgr and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    // ------------------------------------------------------------------
    // Linux
    // ------------------------------------------------------------------

    private fun linuxWallpaperPath(): Path? {
        // GNOME：优先深色壁纸，再浅色壁纸（把 file:// URI 转成路径）。
        for (gsettingsKey in listOf(
            "picture-uri-dark",
            "picture-uri",
        )) {
            val raw = runCapture("gsettings", "get", "org.gnome.desktop.background", gsettingsKey)
                ?.trim()?.removeSurrounding("'")?.removeSurrounding("\"")
            val path = raw?.let(::pathFromUriOrRaw)
            if (path != null && Files.isRegularFile(path)) return path
        }

        // KDE Plasma 6 / 5：kwinrc 的壁纸路径。
        for (tool in listOf("kreadconfig6", "kreadconfig5")) {
            val raw = runCapture(tool, "--file", "kwinrc", "--group", "Wallpaper", "--key", "Image")
            val path = raw?.trim()?.removeSurrounding("'")?.removeSurrounding("\"")
                ?.let(::pathFromUriOrRaw)
            if (path != null && Files.isRegularFile(path)) return path
        }

        // 兜底：plasma-appletsrc 里第一个 Image= 值。
        val home = System.getenv("HOME") ?: return null
        val plasma = Path.of(home, ".config", "plasma-org.kde.plasma.desktop-appletsrc")
        if (Files.isRegularFile(plasma)) {
            runCatching {
                Files.readAllLines(plasma)
                    .firstOrNull { it.startsWith("Image=") }
                    ?.substringAfter("Image=")
                    ?.let(::pathFromUriOrRaw)
                    ?.takeIf { Files.isRegularFile(it) }
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun linuxAccentArgb(): Int? {
        // GNOME 48+ 的系统强调色名。
        val gnome = runCapture("gsettings", "get", "org.gnome.desktop.interface", "accent-color")
            ?.trim()?.removeSurrounding("'")?.removeSurrounding("\"")
        gnome?.let { name ->
            val mapped = when (name.lowercase()) {
                "blue" -> 0xFF3584E4.toInt()
                "teal" -> 0xFF2190A4.toInt()
                "green" -> 0xFF33D17A.toInt()
                "yellow" -> 0xFFF5C211.toInt()
                "orange" -> 0xFFFF7800.toInt()
                "red" -> 0xFFE01B24.toInt()
                "pink" -> 0xFFE8417A.toInt()
                "purple" -> 0xFF9141AC.toInt()
                "slate" -> 0xFF6F8396.toInt()
                else -> null
            }
            if (mapped != null) return mapped
        }

        // KDE：kdeglobals 的 AccentColor=R,G,B。
        for (tool in listOf("kreadconfig6", "kreadconfig5")) {
            val raw = runCapture(tool, "--file", "kdeglobals", "--group", "General", "--key", "AccentColor")
                ?.trim()
            val parts = raw?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            if (parts != null && parts.size >= 3 &&
                parts.take(3).all { it in 0..255 }
            ) {
                return (0xFF shl 24) or (parts[0] shl 16) or (parts[1] shl 8) or parts[2]
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // macOS（目标平台暂不含，保留 best-effort）
    // ------------------------------------------------------------------

    private fun macWallpaperPath(): Path? {
        // 新系统把壁纸存成动态桌面数据库，命令行没有稳定 API；不做侵入式读取。
        return null
    }

    private fun macAccentArgb(): Int? {
        val raw = runCapture("defaults", "read", "-g", "AppleAccentColor")?.trim() ?: return null
        return when (raw.toIntOrNull()) {
            0 -> 0xFF007AFF.toInt()
            1 -> 0xFF5856D6.toInt()
            -1 -> 0xFF007AFF.toInt()
            else -> null
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun pathFromUriOrRaw(raw: String): Path? = runCatching {
        val value = raw.trim()
        if (value.startsWith("file://")) {
            Path.of(java.net.URI(value))
        } else {
            Path.of(value)
        }
    }.getOrNull()

    private fun runCapture(vararg command: String): String? = try {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            null
        } else {
            process.inputStream.bufferedReader().use { it.readText() }.trim().ifEmpty { null }
        }
    } catch (_: Exception) {
        null
    }
}

/** 把解析放到 IO 线程；UI 层用 [asia.pieblock.app.platform.rememberResolvedTheme] 即可。 */
suspend fun resolveDynamicThemeOffThread(
    resolver: DynamicThemeResolver,
    settings: AppSettings,
    dark: Boolean,
): ResolvedDynamicTheme? = runCatching {
    withContext(Dispatchers.IO) { resolver.resolve(settings, dark) }
}.getOrNull()
