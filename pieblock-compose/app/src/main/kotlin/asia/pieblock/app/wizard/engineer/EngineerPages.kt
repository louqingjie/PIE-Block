package asia.pieblock.app.wizard.engineer

import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardCodePage
import asia.pieblock.app.wizard.common.WizardDeployPage
import asia.pieblock.app.wizard.common.WizardPageSpec
import asia.pieblock.app.wizard.common.WizardReviewPage
import asia.pieblock.core.model.ProjectKind

/**
 * 工程项目的向导页面表：步骤 ID 与 core-model `ProjectKind.Engineer.steps`
 * 一一对应（`remote` / `pwm` / `strategy` / `mappings` / `review` / `code` / `deploy`）。
 *
 * - 第 1 步「遥控器与底盘」：工程版共用遥控器/底盘字段，并额外提供「启用底盘控制」；
 * - 第 2 步「PWM 与引脚」：分组频率、十路输出角色、舵机行程/摩擦轮满油 duty、备注；
 * - 第 3 步「模式切换」：1–4 个模式、单击轮换/一一对应、切换键；
 * - 第 4 步「动作映射」：动作行（输入/输出/控制方式/参数/表达式/变量）与按键动作表；
 * - 检查/代码/烧录三步直接复用 `wizard/common` 的通用页面。
 *
 * 页面顺序与 `Engineer.steps` 一致；外壳按步骤 ID 匹配页面，因此顺序只影响
 * 兜底渲染（找不到步骤 ID 时会退回检查页）。
 *
 * 步骤说明文案取自 Flutter 工程向导的页面副标题。
 */
object EngineerWizardPages {
    /** 构建工程向导的七个步骤页（顺序与 `Engineer.steps` 一致）。 */
    fun pages(): List<WizardPageSpec> = listOf(
        WizardPageSpec(
            stepId = "remote",
            title = "遥控器与底盘",
            subtitle = "先确认通信参数和四轮接线；工程车可以关闭预制底盘，改用动作行控制输出。",
        ) { state, controller ->
            EngineerRemotePage(state, controller)
        },
        WizardPageSpec(
            stepId = "pwm",
            title = "PWM 与引脚",
            subtitle = "同一 PWM 组共享频率。角色与频率不匹配时会在检查页给出提示。",
        ) { state, controller ->
            EngineerPwmPage(state, controller)
        },
        WizardPageSpec(
            stepId = "strategy",
            title = "模式切换",
            subtitle = "工程机器人可设置 1–4 套互相独立的控制映射。",
        ) { state, controller ->
            EngineerStrategyPage(state, controller)
        },
        WizardPageSpec(
            stepId = "mappings",
            title = "动作映射",
            subtitle = "每个动作都有稳定 ID；同一引脚被多行输出时，后行会覆盖前行的结果。",
        ) { state, controller ->
            EngineerMappingsPage(state, controller)
        },
        WizardPageSpec(
            stepId = "review",
            title = "检查与摘要",
            subtitle = "生成前完成跨页面检查。点击问题可返回对应步骤。",
        ) { state, controller ->
            WizardReviewPage(state, controller) {
                EngineerReviewSummary(state)
            }
        },
        WizardPageSpec(
            stepId = "code",
            title = "生成代码",
            subtitle = "只读展示 core-codegen 生成的 main.c；配置改动会自动重新生成。",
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
 * 工程向导页（可直接交给 [asia.pieblock.app.wizard.common.WizardScreensForKinds]）。
 *
 * 顶层 `val` 只构造一次页面表：页面渲染函数本身是无状态的 lambdas，
 * 步骤状态来自 AppState（`stepIndex`/`maxVisitedStep`/`guideProgress`）。
 */
val engineerWizardPages: List<WizardPageSpec> = EngineerWizardPages.pages()

/**
 * 工程类型的 `WizardScreensForKinds` map 片段：
 * ```kotlin
 * mapOf(ProjectKind.Engineer to engineerWizardPages)
 * ```
 */
val engineerWizardPagesByKind: Map<ProjectKind, List<WizardPageSpec>> =
    mapOf(ProjectKind.Engineer to engineerWizardPages)

/**
 * 路由接线用的页面函数（与其它工程类型保持同一形态；页面不要求 AppScreen 注册即可预览）。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器。
 */
@Suppress("UNUSED_PARAMETER")
fun engineerPages(state: AppState, controller: AppController): List<WizardPageSpec> =
    engineerWizardPages
