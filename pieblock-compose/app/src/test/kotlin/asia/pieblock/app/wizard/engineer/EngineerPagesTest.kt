package asia.pieblock.app.wizard.engineer

import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.app.wizard.common.WizardGate
import asia.pieblock.app.wizard.common.WizardPageSpec
import asia.pieblock.app.wizard.debug.debugWizardPages
import asia.pieblock.app.wizard.debug.debugWizardPagesByKind
import asia.pieblock.app.wizard.debug.engineerAndDebugWizardPagesByKind
import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.validation.ProjectValidator
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

/**
 * 向导页面表与接入点的测试：步骤 ID 与 core-model 对齐、暴露给根协调者的页面表/map 片段、
 * AppController 编辑写回、校验阻断（WizardGate）与 codegen 接线。
 */
class EngineerPagesTest {
    @Test
    fun `engineer page ids and order match core-model steps`() {
        val expected = ProjectKind.Engineer.steps
        assertEquals(expected.map { it.id }, engineerWizardPages.map(WizardPageSpec::stepId))
        assertEquals(expected.map { it.label }, engineerWizardPages.map(WizardPageSpec::title))
        assertEquals(7, engineerWizardPages.size)
        assertTrue(engineerWizardPages.all { it.subtitle != null && it.subtitle!!.isNotBlank() })
        // 步骤 ID 唯一，外壳按 ID 匹配页面。
        assertEquals(engineerWizardPages.size, engineerWizardPages.map { it.stepId }.toSet().size)
        // 代码页与烧录页自带内部滚动，外壳不再套一层纵向滚动。
        assertEquals(
            setOf("code", "deploy"),
            engineerWizardPages.filter { !it.scrollable }.map { it.stepId }.toSet(),
        )
    }

    @Test
    fun `engineer and debug map fragments plug into WizardScreensForKinds`() {
        assertEquals(
            listOf(ProjectKind.Engineer),
            engineerWizardPagesByKind.keys.toList(),
        )
        assertEquals(engineerWizardPages, engineerWizardPagesByKind[ProjectKind.Engineer])
        assertEquals(
            listOf(ProjectKind.Debug),
            debugWizardPagesByKind.keys.toList(),
        )
        assertEquals(debugWizardPages, debugWizardPagesByKind[ProjectKind.Debug])
        assertEquals(
            setOf(ProjectKind.Engineer, ProjectKind.Debug),
            engineerAndDebugWizardPagesByKind.keys,
        )
        assertNotNull(engineerAndDebugWizardPagesByKind[ProjectKind.Engineer])
        assertNotNull(engineerAndDebugWizardPagesByKind[ProjectKind.Debug])
        assertEquals(ProjectKind.Engineer.steps.map { it.id }, EngineerWizardPages.pages().map { it.stepId })
        assertEquals(ProjectKind.Debug.steps.map { it.id }, debugWizardPages.map { it.stepId })
    }

    @Test
    fun `controller applies engineer edits and persists wizard progress`() {
        val tempDir = Files.createTempDirectory("pieblock-engineer-controller")
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val controller = AppController(
                scope = scope,
                settingsStore = SettingsStore(tempDir.resolve("settings.json")),
            )
            val document = WizardTestFixtures.defaultEngineerDocument()
            controller.replaceDocument(document)
            val config = controller.state.document!!.engineerConfig!!
            controller.updateConfig(EngineerEditor.withModeCount(config, 2))
            val updated = controller.state.document!!.engineerConfig!!
            assertEquals(2, updated.modeCount)
            assertEquals(2, updated.modes.size)
            assertTrue(controller.goToStep(3))
            assertEquals("mappings", controller.state.currentStepId)
            assertEquals(7, WizardSteps.count(ProjectKind.Engineer))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `validator and wizard gate block advancing with incomplete engineer config`() {
        val document = WizardTestFixtures.defaultEngineerDocument()
        val validation = ProjectValidator.validate(document)
        assertTrue(validation.hasErrors, "默认工程配置缺少必填项")
        val decision = WizardGate.decide(ProjectKind.Engineer, 0, 1, validation)
        assertFalse(decision.allowed)
        assertEquals(0, decision.jumpToStep)
        assertNotNull(decision.message)

        val valid = WizardTestFixtures.engineerDocument(WizardTestFixtures.validEngineerConfig())
        assertFalse(ProjectValidator.validate(valid).hasErrors)
        assertTrue(WizardGate.decide(ProjectKind.Engineer, 0, 1, ProjectValidator.validate(valid)).allowed)
        assertTrue(ProjectValidator.validate(valid).issues.isEmpty())
    }

    @Test
    fun `valid engineer config generates code through core-codegen`() {
        val document = WizardTestFixtures.engineerDocument(WizardTestFixtures.validEngineerConfig())
        val program = CodeGenerator.generateProgram(document)
        assertTrue(program.code.isNotBlank())
        assertTrue(program.code.contains("main"))
    }

    @Test
    fun `valid debug config passes validation and generates code`() {
        val document = WizardTestFixtures.debugDocument(WizardTestFixtures.validDebugConfig())
        assertFalse(ProjectValidator.validate(document).hasErrors)
        val program = CodeGenerator.generateProgram(document)
        assertTrue(program.code.isNotBlank())
        assertTrue(program.code.contains("调试") || program.code.contains("StepCue"))
    }

    @Test
    fun `valid debug config is not blocked from review step`() {
        val document = WizardTestFixtures.debugDocument(WizardTestFixtures.validDebugConfig())
        assertTrue(
            WizardGate.decide(ProjectKind.Debug, 0, 1, ProjectValidator.validate(document)).allowed,
        )
        val incomplete = WizardTestFixtures.defaultDebugDocument()
        assertFalse(
            WizardGate.decide(ProjectKind.Debug, 0, 1, ProjectValidator.validate(incomplete)).allowed,
        )
    }
}
