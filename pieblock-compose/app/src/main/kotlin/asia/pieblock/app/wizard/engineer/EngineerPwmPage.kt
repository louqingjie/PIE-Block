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
import asia.pieblock.app.wizard.common.WizardErrorNote
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardFieldTriple
import asia.pieblock.app.wizard.common.WizardGroupDivider
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 工程步骤 2「PWM 与引脚」：分组频率、蜂鸣器、十路输出角色、舵机行程与引脚备注。
 *
 * 对齐 Flutter `_PwmPage`：
 * - PWMA（P60/P62/P64/P66）与 PWMB（P74/P75/P76/P77）各自共享频率，主控板
 *   MP03/MP74 是固定 50 Hz 舵机口，不受分组频率影响；
 * - 角色下拉只列 [asia.pieblock.core.model.EngineerPinCapabilities] 允许的角色，
 *   旧存档里的非法当前值置顶禁用（显示「当前配置，不支持」）；
 * - 只有舵机显示中位/两向限幅，只有摩擦轮显示满油 duty；未使用引脚隐藏这些字段；
 * - 备注选填，会显示在「动作映射」的引脚选择里（`P60（抬升舵机）`）。
 *
 * 字段路径与 core-validation 一致（`pwm.pin_roles.P60` 等），检查页可直接跳转高亮。
 *
 * @param state 应用状态快照（读取工程配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun EngineerPwmPage(state: AppState, controller: AppController) {
    val config = state.document?.engineerConfig ?: return
    fun update(next: EngineerConfig) = controller.updateConfig(next)
    val pwm = config.pwm

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(
            title = "分组频率",
            subtitle = "同一 PWM 组共享频率。角色与频率不匹配时会在检查页给出提示。",
        ) {
            WizardFieldPair(
                first = {
                    EngineerSelectField(
                        label = "PWMA · P60/P62/P64/P66",
                        value = pwm.pwma,
                        options = PwmFrequency.entries.map { frequency ->
                            EngineerSelectOption(frequency, EngineerEditor.frequencyLabel(frequency))
                        },
                        onValueChange = {
                            update(EngineerEditor.withPwmFrequency(config, EngineerPwmGroup.A, it))
                        },
                        fieldPath = "pwm.pwma",
                        nullLabel = "未选择频率",
                    )
                },
                second = {
                    EngineerSelectField(
                        label = "PWMB · P74/P75/P76/P77",
                        value = pwm.pwmb,
                        options = PwmFrequency.entries.map { frequency ->
                            EngineerSelectOption(frequency, EngineerEditor.frequencyLabel(frequency))
                        },
                        onValueChange = {
                            update(EngineerEditor.withPwmFrequency(config, EngineerPwmGroup.B, it))
                        },
                        fieldPath = "pwm.pwmb",
                        nullLabel = "未选择频率",
                    )
                },
            )
            if (pwm.pwma == PwmFrequency.Hz10000 && pwm.pwmb == PwmFrequency.Hz10000) {
                VGap(AppSpacing.Sm)
                WizardWarningNote(
                    "PWMA 与 PWMB 都选择了 10000 Hz：50 Hz 的舵机和摩擦轮将无法使用，" +
                        "请至少把一组改回 50 Hz。",
                )
            }
            VGap(AppSpacing.Sm)
            ToggleSettingRow(
                title = "禁用蜂鸣器反馈",
                subtitle = "关闭后生成代码不再使用 P33 蜂鸣器提示音",
                checked = pwm.buzzerDisabled,
                onCheckedChange = { update(EngineerEditor.withBuzzerDisabled(config, it)) },
            )
        }

        WizardSection(
            title = "引脚输出角色",
            subtitle = "备注为选填，会显示在动作映射的引脚选择中，例如“MP03（工程一级舵机）”。",
            trailing = { PillTag(text = "共 ${EngineerEditor.allOutputPins().size} 路") },
        ) {
            EngineerEditor.allOutputPins().forEachIndexed { index, pin ->
                if (index > 0) WizardGroupDivider()
                EngineerPinRoleBlock(config = config, pin = pin, onUpdate = ::update)
            }
        }

        EngineerPinUsageSection(config)
    }
}

