package asia.pieblock.app.deploy

import androidx.compose.runtime.Composable
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState

/**
 * 「编译与烧录」路由的页面实现（`AppRoute.Deploy`）。
 *
 * 外壳注册方式（不改 `shell/AppScreens.kt`，由根协调者统一注册）：
 * ```kotlin
 * registry.register(AppRoute.Deploy, DeployScreen)
 * ```
 * 暴露符号：`asia.pieblock.app.deploy.DeployScreen`、`asia.pieblock.app.deploy.DeployPage(state, controller)`。
 */
object DeployScreen : AppScreen {
    @Composable
    override fun Content(state: AppState, controller: AppController) {
        DeployPage(state, controller)
    }
}
