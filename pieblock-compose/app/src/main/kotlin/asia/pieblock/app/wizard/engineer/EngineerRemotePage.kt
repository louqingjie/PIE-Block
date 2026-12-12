@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.engineer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardSliderField
import asia.pieblock.app.wizard.common.WizardSubHeading
import asia.pieblock.app.wizard.common.directionLabel
import asia.pieblock.core.model.CHASSIS_PINS
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 工程步骤 1「遥控器与底盘」：遥控器通道/死区 + 预制四轮底盘。
 *
 * 语义与 Flutter 工程向导的 `_RemotePage` 一致（工程/步兵共用该页，但工程多一个
 * 「启用底盘控制」开关）：
 * - 关闭底盘时同时关闭所有模式的「保留左摇杆底盘控制」，原底盘引脚释放给动作行；
 * - 底盘 IO 用 `chassisPins`（「P74 P24」形式的引脚对），不能自由填任意引脚。
 *
 * 编辑统一走 [EngineerEditor]（纯函数）+ `controller.updateConfig`，自动保存由外壳负责。
 *
 * @param state 应用状态快照（读取工程配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun EngineerRemotePage(state: AppState, controller: AppController) {
    val config = state.document?.engineerConfig ?: return
    fun update(next: EngineerConfig) = controller.updateConfig(next)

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
                        onValueChange = { update(EngineerEditor.withChannel(config, it)) },
                        fieldPath = "remote.channel",
                        suffix = "ch",
                        supporting = "范围 0–125",
                    )
                },
                second = {
                    WizardNumberField(
                        label = "摇杆死区",
                        value = config.remote.deadzone,
                        onValueChange = { update(EngineerEditor.withDeadzone(config, it)) },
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
                "未启用预制四轮底盘：四个底盘电机引脚已释放，可在「动作映射」里作为普通输出。"
            },
        ) {
            ToggleSettingRow(
                title = "启用底盘控制",
                subtitle = "关闭后使用动作行/表达式自行控制底盘输出",
                checked = config.chassis.enabled,
                onCheckedChange = { update(EngineerEditor.withChassisEnabled(config, it)) },
            )
            if (!config.chassis.enabled) {
                VGap(AppSpacing.Sm)
                WizardInfoNote(
                    "当前不使用预制底盘。后续请在「PWM 与引脚」与「动作映射」中直接用动作行/表达式控制输出。",
                )
                return@WizardSection
            }
            VGap(AppSpacing.Lg)
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
                EngineerChassisWheel.ALL.forEach { position ->
                    EngineerWheelRow(config = config, position = position, onUpdate = ::update)
                }
            }
            VGap(AppSpacing.Lg)
            WizardFieldPair(
                first = {
                    WizardNumberField(
                        label = "普通速度",
                        value = config.chassis.normalSpeed,
                        onValueChange = { update(EngineerEditor.withNormalSpeed(config, it)) },
                        fieldPath = "chassis.normal_speed",
                        suffix = "duty",
                        supporting = "0–10000，建议 ≥ 4000",
                    )
                },
                second = {
                    WizardNumberField(
                        label = "冲刺速度",
                        value = config.chassis.sprintSpeed,
                        onValueChange = { update(EngineerEditor.withSprintSpeed(config, it)) },
                        fieldPath = "chassis.sprint_speed",
                        suffix = "duty",
                        supporting = if (config.chassis.sprintEnabled) {
                            "0–10000，建议 ≥ 9000"
                        } else {
                            "未启用冲刺时可不填"
                        },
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
                onValueChange = { update(EngineerEditor.withTurnSensitivity(config, it)) },
                fieldPath = "chassis.turn_sensitivity",
                supporting = "只缩放左右转向量，前后移动不受影响；高于 150% 时叠加可能超出单轮 duty 上限。",
            )
            VGap(AppSpacing.Md)
            ToggleSettingRow(
                title = "按下左摇杆启用冲刺",
                subtitle = "LC 键由底盘冲刺占用，动作行与模式切换键不能再选 LC",
                checked = config.chassis.sprintEnabled,
                onCheckedChange = { update(EngineerEditor.withSprintEnabled(config, it)) },
            )
            VGap(AppSpacing.Sm)
            ToggleSettingRow(
                title = "反转左右转向",
                subtitle = "前后移动正常、但左右操控相反时启用",
                checked = config.chassis.turnReversed,
                onCheckedChange = { update(EngineerEditor.withTurnReversed(config, it)) },
            )
        }
    }
}

/** 单只轮子的一行：IO（引脚对）+ 方向。 */
@Composable
private fun EngineerWheelRow(
    config: EngineerConfig,
    position: EngineerChassisWheel,
    onUpdate: (EngineerConfig) -> Unit,
) {
    val wheel = EngineerEditor.wheel(config, position)
    val pinOptions = buildList {
        add(EngineerSelectOption<String>(null, "未分配"))
        for (pin in CHASSIS_PINS) add(EngineerSelectOption(pin, pin))
        val current = wheel.pin
        if (current != null && current !in CHASSIS_PINS) {
            add(EngineerSelectOption(current, "$current（当前配置，不支持）", enabled = false))
        }
    }
    Column {
        WizardSubHeading(position.label)
        VGap(AppSpacing.Xs)
        WizardFieldPair(
            first = {
                EngineerSelectField(
                    label = "IO",
                    value = wheel.pin,
                    options = pinOptions,
                    onValueChange = { pin -> onUpdate(EngineerEditor.withWheelPin(config, position, pin)) },
                    fieldPath = position.pinField,
                    nullLabel = "未分配",
                )
            },
            second = {
                WizardSelectField(
                    label = "方向",
                    value = wheel.direction,
                    options = Direction.entries.map { it to directionLabel(it).orEmpty() },
                    onValueChange = { direction ->
                        onUpdate(EngineerEditor.withWheelDirection(config, position, direction))
                    },
                    fieldPath = position.directionField,
                )
            },
        )
    }
}
