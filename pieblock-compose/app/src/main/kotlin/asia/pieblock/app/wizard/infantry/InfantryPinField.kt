@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.infantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.core.model.InfantryPinReassignmentPlan
import asia.pieblock.core.model.InfantryPinReassignmentStrategy
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.theme.AppSpacing

/**
 * 步兵引脚选择字段：下拉选择 + 「目标引脚被占用」时的重分配确认对话框。
 *
 * 选择逻辑全部在 [InfantryEditor.selectPin]/[InfantryEditor.selectFrictionMode]（纯函数、可单测）：
 * 无冲突直接应用；有冲突时把 `InfantryPinReassignmentPlan` 交给下面的对话框，
 * 用户确认「接管 / 交换 / 关闭摩擦轮并占用」后再应用对应结果。
 *
 * 工程/调试任务的引脚控件不复用这里（它们有 PWM 角色表），任务 15 按自己的规则实现。
 *
 * @param label 字段标签（如「IO」「方向」）。
 * @param fieldPath 字段路径（校验问题高亮与检查页跳转用）。
 * @param config 当前步兵配置。
 * @param value 当前引脚；`null` 表示未分配。
 * @param allowedPins 该字段可选引脚（由页面按驱动类型/底盘引脚对算好）。
 * @param onApply 应用新的复合配置（引脚重分配可能同时改多个字段）。
 * @param enabled 是否可交互（例如驱动类型未选择时禁用引脚选择）。
 */
@Composable
fun InfantryPinField(
    label: String,
    fieldPath: String,
    config: InfantryConfig,
    value: String?,
    allowedPins: List<String>,
    onApply: (InfantryConfig) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var pendingPlan by remember { mutableStateOf<InfantryPinReassignmentPlan?>(null) }
    val choices = remember(config, fieldPath, value, allowedPins) {
        pinChoices(config, fieldPath, value, allowedPins)
    }
    WizardSelectField<String>(
        label = label,
        value = value,
        options = choices,
        onValueChange = { pin ->
            if (pin != value) {
                when (val outcome = InfantryEditor.selectPin(config, fieldPath, pin)) {
                    is InfantryEditor.PinOutcome.Apply -> onApply(outcome.config)
                    is InfantryEditor.PinOutcome.Confirm -> pendingPlan = outcome.plan
                    InfantryEditor.PinOutcome.Ignore -> Unit
                }
            }
        },
        fieldPath = fieldPath,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        allowNull = true,
        nullLabel = "未分配",
    )
    pendingPlan?.let { plan ->
        InfantryPinConflictDialog(
            plan = plan,
            sourceLabel = fieldLabel(fieldPath),
            onDismiss = { pendingPlan = null },
            onChoose = { strategy ->
                InfantryEditor.optionResult(plan, strategy)?.let(onApply)
                pendingPlan = null
            },
        )
    }
}

