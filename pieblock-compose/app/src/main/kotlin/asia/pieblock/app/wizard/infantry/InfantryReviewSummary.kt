@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.infantry

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardGenericSummary
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.intOrPlaceholder
import asia.pieblock.app.wizard.common.pinRoleLabel
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 步兵「检查与摘要」页的配置概览插槽内容（由 [asia.pieblock.app.wizard.common.WizardReviewPage]
 * 在问题列表下方渲染）。
 *
 * 摘要只做只读汇总：遥控器/底盘/云台/拨弹/摩擦轮 + 引脚占用表（来自
 * [InfantryPinPlanner.derive]，同侧轮子共享 IO 时合并显示）。
 *
 * @param state 应用状态快照（读当前步兵配置）。
 */
@Composable
fun InfantryReviewSummary(state: AppState, modifier: Modifier = Modifier) {
    val config = state.infantryConfig
    if (config == null) {
        WizardGenericSummary(state, modifier)
        return
    }
    val assignments = remember(config) { InfantryPinPlanner.derive(config) }
    RobotSummary(config = config, modifier = modifier)
    VGap(AppSpacing.Lg)
    PinSummary(config = config, assignments = assignments, modifier = modifier)
}

@Composable
private fun RobotSummary(config: InfantryConfig, modifier: Modifier) {
    WizardSection(title = "机器人摘要", modifier = modifier, subtitle = "当前配置的只读概览。") {
        KeyValueRow(
            label = "遥控器",
            value = "通道 ${intOrPlaceholder(config.remote.channel)} · " +
                "死区 ${intOrPlaceholder(config.remote.deadzone)}",
            mono = false,
        )
        KeyValueRow(
            label = "四轮底盘",
            value = if (config.chassis.enabled) {
                "普通 ${intOrPlaceholder(config.chassis.normalSpeed)} · " +
                    "冲刺 ${intOrPlaceholder(config.chassis.sprintSpeed)} · " +
                    (if (config.chassis.turnReversed) "转向反向" else "转向标准") +
                    " · 灵敏度 ${config.chassis.turnSensitivity}%"
            } else {
                "未启用（步兵项目必须启用）"
            },
            mono = false,
        )
        KeyValueRow(
            label = "云台",
            value = "Yaw ${InfantryEditor.actuatorSummary(config, yaw = true)} · " +
                "Pitch ${InfantryEditor.actuatorSummary(config, yaw = false)} · " +
                "灵敏度 ${config.yawSensitivity}% / ${config.pitchSensitivity}%",
            mono = false,
        )
        KeyValueRow(label = "拨弹", value = InfantryEditor.feedSummary(config), mono = false)
        KeyValueRow(label = "摩擦轮", value = InfantryEditor.frictionSummary(config), mono = false)
        KeyValueRow(
            label = "频率",
            value = "PWMA 50 Hz · PWMB 10000 Hz（步兵生成代码固定）",
            mono = false,
        )
    }
}

@Composable
private fun PinSummary(
    config: InfantryConfig,
    assignments: Map<String, asia.pieblock.core.model.PinAssignment>,
    modifier: Modifier,
) {
    WizardSection(
        title = "引脚占用",
        modifier = modifier,
        subtitle = "同侧前后轮可以共享 IO；摩擦轮固定占用 P64/P66。",
        trailing = {
            if (assignments.isNotEmpty()) {
                asia.pieblock.ui.kit.PillTag(text = "共 ${assignments.size} 个")
            }
        },
    ) {
        if (assignments.isEmpty()) {
            Text(
                text = "尚未分配任何引脚。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            assignments.forEach { (pin, assignment) ->
                KeyValueRow(
                    label = pin,
                    value = "${assignment.ownerLabel} · ${pinRoleLabel(assignment.role)}",
                    mono = false,
                )
            }
        }
        VGap(AppSpacing.Sm)
        WizardInfoNote(
            "占用表按 core-model 的步兵引脚规则推导；修改 IO 时若有冲突，引脚选择器会给出" +
                "「接管 / 交换 / 关闭摩擦轮」的可选方案。",
        )
    }
}
