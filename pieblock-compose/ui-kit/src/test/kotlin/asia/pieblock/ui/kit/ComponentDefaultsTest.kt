package asia.pieblock.ui.kit

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.pieBlockDarkColorScheme
import asia.pieblock.ui.theme.pieBlockLightColorScheme
import asia.pieblock.ui.theme.statusToneColors
import asia.pieblock.ui.theme.SurfaceLevel
import asia.pieblock.ui.theme.StatusTone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComponentDefaultsTest {
    private val light = pieBlockLightColorScheme()
    private val dark = pieBlockDarkColorScheme()

    @Test
    fun filledButtonUsesPrimaryRole() {
        val colors = expressiveButtonColors(ExpressiveButtonVariant.Filled, light)
        assertEquals(light.primary, colors.containerColor)
        assertEquals(light.onPrimary, colors.contentColor)
        assertNull(colors.borderColor)
    }

    @Test
    fun tonalButtonUsesSecondaryContainerRole() {
        val colors = expressiveButtonColors(ExpressiveButtonVariant.Tonal, dark)
        assertEquals(dark.secondaryContainer, colors.containerColor)
        assertEquals(dark.onSecondaryContainer, colors.contentColor)
    }

    @Test
    fun outlinedButtonHasOutlineBorderAndTransparentContainer() {
        val colors = expressiveButtonColors(ExpressiveButtonVariant.Outlined, light)
        assertEquals(Color.Transparent, colors.containerColor)
        assertEquals(light.onSurfaceVariant, colors.contentColor)
        assertEquals(light.outlineVariant, colors.borderColor)
    }

    @Test
    fun textButtonFloatsOnHover() {
        val colors = expressiveButtonColors(ExpressiveButtonVariant.Text, dark)
        assertEquals(Color.Transparent, colors.containerColor)
        assertEquals(dark.surfaceContainerHigh, colors.hoverContainerColor)
    }

    @Test
    fun cardVariantsMapToSurfaceAndCorner() {
        assertEquals(SurfaceLevel.Card, ExpressiveCardVariant.Dense.surface)
        assertEquals(light.surfaceContainer, expressiveCardColor(ExpressiveCardVariant.Dense, light))
        assertEquals(SurfaceLevel.Block, ExpressiveCardVariant.Block.surface)
        assertEquals(dark.surfaceContainerHigh, expressiveCardColor(ExpressiveCardVariant.Block, dark))
        assertEquals(RoundedCornerShape(16.dp), expressiveCardShape(ExpressiveCardVariant.Dense))
        assertEquals(RoundedCornerShape(28.dp), expressiveCardShape(ExpressiveCardVariant.Hero))
        assertEquals(RoundedCornerShape(12.dp), expressiveCardShape(ExpressiveCardVariant.Block))
    }

    @Test
    fun cardContentPaddingFollowsVariant() {
        assertEquals(PaddingValues(20.dp), expressiveCardContentPadding(ExpressiveCardVariant.Dense))
        assertEquals(PaddingValues(24.dp), expressiveCardContentPadding(ExpressiveCardVariant.Hero))
        assertEquals(PaddingValues(16.dp), expressiveCardContentPadding(ExpressiveCardVariant.Block))
    }

    @Test
    fun buildStatusMapsToToneAndLabel() {
        assertEquals(StatusTone.Neutral, buildStatusTone(BuildStatus.Idle))
        assertEquals(StatusTone.Info, buildStatusTone(BuildStatus.Running))
        assertEquals(StatusTone.Success, buildStatusTone(BuildStatus.Success))
        assertEquals(StatusTone.Error, buildStatusTone(BuildStatus.Failed))
        assertEquals("尚未构建", buildStatusLabel(BuildStatus.Idle))
        assertEquals("正在构建", buildStatusLabel(BuildStatus.Running))
        assertEquals("构建完成", buildStatusLabel(BuildStatus.Success))
        assertEquals("构建失败", buildStatusLabel(BuildStatus.Failed))
    }

    @Test
    fun buildLogColorsFollowSemanticRoles() {
        assertEquals(light.onSurfaceVariant, buildLogColor(BuildLogTone.Output, light))
        assertEquals(light.primary, buildLogColor(BuildLogTone.Info, light))
        assertEquals(light.error, buildLogColor(BuildLogTone.Error, light))
        assertEquals(
            statusToneColors(StatusTone.Success, light).content,
            buildLogColor(BuildLogTone.Success, light),
        )
        assertEquals(
            statusToneColors(StatusTone.Warning, dark).content,
            buildLogColor(BuildLogTone.Warning, dark),
        )
    }
}
