package asia.pieblock.app.wizard.infantry

import asia.pieblock.app.wizard.common.WizardCodePage
import asia.pieblock.app.wizard.common.WizardDeployPage
import asia.pieblock.app.wizard.common.WizardPageSpec
import asia.pieblock.app.wizard.common.WizardReviewPage

/**
 * 步兵项目的向导页面表：步骤 ID 与 core-model `ProjectKind.Infantry.steps` 一一对应
 * （`remote` / `mechanism` / `controls` / `review` / `code` / `deploy`）。
 *
 * 检查/代码/烧录三步直接复用 `wizard/common` 的通用页面；配置三步在 infantry 包里实现。
 * 工程/调试任务（task-15）按同样方式构造自己的 `List<WizardPageSpec>` 交给
 * [asia.pieblock.app.wizard.common.WizardShell]，即可获得相同的步骤栏与底部导航。
 *
 * 步骤说明文案取自 Flutter 的页面副标题（`_PageFrame` 的 `subtitle`）。
 */
object InfantryWizardPages {
    /** 构建步兵向导的六个步骤页（顺序与 `Infantry.steps` 一致）。 */
    fun pages(): List<WizardPageSpec> = listOf(
        WizardPageSpec(
            stepId = "remote",
            title = "遥控器与底盘",
            subtitle = "先确认通信参数和四轮接线，后续页面会据此检查 IO 冲突。",
        ) { state, controller ->
            InfantryRemotePage(state, controller)
        },
        WizardPageSpec(
            stepId = "mechanism",
            title = "云台与拨弹",
            subtitle = "配置固定执行机构。主控板 MP03/MP74 只能连接舵机。",
        ) { state, controller ->
            InfantryMechanismPage(state, controller)
        },
        WizardPageSpec(
            stepId = "controls",
            title = "控制与摩擦轮",
            subtitle = "为不同动作分配独立按键，并设置安全范围内的速度。",
        ) { state, controller ->
            InfantryControlsPage(state, controller)
        },
        WizardPageSpec(
            stepId = "review",
            title = "检查与摘要",
            subtitle = "生成前完成跨页面检查。点击问题可返回对应步骤。",
        ) { state, controller ->
            WizardReviewPage(state, controller) {
                InfantryReviewSummary(state)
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
