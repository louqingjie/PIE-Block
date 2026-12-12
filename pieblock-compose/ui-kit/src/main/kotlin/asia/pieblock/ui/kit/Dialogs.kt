@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import asia.pieblock.ui.theme.AppElevation

/**
 * 应用统一的对话框壳。
 *
 * 使用 M3E 的 extraLarge(28dp) 圆角与 `surfaceContainerHigh` 容器；由于
 * 该容器与 filled 输入框的填充色只差两个色阶，壳内会把
 * `LocalLabeledFieldVariant` 切到 Outlined，让 [LabeledField] 自动使用
 * 描边变体（这正是 Flutter `AppDialog` 的同一处理）。
 *
 * @param onDismissRequest 点击遮罩/按 Esc 的关闭回调。
 * @param title 标题；null 表示不显示。
 * @param actions 底部操作区；默认右对齐。
 * @param content 内容区（可放表单、列表、说明）。
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        CompositionLocalProvider(LocalLabeledFieldVariant provides LabeledFieldVariant.Outlined) {
            Surface(
                modifier = modifier.widthIn(min = 320.dp, max = 560.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = AppElevation.Overlay,
            ) {
                Column(Modifier.padding(24.dp)) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    content()
                    Spacer(Modifier.height(24.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/**
 * 确认对话框：标题 + 一句说明 + 取消/确认两个按钮。
 *
 * 只封装布局，不做任何业务判断；事务由调用方在 onConfirm 里执行。
 *
 * @param title 标题。
 * @param message 说明文字。
 * @param onConfirm 确认回调。
 * @param onDismiss 取消/关闭回调。
 * @param confirmLabel 确认按钮文案。
 * @param dismissLabel 取消按钮文案。
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String = "确定",
    dismissLabel: String = "取消",
) {
    AppDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = title,
        actions = {
            ExpressiveButton(
                text = dismissLabel,
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            Spacer(Modifier.width(8.dp))
            ExpressiveButton(
                text = confirmLabel,
                onClick = onConfirm,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
