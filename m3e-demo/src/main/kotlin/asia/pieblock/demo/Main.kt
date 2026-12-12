@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package asia.pieblock.demo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import asia.pieblock.demo.data.demoProjects
import asia.pieblock.demo.theme.PieBlockTheme
import asia.pieblock.demo.ui.HomeScreen
import asia.pieblock.demo.ui.MotionLabScreen
import asia.pieblock.demo.ui.WizardScreen
import kotlinx.coroutines.delay

fun main() = application {
    val state = remember {
        AppState().apply {
            autoplay = System.getenv("PIEBLOCK_DEMO_AUTOPLAY") == "1"
            dark = System.getenv("PIEBLOCK_DEMO_LIGHT") != "1"
            when (System.getenv("PIEBLOCK_DEMO_START")) {
                "wizard" -> openProject(demoProjects[0], 0)
                "review" -> openProject(demoProjects[0], 3)
                "code" -> openProject(demoProjects[0], 4)
                "deploy" -> openProject(demoProjects[0], 5)
                "lab" -> screen = Screen.MotionLab
                else -> Unit
            }
        }
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "PIE-Block · M3E UI Demo",
        state = rememberWindowState(
            width = 1280.dp,
            height = 862.dp,
            position = WindowPosition(Alignment.Center),
        ),
    ) {
        PieBlockTheme(dark = state.dark, expressiveMotion = state.expressiveMotion) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                AppShell(state)
                AutoDemoDriver(state)
            }
        }
    }
}

@Composable
private fun AppShell(state: AppState) {
    AnimatedContent(
        targetState = state.screen,
        transitionSpec = {
            (fadeIn(tween(240)) +
                scaleIn(
                    initialScale = 0.982f,
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 380f),
                )) togetherWith fadeOut(tween(150))
        },
        label = "app-shell-screen",
    ) { screen ->
        when (screen) {
            Screen.Home -> HomeScreen(
                state = state,
                onOpenProject = { project -> state.openProject(project, 0) },
                onOpenMotionLab = state::openMotionLab,
            )
            Screen.Wizard -> WizardScreen(state)
            Screen.MotionLab -> MotionLabScreen(state)
        }
    }
}

/**
 * 自动演示脚本：从工作台依次走到向导、生成代码、烧录，再到动效实验室，
 * 方便录屏对比。设置 PIEBLOCK_DEMO_AUTOPLAY=1 启用。
 */
@Composable
private fun AutoDemoDriver(state: AppState) {
    if (!state.autoplay) return
    LaunchedEffect(Unit) {
        while (true) {
            state.screen = Screen.Home
            delay(2200)
            state.openProject(demoProjects.first(), 0)
            delay(3000)
            state.step = 1
            delay(2000)
            state.step = 3
            delay(2400)
            state.step = 4
            delay(7600)
            state.step = 5
            delay(4400)
            state.openMotionLab()
            state.replay()
            delay(4600)
            state.replay()
            delay(2800)
            state.goHome()
            delay(2200)
        }
    }
}