/** 单个引脚的配置块：角色 + 角色相关参数 + 备注。 */
@Composable
private fun EngineerPinRoleBlock(
    config: EngineerConfig,
    pin: String,
    onUpdate: (EngineerConfig) -> Unit,
) {
    val role = EngineerEditor.roleOf(config, pin)
    val isServo = role == PinRole.Servo
    val isFriction = role == PinRole.Friction
    val enabled = role != null && role != PinRole.Unused
    val note = config.pwm.pinNotes[pin].orEmpty()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
        EngineerRoleField(
            config = config,
            pin = pin,
            onValueChange = { next -> onUpdate(EngineerEditor.withPinRole(config, pin, next)) },
        )
        if (isServo) {
            WizardFieldTriple(
                first = {
                    WizardNumberField(
                        label = "中位°",
                        value = config.pwm.servoMids[pin],
                        onValueChange = { onUpdate(EngineerEditor.withServoMid(config, pin, it)) },
                        fieldPath = "pwm.servo_mids.$pin",
                        signed = true,
                        suffix = "°",
                        supporting = "−90–90",
                    )
                },
                second = {
                    WizardNumberField(
                        label = "逆时针限幅°",
                        value = config.pwm.servoMaxLimits[pin],
                        onValueChange = { onUpdate(EngineerEditor.withServoMaxLimit(config, pin, it)) },
                        fieldPath = "pwm.servo_max_limits.$pin",
                        suffix = "°",
                        supporting = "0–${(90 - (config.pwm.servoMids[pin] ?: 0)).coerceAtLeast(0)}",
                    )
                },
                third = {
                    val cw = config.pwm.servoMinLimits[pin]?.let { -it }
                    WizardNumberField(
                        label = "顺时针限幅°",
                        value = cw,
                        onValueChange = { onUpdate(EngineerEditor.withServoMinLimit(config, pin, it)) },
                        fieldPath = "pwm.servo_min_limits.$pin",
                        suffix = "°",
                        supporting = "0–${(90 + (config.pwm.servoMids[pin] ?: 0)).coerceAtLeast(0)}（存档按负值保存）",
                    )
                },
            )
        }
        if (isFriction) {
            WizardFieldPair(
                first = {
                    WizardNumberField(
                        label = "满油 duty",
                        value = config.pwm.frictionMaxDuties[pin],
                        onValueChange = { onUpdate(EngineerEditor.withFrictionMaxDuty(config, pin, it)) },
                        fieldPath = "pwm.friction_max_duties.$pin",
                        suffix = "duty",
                        supporting = "500–800；用于把油门百分比映射到占空比",
                    )
                },
                second = {
                    WizardInfoNote(
                        "多个摩擦轮脚共享同一油门档位；固件按每个脚自己的满油 duty 换算，" +
                            "并走安全斜坡，不会直接跳变。",
                    )
                },
            )
        }
        if (enabled) {
            EngineerTextField(
                label = "备注（选填）",
                value = note.takeUnless { it.isBlank() },
                onValueChange = { onUpdate(EngineerEditor.withPinNote(config, pin, it)) },
                fieldPath = "pwm.pin_notes.$pin",
                supporting = "例如：工程一级舵机",
            )
        }
        if (EngineerEditor.frequencyMismatch(config, pin)) {
            WizardWarningNote(
                "$pin 的输出角色与所在 PWM 组频率不匹配：电机需要 10000 Hz，舵机/摩擦轮需要 50 Hz。",
            )
        }
        if (role == PinRole.Motor && EngineerEditor.pwmGroupOf(pin) == null) {
            WizardErrorNote("主控板 MP03/MP74 固定 50 Hz，不能作为平滑电机输出。")
        }
    }
}

/** 引脚占用概览：底盘、动作行、动作表分别占用了哪些输出。 */
@Composable
private fun EngineerPinUsageSection(config: EngineerConfig) {
    val usage = EngineerEditor.pinUsage(config)
    val used = usage.filter { it.used }
    WizardSection(
        title = "引脚占用概览",
        subtitle = "底盘 IO、动作行输出与动作表引脚共用同一组输出脚；冲突会在检查页点名。",
        trailing = { PillTag(text = "已占用 ${used.size} / ${usage.size}") },
    ) {
        if (used.isEmpty()) {
            WizardInfoNote("当前还没有任何引脚被底盘、动作行或动作表引用。")
            return@WizardSection
        }
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
            for (row in used) {
                KeyValueRow(
                    label = "${row.pin} · ${row.roleLabel}" +
                        (row.note?.let { "（$it）" } ?: ""),
                    value = row.usageSummary(),
                    mono = false,
                )
            }
        }
    }
}
