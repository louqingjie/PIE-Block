package asia.pieblock.demo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.demo.data.DemoProject
import asia.pieblock.demo.data.demoProjects

enum class Screen { Home, Wizard, MotionLab }

/**
 * Demo 的全局状态。刻意保持轻量：路由、主题、动效方案、当前工程与步骤，
 * 生产状态（编译/烧录）放在各自页面里，方便独立演示。
 */
class AppState {
    var screen by mutableStateOf(Screen.Home)
    var dark by mutableStateOf(true)
    var expressiveMotion by mutableStateOf(true)
    var step by mutableIntStateOf(0)
    var project by mutableStateOf<DemoProject>(demoProjects.first())
    var autoplay by mutableStateOf(false)
    var replayTick by mutableIntStateOf(0)
    var showSaveStatus by mutableStateOf("已保存")

    fun openProject(project: DemoProject, step: Int = 0) {
        this.project = project
        this.step = step
        this.screen = Screen.Wizard
    }

    fun openMotionLab() {
        screen = Screen.MotionLab
    }

    fun goHome() {
        screen = Screen.Home
        step = 0
    }

    fun replay() {
        replayTick++
    }
}
