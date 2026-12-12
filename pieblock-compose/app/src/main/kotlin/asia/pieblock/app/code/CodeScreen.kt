package asia.pieblock.app.code

import androidx.compose.runtime.Composable
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState

/**
 * 「生成代码」路由的页面实现（`AppRoute.Code`）。
 *
 * 外壳注册方式（不改 `shell/AppScreens.kt`，由根协调者统一注册）：
 * ```kotlin
 * registry.register(AppRoute.Code, CodeScreen)
 * ```
 * 暴露符号：`asia.pieblock.app.code.CodeScreen`、`asia.pieblock.app.code.CodePage(state, controller)`。
 */
object CodeScreen : AppScreen {
    @Composable
    override fun Content(state: AppState, controller: AppController) {
        CodePage(state, controller)
    }
}
