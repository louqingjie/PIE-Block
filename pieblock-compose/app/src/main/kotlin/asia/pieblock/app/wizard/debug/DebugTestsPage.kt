@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 调试工程的「测试序列」步骤（步骤 ID `tests`，与 `ProjectKind.Debug.steps` 对齐）。
 *
 * 对齐 Flutter `_DebugTestsPage`：
 * - 十路固定引脚（P60/P62/P64/P66/P74/P75/P76/P77/MP03/MP74）各有一项，顺序可调；
 * - 每项可启用/停用、复制到源项正下方、切换驱动类型（主控板只有舵机，P64/P66
 *   额外支持摩擦轮）；
 * - 电机/舵机填带符号速度/角度与测试时长；摩擦轮直接填目标转速（duty），
 *   固件用斜坡渐变逼近目标，因此不显示测试时长；
 * - 页首说明步序提示音：上行音型前 N 个音表示第 N 项，第 1–5 项低音区、第 6 项起高音区。
 *
 * 试听 Q 版在 Compose 端未接音频后端，保留「试听占位」按钮与音型说明；
 * 生成代码仍按 core-codegen 的提示音方案写入固件。
 *
 * @param state 应用状态快照（读取调试配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun DebugTestsPage(state: AppState, controller: AppController) {
    val config = state.document?.debugConfig ?: return
    fun update(next: DebugConfig) = controller.updateConfig(next)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        DebugCueSection(config)
        DebugSequenceSection(config, ::update)
    }
}

