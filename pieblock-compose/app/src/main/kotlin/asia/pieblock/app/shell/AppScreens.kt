package asia.pieblock.app.shell

import androidx.compose.runtime.Composable
import asia.pieblock.app.code.CodeScreen
import asia.pieblock.app.deploy.DeployScreen
import asia.pieblock.app.home.HomeScreen
import asia.pieblock.app.music.MusicScreenEntry
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.navigation.AppScreenRegistry
import asia.pieblock.app.proposal.ProposalUi
import asia.pieblock.app.settings.SettingsScreen
import asia.pieblock.app.wizard.common.WizardScreensForKinds
import asia.pieblock.app.wizard.debug.DebugWizardPages
import asia.pieblock.app.wizard.engineer.EngineerWizardPages
import asia.pieblock.app.wizard.infantry.InfantryWizardPages
import asia.pieblock.core.model.ProjectKind

/**
 * 默认页面注册表：外壳唯一的路由接线点。
 *
 * - 已接入：Home（工作台首页）、Settings（设置页）。
 * - 占位：Wizard / Music / Code / Deploy / Proposal —— 后续任务实现 [AppScreen] 后
 *   在这里（或启动时）调用 [AppScreenRegistry.register] 覆盖即可，无需改壳代码。
 *
 * 后续任务接入示例：
 * ```kotlin
 * registry.register(AppRoute.Wizard, object : AppScreen {
 *     @Composable override fun Content(state: AppState, controller: AppController) {
 *         WizardScreen(state, controller)
 *     }
 * })
 * ```
 */
fun defaultAppScreenRegistry(): AppScreenRegistry = AppScreenRegistry().apply {
    register(AppRoute.Home, object : AppScreen {
        @Composable
        override fun Content(state: AppState, controller: AppController) {
            HomeScreen(state, controller)
        }
    })
    register(AppRoute.Settings, object : AppScreen {
        @Composable
        override fun Content(state: AppState, controller: AppController) {
            SettingsScreen(state, controller)
        }
    })
    register(AppRoute.Wizard, object : AppScreen {
        @Composable
        override fun Content(state: AppState, controller: AppController) {
            WizardScreensForKinds(
                state = state,
                controller = controller,
                pagesByKind = mapOf(
                    ProjectKind.Infantry to InfantryWizardPages.pages(),
                    ProjectKind.Engineer to EngineerWizardPages.pages(),
                    ProjectKind.Debug to DebugWizardPages.pages(),
                ),
                showProjectInfo = false,
            )
        }
    })
    register(AppRoute.Code, CodeScreen)
    register(AppRoute.Deploy, DeployScreen)
    register(AppRoute.Music, MusicScreenEntry)
    ProposalUi.register(this)
}
