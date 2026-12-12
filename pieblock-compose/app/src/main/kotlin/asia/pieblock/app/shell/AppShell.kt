@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import asia.pieblock.app.navigation.AppScreenRegistry
import asia.pieblock.app.navigation.PlaceholderScreen
import asia.pieblock.app.proposal.ProposalBannerHost
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone

/**
 * 应用外壳：顶栏 + 当前路由页面 + 全局提示/错误浮层。
 *
 * [screens] 是路由 → 页面的注册表：Home/Settings 默认已接真实页面，
 * Wizard/Music/Code/Deploy/Proposal 由后续任务通过 [AppScreenRegistry.register]
 * 覆盖；未注册时退回 [PlaceholderScreen]，保证任何路由都能渲染。
 */
@Composable
fun AppShell(controller: AppController, screens: AppScreenRegistry) {
    val state = controller.state
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AppTopBar(state, controller)
        Hairline(alpha = 0.35f)
        ProposalBannerHost(state = state, controller = controller)
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.message?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineNote(text = message, modifier = Modifier.weight(1f), tone = StatusTone.Info)
                HGap(AppSpacing.Sm)
                IconActionButton(
                    icon = Icons.Default.Close,
                    contentDescription = "关闭提示",
                    onClick = controller::clearMessage,
                )
            }
        }
        Box(Modifier.weight(1f)) {
            AnimatedContent(
                targetState = state.route,
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(140))
                },
                label = "app-route",
            ) { route ->
                val screen = screens.screenFor(route)
                if (screen != null) {
                    screen.Content(state, controller)
                } else {
                    PlaceholderScreen(route, state, controller)
                }
            }
        }
    }
    state.error?.let { error ->
        AppErrorDialog(error = error, onDismiss = controller::dismissError)
    }
}

/** 全局错误对话框：标题 + 原文（[ProjectFormatException] 等异常文案已经是人话）。 */
@Composable
fun AppErrorDialog(error: AppError, onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = error.title,
        actions = {
            ExpressiveButton(
                text = "关闭",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Text(
            text = error.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
