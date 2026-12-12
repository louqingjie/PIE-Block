package asia.pieblock.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrandAndSchemeTest {
    private val light: ColorScheme = pieBlockLightColorScheme()
    private val dark: ColorScheme = pieBlockDarkColorScheme()

    /** 需要保证可读的前景/背景角色对（名字 -> 取色）。 */
    private val accessibleRolePairs: List<Pair<String, ColorScheme.() -> Pair<Color, Color>>> = listOf(
        "onPrimary / primary" to { onPrimary to primary },
        "onPrimaryContainer / primaryContainer" to { onPrimaryContainer to primaryContainer },
        "onSecondary / secondary" to { onSecondary to secondary },
        "onSecondaryContainer / secondaryContainer" to { onSecondaryContainer to secondaryContainer },
        "onTertiary / tertiary" to { onTertiary to tertiary },
        "onTertiaryContainer / tertiaryContainer" to { onTertiaryContainer to tertiaryContainer },
        "onError / error" to { onError to error },
        "onErrorContainer / errorContainer" to { onErrorContainer to errorContainer },
        "onBackground / background" to { onBackground to background },
        "onSurface / surface" to { onSurface to surface },
        "onSurfaceVariant / surfaceVariant" to { onSurfaceVariant to surfaceVariant },
        "inverseOnSurface / inverseSurface" to { inverseOnSurface to inverseSurface },
        "onPrimaryFixed / primaryFixed" to { onPrimaryFixed to primaryFixed },
        "onSecondaryFixed / secondaryFixed" to { onSecondaryFixed to secondaryFixed },
        "onTertiaryFixed / tertiaryFixed" to { onTertiaryFixed to tertiaryFixed },
        "onPrimaryFixedVariant / primaryFixedVariant" to { onPrimaryFixedVariant to primaryFixed },
    )

    @Test
    fun brandColorsMatchSpec() {
        assertEquals(Color(0xFF02ACC0), BrandColors.Cyan)
        assertEquals(Color(0xFFEF685D), BrandColors.Coral)
        assertEquals(Color(0xFF00696F), BrandColors.CyanDeep)
        assertEquals(Color(0xFF4DD8E3), BrandColors.CyanBright)
        assertEquals(Color(0xFF00363D), BrandColors.OnCyan)
        assertEquals(Color(0xFF3D0B08), BrandColors.OnCoral)
    }

    @Test
    fun lightSchemeRolesAreAccessible() {
        accessibleRolePairs.forEach { (name, pair) ->
            val (foreground, background) = light.pair()
            val ratio = wcagContrast(foreground, background)
            assertTrue(ratio >= 4.5f, "浅色主题 $name 对比度不足：$ratio")
        }
    }

    @Test
    fun darkSchemeRolesAreAccessible() {
        accessibleRolePairs.forEach { (name, pair) ->
            val (foreground, background) = dark.pair()
            val ratio = wcagContrast(foreground, background)
            assertTrue(ratio >= 4.5f, "深色主题 $name 对比度不足：$ratio")
        }
    }

    @Test
    fun brandColorDrivesPrimaryAndSecondary() {
        // primary 是青蓝派生（浅色深档 / 深色亮档），secondary 是珊瑚派生。
        assertEquals(BrandColors.CyanBright, dark.primary)
        assertEquals(Color(0xFF00696F), light.primary)
        assertEquals(Color(0xFF9C4237), light.secondary)
        assertEquals(Color(0xFFFFB4A8), dark.secondary)
        // 品牌色本身不进主题角色，避免动态取色把主色旋转掉。
        assertFalse(light.primary == BrandColors.Cyan)
        assertFalse(dark.primary == BrandColors.Cyan)
    }

    @Test
    fun surfaceContainerRolesAreComplete() {
        val lightContainers = listOf(
            light.surfaceContainerLowest, light.surfaceContainerLow, light.surfaceContainer,
            light.surfaceContainerHigh, light.surfaceContainerHighest,
        )
        assertEquals(5, lightContainers.distinct().size, "浅色 5 级 surface 容器应互不相同")
        lightContainers.forEach { assertEquals(1f, it.alpha) }
        assertEquals(1f, light.surfaceDim.alpha)
        assertEquals(1f, light.surfaceBright.alpha)
        assertEquals(light.primary, light.surfaceTint)
        assertEquals(1f, dark.surfaceDim.alpha)
        assertEquals(1f, dark.surfaceBright.alpha)
        assertEquals(dark.primary, dark.surfaceTint)
    }

    @Test
    fun lightSurfaceHierarchyDarkensTowardInset() {
        val levels = listOf(SurfaceLevel.Page, SurfaceLevel.Card, SurfaceLevel.Block, SurfaceLevel.Inset)
            .map { it.colorOf(light).luminance() }
        // 浅色主题：page 最亮，越往里（card→block→inset）越深。
        assertTrue(levels[0] > levels[1], "page 应比 card 亮")
        assertTrue(levels[1] > levels[2], "card 应比 block 亮")
        assertTrue(levels[2] > levels[3], "block 应比 inset 亮")
    }

    @Test
    fun darkSurfaceHierarchyBrightensTowardInset() {
        val levels = listOf(SurfaceLevel.Page, SurfaceLevel.Card, SurfaceLevel.Block, SurfaceLevel.Inset)
            .map { it.colorOf(dark).luminance() }
        // 深色主题：page 最暗，越往里越亮。
        assertTrue(levels[0] < levels[1], "page 应比 card 暗")
        assertTrue(levels[1] < levels[2], "card 应比 block 暗")
        assertTrue(levels[2] < levels[3], "block 应比 inset 暗")
    }

    @Test
    fun surfaceLevelNextAdvancesTowardInset() {
        assertEquals(SurfaceLevel.Card, SurfaceLevel.Page.next)
        assertEquals(SurfaceLevel.Block, SurfaceLevel.Card.next)
        assertEquals(SurfaceLevel.Inset, SurfaceLevel.Block.next)
        assertEquals(SurfaceLevel.Inset, SurfaceLevel.Inset.next)
    }

    @Test
    fun darkSchemeDetection() {
        assertFalse(light.isDarkScheme())
        assertTrue(dark.isDarkScheme())
    }

    @Test
    fun statusToneColorsAreAccessible() {
        listOf(light, dark).forEach { scheme ->
            StatusTone.entries.forEach { tone ->
                val colors = statusToneColors(tone, scheme)
                // 徽章文字（onContainer）落在容器上，需要常规字号 4.5:1。
                assertTrue(
                    wcagContrast(colors.onContainer, colors.container) >= 4.5f,
                    "状态色 $tone 的 onContainer 对比度不足",
                )
                // 裸内容色用于图标 / 稀薄强调，按大号文本 3:1 校验。
                assertTrue(
                    wcagContrast(colors.content, scheme.surfaceContainerHigh) >= 3f,
                    "状态色 $tone 的 content 在卡片上不可读",
                )
            }
        }
    }

    @Test
    fun successAndWarningTonesDifferByTheme() {
        val successLight = statusToneColors(StatusTone.Success, light)
        val successDark = statusToneColors(StatusTone.Success, dark)
        assertFalse(successLight == successDark, "成功态应区分深浅色")
        assertTrue(successDark.container.luminance() < successLight.container.luminance())
        val warningLight = statusToneColors(StatusTone.Warning, light)
        val warningDark = statusToneColors(StatusTone.Warning, dark)
        assertFalse(warningLight == warningDark)
    }

    @Test
    fun infoAndErrorTonesFollowSchemeRoles() {
        val info = statusToneColors(StatusTone.Info, light)
        assertEquals(light.primary, info.content)
        assertEquals(light.primaryContainer, info.container)
        assertEquals(light.onPrimaryContainer, info.onContainer)
        val error = statusToneColors(StatusTone.Error, dark)
        assertEquals(dark.error, error.content)
        assertEquals(dark.errorContainer, error.container)
        assertEquals(dark.onErrorContainer, error.onContainer)
    }
}
