package asia.pieblock.app.platform

import asia.pieblock.core.model.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 设置 JSON 编解码的纯逻辑测试：默认值、往返、旧格式兼容与容错回退。
 *
 * 不启动 Compose / 窗口；不写真实用户目录（临时文件测试见 [SettingsStoreTest]）。
 */
class AppSettingsTest {
    @Test
    fun `defaults follow the design baseline`() {
        val settings = AppSettings.DEFAULT
        assertEquals(ThemePreference.System, settings.theme)
        assertEquals(MotionPreference.Expressive, settings.motion)
        assertEquals(ToolchainPaths.EMPTY, settings.toolchain)
        assertTrue(settings.recentProjects.isEmpty())
        assertEquals(WindowSettings.DEFAULT_WIDTH, settings.window.width)
        assertEquals(WindowSettings.DEFAULT_HEIGHT, settings.window.height)
        assertNull(settings.window.x)
        assertFalse(settings.suppressTemplateGuide)
    }

    @Test
    fun `json round trip preserves every field`() {
        val original = AppSettings(
            theme = ThemePreference.Dark,
            motion = MotionPreference.Standard,
            toolchain = ToolchainPaths(
                sdccPath = "/opt/sdcc",
                keilPath = "C:\\Keil",
                cliPath = "/usr/local/bin/pieblock-cli",
            ),
            recentProjects = listOf(
                RecentProject("/tmp/a.pieproj", asia.pieblock.core.model.ProjectKind.Infantry),
                RecentProject("/tmp/b.pieproj"),
            ),
            suppressTemplateGuide = true,
            suppressFlashGuide = true,
            window = WindowSettings(width = 1440f, height = 900f, x = 120f, y = 80f),
        )
        val decoded = AppSettings.fromJson(original.toJson())
        assertEquals(original, decoded)
    }

    @Test
    fun `theme and motion use the dart wire names`() {
        assertEquals("system", ThemePreference.System.wireName)
        assertEquals("light", ThemePreference.Light.wireName)
        assertEquals("dark", ThemePreference.Dark.wireName)
        assertEquals("expressive", MotionPreference.Expressive.wireName)
        assertEquals("standard", MotionPreference.Standard.wireName)

        // 未知/缺失值回退默认，不让手改坏的设置文件阻止启动。
        assertEquals(ThemePreference.System, ThemePreference.fromWire("neon"))
        assertEquals(ThemePreference.System, ThemePreference.fromWire(null))
        assertEquals(MotionPreference.Expressive, MotionPreference.fromWire("turbo"))
    }

    @Test
    fun `theme cycling matches flutter cycleTheme`() {
        assertEquals(ThemePreference.Light, ThemePreference.System.next)
        assertEquals(ThemePreference.Dark, ThemePreference.Light.next)
        assertEquals(ThemePreference.System, ThemePreference.Dark.next)
    }

    @Test
    fun `legacy recent entries as plain strings are accepted`() {
        val text = """
            {
              "theme": "light",
              "recent": [
                "/tmp/legacy.pieproj",
                {"path": "/tmp/new.pieproj", "kind": "engineer"}
              ]
            }
        """.trimIndent()
        val settings = AppSettings.fromText(text)
        assertNotNull(settings)
        assertEquals(ThemePreference.Light, settings.theme)
        assertEquals(2, settings.recentProjects.size)
        assertNull(settings.recentProjects[0].kind)
        assertEquals(
            asia.pieblock.core.model.ProjectKind.Engineer,
            settings.recentProjects[1].kind,
        )
    }

    @Test
    fun `legacy flat keil_path migrates into toolchain`() {
        val settings = AppSettings.fromText("""{"keil_path": "C:\\Keil_v5"}""")
        assertNotNull(settings)
        assertEquals("C:\\Keil_v5", settings.toolchain.keilPath)
        assertNull(settings.toolchain.sdccPath)
    }

    @Test
    fun `corrupt settings text falls back to null`() {
        assertNull(AppSettings.fromText("not json at all"))
        assertNull(AppSettings.fromText("[]"))
    }

    @Test
    fun `toolchain blank strings are normalized away`() {
        val json = JsonParser.parseObject(
            """{"toolchain": {"sdcc_path": "  ", "keil_path": " /opt/keil "}}""",
        )
        val settings = AppSettings.fromJson(json)
        assertNull(settings.toolchain.sdccPath)
        assertEquals("/opt/keil", settings.toolchain.keilPath)
    }

    @Test
    fun `window settings are clamped to a usable range`() {
        val json = JsonParser.parseObject("""{"window": {"width": 10, "height": 99999}}""")
        val window = WindowSettings.fromJson(json)
        assertEquals(WindowSettings.MIN_WIDTH, window.width)
        assertEquals(WindowSettings.MAX_HEIGHT, window.height)
        assertFalse(window.hasPosition)
    }

    @Test
    fun `settings text ends with a single newline`() {
        val text = AppSettings.DEFAULT.toText()
        assertTrue(text.endsWith("\n"))
        assertFalse(text.endsWith("\n\n"))
    }
}
