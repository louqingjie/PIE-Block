package asia.pieblock.app.wizard.infantry

import androidx.compose.ui.ImageComposeScene
import java.nio.file.Path
import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.app.wizard.WizardScreen
import asia.pieblock.app.wizard.common.WizardScreensForKinds
import asia.pieblock.core.model.AxisActuator
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.WheelConfig
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.ui.theme.PieBlockTheme
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job

/**
 * 向导渲染冒烟测试：用 Compose Desktop 的 [ImageComposeScene] 离屏渲染六个步骤页，
 * 确认页面在当前主题下能完整组合、不抛异常（不写文件、不开窗口）。
 *
 * 覆盖两种配置：
 * - core-model 默认配置（大量必填问题）：字段标红/底部问题条/代码页失败态；
 * - 一份字段齐全的合法步兵配置：检查通过、代码页真实生成 main.c。
 *
 * 这类测试只验证「能渲染」；字段绑定语义由 [InfantryEditorTest] 等纯逻辑测试覆盖。
 */
class WizardInfantryRenderSmokeTest {
    /**
     * 渲染某个工程的全部步骤；设置环境变量 `WIZARD_SCREENSHOT_DIR` 时把每步截图
     * 写到 `<目录>/<场景>/step-N.png`（用于人工核对版式，不参与断言）。
     */
    private fun renderAllSteps(
        document: ProjectDocument,
        scenario: String,
        width: Int = 1280,
        height: Int = 820,
    ) {
        val tempDir = Files.createTempDirectory("pieblock-wizard-render")
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        val controller = AppController(
            scope = scope,
            settingsStore = SettingsStore(tempDir.resolve("settings.json")),
        )
        controller.replaceDocument(document)
        val stepCount = WizardSteps.count(document.kind)
        for (step in 0 until stepCount) {
            controller.goToStep(step)
            val scene = ImageComposeScene(width = width, height = height, content = {
                PieBlockTheme(dark = true, expressiveMotion = true) {
                    WizardScreen(controller.state, controller)
                }
            })
            val bitmap = scene.render()
            scene.close()
            screenshotDir()?.let { dir ->
                saveScreenshot(bitmap, dir.resolve(scenario), "step-${step}.png")
            }
        }
    }

    /** 截图输出目录（测试/CI 不设置环境变量时返回 null，不产生文件）。 */
    private fun screenshotDir(): Path? =
        System.getenv("WIZARD_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }

    private fun saveScreenshot(image: org.jetbrains.skia.Image, dir: Path, name: String) {
        Files.createDirectories(dir)
        val encoded = image.encodeToData() ?: return
        Files.write(dir.resolve(name), encoded.bytes)
    }

    @Test
    fun `default infantry config renders every wizard step`() {
        val document = ProjectDocument.create(ProjectKind.Infantry, "2026-01-01T00:00:00.000Z")
        renderAllSteps(document, scenario = "default")
        // 窄窗口走紧凑步骤条分支（< 1000dp）；确认横向布局也不崩。
        renderAllSteps(document, scenario = "default-compact", width = 900, height = 760)
    }

    @Test
    fun `valid infantry config renders every wizard step and generates code`() {
        val document = ProjectDocument.create(ProjectKind.Infantry, "2026-01-01T00:00:00.000Z")
            .copy(config = validInfantryConfig())
        assertFalse(
            ProjectValidator.validate(document).hasErrors,
            "合法配置不应再有阻断错误：${ProjectValidator.validate(document).issues}",
        )
        renderAllSteps(document, scenario = "valid")
    }

    @Test
    fun `wizard router shows a placeholder for project kinds without pages`() {
        val tempDir = Files.createTempDirectory("pieblock-wizard-router")
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        val controller = AppController(
            scope = scope,
            settingsStore = SettingsStore(tempDir.resolve("settings.json")),
        )
        controller.replaceDocument(
            ProjectDocument.create(ProjectKind.Engineer, "2026-01-01T00:00:00.000Z"),
        )
        val scene = ImageComposeScene(width = 1000, height = 700, content = {
            PieBlockTheme(dark = true) {
                WizardScreensForKinds(
                    state = controller.state,
                    controller = controller,
                    pagesByKind = mapOf(ProjectKind.Infantry to InfantryWizardPages.pages()),
                )
            }
        })
        scene.render()
        scene.close()
    }

    /** 一份字段齐全、能通过完整校验并生成代码的步兵配置（引脚互不冲突）。 */
    private fun validInfantryConfig(): InfantryConfig = InfantryConfig(
        remote = RemoteConfig(channel = 1, deadzone = 100),
        chassis = ChassisConfig(
            enabled = true,
            leftFront = WheelConfig(pin = "P74 P24", direction = Direction.Forward),
            leftRear = WheelConfig(pin = "P75 P25", direction = Direction.Forward),
            rightFront = WheelConfig(pin = "P76 P26", direction = Direction.Forward),
            rightRear = WheelConfig(pin = "P77 P27", direction = Direction.Forward),
            normalSpeed = 4000,
            sprintSpeed = null,
            sprintEnabled = false,
            turnReversed = false,
            turnSensitivity = 100,
        ),
        feederPin = "P64",
        feederDirection = Direction.Forward,
        yawActuators = listOf(
            AxisActuator(
                drive = DriveType.Servo,
                pin = "P60",
                direction = Direction.Forward,
                midOffset = 0,
            ),
        ),
        pitchActuators = listOf(
            AxisActuator(
                drive = DriveType.Servo,
                pin = "P62",
                direction = Direction.Forward,
                midOffset = 0,
            ),
        ),
        arrowBehavior = ArrowBehavior.Move,
        feedMode = FeedMode.BlockingOpenLoop,
        triggerKey = "E",
        triggerSpeed = 5000,
        triggerTimeMs = 200,
        frictionMode = FrictionMode.Disabled,
        zeroEnabled = false,
        buzzerDisabled = false,
    )
}
