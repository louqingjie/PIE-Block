package asia.pieblock.app.navigation

import androidx.compose.runtime.Composable
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState

/**
 * 一个路由对应的页面内容。
 *
 * 后续任务（wizard/code/deploy/music/proposal）只需实现本接口并在
 * [AppScreenRegistry] 里注册自己的路由，不必改动外壳的导航逻辑。
 * 页面通过 [AppState] 读当前工程/步骤/保存状态，通过 [AppController] 修改工程、
 * 保存、跳转步骤。
 */
interface AppScreen {
    /** 渲染页面内容；[state] 是外壳状态快照，[controller] 是可调用的应用动作。 */
    @Composable
    fun Content(state: AppState, controller: AppController)
}

/**
 * 路由 → 页面实现的注册表。
 *
 * 默认注册表（[asia.pieblock.app.shell.defaultAppScreenRegistry]）把 Home 与 Settings
 * 接上真实页面，其余路由由 [PlaceholderScreen] 交付「待接入」提示。后续任务注册真实
 * 页面即可覆盖占位——这是外壳与页面之间唯一的接线点。
 */
class AppScreenRegistry {
    private val screens = LinkedHashMap<AppRoute, AppScreen>()

    /** 注册/覆盖一个路由的页面实现。 */
    fun register(route: AppRoute, screen: AppScreen) {
        screens[route] = screen
    }

    /** 取路由的页面实现；未注册返回 `null`（外壳会退回占位页）。 */
    fun screenFor(route: AppRoute): AppScreen? = screens[route]

    /** 已注册的路由（按注册顺序）。 */
    val routes: List<AppRoute>
        get() = screens.keys.toList()
}
