package asia.pieblock.app.shell

import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.platform.ThemePreference
import asia.pieblock.core.model.CURRENT_FORMAT_VERSION
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ProjectTemplates
import asia.pieblock.core.model.dartStringOrNull
import asia.pieblock.core.model.intOrNull
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * 控制器端到端文件 IO 测试：新建/打开/迁移/保存/防抖自动保存/设置持久化。
 *
 * 全部落在临时目录，不依赖窗口和文件对话框（对话框注入的是默认 [ProjectFileDialogs]，
 * 但测试不会触发它）；模板用仓库自带 `assets/templates/`。
 */
class AppControllerTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-controller-test")

    @AfterTest
    fun cleanup() {
        tempDirectory.toFile().deleteRecursively()
    }

    private fun repoRoot(): Path = ProjectTemplates.defaultRepoRoot()

    private fun fixture(name: String): Path = repoRoot().resolve("packages/pieblock_core/test/fixtures/$name")

    private fun settingsStore(): SettingsStore = SettingsStore(tempDirectory.resolve("settings.json"))

    private fun fileText(path: Path): String = Files.readString(path, Charsets.UTF_8)

    @Test
    fun `create project writes canonical format 23 file and adopts it`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("我的机器人") // 缺扩展名，应自动补 .pieproj
        assertTrue(controller.createProject(target, ProjectKind.Infantry))

        val file = tempDirectory.resolve("我的机器人.pieproj")
        assertTrue(Files.isRegularFile(file), "工程文件应已写盘")
        val text = fileText(file)
        assertTrue(text.endsWith("\n"), "保存文件以单个 LF 结尾")
        assertFalse(text.endsWith("\n\n"))
        val json = JsonParser.parseObject(text)
        assertEquals(CURRENT_FORMAT_VERSION, json.intOrNull("format_version"))
        assertEquals("infantry", json.dartStringOrNull("project_kind"))

        assertEquals(AppRoute.Wizard, controller.state.route)
        assertEquals(ProjectKind.Infantry, controller.state.projectKind)
        assertEquals(SaveStatus.Saved, controller.state.saveStatus)
        assertEquals(file.toAbsolutePath().normalize(), controller.state.path)
        val recent = controller.state.settings.recentProjects
        assertEquals(1, recent.size)
        assertEquals(file.toAbsolutePath().normalize().toString(), recent.first().path)
        assertEquals(ProjectKind.Infantry, recent.first().kind)
    }

    @Test
    fun `opening a legacy format project upgrades the file to format 23`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val legacy = tempDirectory.resolve("format17_infantry.pieproj")
        Files.copy(fixture("format17_infantry.pieproj"), legacy)
        assertEquals(17, JsonParser.parseObject(fileText(legacy)).intOrNull("format_version"))

        assertTrue(controller.openProject(legacy))
        val document = assertNotNull(controller.state.document)
        assertEquals(17, document.sourceFormatVersion)
        assertEquals(ProjectKind.Infantry, document.kind)
        assertEquals(AppRoute.Wizard, controller.state.route)

        // 首次打开应把文件升级重写为格式 23。
        val upgraded = JsonParser.parseObject(fileText(legacy))
        assertEquals(CURRENT_FORMAT_VERSION, upgraded.intOrNull("format_version"))
    }

    @Test
    fun `manual save writes the edited document`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("保存.pieproj")
        assertTrue(controller.createProject(target, ProjectKind.Debug))
        val before = fileText(target)
        val document = assertNotNull(controller.state.document)

        controller.updateConfig(document.config)
        controller.saveNow()
        val after = fileText(target)
        assertNotEquals(before, after, "更新 config 会刷新 updated_at，保存后文件应变化")
        assertEquals(CURRENT_FORMAT_VERSION, JsonParser.parseObject(after).intOrNull("format_version"))
        assertEquals(SaveStatus.Saved, controller.state.saveStatus)
    }

    @Test
    fun `autosave debounces edits and writes after the 500ms window`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("防抖.pieproj")
        assertTrue(controller.createProject(target, ProjectKind.Music))
        val before = fileText(target)
        val document = assertNotNull(controller.state.document)

        // 连续三次编辑：防抖窗口内只应最终落盘一次。
        repeat(3) { controller.updateConfig(document.config) }
        assertEquals(SaveStatus.Saving, controller.state.saveStatus)
        delay(1_000)
        assertEquals(SaveStatus.Saved, controller.state.saveStatus)
        assertNotEquals(before, fileText(target))
    }

    @Test
    fun `unsupported format version is rejected with an error dialog state`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val tooOld = tempDirectory.resolve("old.pieproj")
        Files.writeString(tooOld, """{"format_version": 16, "project_kind": "infantry"}""")

        assertFalse(controller.openProject(tooOld))
        val error = assertNotNull(controller.state.error)
        assertEquals("无法打开工程", error.title)
        assertTrue(error.message.contains("过旧") || error.message.contains("1.7"))
        assertFalse(controller.state.hasProject)
    }

    @Test
    fun `corrupt json is rejected without crashing`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val corrupt = tempDirectory.resolve("corrupt.pieproj")
        Files.writeString(corrupt, "not a json file")
        assertFalse(controller.openProject(corrupt))
        assertNotNull(controller.state.error)
        assertFalse(controller.state.hasProject)
    }

    @Test
    fun `create from template replaces the default config`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("模板.pieproj")
        assertTrue(controller.createProject(target, ProjectKind.Engineer, useTemplate = true))
        val templated = assertNotNull(controller.state.document)
        val plain = ProjectDocument.create(ProjectKind.Engineer)
        assertNotEquals(plain.config.toJson(), templated.config.toJson())
        assertEquals(ProjectKind.Engineer, templated.kind)
    }

    @Test
    fun `close project saves and returns to the workbench`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("关闭.pieproj")
        assertTrue(controller.createProject(target, ProjectKind.Infantry))
        assertTrue(controller.state.hasProject)

        controller.closeProject()
        delay(300)
        assertEquals(AppRoute.Home, controller.state.route)
        assertFalse(controller.state.hasProject)
        assertNull(controller.state.path)
        assertEquals(SaveStatus.Idle, controller.state.saveStatus)
    }

    @Test
    fun `settings changes are persisted to json`() = runBlocking {
        val store = settingsStore()
        val controller = AppController(this, settingsStore = store)
        controller.setTheme(ThemePreference.Dark)
        delay(500)
        val stored = assertNotNull(store.read())
        assertEquals(ThemePreference.Dark, stored.theme)
        assertEquals(AppSettings.DEFAULT.motion, stored.motion)
    }

    @Test
    fun `removing recent project only edits the settings list`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val target = tempDirectory.resolve("最近.pieproj")
        assertTrue(controller.createProject(target, ProjectKind.Debug))
        val entry = controller.state.settings.recentProjects.first()

        controller.removeRecent(entry)
        assertTrue(controller.state.settings.recentProjects.isEmpty())
        // 只移除记录，不删磁盘文件。
        assertTrue(Files.isRegularFile(target))
    }

    @Test
    fun `save as switches the current path and recent entry`() = runBlocking {
        val controller = AppController(this, settingsStore = settingsStore())
        val first = tempDirectory.resolve("first.pieproj")
        assertTrue(controller.createProject(first, ProjectKind.Infantry))
        val second = tempDirectory.resolve("second") // 缺后缀，应自动补

        assertTrue(controller.saveAs(second))
        val expected = tempDirectory.resolve("second.pieproj")
        assertEquals(expected.toAbsolutePath().normalize(), controller.state.path)
        assertTrue(Files.isRegularFile(expected))
        assertEquals(
            expected.toAbsolutePath().normalize().toString(),
            controller.state.settings.recentProjects.first().path,
        )
        assertTrue(Files.isRegularFile(first), "另存为不移动/删除原文件")
    }
}
