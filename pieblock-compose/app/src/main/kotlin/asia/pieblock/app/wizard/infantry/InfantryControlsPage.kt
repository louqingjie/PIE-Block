@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.infantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardFieldTriple
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardSliderField
import asia.pieblock.app.wizard.common.arrowBehaviorLabel
import asia.pieblock.app.wizard.common.feedModeLabel
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.Friction
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 步骤 3「控制与摩擦轮」：方向键用途、拨弹模式/扳机键/反向拨弹键/速度/单发时长、
 * 摩擦轮类型与按键/上限/步长、云台归中开关、蜂鸣器开关。
 *
 * 语义说明（与 Dart 生成器一致）：
 * - 步兵工程没有「表达式」动作行（那是工程机器人的能力）：所有动作都是固定按键映射，
 *   因此本页没有「输入未指定」分支需要处理；friction 的起停/加减速也由固定安全栈驱动。
 * - 阻塞开环单发才需要「单发时长」；目视闭环连续拨弹按住扳机持续转动。
 * - 启用无刷电调时 P64/P66 固定被摩擦轮占用（启用时会弹接管确认）；不用时会释放这两个引脚。
 * - LC 被底盘冲刺占用、RC 被云台归中占用；动作键不能再选（校验器会报 error）。
 *
 * @param state 应用状态快照（读当前步兵配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun InfantryControlsPage(state: AppState, controller: AppController) {
    val config = state.infantryConfig ?: return
    fun update(next: InfantryConfig) = controller.updateConfig(next)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(title = "拨弹控制") {
            WizardFieldPair(
                first = {
                    WizardSelectField(
                        label = "方向键用途",
                        value = config.arrowBehavior,
                        options = ArrowBehavior.entries.map { it to arrowBehaviorLabel(it).orEmpty() },
                        onValueChange = { update(InfantryEditor.withArrowBehavior(config, it)) },
                        fieldPath = "controls.arrow_behavior",
                        nullLabel = "未选择",
                    )
                },
                second = {
                    WizardSelectField(
                        label = "拨弹模式",
                        value = config.feedMode,
                        options = FeedMode.entries.map { it to feedModeLabel(it).orEmpty() },
                        onValueChange = { update(InfantryEditor.withFeedMode(config, it)) },
                        fieldPath = "controls.feed_mode",
                        nullLabel = "未选择",
                    )
                },
            )
            VGap(AppSpacing.Md)
            WizardFieldPair(
                first = {
                    WizardSelectField(
                        label = "扳机键",
                        value = config.triggerKey,
                        options = DIGITAL_REMOTE_KEYS.map { it to it },
                        onValueChange = { update(InfantryEditor.withTriggerKey(config, it)) },
                        fieldPath = "controls.trigger_key",
                        nullLabel = "未选择",
                    )
                },
                second = {
                    WizardSelectField(
                        label = "反向拨弹键",
                        value = config.reverseFeedKey,
                        options = DIGITAL_REMOTE_KEYS.map { it to it },
                        onValueChange = { update(InfantryEditor.withReverseFeedKey(config, it)) },
                        fieldPath = "controls.reverse_feed_key",
                        nullLabel = "不使用",
                    )
                },
            )
            VGap(AppSpacing.Md)
            // 单发时长只在阻塞开环模式下有意义（与 Dart 一致）；其它模式下速度字段独占一行。
            if (config.feedMode == FeedMode.BlockingOpenLoop) {
                WizardFieldPair(
                    first = { TriggerSpeedField(config, ::update) },
                    second = { TriggerTimeField(config, ::update) },
                )
            } else {
                TriggerSpeedField(config, ::update)
            }
            VGap(AppSpacing.Md)
            WizardInfoNote(
                "阻塞开环模式需要单发时长，闭环模式按住扳机持续拨弹；反向拨弹键留空表示不使用，" +
                    "按住时按「拨弹电机方向」的反方向持续转动、松开立即停转。",
            )
        }

        WizardSection(
            title = "摩擦轮",
            subtitle = "无刷电调固定占用 P64/P66，两个引脚各自一个满油上限。",
        ) {
            InfantryFrictionModeField(config = config, onApply = ::update)
            if (config.frictionMode == FrictionMode.BrushlessEsc) {
                VGap(AppSpacing.Md)
                WizardFieldTriple(
                    first = {
                        WizardSelectField(
                            label = "开关键",
                            value = config.frictionKey,
                            options = DIGITAL_REMOTE_KEYS.map { it to it },
                            onValueChange = { update(InfantryEditor.withFrictionKey(config, it)) },
                            fieldPath = "controls.friction_key",
                            nullLabel = "未选择",
                        )
                    },
                    second = {
                        WizardSelectField(
                            label = "增加速度",
                            value = config.frictionUpKey,
                            options = DIGITAL_REMOTE_KEYS.map { it to it },
                            onValueChange = { update(InfantryEditor.withFrictionUpKey(config, it)) },
                            fieldPath = "controls.friction_up_key",
                            nullLabel = "未选择",
                        )
                    },
                    third = {
                        WizardSelectField(
                            label = "减少速度",
                            value = config.frictionDownKey,
                            options = DIGITAL_REMOTE_KEYS.map { it to it },
                            onValueChange = { update(InfantryEditor.withFrictionDownKey(config, it)) },
                            fieldPath = "controls.friction_down_key",
                            nullLabel = "未选择",
                        )
                    },
                )
                VGap(AppSpacing.Md)
                WizardFieldPair(
                    first = {
                        WizardNumberField(
                            label = "P64 最大转速",
                            value = config.frictionP64MaxDuty,
                            onValueChange = { update(InfantryEditor.withFrictionMaxDuty(config, "P64", it)) },
                            fieldPath = "controls.friction_p64_max_duty",
                            suffix = "duty",
                            supporting = "${Friction.MIN_MAX_DUTY}–${Friction.MAX_MAX_DUTY}",
                        )
                    },
                    second = {
                        WizardNumberField(
                            label = "P66 最大转速",
                            value = config.frictionP66MaxDuty,
                            onValueChange = { update(InfantryEditor.withFrictionMaxDuty(config, "P66", it)) },
                            fieldPath = "controls.friction_p66_max_duty",
                            suffix = "duty",
                            supporting = "${Friction.MIN_MAX_DUTY}–${Friction.MAX_MAX_DUTY}",
                        )
                    },
                )
                VGap(AppSpacing.Md)
                WizardSliderField(
                    title = "油门步长",
                    value = config.frictionLevelStep ?: Friction.LEVEL_MAX / 10,
                    range = 1..Friction.LEVEL_MAX,
                    onValueChange = { update(InfantryEditor.withFrictionLevelStep(config, it)) },
                    fieldPath = "controls.friction_level_step",
                    supporting = "每次按加/减速键改变的油门百分点。",
                )
                VGap(AppSpacing.Md)
                WizardInfoNote(
                    "油门 0–${Friction.LEVEL_MAX}% 按 duty = ${Friction.START_DUTY} + " +
                        "油门 ÷ ${Friction.LEVEL_MAX} × (该侧上限 − ${Friction.START_DUTY}) 换算；" +
                        "${Friction.START_DUTY} duty 是电调启动信号固定不变，输出逐周期 ±1 平滑变化。",
                )
            } else if (config.frictionMode == FrictionMode.Disabled) {
                VGap(AppSpacing.Sm)
                WizardInfoNote("摩擦轮不使用：P64/P66 已释放，可分配给其它设备。")
            }
            VGap(AppSpacing.Md)
            ToggleSettingRow(
                title = "按下右摇杆让云台归中",
                subtitle = "RC 键由云台归中占用，动作键不能再选 RC",
                checked = config.zeroEnabled,
                onCheckedChange = { update(InfantryEditor.withZeroEnabled(config, it)) },
            )
        }

        WizardSection(
            title = "高级设置",
            subtitle = "启动诊断与运行状态的声音提示。",
        ) {
            ToggleSettingRow(
                title = "禁用蜂鸣器反馈",
                subtitle = "关闭启动音与云台/摩擦轮状态提示音",
                checked = config.buzzerDisabled,
                onCheckedChange = { update(InfantryEditor.withBuzzerDisabled(config, it)) },
            )
        }
    }
}

/** 拨弹速度字段（0–10000 duty）。 */
@Composable
private fun TriggerSpeedField(
    config: InfantryConfig,
    onUpdate: (InfantryConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    WizardNumberField(
        label = "拨弹速度",
        value = config.triggerSpeed,
        onValueChange = { onUpdate(InfantryEditor.withTriggerSpeed(config, it)) },
        fieldPath = "controls.trigger_speed",
        modifier = modifier.fillMaxWidth(),
        suffix = "duty",
        supporting = "0–10000",
    )
}

/** 阻塞开环单发的单发时长（ms）。 */
@Composable
private fun TriggerTimeField(
    config: InfantryConfig,
    onUpdate: (InfantryConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    WizardNumberField(
        label = "单发时长",
        value = config.triggerTimeMs,
        onValueChange = { onUpdate(InfantryEditor.withTriggerTimeMs(config, it)) },
        fieldPath = "controls.trigger_time_ms",
        modifier = modifier.fillMaxWidth(),
        suffix = "ms",
        supporting = "0–65535；超过 1000ms 单发期间底盘与云台会失去响应",
    )
}
