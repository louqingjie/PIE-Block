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
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardFieldTriple
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSliderField
import asia.pieblock.app.wizard.common.WizardSubHeading
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.app.wizard.common.directionLabel
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 步骤 1「遥控器与底盘」：遥控器通道/死区 + 预制四轮底盘（enable、四轮 IO/方向、
 * 普通/冲刺速度、冲刺键、转向反向/灵敏度）。
 *
 * 字段与 core-model 一一对应；编辑统一走 [InfantryEditor]（纯函数）+ `controller.updateConfig`，
 * 自动保存由外壳负责。字段范围（通道 0–125、死区 0–2047、速度 0–10000、灵敏度 10–200）
 * 由 core-validation 在检查页统一点名，这里只做字段级提示与输入约束。
 *
 * @param state 应用状态快照（读当前步兵配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun InfantryRemotePage(state: AppState, controller: AppController) {
    val config = state.infantryConfig ?: return
    fun update(next: InfantryConfig) = controller.updateConfig(next)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(
            title = "遥控器",
            subtitle = "通道号必须与遥控器一致；摇杆死区建议不超过 500。",
        ) {
            WizardFieldPair(
                first = {
                    WizardNumberField(
                        label = "通道号",
                        value = config.remote.channel,
                        onValueChange = { update(InfantryEditor.withChannel(config, it)) },
                        fieldPath = "remote.channel",
                        suffix = "ch",
                        supporting = "范围 0–125",
                    )
                },
                second = {
                    WizardNumberField(
                        label = "摇杆死区",
                        value = config.remote.deadzone,
                        onValueChange = { update(InfantryEditor.withDeadzone(config, it)) },
                        fieldPath = "remote.deadzone",
                        suffix = "raw",
                        supporting = "范围 0–2047，建议 ≤ 500",
                    )
                },
            )
        }

        WizardSection(
            title = "四轮底盘",
            subtitle = if (config.chassis.enabled) {
                "IO 名称同时标明扩展板 PWM 与方向引脚；同侧前后轮可以共用一个 IO。"
            } else {
                "未启用预制四轮底盘：步兵项目必须启用，否则无法生成代码。"
            },
        ) {
            ToggleSettingRow(
                title = "启用预制四轮底盘",
                subtitle = "步兵项目必须启用（chassis.enabled = true）",
                checked = config.chassis.enabled,
                onCheckedChange = { update(InfantryEditor.withChassisEnabled(config, it)) },
            )
            if (!config.chassis.enabled) {
                VGap(AppSpacing.Sm)
                WizardWarningNote("步兵项目必须启用底盘控制；请重新打开本开关再继续。")
                return@WizardSection
            }
            VGap(AppSpacing.Lg)
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
                WheelPosition.ALL.forEach { position ->
                    WheelRow(config = config, position = position, onUpdate = ::update)
                }
            }
            VGap(AppSpacing.Lg)
            WizardFieldPair(
                first = {
                    WizardNumberField(
                        label = "普通速度",
                        value = config.chassis.normalSpeed,
                        onValueChange = { update(InfantryEditor.withNormalSpeed(config, it)) },
                        fieldPath = "chassis.normal_speed",
                        suffix = "duty",
                        supporting = "0–10000，建议 ≥ 4000",
                    )
                },
                second = {
                    WizardNumberField(
                        label = "冲刺速度",
                        value = config.chassis.sprintSpeed,
                        onValueChange = { update(InfantryEditor.withSprintSpeed(config, it)) },
                        fieldPath = "chassis.sprint_speed",
                        suffix = "duty",
                        supporting = if (config.chassis.sprintEnabled) "0–10000，建议 ≥ 9000" else "未启用冲刺时可不填",
                    )
                },
            )
            VGap(AppSpacing.Md)
            WizardInfoNote(
                "速度单位为 duty（0–10000）；建议普通速度不低于 4000、冲刺速度不低于 9000。" +
                    "冲刺速度低于普通速度时冲刺不会生效。",
            )
            VGap(AppSpacing.Lg)
            WizardSliderField(
                title = "转向灵敏度",
                value = config.chassis.turnSensitivity,
                range = 10..200,
                onValueChange = { update(InfantryEditor.withTurnSensitivity(config, it)) },
                fieldPath = "chassis.turn_sensitivity",
                supporting = "只缩放左右转向量，前后移动不受影响；高于 150% 时叠加可能超出单轮 duty 上限。",
            )
            VGap(AppSpacing.Md)
            ToggleSettingRow(
                title = "按下左摇杆启用冲刺",
                subtitle = "LC 键由底盘冲刺占用，控制页的动作键不能再选 LC",
                checked = config.chassis.sprintEnabled,
                onCheckedChange = { update(InfantryEditor.withSprintEnabled(config, it)) },
            )
            VGap(AppSpacing.Sm)
            ToggleSettingRow(
                title = "反转左右转向",
                subtitle = "前后移动正常、但左右操控相反时启用",
                checked = config.chassis.turnReversed,
                onCheckedChange = { update(InfantryEditor.withTurnReversed(config, it)) },
            )
        }
    }
}

/** 单只轮子的一行：IO（引脚对）+ 方向。 */
@Composable
private fun WheelRow(
    config: InfantryConfig,
    position: WheelPosition,
    onUpdate: (InfantryConfig) -> Unit,
) {
    val wheel = InfantryEditor.wheel(config, position)
    Column {
        WizardSubHeading(position.label)
        VGap(AppSpacing.Xs)
        WizardFieldPair(
            first = {
                InfantryPinField(
                    label = "IO",
                    fieldPath = position.pinField,
                    config = config,
                    value = wheel.pin,
                    allowedPins = InfantryEditor.pinChoices(config, position.pinField),
                    onApply = onUpdate,
                )
            },
            second = {
                WizardSelectField(
                    label = "方向",
                    value = wheel.direction,
                    options = Direction.entries.map { it to directionLabel(it).orEmpty() },
                    onValueChange = { direction ->
                        onUpdate(InfantryEditor.withWheelDirection(config, position, direction))
                    },
                    fieldPath = position.directionField,
                )
            },
        )
    }
}

/** 底盘四个轮子的 IO 成对控件（步兵远程页与摘要共用；工程任务不复用）。 */
@Composable
fun WheelPinTable(config: InfantryConfig, onUpdate: (InfantryConfig) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
        WheelPosition.ALL.forEach { position ->
            WheelRow(config = config, position = position, onUpdate = onUpdate)
        }
    }
}
