package asia.pieblock.app.wizard.debug

import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardCodePage
import asia.pieblock.app.wizard.common.WizardDeployPage
import asia.pieblock.app.wizard.common.WizardPageSpec
import asia.pieblock.app.wizard.common.WizardReviewPage
import asia.pieblock.app.wizard.engineer.engineerWizardPagesByKind
import asia.pieblock.core.model.ProjectKind

/**
 * 调试工程的向导页面表：步骤 ID 与 core-model `ProjectKind.Debug.steps`
 * 一一对应（`tests` / `review` / `code` / `deploy`）。
 *
 * 只有第 1 步「测试序列」是调试专属页面；检查/代码/烧录三步复用 `wizard/common`
 * 的通用页面（校验结果、core-codegen 生成的 main.c 与烧录占位）。
 */
object DebugWizardPages {
    /** 构建调试向导的四个步骤页（顺序与 `Debug.steps` 一致）。 */
    fun pages(): List<WizardPageSpec> = listOf(
        WizardPageSpec(
            stepId = "tests",
            title = "调试测试序列",
            subtitle = "启用需要测试的引脚并调整顺序；固件会按此顺序逐项执行并循环。",
        ) { state, controller ->
            DebugTestsPage(state, controller)
        },
        WizardPageSpec(
            stepId = "review",
            title = "检查与摘要",
            subtitle = "生成前完成整条测试序列的检查。点击问题可返回对应步骤。",
        ) { state, controller ->
            WizardReviewPage(state, controller) {
                DebugReviewSummary(state)
            }
        },
        WizardPageSpec(
            stepId = "code",
            title = "生成代码",
            subtitle = "只读展示 core-codegen 生成的调试 main.c；配置改动会自动重新生成。",
            scrollable = false,
        ) { state, controller ->
            WizardCodePage(state, controller)
        },
        WizardPageSpec(
            stepId = "deploy",
            title = "烧录",
            subtitle = "编译、HEX 校验与 USB-HID 烧录；复用独立的编译与烧录页。",
            scrollable = false,
        ) { state, controller ->
            WizardDeployPage(state, controller)
        },
    )
}

/**
 * 调试向导页（可直接交给 [asia.pieblock.app.wizard.common.WizardScreensForKinds]）。
 *
 * 与工程页一样只构造一次页面表；步骤状态来自 AppState。
 */
val debugWizardPages: List<WizardPageSpec> = DebugWizardPages.pages()

/**
 * 调试类型的 `WizardScreensForKinds` map 片段：
 * ```kotlin
 * mapOf(ProjectKind.Debug to debugWizardPages)
 * ```
 */
val debugWizardPagesByKind: Map<ProjectKind, List<WizardPageSpec>> =
    mapOf(ProjectKind.Debug to debugWizardPages)

/**
 * 工程 + 调试两类工程的 `WizardScreensForKinds` 合并片段（供根协调者一次性接线）：
 * ```kotlin
 * registry.register(AppRoute.Wizard, object : AppScreen {
 *     @Composable override fun Content(state: AppState, controller: AppController) {
 *         WizardScreensForKinds(
 *             state, controller,
 *             mapOf(ProjectKind.Infantry to InfantryWizardPages.pages()) +
 *                 engineerAndDebugWizardPagesByKind,
 *             showProjectInfo = false,
 *         )
 *     }
 * })
 * ```
 */
val engineerAndDebugWizardPagesByKind: Map<ProjectKind, List<WizardPageSpec>> =
    engineerWizardPagesByKind + debugWizardPagesByKind

/**
 * 路由接线用的页面函数（与其它工程类型保持同一形态）。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器。
 */
@Suppress("UNUSED_PARAMETER")
fun debugPages(state: AppState, controller: AppController): List<WizardPageSpec> =
    debugWizardPages
