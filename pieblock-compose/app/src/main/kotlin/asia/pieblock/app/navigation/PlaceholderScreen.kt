@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone

/**
 * 未接入路由的占位页：说明「该页面由后续任务接入」，并提供返回工作台/进入向导的按钮。
 *
 * 保持可编译+可运行，让外壳在完整页面跟进之前就能被启动验收。
 */
@Composable
fun PlaceholderScreen(route: AppRoute, state: AppState, controller: AppController) {
    Column(Modifier.fillMaxSize().padding(AppSpacing.Xxl)) {
        PageHeader(
            title = route.label,
            description = route.description.ifEmpty { "占位页面：内容由后续任务接入。" },
            trailing = { PillTag("待接入") },
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                title = "「${route.label}」还未接入",
                message = "路由与状态 API 已就绪；wizard / code / deploy / music / proposal 任务" +
                    "注册页面实现后会替换本占位页。",
                icon = Icons.Default.Construction,
                modifier = Modifier.widthIn(max = 640.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
                        ExpressiveButton(
                            text = "返回工作台",
                            onClick = controller::goHome,
                            leadingIcon = Icons.Default.Dashboard,
                            variant = ExpressiveButtonVariant.Tonal,
                        )
                        if (state.hasProject) {
                            ExpressiveButton(
                                text = "打开向导",
                                onClick = { controller.navigate(AppRoute.Wizard) },
                                leadingIcon = Icons.Default.PlayArrow,
                            )
                        }
                    }
                    Text(
                        text = "当前工程：${state.projectName} · 保存状态：${state.saveStatus.label ?: "未修改"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