/** 摩擦轮类型选择：启用无刷电调时若 P64/P66 被占用，弹确认后接管。 */
@Composable
fun InfantryFrictionModeField(
    config: InfantryConfig,
    onApply: (InfantryConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingPlan by remember { mutableStateOf<InfantryPinReassignmentPlan?>(null) }
    WizardSelectField<FrictionMode>(
        label = "摩擦轮类型",
        value = config.frictionMode,
        options = listOf(
            FrictionMode.BrushlessEsc to "无刷电调",
            FrictionMode.Disabled to "不使用",
        ),
        onValueChange = { mode ->
            when (val outcome = InfantryEditor.selectFrictionMode(config, mode)) {
                is InfantryEditor.FrictionOutcome.Apply -> onApply(outcome.config)
                is InfantryEditor.FrictionOutcome.Confirm -> pendingPlan = outcome.plan
                InfantryEditor.FrictionOutcome.Ignore -> Unit
            }
        },
        fieldPath = "controls.friction_mode",
        modifier = modifier.fillMaxWidth(),
        allowNull = true,
        nullLabel = "未选择",
    )
    pendingPlan?.let { plan ->
        val occupants = plan.occupants
            .flatMap { it.ownerLabels }
            .toSet()
            .joinToString("、")
        AppDialog(
            onDismissRequest = { pendingPlan = null },
            title = "P64/P66 已被占用",
            actions = {
                ExpressiveButton(
                    text = "取消",
                    onClick = { pendingPlan = null },
                    variant = ExpressiveButtonVariant.Text,
                )
                ExpressiveButton(
                    text = "解除占用并启用",
                    onClick = {
                        InfantryEditor.optionResult(
                            plan,
                            InfantryPinReassignmentStrategy.EnableFrictionAndTakeOver,
                        )?.let(onApply)
                        pendingPlan = null
                    },
                    variant = ExpressiveButtonVariant.Filled,
                )
            },
        ) {
            Text(
                text = "启用无刷电调摩擦轮需要固定使用 P64/P66，当前占用者为 $occupants。" +
                    "确认后这些设备将变为未分配（已有摩擦轮参数保留）。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 引脚重分配确认对话框：按计划里可用的策略给出按钮。 */
@Composable
private fun InfantryPinConflictDialog(
    plan: InfantryPinReassignmentPlan,
    sourceLabel: String,
    onDismiss: () -> Unit,
    onChoose: (InfantryPinReassignmentStrategy) -> Unit,
) {
    val target = InfantryPinPlanner.normalizePin(plan.targetPin)
    val occupantLabels = plan.occupants.flatMap { it.ownerLabels }.toSet().joinToString("、")
    val disablesFriction = plan.supports(InfantryPinReassignmentStrategy.DisableFrictionAndTakeOver)
    val canSwap = plan.supports(InfantryPinReassignmentStrategy.Swap)
    AppDialog(
        onDismissRequest = onDismiss,
        title = "$target 已被占用",
        actions = {
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            if (disablesFriction) {
                ExpressiveButton(
                    text = "关闭摩擦轮并占用",
                    onClick = {
                        onChoose(InfantryPinReassignmentStrategy.DisableFrictionAndTakeOver)
                    },
                    variant = ExpressiveButtonVariant.Filled,
                )
            } else {
                ExpressiveButton(
                    text = "占用并解除原分配",
                    onClick = { onChoose(InfantryPinReassignmentStrategy.TakeOver) },
                    variant = ExpressiveButtonVariant.Outlined,
                )
                if (canSwap) {
                    ExpressiveButton(
                        text = "交换引脚",
                        onClick = { onChoose(InfantryPinReassignmentStrategy.Swap) },
                        variant = ExpressiveButtonVariant.Filled,
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            Text(
                text = if (disablesFriction) {
                    "$sourceLabel 要使用 $target，但该引脚由固定摩擦轮占用。" +
                        "确认后将关闭摩擦轮并保留已有摩擦轮参数。"
                } else {
                    "$sourceLabel 要使用 $target，当前由 $occupantLabels 占用。" +
                        if (canSwap) {
                            "可以交换双方引脚，或让原设备暂时未分配。"
                        } else {
                            "当前引脚无法合法交换，只能让原设备暂时未分配。"
                        }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "字段：${plan.fieldPath}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 下拉选项：允许的引脚 + 当前值（旧存档里可能是不在候选内的历史引脚）+ 未分配。
 *
 * @param current 当前引脚；不在候选里时仍保留一条，避免下拉显示原文串。
 */
private fun pinChoices(
    config: InfantryConfig,
    fieldPath: String,
    current: String?,
    allowedPins: List<String>,
): List<Pair<String?, String>> = buildList {
    add(null to "未分配")
    val pins = buildList {
        if (current != null && current !in allowedPins) add(current)
        addAll(allowedPins)
    }
    for (pin in pins) {
        val occupant = InfantryEditor.pinOccupantLabel(config, fieldPath, pin)
        add(pin to if (occupant == null) pin else "$pin · $occupant 占用")
    }
}

/**
 * 字段路径 → 界面标签（引脚冲突对话框里的「X 要使用 Y」文案用）。
 *
 * 只覆盖步兵配置会出现的路径；未知路径原样返回。
 */
fun fieldLabel(fieldPath: String): String = when (fieldPath) {
    "chassis.left_front.pin" -> "左前轮 IO"
    "chassis.left_rear.pin" -> "左后轮 IO"
    "chassis.right_front.pin" -> "右前轮 IO"
    "chassis.right_rear.pin" -> "右后轮 IO"
    "mechanism.feeder_pin" -> "拨弹电机 IO"
    else -> {
        val axis = InfantryPinPlanner.parseAxisPath(fieldPath)
        if (axis != null) "${InfantryPinPlanner.axisLabel(axis.yaw, axis.index)} IO" else fieldPath
    }
}
