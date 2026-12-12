@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.RobotConfig
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors

/**
 * 检查与摘要页（四类工程通用）：ProjectValidator 的完整结果 + 各工程类型自己的配置概览。
 *
 * - 问题列表按 severity 着色（error 红、warning 橙），每条带所属步骤标签与「前往」动作；
 *   点击调 [LocalWizardHost] 的 `jumpToIssue`，由外壳切到对应步骤并高亮字段路径。
 * - 摘要区通过 [summary] 插槽注入（步兵传 `InfantryReviewSummary`），不传时显示通用概览。
 * - 检查通过时给出「预览生成代码」快捷入口（切到「生成代码」步骤）。
 *
 * 注意：core-model 的 [IssueSeverity] 只有 error / warning 两档（没有 info）；
 * 「必填/取值」由 [asia.pieblock.core.model.ValidationIssueKind] 区分，只影响文案前缀。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器（页面动作统一走 [LocalWizardHost]，保留参数以便后续扩展）。
 * @param modifier 修饰符。
 * @param summary 配置概览插槽；`null` 时使用通用概览。
 */
@Composable
fun WizardReviewPage(
    state: AppState,
    controller: AppController,
    modifier: Modifier = Modifier,
    summary: (@Composable () -> Unit)? = null,
) {
    val host = LocalWizardHost.current
    val validation = host.validation
    val kind = state.projectKind ?: ProjectKind.Infantry
    val issues = validation.issues

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(
            title = "检查结果",
            subtitle = "生成前完成跨页面检查；点击问题可返回对应步骤并定位字段。",
        ) {
            CountPills(
                errorCount = validation.errorCount,
                warningCount = validation.warningCount,
                passed = validation.ok,
            )
            VGap(AppSpacing.Md)
            if (issues.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = statusToneColors(StatusTone.Success, MaterialTheme.colorScheme).content,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "配置检查通过，可以生成代码",
                        style = MaterialTheme.typography.bodyLargeEmphasized,
                        color = statusToneColors(StatusTone.Success, MaterialTheme.colorScheme).content,
                        modifier = Modifier.weight(1f),
                    )
                    ExpressiveButton(
                        text = "预览生成代码",
                        onClick = { host.requestStep(WizardSteps.codeIndex(kind)) },
                        variant = ExpressiveButtonVariant.Outlined,
                        leadingIcon = Icons.Default.Code,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    issues.forEach { issue ->
                        WizardIssueRow(
                            issue = issue,
                            stepLabel = WizardSteps.label(kind, WizardGate.stepIndex(kind, issue.stepId)),
                            onJump = { host.jumpToIssue(issue) },
                        )
                    }
                }
                VGap(AppSpacing.Md)
                if (validation.hasErrors) {
                    WizardErrorNote(
                        "有 ${validation.errorCount} 个错误会阻断生成代码，修正后即可继续。",
                    )
                } else {
                    WizardWarningNote(
                        "有 ${validation.warningCount} 个警告，不阻断生成但建议复查。",
                    )
                }
                VGap(AppSpacing.Sm)
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    ExpressiveButton(
                        text = "预览生成代码",
                        onClick = { host.requestStep(WizardSteps.codeIndex(kind)) },
                        variant = ExpressiveButtonVariant.Outlined,
                        leadingIcon = Icons.Default.Code,
                    )
                    ExpressiveButton(
                        text = "重新检查",
                        onClick = { host.requestStep(WizardSteps.reviewIndex(kind)) },
                        variant = ExpressiveButtonVariant.Text,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
            summary?.invoke() ?: WizardGenericSummary(state)
        }
    }
}

/** 检查结果计数胶囊组：错误 / 警告 / 通过。 */
@Composable
fun CountPills(errorCount: Int, warningCount: Int, passed: Boolean, modifier: Modifier = Modifier) {
    val errorColors = statusToneColors(StatusTone.Error, MaterialTheme.colorScheme)
    val warningColors = statusToneColors(StatusTone.Warning, MaterialTheme.colorScheme)
    val successColors = statusToneColors(StatusTone.Success, MaterialTheme.colorScheme)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
        if (errorCount > 0) {
            PillTag(
                text = "错误 $errorCount",
                container = errorColors.container,
                contentColor = errorColors.onContainer,
            )
        }
        if (warningCount > 0) {
            PillTag(
                text = "警告 $warningCount",
                container = warningColors.container,
                contentColor = warningColors.onContainer,
            )
        }
        if (passed) {
            PillTag(
                text = "检查通过",
                container = successColors.container,
                contentColor = successColors.onContainer,
            )
        }
    }
}

/** 校验问题行：severity 着色 + 文案 + 字段路径 + 所属步骤标签 + 跳转动作。 */
@Composable
fun WizardIssueRow(
    issue: ValidationIssue,
    stepLabel: String,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tone = issueTone(issue)
    val colors = statusToneColors(tone, MaterialTheme.colorScheme)
    val icon: ImageVector =
        if (issue.severity == IssueSeverity.Error) Icons.Default.Error else Icons.Default.Warning
    Surface(
        onClick = onJump,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.container.copy(alpha = 0.55f),
        contentColor = colors.onContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        ) {
            Icon(icon, contentDescription = null, tint = colors.content, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${issueKindLabel(issue.kind)}：${issue.message}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onContainer,
                )
                Text(
                    text = issue.fieldPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PillTag(text = stepLabel)
            Text(
                text = "前往",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.content,
            )
        }
    }
}

/** 通用配置概览：机器人工程的遥控器/底盘 + 向导进度；非机器人工程只有进度。 */
@Composable
fun WizardGenericSummary(state: AppState, modifier: Modifier = Modifier) {
    val kind = state.projectKind ?: return
    val config = state.document?.config
    WizardSection(title = "配置概览", modifier = modifier) {
        if (config is RobotConfig) {
            KeyValueRow("遥控器通道", intOrPlaceholder(config.remote.channel), mono = false)
            KeyValueRow("摇杆死区", intOrPlaceholder(config.remote.deadzone), mono = false)
            KeyValueRow(
                label = "底盘控制",
                value = if (config.chassis.enabled) "已启用" else "未启用",
                mono = false,
            )
            if (config.chassis.enabled) {
                KeyValueRow(
                    label = "底盘速度",
                    value = "普通 ${intOrPlaceholder(config.chassis.normalSpeed)} · " +
                        "冲刺 ${intOrPlaceholder(config.chassis.sprintSpeed)}",
                    mono = false,
                )
                KeyValueRow(
                    label = "转向",
                    value = (if (config.chassis.turnReversed) "反向" else "标准") +
                        " · 灵敏度 ${config.chassis.turnSensitivity}%",
                    mono = false,
                )
            }
        }
        KeyValueRow(
            label = "向导进度",
            value = "${state.document?.guideProgress?.visitedStepIds?.size ?: 0} / " +
                "${WizardSteps.count(kind)} · 当前 ${state.currentStepId ?: "-"}",
            mono = false,
        )
    }
}
