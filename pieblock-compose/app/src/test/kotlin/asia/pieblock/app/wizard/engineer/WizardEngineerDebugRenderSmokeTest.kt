package asia.pieblock.app.wizard.engineer

import androidx.compose.ui.ImageComposeScene
import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.app.wizard.common.WizardScreensForKinds
import asia.pieblock.app.wizard.debug.engineerAndDebugWizardPagesByKind
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.ui.theme.PieBlockTheme
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

/**
 * 工程/调试向导渲染冒烟测试：用 Compose Desktop 的 [ImageComposeScene] 离屏渲染全部步骤页，
 * 确认页面在当前主题下能完整组合、不抛异常（不写文件、不开窗口）。
 *
 * 覆盖：
 * - core-model 默认配置（大量必填问题）：字段标红、底部问题条、代码页失败态；
 * - 合法工程/调试配置：检查通过、代码页真实生成 main.c；
 * - 窄窗口（< 1000dp）走紧凑步骤条分支；
 * - 注册方式：把 `engineerAndDebugWizardPagesByKind` 交给
 *   [WizardScreensForKinds]，验证根协调者一次性接线即可用。
 *
 * 这类测试只验证「能渲染」；字段绑定语义由 [EngineerEditorTest] /
 * [EngineerActionMappingTest] / [DebugEditorTest] 覆盖。
 */
class WizardEngineerDebugRenderSmokeTest {
    /** 渲染某个工程的全部步骤；设置 `WIZARD_SCREENSHOT_DIR` 时把截图写到 `<目录>/<场景>/step-N.png`。 */
    private fun renderAllSteps(
        document: ProjectDocument,
        scenario: String,
        width: Int = 1280,
        height: Int = 820,
    ) = renderSteps(document, 0 until WizardSteps.count(document.kind), scenario, width, height)

    /** 只渲染指定步骤（检查/代码/烧录页单独回归时用）。 */
    private fun renderSteps(
        document: ProjectDocument,
        steps: IntRange,
        scenario: String,
        width: Int = 1280,
        height: Int = 820,
    ) {
        val tempDir = Files.createTempDirectory("pieblock-wizard-engineer-render")
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            val controller = AppController(
                scope = scope,
                settingsStore = SettingsStore(tempDir.resolve("settings.json")),
            )
            controller.replaceDocument(document)
            for (step in steps) {
                controller.goToStep(step)
                val scene = ImageComposeScene(width = width, height = height, content = {
                    PieBlockTheme(dark = true, expressiveMotion = true) {
                        WizardScreensForKinds(
                            state = controller.state,
                            controller = controller,
                            pagesByKind = engineerAndDebugWizardPagesByKind,
                            showProjectInfo = false,
                        )
                    }
                })
                val bitmap = scene.render()
                scene.close()
                screenshotDir()?.let { dir ->
                    saveScreenshot(bitmap, dir.resolve(scenario), "step-${step}.png")
                }
            }
        } finally {
            scope.cancel()
        }
    }

    private fun screenshotDir(): java.nio.file.Path? =
        System.getenv("WIZARD_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() }?.let { java.nio.file.Path.of(it) }

    private fun saveScreenshot(image: org.jetbrains.skia.Image, dir: java.nio.file.Path, name: String) {
        Files.createDirectories(dir)
        val encoded = image.encodeToData() ?: return
        Files.write(dir.resolve(name), encoded.bytes)
    }

    @Test
    fun `default engineer config renders every step in wide and compact layouts`() {
        val document = WizardTestFixtures.defaultEngineerDocument()
        renderAllSteps(document, scenario = "engineer-default")
        renderAllSteps(document, scenario = "engineer-default-compact", width = 900, height = 760)
    }

    @Test
    fun `valid engineer config renders every step and generates code`() {
        val document = WizardTestFixtures.engineerDocument(WizardTestFixtures.validEngineerConfig())
        assertFalse(
            ProjectValidator.validate(document).hasErrors,
            "合法工程配置不应有阻断错误：${ProjectValidator.validate(document).issues}",
        )
        renderAllSteps(document, scenario = "engineer-valid")
    }

    @Test
    fun `rich engineer config renders action rows tables and expression fields`() {
        val document = WizardTestFixtures.engineerDocument(WizardTestFixtures.richEngineerConfig())
        // 该配置刻意带有校验问题：覆盖动作行/动作表/表达式/检查页问题列表的渲染路径。
        renderAllSteps(document, scenario = "engineer-rich")
        renderAllSteps(document, scenario = "engineer-rich-compact", width = 900, height = 760)
    }

    @Test
    fun `default and valid debug configs render every step`() {
        renderAllSteps(WizardTestFixtures.defaultDebugDocument(), scenario = "debug-default", width = 900, height = 760)
        val valid = WizardTestFixtures.debugDocument(WizardTestFixtures.validDebugConfig())
        assertFalse(
            ProjectValidator.validate(valid).hasErrors,
            "合法调试配置不应有阻断错误：${ProjectValidator.validate(valid).issues}",
        )
        renderAllSteps(valid, scenario = "debug-valid")
    }

    @Test
    fun `engineer wizard renders with generated code page and review summary`() {
        // 单独跳到最后三步：检查页（含摘要）、代码页、烧录页各渲染一次。
        val document = WizardTestFixtures.engineerDocument(WizardTestFixtures.validEngineerConfig())
        val reviewIndex = WizardSteps.reviewIndex(document.kind)
        renderSteps(
            document,
            reviewIndex..WizardSteps.deployIndex(document.kind),
            scenario = "engineer-review-code-deploy",
            width = 1180,
            height = 800,
        )
    }
}
