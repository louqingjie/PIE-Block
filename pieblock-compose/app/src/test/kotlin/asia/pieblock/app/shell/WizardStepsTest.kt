package asia.pieblock.app.shell

import asia.pieblock.core.model.GuideProgress
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 向导步骤换算的纯逻辑测试（步骤表来自 core-model `ProjectKind.steps`）。 */
class WizardStepsTest {
    private fun document(kind: ProjectKind, stepId: String, visited: List<String> = emptyList()): ProjectDocument =
        ProjectDocument.create(kind, "2026-01-01T00:00:00.000Z").let { created ->
            created.copy(guideProgress = GuideProgress(stepId, visited))
        }

    @Test
    fun `step tables match the product spec`() {
        assertEquals(6, WizardSteps.count(ProjectKind.Infantry))
        assertEquals(7, WizardSteps.count(ProjectKind.Engineer))
        assertEquals(4, WizardSteps.count(ProjectKind.Debug))
        assertEquals(4, WizardSteps.count(ProjectKind.Music))

        assertEquals(
            listOf("remote", "mechanism", "controls", "review", "code", "deploy"),
            WizardSteps.ids(ProjectKind.Infantry),
        )
        assertEquals(
            listOf("remote", "pwm", "strategy", "mappings", "review", "code", "deploy"),
            WizardSteps.ids(ProjectKind.Engineer),
        )
        assertEquals(listOf("tests", "review", "code", "deploy"), WizardSteps.ids(ProjectKind.Debug))
        assertEquals(listOf("music", "review", "code", "deploy"), WizardSteps.ids(ProjectKind.Music))
    }

    @Test
    fun `review code and deploy indexes are kind specific`() {
        assertEquals(3, WizardSteps.reviewIndex(ProjectKind.Infantry))
        assertEquals(4, WizardSteps.codeIndex(ProjectKind.Infantry))
        assertEquals(5, WizardSteps.deployIndex(ProjectKind.Infantry))
        assertEquals(4, WizardSteps.reviewIndex(ProjectKind.Engineer))
        assertEquals(5, WizardSteps.codeIndex(ProjectKind.Engineer))
        assertEquals(6, WizardSteps.deployIndex(ProjectKind.Engineer))
        assertEquals(1, WizardSteps.reviewIndex(ProjectKind.Debug))
        assertEquals(2, WizardSteps.codeIndex(ProjectKind.Debug))
        assertEquals(3, WizardSteps.deployIndex(ProjectKind.Debug))
        assertEquals(1, WizardSteps.reviewIndex(ProjectKind.Music))
    }

    @Test
    fun `unknown step id resolves to -1 and null`() {
        assertEquals(-1, WizardSteps.indexOf(ProjectKind.Infantry, "not-a-step"))
        assertNull(WizardSteps.stepId(ProjectKind.Infantry, 99))
        assertNull(WizardSteps.stepAt(ProjectKind.Infantry, -1))
        assertEquals("", WizardSteps.label(ProjectKind.Infantry, 99))
        assertEquals("检查与摘要", WizardSteps.label(ProjectKind.Infantry, 3))
    }

    @Test
    fun `initial index comes from stored guide progress`() {
        assertEquals(0, WizardSteps.initialIndex(document(ProjectKind.Infantry, "remote")))
        assertEquals(2, WizardSteps.initialIndex(document(ProjectKind.Infantry, "controls")))
        // 未知 ID 回退第一步，避免打开旧档后落在越界页。
        assertEquals(0, WizardSteps.initialIndex(document(ProjectKind.Debug, "unknown")))
    }

    @Test
    fun `max visited index is the highest known visited step`() {
        assertEquals(0, WizardSteps.maxVisitedIndex(document(ProjectKind.Infantry, "remote")))
        assertEquals(
            2,
            WizardSteps.maxVisitedIndex(
                document(ProjectKind.Infantry, "mechanism", listOf("remote", "mechanism", "controls")),
            ),
        )
        // 未知/越界的已访问步骤被忽略。
        assertEquals(
            0,
            WizardSteps.maxVisitedIndex(document(ProjectKind.Music, "music", listOf("nope", "other"))),
        )
    }

    @Test
    fun `progress keeps visited ids and orders them by the step table`() {
        val previous = GuideProgress("remote", listOf("controls", "remote"))
        val progress = WizardSteps.progressFor(ProjectKind.Infantry, 3, 3, previous)
        assertEquals("review", progress.currentStepId)
        assertEquals(
            listOf("remote", "mechanism", "controls", "review"),
            progress.visitedStepIds,
        )
    }

    @Test
    fun `progress clamps out of range indexes`() {
        val progress = WizardSteps.progressFor(
            kind = ProjectKind.Debug,
            currentIndex = 99,
            maxVisitedIndex = -1,
            previous = GuideProgress("tests", listOf("tests")),
        )
        assertEquals("deploy", progress.currentStepId)
        assertTrue(progress.visitedStepIds.contains("tests"))
    }

    @Test
    fun `initial progress starts at the kind first step`() {
        assertEquals("remote", WizardSteps.initialProgress(ProjectKind.Infantry).currentStepId)
        assertEquals("remote", WizardSteps.initialProgress(ProjectKind.Engineer).currentStepId)
        assertEquals("tests", WizardSteps.initialProgress(ProjectKind.Debug).currentStepId)
        assertEquals("music", WizardSteps.initialProgress(ProjectKind.Music).currentStepId)
    }
}
