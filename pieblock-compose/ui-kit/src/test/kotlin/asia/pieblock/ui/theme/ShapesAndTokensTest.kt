@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package asia.pieblock.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShapesTest {
    @Test
    fun tenLevelCornerScaleMatchesMaterialSpec() {
        val expected = listOf(0.dp, 4.dp, 8.dp, 12.dp, 16.dp, 20.dp, 28.dp, 32.dp, 48.dp, 1000.dp)
        assertEquals(10, ShapeToken.entries.size)
        assertEquals(expected, ShapeToken.entries.map { it.corner })
        assertEquals(expected, AppCorner.levels)
    }

    @Test
    fun cornerScaleIsStrictlyMonotonic() {
        val corners = ShapeToken.entries.map { it.corner.value }
        corners.zipWithNext().forEach { (a, b) ->
            assertTrue(b > a, "圆角刻度必须严格递增：$a -> $b")
        }
    }

    @Test
    fun namedCornersMatchEnum() {
        assertEquals(ShapeToken.None.corner, AppCorner.None)
        assertEquals(ShapeToken.ExtraSmall.corner, AppCorner.Xs)
        assertEquals(ShapeToken.Small.corner, AppCorner.Sm)
        assertEquals(ShapeToken.Medium.corner, AppCorner.Md)
        assertEquals(ShapeToken.Large.corner, AppCorner.Lg)
        assertEquals(ShapeToken.LargeIncreased.corner, AppCorner.LgIncreased)
        assertEquals(ShapeToken.ExtraLarge.corner, AppCorner.Xl)
        assertEquals(ShapeToken.ExtraLargeIncreased.corner, AppCorner.XlIncreased)
        assertEquals(ShapeToken.ExtraExtraLarge.corner, AppCorner.Xxl)
        assertEquals(ShapeToken.Full.corner, AppCorner.Full)
    }

    @Test
    fun shapeTokensMapToComposeShapes() {
        assertEquals(RoundedCornerShape(0.dp), ShapeToken.None.toShape())
        assertEquals(RoundedCornerShape(8.dp), ShapeToken.Small.toShape())
        assertEquals(RoundedCornerShape(16.dp), ShapeToken.Large.toShape())
        assertEquals(CircleShape, ShapeToken.Full.toShape())
        assertEquals(RoundedCornerShape(8.dp), AppCorner.shapeOf(8.dp))
        assertEquals(CircleShape, AppCorner.shapeOf(1000.dp))
    }

    @Test
    fun materialShapesSlotsFollowCornerScale() {
        assertEquals(RoundedCornerShape(4.dp), AppShapes.extraSmall)
        assertEquals(RoundedCornerShape(8.dp), AppShapes.small)
        assertEquals(RoundedCornerShape(12.dp), AppShapes.medium)
        assertEquals(RoundedCornerShape(16.dp), AppShapes.large)
        assertEquals(RoundedCornerShape(20.dp), AppShapes.largeIncreased)
        assertEquals(RoundedCornerShape(28.dp), AppShapes.extraLarge)
        assertEquals(RoundedCornerShape(32.dp), AppShapes.extraLargeIncreased)
        assertEquals(RoundedCornerShape(48.dp), AppShapes.extraExtraLarge)
    }
}

class TokensTest {
    private val expectedSpacing = listOf(0.dp, 2.dp, 4.dp, 8.dp, 12.dp, 16.dp, 24.dp, 32.dp, 48.dp)

    @Test
    fun spacingScaleIsStrictlyIncreasing() {
        assertEquals(expectedSpacing, AppSpacing.scale)
        AppSpacing.scale.zipWithNext().forEach { (a, b) ->
            assertTrue(b > a, "间距刻度必须严格递增：$a -> $b")
        }
    }