/** 「进度提示音」说明 + 试听占位。 */
@Composable
private fun DebugCueSection(config: DebugConfig) {
    val enabled = DebugEditor.enabledCount(config)
    WizardSection(
        title = "进度提示音",
        subtitle = "固件在每项测试开始前先播步序音：上行音型的前 N 个音表示第 N 项，" +
            "个数即序号；第 1–5 项低音区，第 6 项起高音区。",
        trailing = { PillTag(text = "试听占位") },
    ) {
        Text(
            text = DebugEditor.loopDescription(),
            style = MaterialTheme.typography.bodyMedium,
        )
        VGap(AppSpacing.Md)
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
            for (index in 1..enabled.coerceIn(1, 10)) {
                KeyValueRow(
                    label = "第 $index 项",
                    value = DebugCueGuide.describe(index),
                    mono = false,
                )
            }
        }
        if (enabled > 10) {
            VGap(AppSpacing.Sm)
            WizardInfoNote(
                "启用超过 10 项时，第 11 项起提示音与第 6–10 项重复，请以页面序号为准。",
            )
        }
        VGap(AppSpacing.Md)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            ExpressiveButton(
                text = "试听（待接入音频）",
                onClick = {},
                variant = ExpressiveButtonVariant.Outlined,
                enabled = false,
                leadingIcon = Icons.Default.PlayArrow,
            )
            Text(
                text = "Compose 桌面端尚未接入音频后端；音型与固件 DebugCues 完全一致。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 十路测试序列列表。 */
@Composable
private fun DebugSequenceSection(config: DebugConfig, onUpdate: (DebugConfig) -> Unit) {
    val enabled = DebugEditor.enabledCount(config)
    WizardSection(
        title = "测试序列",
        subtitle = "启用需要测试的引脚并调整顺序。固件会按此顺序逐项执行，" +
            "跑完最后一项自动回到第 1 项，如此循环。",
        trailing = { PillTag(text = "已启用 $enabled / ${config.tests.size} 项") },
    ) {
        if (enabled == 0) {
            WizardWarningNote("至少启用一个调试项目；全部停用时检查页会拦截生成代码。")
        }
        val duplicates = DebugEditor.duplicatedPins(config)
        if (duplicates.isNotEmpty()) {
            VGap(AppSpacing.Sm)
            WizardWarningNote(
                "以下引脚在序列中重复出现：${duplicates.joinToString("、")}；" +
                    "重复项会按顺序执行两次，请确认是否符合测试意图。",
            )
        }
        val missing = DebugEditor.missingPins(config)
        if (missing.isNotEmpty()) {
            VGap(AppSpacing.Sm)
            WizardWarningNote(
                "缺少固定引脚：${missing.joinToString("、")}；调试序列必须包含全部十个固定引脚。",
            )
        }
    }

    if (config.tests.isEmpty()) {
        WizardInfoNote("当前没有测试项；请重新创建调试工程或从模板载入。")
        return
    }
    config.tests.forEachIndexed { index, item ->
        DebugTestItemCard(
            config = config,
            index = index,
            item = item,
            canMoveUp = index > 0,
            canMoveDown = index < config.tests.lastIndex,
            onUpdate = onUpdate,
        )
    }
}

/** 单个测试项卡片。 */
@Composable
private fun DebugTestItemCard(
    config: DebugConfig,
    index: Int,
    item: DebugTestItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUpdate: (DebugConfig) -> Unit,
) {
    val base = "tests.$index"
    val driveChoices = DebugEditor.driveChoices(item.pin)
    WizardSection(
        title = "第 ${index + 1} 项 · ${item.pin}",
        subtitle = if (item.enabled) DebugEditor.itemSummary(item) else "未启用",
        trailing = { PillTag(text = if (item.enabled) "已启用" else "未启用") },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
        ) {
            ExpressiveButton(
                text = "上移",
                onClick = { onUpdate(DebugEditor.moveUp(config, index)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveUp,
                leadingIcon = Icons.Default.ArrowUpward,
            )
            ExpressiveButton(
                text = "下移",
                onClick = { onUpdate(DebugEditor.moveDown(config, index)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveDown,
                leadingIcon = Icons.Default.ArrowDownward,
            )
            ExpressiveButton(
                text = "复制",
                onClick = { onUpdate(DebugEditor.duplicate(config, index)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.ContentCopy,
            )
            ToggleSettingRow(
                title = "启用本项",
                modifier = Modifier.weight(1f),
                checked = item.enabled,
                onCheckedChange = { onUpdate(DebugEditor.withEnabled(config, index, it)) },
            )
        }
        if (!item.enabled) return@WizardSection
        VGap(AppSpacing.Md)
        WizardSelectField(
            label = "驱动类型",
            value = item.driveType,
            options = driveChoices.map { it to DebugEditor.driveLabel(it) },
            onValueChange = { drive -> onUpdate(DebugEditor.withDriveType(config, index, drive)) },
            fieldPath = "$base.drive_type",
            nullLabel = "未选择驱动",
        )
        if (item.pin == "P64" || item.pin == "P66") {
            VGap(AppSpacing.Xs)
            WizardInfoNote("P64/P66 额外支持摩擦轮；摩擦轮项直接填目标转速（duty）。")
        } else if (item.pin == "MP03" || item.pin == "MP74") {
            VGap(AppSpacing.Xs)
            WizardInfoNote("主控板舵机口 MP03/MP74 只支持舵机。")
        }
        VGap(AppSpacing.Md)
        WizardFieldPair(
            first = {
                WizardNumberField(
                    label = DebugEditor.valueLabel(item.driveType),
                    value = item.value,
                    onValueChange = { value -> onUpdate(DebugEditor.withValue(config, index, value)) },
                    fieldPath = "$base.value",
                    suffix = DebugEditor.valueSuffix(item.driveType),
                    signed = DebugEditor.valueSigned(item.driveType),
                    supporting = DebugEditor.valueRangeHint(item.driveType),
                )
            },
            second = {
                if (DebugEditor.usesDuration(item.driveType)) {
                    WizardNumberField(
                        label = "测试时长",
                        value = item.durationMs,
                        onValueChange = { duration ->
                            if (duration != null) onUpdate(DebugEditor.withDurationMs(config, index, duration))
                        },
                        fieldPath = "$base.duration_ms",
                        suffix = "ms",
                        supporting = DebugEditor.durationRangeHint(),
                    )
                }
            },
        )
        if (item.driveType == DebugDriveType.Friction) {
            VGap(AppSpacing.Sm)
            WizardInfoNote(DebugEditor.frictionRampDescription())
            VGap(AppSpacing.Sm)
            KeyValueRow(
                label = "渐变参数",
                value = "激活等待 1000 ms → 斜坡 1500 ms 逼近目标 → 回落 0（固件 #define）",
                mono = false,
            )
        }
        if (item.enabled && item.driveType == null) {
            VGap(AppSpacing.Sm)
            Text(
                text = "请选择驱动类型后再填写测试数值。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
