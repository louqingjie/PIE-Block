package asia.pieblock.app.platform

import asia.pieblock.ui.theme.DynamicSchemeStyle
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DynamicThemeTest {
    @Test
    fun settingsRoundTripKeepsDynamicColorFields() {
        val settings = AppSettings(
            colorSource = ColorSourcePreference.Wallpaper,
            colorStyle = DynamicSchemeStyle.TonalSpot,
            colorSeedArgb = 0xFF3366CC.toInt(),
            colorContrast = 0.4,
        )
        val parsed = assertNotNull(AppSettings.fromText(settings.toText()))
        assertEquals(ColorSourcePreference.Wallpaper, parsed.colorSource)
        assertEquals(DynamicSchemeStyle.TonalSpot, parsed.colorStyle)
        assertEquals(0xFF3366CC.toInt(), parsed.colorSeedArgb)
        assertEquals(0.4, parsed.colorContrast)
    }

    @Test
    fun oldSettingsWithoutDynamicFieldsUseBrandDefaults() {
        val parsed = assertNotNull(AppSettings.fromText("""{"theme":"light","motion":"standard"}""" + "\n"))
        assertEquals(ColorSourcePreference.Brand, parsed.colorSource)
        assertEquals(DynamicSchemeStyle.Expressive, parsed.colorStyle)
        assertEquals(BRAND_THEME_SEED_ARGB, parsed.colorSeedArgb)
        assertEquals(0.0, parsed.colorContrast)
    }

    @Test
    fun invalidSeedAndContrastFallBackSafely() {
        val parsed = assertNotNull(
            AppSettings.fromText(
                """{"color_seed":"not-a-color","color_contrast":9.0}""" + "\n",
            ),
        )
        assertEquals(BRAND_THEME_SEED_ARGB, parsed.colorSeedArgb)
        assertEquals(1.0, parsed.colorContrast)
    }

    @Test
    fun colorHexHelpersAcceptCommonForms() {
        assertEquals("#02ACC0", colorSeedToHex(0xFF02ACC0.toInt()))
        assertEquals(0xFF02ACC0.toInt(), parseColorSeed("#02ACC0"))
        assertEquals(0x8002ACC0.toInt(), parseColorSeed("#8002ACC0"))
        assertEquals(0xFF02ACC0.toInt(), parseColorSeed("0xFF02ACC0"))
        assertNull(parseColorSeed("xyz"))
        assertNull(parseColorSeed(""))
    }

    @Test
    fun wallpaperModeExtractsSeedFromRealImageFile() {
        val dir = Files.createTempDirectory("pieblock-theme-")
        val image = BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) for (x in 0 until 48) image.setRGB(x, y, 0xFF2B6CB0.toInt())
        val wallpaper = dir.resolve("wallpaper.png")
        ImageIO.write(image, "png", wallpaper.toFile())

        val env = FakeThemeEnvironment(wallpaper = wallpaper)
        val resolver = DynamicThemeResolver(env)
        val resolved = resolver.resolve(
            AppSettings(colorSource = ColorSourcePreference.Wallpaper),
            dark = false,
        )
        assertNotNull(resolved)
        assertEquals("桌面壁纸", resolved.seed.sourceLabel)
        assertEquals("wallpaper.png", resolved.seed.detail)
        assertTrue(resolved.seed.argb != 0)
        assertTrue(resolved.scheme.surface.alpha == 1f)
    }

    @Test
    fun wallpaperFailureFallsBackToAccentThenBrand() {
        val accent = 0xFF6750A4.toInt()
        val withAccent = DynamicThemeResolver(FakeThemeEnvironment(wallpaper = null, accent = accent))
            .resolve(AppSettings(colorSource = ColorSourcePreference.Wallpaper), dark = true)
        assertEquals(accent, withAccent.seed.argb)
        assertEquals("系统强调色", withAccent.seed.sourceLabel)
        assertEquals(true, withAccent.seed.detail?.contains("回退") == true)

        val brand = DynamicThemeResolver(FakeThemeEnvironment(wallpaper = null, accent = null))
            .resolve(AppSettings(colorSource = ColorSourcePreference.Wallpaper), dark = true)
        assertEquals(BRAND_THEME_SEED_ARGB, brand.seed.argb)
        assertEquals("品牌青蓝", brand.seed.sourceLabel)
        assertTrue(brand.seed.detail?.contains("回退品牌") == true)
    }

    @Test
    fun brandModeUsesBrandSeedButDoesNotUseCoralRole() {
        val resolved = DynamicThemeResolver(FakeThemeEnvironment()).resolve(
            AppSettings(colorSource = ColorSourcePreference.Brand),
            dark = false,
        )
        assertEquals(BRAND_THEME_SEED_ARGB, resolved.seed.argb)
        assertEquals("#02ACC0", resolved.seed.hex)
        // 品牌珊瑚不再作为 secondary/错误态；错误色由 MCU 角色保证可区分。
        assertTrue(resolved.scheme.secondary != resolved.scheme.error)
    }

    @Test
    fun systemAccentModeUsesAccentOrBrandFallback() {
        val accent = 0xFF2190A4.toInt()
        val matched = DynamicThemeResolver(FakeThemeEnvironment(accent = accent)).resolve(
            AppSettings(colorSource = ColorSourcePreference.SystemAccent),
            dark = false,
        )
        assertEquals(accent, matched.seed.argb)
        assertEquals("系统强调色", matched.seed.sourceLabel)

        val fallback = DynamicThemeResolver(FakeThemeEnvironment(accent = null)).resolve(
            AppSettings(colorSource = ColorSourcePreference.SystemAccent),
            dark = false,
        )
        assertEquals(BRAND_THEME_SEED_ARGB, fallback.seed.argb)
    }

    private class FakeThemeEnvironment(
        private val wallpaper: Path? = null,
        private val accent: Int? = null,
    ) : ThemeEnvironment {
        override fun wallpaperPath(): Path? = wallpaper
        override fun systemAccentArgb(): Int? = accent
        override fun signature(): String = "${wallpaper ?: "none"}|${accent ?: "none"}"
    }
}
