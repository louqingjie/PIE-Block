@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import asia.pieblock.app.deploy.DeployPage
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState

/**
 * 向导「烧录」步骤：直接复用 app/deploy 包的真实烧录页（SDCC/Keil 构建、产物缓存、
 * HEX 校验、HID 检测与烧录进度、udev 提示）。步兵/工程/调试三类工程共用，
 * 步骤栏与底部导航仍由 [WizardShell] 提供。
 *
 * 页面内部已处理无工程/工具链缺失/无设备等空状态，因此这里不再维护占位实现。
 */
@Composable
fun WizardDeployPage(
    state: AppState,
    controller: AppController,
    modifier: Modifier = Modifier,
) {
    DeployPage(state = state, controller = controller)
}
