package asia.pieblock.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.ColorSourcePreference
import asia.pieblock.app.platform.MotionPreference
import asia.pieblock.app.platform.parseColorSeed
import asia.pieblock.app.platform.rememberResolvedTheme
import asia.pieblock.app.platform.ThemePreference
import asia.pieblock.app.platform.WindowSettings
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppShell
import asia.pieblock.app.shell.defaultAppScreenRegistry
import asia.pieblock.ui.theme.PieBlockTheme
import java.nio.file.Path

/**
 * 桌面入口：1280×862 默认窗口（居中）+ M3E 主题 + 应用外壳。
 *
 * 启动顺序：
 * 1. 同步读取 settings.json（主题/动效/窗口尺寸在首帧就生效，避免闪烁）；
 * 2. 创建 [AppController]（状态唯一持有者）；
 * 3. 打开窗口并装配 [PieBlockTheme] / [AppShell]；
 * 4. 首帧后异步整理最近工程（过滤已删除文件、补读旧记录类型）。
 *
 * 快捷键：Ctrl+S 保存、Ctrl+Shift+S 另存为、Ctrl+O 打开工程。
 * 关闭窗口先把工程与窗口尺寸同步写盘（[AppController.shutdown]），再退出。
 */
fun main() = application {
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { AppController(scope) }
    val screens = remember { defaultAppScreenRegistry() }
    LaunchedEffect(controller) {
        controller.refreshSettings()
        applyStartupOverrides(controller)
    }

    val persistedWindow = controller.state.settings.window.sanitized()
    val windowState = rememberWindowState(
        size = DpSize(persistedWindow.width.dp, persistedWindow.height.dp),
        position = persistedWindow.positionOrCenter(),
    )

    Window(
        onCloseRequest = {
            controller.shutdown(windowState.toWindowSettings())
            exitApplication()
        },
        title = "PIE-Block",
        state = windowState,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed) {
                when (event.key) {
                    Key.S -> {
                        if (event.isShiftPressed) {
                            controller.saveAsFromDialog()
                        } else {
                            controller.saveNowFromUi()
                        }
                        true
                    }

                    Key.O -> {
                        controller.openProjectFromDialog()
                        true
                    }

                    else -> false
                }
            } else {
                false
            }
        },
    ) {
        val settings = controller.state.settings
        val systemDark = isSystemInDarkTheme()
        val dark = when (settings.theme) {
            ThemePreference.System -> systemDark
            ThemePreference.Light -> false
            ThemePreference.Dark -> true
        }
        val resolvedTheme = rememberResolvedTheme(
            settings = settings,
            dark = dark,
            revision = controller.state.themeRevision,
        )
        PieBlockTheme(
            dark = dark,
            expressiveMotion = settings.motion == MotionPreference.Expressive,
            colorScheme = resolvedTheme.scheme,
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                AppShell(controller, screens)
            }
        }
    }
}

/**
 * 开发/截图辅助：通过环境变量打开指定工程或直接进入某个路由。
 *
 * - `PIEBLOCK_OPEN_PROJECT=<path>`：启动后打开该 `.pieproj`（用于截图与手工验收）；
 * - `PIEBLOCK_START_ROUTE=home|settings|wizard|music|code|deploy|proposal`：打开工程后跳转路由。
 *
 * 生产环境不设置这两个变量时没有任何副作用（也不读文件）。
 */
private suspend fun applyStartupOverrides(controller: AppController) {
    // 动态配色截图/调试钩子：不设置时沿用设置文件里的值。
    System.getenv("PIEBLOCK_COLOR_SOURCE")?.trim()?.takeIf { it.isNotEmpty() }?.let {
        controller.setColorSource(ColorSourcePreference.fromWire(it))
    }
    System.getenv("PIEBLOCK_COLOR_STYLE")?.trim()?.takeIf { it.isNotEmpty() }?.let {
        controller.setColorStyle(asia.pieblock.ui.theme.DynamicSchemeStyle.fromWire(it))
    }
    parseColorSeed(System.getenv("PIEBLOCK_COLOR_SEED"))?.let(controller::setColorSeed)
    System.getenv("PIEBLOCK_COLOR_CONTRAST")?.trim()?.toDoubleOrNull()?.let(controller::setColorContrast)

    System.getenv("PIEBLOCK_OPEN_PROJECT")?.takeIf { it.isNotBlank() }?.let { rawPath ->
        runCatching { Path.of(rawPath) }.getOrNull()?.let { path ->
            controller.openProject(path)
        }
    }
    val route = System.getenv("PIEBLOCK_START_ROUTE")?.trim()?.lowercase()
    val target = when (route) {
        "home" -> AppRoute.Home
        "settings" -> AppRoute.Settings
        "wizard" -> AppRoute.Wizard
        "music" -> AppRoute.Music
        "code" -> AppRoute.Code
        "deploy" -> AppRoute.Deploy
        "proposal" -> AppRoute.Proposal
        else -> null
    }
    if (target != null) controller.navigate(target)
}

/** 保存的窗口坐标 → Compose 窗口位置；没有坐标时居中。 */
private fun WindowSettings.positionOrCenter(): WindowPosition =
    if (hasPosition) {
        WindowPosition.Absolute(x!!.dp, y!!.dp)
    } else {
        WindowPosition(Alignment.Center)
    }

/** 关闭窗口时把实测尺寸/位置转成可持久化的设置。 */
private fun WindowState.toWindowSettings(): WindowSettings {
    val currentSize = size
    val currentPosition = position
    return WindowSettings(
        width = currentSize.width.value,
        height = currentSize.height.value,
        x = (currentPosition as? WindowPosition.Absolute)?.x?.value,
        y = (currentPosition as? WindowPosition.Absolute)?.y?.value,
    )
}
