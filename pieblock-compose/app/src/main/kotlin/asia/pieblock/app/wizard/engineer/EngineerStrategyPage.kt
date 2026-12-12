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
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 工程步骤 3「模式切换」：1–4 套互相独立的控制映射 + 模式数量与切换键。
 *
 * 对齐 Flutter `_EngineerStrategyPage`：
 * - 模式数量 1–4；数量增加时补齐空的 [asia.pieblock.core.model.EngineerModeConfig]，
 *   减少数量时保留多余模式（再调回来时原配置还在）；
 * - 只有 1 个模式时不需要切换策略与按键；
 * - 单击轮换只需要一个切换键；一一对应需要每个模式各一个切换键；
 * - 切换键只接受数字按键（摇杆轴不能切模式）。
 *
 * core-model 没有独立的模式名字段，模式统一按序号命名（「模式 1」…「模式 4」），
 * 与 Flutter 的动作映射页签一致。
 *
 * @param state 应用状态快照（读取工程配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun EngineerStrategyPage(state: AppState, controller: AppController) {
    val config = state.document?.engineerConfig ?: return
    fun update(next: EngineerConfig) = controller.updateConfig(next)
    val modeCount = config.modeCount
    val available = EngineerEditor.availableModeCount(config)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(
            title = "模式策略",
            subtitle = "工程机器人可设置 1–4 套互相独立的控制映射。",
        ) {
            EngineerSelectField(
                label = "模式数量",
                value = modeCount,
                options = (1..4).map { count -> EngineerSelectOption(count, "$count 个模式") },
                onValueChange = { count -> update(EngineerEditor.withModeCount(config, count)) },
                fieldPath = "modes.count",
                nullLabel = "未选择模式数量",
            )
            VGap(AppSpacing.Md)
            if (available <= 1) {
                WizardInfoNote("单模式无需配置切换策略与切换按键；动作映射页只有「模式 1」。")
            } else {
                EngineerSelectField(
                    label = "切换策略",
                    value = config.switchStrategy,
                    options = listOf(
                        EngineerSelectOption(SwitchStrategy.Cycle, "单击轮换"),
                        EngineerSelectOption(SwitchStrategy.Direct, "一一对应"),
                    ),
                    onValueChange = { strategy ->
                        update(EngineerEditor.withSwitchStrategy(config, strategy))
                    },
                    fieldPath = "modes.switch_strategy",
                    nullLabel = "未选择切换策略",
                )
                VGap(AppSpacing.Md)
                when (config.switchStrategy) {
                    SwitchStrategy.Cycle -> {
                        WizardSelectField(
                            label = "切换按键",
                            value = config.modeSwitchKey,
                            options = DIGITAL_REMOTE_KEYS.map { it to it },
                            onValueChange = { key ->
                                update(EngineerEditor.withModeSwitchKey(config, key))
                            },
                            fieldPath = "modes.switch_key",
                            nullLabel = "未选择按键",
                        )
                        VGap(AppSpacing.Sm)
                        WizardInfoNote(
                            "每次按下切换键前进一个模式，第 ${available} 个模式后回到模式 1。",
                        )
                    }
                    SwitchStrategy.Direct -> {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
                            (0 until available).chunked(2).forEach { pair ->
                                if (pair.size == 2) {
                                    WizardFieldPair(
                                        first = {
                                            EngineerModeKeyField(
                                                config = config,
                                                index = pair[0],
                                                onUpdate = ::update,
                                            )
                                        },
                                        second = {
                                            EngineerModeKeyField(
                                                config = config,
                                                index = pair[1],
                                                onUpdate = ::update,
                                            )
                                        },
                                    )
                                } else {
                                    EngineerModeKeyField(
                                        config = config,
                                        index = pair[0],
                                        onUpdate = ::update,
                                    )
                                }
                            }
                        }
                        VGap(AppSpacing.Sm)
                        WizardInfoNote("每个模式绑定一个数字按键；按键不能重复，也不能与动作行冲突。")
                    }
                    null -> WizardWarningNote(
                        "模式数量大于 1，请选择切换策略：单击轮换或一一对应。",
                    )
                }
                if (config.chassis.sprintEnabled) {
                    val lcOwner = EngineerEditor.switchEntries(config)
                        .firstOrNull { it.key == "LC" }
                    if (lcOwner != null) {
                        VGap(AppSpacing.Sm)
                        WizardWarningNote(
                            "LC 已用于底盘冲刺，不能同时作为${lcOwner.label}；请换一个数字按键。",
                        )
                    }
                }
            }
        }

        WizardSection(
            title = "模式列表",
            subtitle = "每个模式的动作映射互相独立；切换模式后只有当前模式的动作生效。",
            trailing = { PillTag(text = "${available} 个模式") },
        ) {
            if (available == 0) {
                WizardWarningNote("尚未设置模式数量，动作映射页暂时没有可编辑的模式。")
                return@WizardSection
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
                for (index in 0 until available) {
                    val mode = config.modes.getOrNull(index)
                    KeyValueRow(
                        label = EngineerEditor.modeName(index),
                        value = EngineerEditor.modeSummary(config, index) +
                            if (mode == null) "（配置缺失）" else "",
                        mono = false,
                    )
                }
            }
        }
    }
}

/** 一一对应策略下单个模式的切换键。 */
@Composable
private fun EngineerModeKeyField(
    config: EngineerConfig,
    index: Int,
    onUpdate: (EngineerConfig) -> Unit,
) {
    WizardSelectField(
        label = "模式 ${index + 1} 按键",
        value = config.modeKeys.getOrNull(index),
        options = DIGITAL_REMOTE_KEYS.map { it to it },
        onValueChange = { key -> onUpdate(EngineerEditor.withModeKey(config, index, key)) },
        fieldPath = "modes.keys.$index",
        nullLabel = "未选择按键",
    )
}
