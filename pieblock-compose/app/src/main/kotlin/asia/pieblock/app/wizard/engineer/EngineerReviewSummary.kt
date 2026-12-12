@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.engineer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardGroupDivider
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 工程项目的「检查与摘要」补充卡片（由 [asia.pieblock.app.wizard.common.WizardReviewPage]
 * 的 `summary` 插槽渲染）。
 *
 * 检查结果本身由 common 页面按 [asia.pieblock.core.validation.ProjectValidator] 的完整结果
 * 展示；这里只补充工程特有的配置概览：PWM 分组、模式/切换策略、底盘、动作表、
 * 表达式行、摩擦轮满油转速与引脚占用。
 *
 * @param state 应用状态快照（读取工程配置）。
 */
@Composable
fun EngineerReviewSummary(state: AppState) {
    val config = state.document?.engineerConfig ?: return
    EngineerConfigSummary(config)
}

/** 纯展示的工程配置摘要（供检查页与后续可能的独立摘要页复用）。 */
@Composable
fun EngineerConfigSummary(config: EngineerConfig, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(title = "配置概览") {
            KeyValueRow("PWM 分组频率", EngineerEditor.pwmSummary(config), mono = false)
            KeyValueRow("模式切换", EngineerEditor.switchSummary(config), mono = false)
            KeyValueRow(
                label = "底盘控制",
                value = if (config.chassis.enabled) {
                    "已启用 · 普通 ${config.chassis.normalSpeed ?: "未填写"} · " +
                        "冲刺 ${config.chassis.sprintSpeed ?: "未填写"}"
                } else {
                    "未启用（动作行/表达式直接控制输出）"
                },
                mono = false,
            )
            KeyValueRow(
                label = "动作映射",
                value = "${EngineerEditor.availableModeCount(config)} 个模式 · " +
                    "${EngineerEditor.actionCount(config)} 个动作 · " +
                    "${EngineerEditor.tableCount(config)} 张动作表",
                mono = false,
            )
            KeyValueRow(
                label = "表达式/变量行",
                value = "${EngineerEditor.expressionRowCount(config)} 行",
                mono = false,
            )
        }

        WizardSection(
            title = "模式明细",
            subtitle = "每个模式拥有独立的动作行与动作表；切换模式后只有当前模式生效。",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                for (index in 0 until EngineerEditor.availableModeCount(config)) {
                    KeyValueRow(
                        label = EngineerEditor.modeName(index),
                        value = EngineerEditor.modeSummary(config, index),
                        mono = false,
                    )
                }
            }
        }

        val friction = EngineerEditor.allOutputPins().filter {
            EngineerEditor.roleOf(config, it) == asia.pieblock.core.model.PinRole.Friction
        }
        if (friction.isNotEmpty()) {
            WizardSection(
                title = "摩擦轮",
                subtitle = "摩擦轮安全栈：目标油门按满油 duty 换算，并由固件斜坡逼近。",
            ) {
                Text(
                    text = EngineerEditor.frictionSummary(config),
                    style = MaterialTheme.typography.bodyMedium,
                )
                VGap(AppSpacing.Sm)
                WizardInfoNote(
                    "跟摩擦轮有关的动作必须使用「启停/油门单次/油门持续/摇杆油门」专用控制方式；" +
                        "同一配置里混用旧控制方式会被检查页拦截。",
                )
            }
        }

        val expressions = EngineerEditor.expressionRows(config)
        if (expressions.isNotEmpty()) {
            WizardSection(
                title = "表达式与变量",
                subtitle = "表达式在生成代码前由 core-validation 做语法与变量类型检查。",
                trailing = { asia.pieblock.ui.kit.PillTag(text = "${expressions.size} 行") },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    expressions.forEach { entry ->
                        val output = when (entry.outputKind) {
                            ActionOutputKind.Integer -> "整数变量 ${entry.variableName ?: "未命名"}"
                            ActionOutputKind.Rational -> "有理数变量 ${entry.variableName ?: "未命名"}"
                            ActionOutputKind.Pin -> "表达式 → 引脚"
                        }
                        Text(
                            text = "${EngineerEditor.modeName(entry.modeIndex)} · " +
                                "第 ${entry.actionIndex + 1} 行 · $output",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = entry.expression ?: "（表达式未填写）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val usedPins = EngineerEditor.pinUsage(config).filter { it.used }
        if (usedPins.isNotEmpty()) {
            WizardSection(
                title = "引脚占用",
                subtitle = "底盘、动作行与动作表的引脚引用；冲突会在上方检查结果里点名。",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                    usedPins.forEachIndexed { index, row ->
                        if (index > 0) WizardGroupDivider()
                        KeyValueRow(
                            label = "${row.pin} · ${row.roleLabel}",
                            value = row.usageSummary(),
                            mono = false,
                        )
                    }
                }
            }
        }
    }
}
