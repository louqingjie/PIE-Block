@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.DEBUG_PINS
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 调试工程的「检查与摘要」补充卡片（由 common 的 `WizardReviewPage` summary 插槽渲染）。
 *
 * 检查结果本身由 common 页面展示 core-validation 的完整结果；这里补充：
 * 启用项/固定引脚覆盖、按顺序的启用序列、提示音步序说明与摩擦轮渐变说明。
 *
 * @param state 应用状态快照（读取调试配置）。
 */
@Composable
fun DebugReviewSummary(state: AppState) {
    val config = state.document?.debugConfig ?: return
    DebugConfigSummary(config)
}

/** 纯展示的调试配置摘要。 */
@Composable
fun DebugConfigSummary(config: DebugConfig, modifier: Modifier = Modifier) {
    val enabled = DebugEditor.enabledTests(config)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(title = "测试序列概览") {
            KeyValueRow(
                label = "启用项",
                value = "${enabled.size} / ${config.tests.size} 项",
                mono = false,
            )
            KeyValueRow(
                label = "固定引脚",
                value = "${config.tests.map { it.pin }.toSet().count { it in DEBUG_PINS }} / ${DEBUG_PINS.size} 个",
                mono = false,
            )
            KeyValueRow(
                label = "循环方式",
                value = "跑完最后一项自动回到第 1 项",
                mono = false,
            )
            VGap(AppSpacing.Sm)
            WizardInfoNote(DebugEditor.loopDescription())
        }

        WizardSection(
            title = "执行顺序",
            subtitle = "固件按此顺序执行启用项；未启用项跳过。",
            trailing = { PillTag(text = "${enabled.size} 项") },
        ) {
            if (enabled.isEmpty()) {
                WizardWarningNote("尚未启用任何测试项；检查页会拦截生成代码。")
                return@WizardSection
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                enabled.forEachIndexed { index, item ->
                    KeyValueRow(
                        label = "第 ${index + 1} 项 · ${item.pin}",
                        value = DebugEditor.itemSummary(item),
                        mono = false,
                    )
                }
            }
        }

        WizardSection(
            title = "提示音步序",
            subtitle = "上行音型的前 N 个音表示第 N 项（个数即序号）；低音区 1–5 项，高音区 6 项起。",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                enabled.forEachIndexed { index, _ ->
                    KeyValueRow(
                        label = "第 ${index + 1} 项",
                        value = DebugCueGuide.describe(index + 1),
                        mono = false,
                    )
                }
            }
            if (enabled.size > DebugCueGuide.zoneSpan * 2) {
                VGap(AppSpacing.Sm)
                Text(
                    text = "启用超过 10 项时，第 11 项起提示音与第 6–10 项重复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (enabled.any { it.driveType == DebugDriveType.Friction }) {
            WizardSection(
                title = "摩擦轮渐变",
                subtitle = "固件用斜坡逼近目标转速，给摩擦轮留出加速时间。",
            ) {
                Text(
                    text = DebugEditor.frictionRampDescription(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        val duplicates = DebugEditor.duplicatedPins(config)
        val missing = DebugEditor.missingPins(config)
        if (duplicates.isNotEmpty() || missing.isNotEmpty()) {
            WizardSection(title = "需要确认的项") {
                if (missing.isNotEmpty()) {
                    WizardWarningNote("缺少固定引脚：${missing.joinToString("、")}。")
                }
                if (duplicates.isNotEmpty()) {
                    WizardWarningNote("重复引脚：${duplicates.joinToString("、")}。")
                }
            }
        }
    }
}
