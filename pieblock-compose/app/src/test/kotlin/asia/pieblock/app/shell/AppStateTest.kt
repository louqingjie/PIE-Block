package asia.pieblock.app.shell

import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.ProjectFiles
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 外壳状态与路由约定的纯逻辑测试。 */
class AppStateTest {
    @Test
    fun `fresh state starts on the workbench without a project`() {
        val state = AppState()
        assertEquals(AppRoute.Home, state.route)
        assertFalse(state.hasProject)
        assertEquals(ProjectFiles.UNNAMED_DISPLAY_NAME, state.projectName)
        assertNull(state.projectKind)
        assertNull(state.currentStepId)
        assertEquals(SaveStatus.Idle, state.saveStatus)
        assertNull(state.saveStatus.label)
    }

    @Test
    fun `project name and step id derive from the open document`() {
        val document = ProjectDocument.create(ProjectKind.Music, "2026-01-01T00:00:00.000Z")
        val state = AppState(
            document = document,
            path = Path.of("/tmp/摇滚.pieproj"),
            stepIndex = 1,
        )
        assertTrue(state.hasProject)
        assertEquals("摇滚", state.projectName)
        assertEquals(ProjectKind.Music, state.projectKind)
        assertEquals("review", state.currentStepId)
    }

    @Test
    fun `route requirements gate placeholder pages`() {
        assertFalse(AppRoute.Home.requiresProject)
        assertFalse(AppRoute.Settings.requiresProject)
        assertTrue(AppRoute.Wizard.requiresProject)
        assertTrue(AppRoute.Music.requiresProject)
        assertTrue(AppRoute.Code.requiresProject)
        assertTrue(AppRoute.Deploy.requiresProject)
        assertTrue(AppRoute.Proposal.requiresProject)
    }

    @Test
    fun `save status labels drive the top bar badge`() {
        assertEquals(null, SaveStatus.Idle.label)
        assertEquals("正在保存…", SaveStatus.Saving.label)
        assertEquals("已保存", SaveStatus.Saved.label)
        assertEquals("保存失败", SaveStatus.Failed.label)
    }

    @Test
    fun `state copy can clear the project without disturbing settings`() {
        val settings = AppState().settings
        val cleared = AppState(document = ProjectDocument.create(ProjectKind.Infantry)).copy(
            document = null,
            path = null,
            stepIndex = 0,
            maxVisitedStep = 0,
            saveStatus = SaveStatus.Idle,
        )
        assertFalse(cleared.hasProject)
        assertEquals(settings, cleared.settings)
    }
}
