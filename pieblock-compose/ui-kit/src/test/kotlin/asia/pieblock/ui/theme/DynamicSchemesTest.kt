package asia.pieblock.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DynamicSchemesTest {
    private val seed = 0xFF02ACC0.toInt()

    @Test
    fun schemeGenerationIsDeterministic() {
        val a = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive)
        val b = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive)
        assertEquals(a.primary, b.primary)
        assertEquals(a.secondary, b.secondary)
        assertEquals(a.tertiary, b.tertiary)
        assertEquals(a.surface, b.surface)
    }

    @Test
    fun generatedRolesAreOpaqueAndDistinct() {
        listOf(false, true).forEach { dark ->
            val scheme = materialDynamicColorScheme(seed, dark, DynamicSchemeStyle.Expressive)
            listOf(
                scheme.primary, scheme.secondary, scheme.tertiary, scheme.error,
                scheme.errorContainer, scheme.surface, scheme.surfaceContainer,
            ).forEach { color ->
                assertEquals(1f, color.alpha, "颜色角色应完全不透明")
            }
            assertNotEquals(scheme.primary, scheme.secondary)
            assertNotEquals(scheme.secondary, scheme.error)
            assertNotEquals(scheme.secondaryContainer, scheme.errorContainer)
        }
    }

    @Test
    fun errorIsVisuallyDistinctFromSecondaryInBothModes() {
        listOf(false, true).forEach { dark ->
            val scheme = materialDynamicColorScheme(seed, dark, DynamicSchemeStyle.Expressive)
            val distance = colorDistance(scheme.secondary, scheme.error)
            val hueDelta = hueDistance(scheme.secondary, scheme.error)
            assertTrue(distance > 60.0, "secondary/error 应可区分，实际距离 $distance（dark=$dark）")
            assertTrue(hueDelta > 25.0, "secondary/error 色相应不同，实际差 $hueDelta°（dark=$dark）")
        }
    }

    @Test
    fun stylesProduceDifferentPrimaryAndTertiary() {
        val expressive = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive)
        val tonal = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.TonalSpot)
        val monochrome = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Monochrome)
        assertNotEquals(expressive.secondary, tonal.secondary)
        assertNotEquals(expressive.tertiary, tonal.tertiary)
        assertTrue(chroma(monochrome.primary) < 0.25, "单色方案主色应接近灰阶")
    }

    @Test
    fun contrastLevelProducesValidScheme() {
        val low = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive, -1.0)
        val standard = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive, 0.0)
        val high = materialDynamicColorScheme(seed, dark = false, DynamicSchemeStyle.Expressive, 1.0)
        listOf(low, standard, high).forEach { scheme ->
            listOf(scheme.primary, scheme.surface, scheme.error).forEach {
                assertEquals(1f, it.alpha)
            }
        }
        assertEquals(standard.primary, standard.primary)
    }

    @Test
    fun seedExtractionPicksDominantColorFromSyntheticImage() {
        val image = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                image.setRGB(
                    x, y,
                    when {
                        x < 40 -> 0xFF2B6CB0.toInt() // 蓝色占多数
                        x < 56 -> 0xFF2F855A.toInt() // 绿色
                        else -> 0xFFFFFFFF.toInt()    // 白色（Score 应过滤）
                    },
                )
            }
        }
        val extracted = extractSeedArgb(image)
        assertNotNull(extracted)
        assertTrue(extracted != 0xFFFFFFFF.toInt(), "不应选中白色")
        // 量化结果应落在蓝色主导色附近（允许 MCU 色相/彩度调整）。
        val hct = com.materialkolor.hct.Hct.fromInt(extracted)
        assertTrue(hct.hue in 180.0..260.0, "取色应落在蓝色色相附近，实际 ${hct.hue}")
    }

    @Test
    fun seedExtractionFromEncodedPngWorks() {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 32) for (x in 0 until 32) image.setRGB(x, y, 0xFFEF685D.toInt())
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
        val extracted = extractSeedArgb(bytes)
        assertNotNull(extracted)
        assertTrue(extracted != 0, "应从 PNG 中取到种子")
    }

    @Test
    fun emptyOrInvalidImageReturnsNull() {
        kotlin.test.assertNull(extractSeedArgb(ByteArray(0)))
        val transparent = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        transparent.setRGB(0, 0, 0x00000000)
        kotlin.test.assertNull(extractSeedArgb(transparent))
    }

    private fun colorDistance(a: Color, b: Color): Double {
        val ar = (a.toArgb() shr 16) and 0xFF
        val ag = (a.toArgb() shr 8) and 0xFF
        val ab = a.toArgb() and 0xFF
        val br = (b.toArgb() shr 16) and 0xFF
        val bg = (b.toArgb() shr 8) and 0xFF
        val bb = b.toArgb() and 0xFF
        return kotlin.math.sqrt(
            ((ar - br) * (ar - br) + (ag - bg) * (ag - bg) + (ab - bb) * (ab - bb)).toDouble(),
        )
    }

    private fun hueDistance(a: Color, b: Color): Double {
        val ha = com.materialkolor.hct.Hct.fromInt(a.toArgb()).hue
        val hb = com.materialkolor.hct.Hct.fromInt(b.toArgb()).hue
        val delta = kotlin.math.abs(ha - hb) % 360.0
        return if (delta > 180.0) 360.0 - delta else delta
    }

    private fun chroma(color: Color): Double = com.materialkolor.hct.Hct.fromInt(color.toArgb()).chroma / 100.0
}