    @Test
    fun spacingNamedValuesMatchScale() {
        assertEquals(AppSpacing.None, 0.dp)
        assertEquals(AppSpacing.Xxs, 2.dp)
        assertEquals(AppSpacing.Xs, 4.dp)
        assertEquals(AppSpacing.Sm, 8.dp)
        assertEquals(AppSpacing.Md, 12.dp)
        assertEquals(AppSpacing.Lg, 16.dp)
        assertEquals(AppSpacing.Xl, 24.dp)
        assertEquals(AppSpacing.Xxl, 32.dp)
        assertEquals(AppSpacing.Xxxl, 48.dp)
    }

    @Test
    fun buttonMetricsFollowExpressiveSmallSpec() {
        assertEquals(40.dp, AppButtonMetrics.Height)
        assertEquals(20.dp, AppButtonMetrics.IconSize)
        assertEquals(16.dp, AppButtonMetrics.HorizontalPadding)
        assertEquals(8.dp, AppButtonMetrics.IconLabelGap)
        assertEquals(8.dp, AppButtonMetrics.PressedCorner)
        assertEquals(20.dp, AppButtonMetrics.RestCorner)
        assertEquals(64.dp, AppButtonMetrics.MinWidth)
        assertTrue(AppButtonMetrics.PressedScale < 1f)
    }

    @Test
    fun elevationScaleIncreases() {
        assertEquals(0.dp, AppElevation.Flat)
        assertTrue(AppElevation.Hover > AppElevation.Flat)
        assertTrue(AppElevation.Lift > AppElevation.Hover)
        assertTrue(AppElevation.Overlay > AppElevation.Flat)
    }

    @Test
    fun typographyProvidesAllBaseAndEmphasizedStyles() {
        val typography = pieBlockTypography()
        val baseStyles = listOf(
            typography.displayLarge, typography.displayMedium, typography.displaySmall,
            typography.headlineLarge, typography.headlineMedium, typography.headlineSmall,
            typography.titleLarge, typography.titleMedium, typography.titleSmall,
            typography.bodyLarge, typography.bodyMedium, typography.bodySmall,
            typography.labelLarge, typography.labelMedium, typography.labelSmall,
        )
        val emphasizedStyles = listOf(
            typography.displayLargeEmphasized, typography.displayMediumEmphasized,
            typography.displaySmallEmphasized, typography.headlineLargeEmphasized,
            typography.headlineMediumEmphasized, typography.headlineSmallEmphasized,
            typography.titleLargeEmphasized, typography.titleMediumEmphasized,
            typography.titleSmallEmphasized, typography.bodyLargeEmphasized,
            typography.bodyMediumEmphasized, typography.bodySmallEmphasized,
            typography.labelLargeEmphasized, typography.labelMediumEmphasized,
            typography.labelSmallEmphasized,
        )
        baseStyles.forEach { assertTrue(it.fontSize.value > 0f, "基础字级必须有字号") }
        emphasizedStyles.forEach { assertTrue(it.fontSize.value > 0f, "emphasized 字级必须有字号") }
    }

    @Test
    fun typographyUsesSystemDefaultFontForCjkFallback() {
        assertEquals(FontFamily.Default, pieBlockTypography().bodyMedium.fontFamily)
        assertTrue("Noto Sans CJK SC" in CjkFontFallbacks)
        assertTrue(CjkFontFallbacks.size >= 3)
    }

    @Test
    fun monoFontAndCodeStyle() {
        assertEquals(FontFamily.Monospace, MonoFontFamily)
        val style = codeTextStyle()
        assertEquals(FontFamily.Monospace, style.fontFamily)
        assertEquals(12.5.sp, style.fontSize)
        assertEquals(19.sp, style.lineHeight)
        assertEquals(11.sp, codeTextStyle(fontSize = 11.sp).fontSize)
    }

    @Test
    fun staggerDelayIsLinearAndClamped() {
        assertEquals(0L, staggerDelayMillis(0))
        assertEquals(0L, staggerDelayMillis(-2))
        assertEquals(45L, staggerDelayMillis(1))
        assertEquals(135L, staggerDelayMillis(3))
        assertEquals(90L, staggerDelayMillis(3, stepMillis = 30L))
    }
}
