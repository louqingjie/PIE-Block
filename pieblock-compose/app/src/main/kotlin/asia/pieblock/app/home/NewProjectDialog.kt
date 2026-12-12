@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import asia.pieblock.app.platform.ProjectFiles
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import java.nio.file.Path
import kotlinx.coroutines.launch

/**
 * 新建工程对话框：选类型、填工程名与保存位置、可选模板工程。
 *
 * 交互对齐 Flutter `home_screen.dart` 的 `_create`：
 * - 工程名与保存位置里的文件名双向同步（改一处另一处跟着变）；
 * - 保存位置可直接编辑，也可点「浏览」调系统另存对话框；
 * - 「载入模板工程」用 `assets/templates/<kind>.pieproj` 的配置替换默认值，
 *   时间戳与向导进度仍按本次创建生成；模板读取失败时由控制器弹错误对话框。
 *
 * @param initialKind FAB 菜单/动作卡带进来的初始类型（对话框内仍可改）。
 * @param defaultDirectory 初始目录（一般取桌面，不存在则主目录）。
 * @param onDismiss 取消/关闭。
 * @param onCreate 确认创建：目标路径、类型、是否载入模板。
 * @param chooseSavePath 打开系统另存对话框（可注入，便于测试/替换实现）。
 */
@Composable
fun NewProjectDialog(
    initialKind: ProjectKind,
    defaultDirectory: Path?,
    onDismiss: () -> Unit,
    onCreate: (Path, ProjectKind, Boolean) -> Unit,
    chooseSavePath: suspend (suggestedName: String, initialDirectory: Path?) -> Path?,
) {
    val defaultName = "我的机器人"
    var kind by remember { mutableStateOf(initialKind) }
    var name by remember { mutableStateOf(defaultName) }
    var pathText by remember {
        mutableStateOf(defaultProjectPath(defaultDirectory, defaultName).toString())
    }
    var useTemplate by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun setName(next: String) {
        name = next
        // 保存位置为空时不要替用户发明路径（与 Flutter 一致）。
        ProjectFiles.replaceFileName(pathText, next)?.let { pathText = it }
    }

    fun setPath(next: String) {
        pathText = next
        ProjectFiles.projectNameFromPathText(next)?.let { name = it }
    }

    fun browse() {
        if (browsing) return
        browsing = true
        scope.launch {
            try {
                val initialDirectory = ProjectFiles.parsePathOrNull(pathText)?.parent
                val chosen = chooseSavePath(ProjectFiles.fileNameFor(name), initialDirectory)
                if (chosen != null) {
                    pathText = chosen.toString()
                    ProjectFiles.projectNameFromPath(chosen)?.let { name = it }
                }
            } finally {
                browsing = false
            }
        }
    }

    val targetPath = ProjectFiles.parsePathOrNull(pathText)
    val canCreate = name.isNotBlank() && targetPath != null && pathText.isNotBlank()

    AppDialog(
        onDismissRequest = onDismiss,
        title = "新建工程",
        actions = {
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            Spacer(Modifier.width(AppSpacing.Sm))
            ExpressiveButton(
                text = "创建工程",
                onClick = {
                    val path = ProjectFiles.parsePathOrNull(pathText) ?: return@ExpressiveButton
                    onCreate(ProjectFiles.normalizeExtension(path), kind, useTemplate)
                },
                enabled = canCreate,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = "工程类型",
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Sm)
            ConnectedButtonGroup(
                segments = ProjectKind.entries.map { projectKind ->
                    ConnectedSegment(
                        value = projectKind,
                        label = projectKind.shortLabel,
                        icon = projectKind.displayIcon,
                    )
                },
                selected = kind,
                onSelect = { kind = it },
                modifier = Modifier.fillMaxWidth(),
            )
            VGap(AppSpacing.Sm)
            Text(
                text = kind.createHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Xl)
            LabeledField(
                label = "工程名称",
                value = name,
                onValueChange = ::setName,
                modifier = Modifier.fillMaxWidth(),
            )
            VGap(AppSpacing.Md)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                LabeledField(
                    label = "保存位置",
                    value = pathText,
                    onValueChange = ::setPath,
                    modifier = Modifier.weight(1f),
                    supporting = "选择或输入完整的 .pieproj 文件路径；已存在的同名文件会被覆盖",
                )
                ExpressiveButton(
                    text = "浏览…",
                    onClick = ::browse,
                    loading = browsing,
                    variant = ExpressiveButtonVariant.Tonal,
                )
            }
            VGap(AppSpacing.Xl)
            ToggleSettingRow(
                title = "载入模板工程",
                subtitle = "用示例配置预填当前类型的全部机器人字段；仍可逐项修改",
                checked = useTemplate,
                onCheckedChange = { useTemplate = it },
            )
            if (useTemplate) {
                VGap(AppSpacing.Md)
                InlineNote(
                    text = "模板会一次性写入全部配置项。初次使用建议先以空白工程跟随引导配置一次，" +
                        "再视需要载入模板；模板读取失败时会中止创建并提示原因。",
                    tone = StatusTone.Warning,
                )
            }
            if (!canCreate) {
                VGap(AppSpacing.Md)
                InlineNote(
                    text = "工程名称不能为空，且保存位置必须是有效的文件路径。",
                    tone = StatusTone.Error,
                )
            }
        }
    }
}
