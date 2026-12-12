@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.theme.AppSpacing

/**
 * 按工程类型分发向导页面的接线器（可选，但推荐根协调者用这个注册 `AppRoute.Wizard`）。
 *
 * 外壳侧只需一次注册：
 * ```kotlin
 * registry.register(
 *     AppRoute.Wizard,
 *     object : AppScreen {
 *         @Composable override fun Content(state: AppState, controller: AppController) {
 *             WizardScreensForKinds(
 *                 state, controller,
 *                 mapOf(
 *                     ProjectKind.Infantry to InfantryWizardPages.pages(),
 *                     ProjectKind.Engineer to EngineerWizardPages.pages(), // task-15
 *                     ProjectKind.Debug to DebugWizardPages.pages(),       // task-15
 *                 ),
 *             )
 *         }
 *     },
 * )
 * ```
 *
 * 未注册的工程类型显示占位说明（不抛出、不会误渲染成其它工程的页面），
 * 因此四类工程页可以分批接入而外壳始终可用。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器。
 * @param pagesByKind 工程类型 → 步骤页表。
 * @param modifier 修饰符。
 * @param showProjectInfo 顶部信息条是否显示工程名/类型（全局顶栏已展示时可关闭，避免重复）。
 */
@Composable
fun WizardScreensForKinds(
    state: AppState,
    controller: AppController,
    pagesByKind: Map<ProjectKind, List<WizardPageSpec>>,
    modifier: Modifier = Modifier,
    showProjectInfo: Boolean = true,
) {
    val kind = state.projectKind
    val pages = kind?.let { pagesByKind[it] }
    if (state.document != null && kind != null && !pages.isNullOrEmpty()) {
        WizardShell(
            state = state,
            controller = controller,
            pages = pages,
            modifier = modifier,
            showProjectInfo = showProjectInfo,
        )
        return
    }
    Box(modifier.fillMaxSize().padding(AppSpacing.Xxl), contentAlignment = Alignment.Center) {
        EmptyState(
            title = "这类工程的向导页尚未接入",
            message = "当前工程类型：" + (kind?.label ?: "未打开工程") +
                "。已有向导页的工程类型：" +
                pagesByKind.filterValues { it.isNotEmpty() }.keys.joinToString("、") { it.label },
            icon = Icons.Default.FolderOpen,
            action = {
                ExpressiveButton(
                    text = "返回工作台",
                    onClick = controller::goHome,
                    variant = ExpressiveButtonVariant.Filled,
                )
            },
        )
    }
}
