package asia.pieblock.ui.kit

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WpieLogoTest {
    @Test
    fun wordmarkAssetsLoadForBothThemes() {
        val light = WpieBrandAssets.wordmark(dark = false)
        val dark = WpieBrandAssets.wordmark(dark = true)
        assertNotNull(light, "浅色词标资源应可解码")
        assertNotNull(dark, "深色词标资源应可解码")
        assertTrue(light.width > 0 && light.height > 0)
        assertTrue(dark.width > 0 && dark.height > 0)
        // 官方资源为 500×192，宽高比约 2.6；两套裁切一致。
        assertTrue(light.width.toFloat() / light.height > 2.4f)
        assertTrue(dark.width.toFloat() / dark.height > 2.4f)
    }
}
