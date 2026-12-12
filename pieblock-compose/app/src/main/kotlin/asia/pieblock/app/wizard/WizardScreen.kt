package asia.pieblock.app.wizard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardShell
import asia.pieblock.app.wizard.infantry.InfantryWizardPages

/**
 * 步兵项目「分步向导」页面入口（本任务交付的 AppScreen 包装）。
 *
 * 注册方式（由根协调者统一接线，本任务不改 shell/AppScreens.kt）：
 * ```kotlin
 * registry.register(AppRoute.Wizard, InfantryWizardScreen)
 * ```
 * 页面内部的步骤状态来自 AppState（`stepIndex`/`maxVisitedStep`/`guideProgress`），
 * 编辑与保存走 AppController，因此不需要额外的构造参数或路由状态。
 *
 * 工程/调试/音乐类型进入 Wizard 路由时由各自的页面实现覆盖注册；本入口只渲染步兵页。
 */
object InfantryWizardScreen : AppScreen {
    /** 渲染向导内容；[state]/[controller] 由外壳（AppShell）传入。 */
    @Composable
    override fun Content(state: AppState, controller: AppController) {
        WizardScreen(state, controller)
    }
}

/**
 * 步兵分步向导（可直接预览/嵌入，不要求经 AppScreen 注册）。
 *
 * 由 `wizard/common/WizardShell` 提供步骤栏、顶栏工程信息/保存状态、上一步下一步、
 * 步骤切换动效与校验阻断推进；本函数只负责装配步兵的六个步骤页。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器。
 * @param modifier 修饰符。
 */
@Composable
fun WizardScreen(state: AppState, controller: AppController, modifier: Modifier = Modifier) {
    val pages = remember { InfantryWizardPages.pages() }
    WizardShell(state = state, controller = controller, pages = pages, modifier = modifier)
}
