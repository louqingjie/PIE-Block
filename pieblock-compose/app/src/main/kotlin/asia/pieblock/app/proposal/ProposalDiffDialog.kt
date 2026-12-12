package asia.pieblock.app.proposal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.proposal.ProjectProposal
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors

/**
 * AI 提案差异确认对话框：逐字段展示 before/after，返回「应用」后由调用方执行写入。
 *
 * 对齐 Flutter `ProposalDiffDialog`：
 * - `stale` / `dirty` / 既有校验错误三类警告只提示、不阻断应用；
 * - 差异按改动类型（新增/删除/修改）分组，最多展示 [PROPOSAL_DIFF_MAX_ROWS] 行；
 * - 字段路径用等宽字体，删除值标红、新增值标主题色，缺失的一侧显示「（空）」。
 *
 * @param current 当前工程配置（差异基线）。
 * @param proposal 待应用的提案。
 * @param stale 提案基于旧版本工程。
 * @param dirty 有未保存的内存改动。
 * @param remainingErrors 应用后工程仍会剩下的 error 级问题数。
 * @param onApply 用户点击「应用」。
 * @param onDismiss 用户取消/关闭对话框。
 */
@Composable
fun ProposalDiffDialog(
    current: ProjectConfig,
    proposal: ProjectProposal,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    stale: Boolean = false,
    dirty: Boolean = false,
    remainingErrors: Int = 0,
) {
    val changes = remember(current, proposal) { proposalChanges(current, proposal.document) }
    val visible = remember(changes) { changes.take(PROPOSAL_DIFF_MAX_ROWS) }
    val groups = remember(visible) { groupChanges(visible) }
    val remainingIssues = remember(proposal, remainingErrors) {
        if (remainingErrors <= 0) {
            emptyList()
        } else {
            ProjectValidator.validate(proposal.document.config)
                .issues
                .filter { it.severity == IssueSeverity.Error }
                .take(5)
        }
    }

    AppDialog(
        onDismissRequest = onDismiss,
        title = "AI 改动提案",
        actions = {
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "应用",
                onClick = onApply,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (stale) {
                DiffWarning(
                    icon = Icons.Outlined.History,
                    tone = StatusTone.Warning,
                    text = "提案基于旧版本生成，应用会覆盖此后对工程的改动。",
                )
            }
            if (dirty) {
                DiffWarning(
                    icon = Icons.Outlined.EditNote,
                    tone = StatusTone.Error,
                    text = "当前有未保存的改动，应用提案会覆盖它们。",
                )
            }
            if (remainingErrors > 0) {
                DiffWarning(
                    icon = Icons.Outlined.Info,
                    tone = StatusTone.Info,
                    text = "工程本身还有 $remainingErrors 个校验错误；" +
                        "本提案没有新增错误，应用后这些错误仍会保留。",
                )
                remainingIssues.forEach { issue ->
                    Text(
                        text = "· ${issue.fieldPath}：${issue.message}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, bottom = 2.dp),
                    )
                }
                Spacer(Modifier.height(AppSpacing.Xs))
            }

            Text(
                text = "共 ${changes.size} 处改动",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(AppSpacing.Sm))

            if (visible.isEmpty()) {
                Text(
                    text = "没有可展示的差异",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    groups.forEach { group ->
                        GroupHeader(group)
                        group.changes.forEach { change ->
                            ChangeRow(change)
                        }
                    }
                }
            }
            if (changes.size > visible.size) {
                Spacer(Modifier.height(AppSpacing.Sm))
                Text(
                    text = "还有 ${changes.size - visible.size} 处改动未显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 一类改动的分组标题：「修改 · 3 处」等。 */
@Composable
private fun GroupHeader(group: ProposalChangeGroup) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.Sm, bottom = AppSpacing.Xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.kind.label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${group.changes.size} 处",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 单个字段的差异行：字段路径 + 删除值（before）+ 新增值（after）。 */
@Composable
private fun ChangeRow(change: asia.pieblock.core.proposal.ProposalChange) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = AppSpacing.Xs)) {
        Text(
            text = change.path.ifEmpty { "<root>" },
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.SemiBold,
            ),
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        ValueRow(
            icon = Icons.Outlined.RemoveCircleOutline,
            color = scheme.error,
            text = formatProposalValue(change.before),
        )
        Spacer(Modifier.height(2.dp))
        ValueRow(
            icon = Icons.Outlined.AddCircleOutline,
            color = scheme.primary,
            text = formatProposalValue(change.after),
        )
    }
}

/** before/after 的单行值展示。 */
@Composable
private fun ValueRow(icon: ImageVector, color: androidx.compose.ui.graphics.Color, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = color,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 对话框顶部的非阻断警告行（图标 + 说明）。 */
@Composable
private fun DiffWarning(icon: ImageVector, tone: StatusTone, text: String) {
    val colors = statusToneColors(tone, MaterialTheme.colorScheme)
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = AppSpacing.Sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colors.content,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = colors.content,
        )
    }
}
