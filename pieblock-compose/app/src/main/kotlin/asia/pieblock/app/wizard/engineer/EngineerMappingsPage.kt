@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.engineer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardFieldTriple
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSubHeading
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ActionTable
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.PinRole
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.ToggleSettingRow
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 工程步骤 4「动作映射」：按模式编辑动作行与按键动作表。
 *
 * 对齐 Flutter `_EngineerMappingsPage` 的字段语义：
 * - 模式页签（模式 1–N）切换，每个模式独立保存动作行/动作表；
 * - 动作行「输入 → 输出 → 控制方式」的顺序与字段联动：输入未指定时可填表达式，
 *   变量输出行隐藏控制方式与参数；
 * - 「保留左摇杆底盘控制」只在启用底盘时可用，开启后 LX/LY 不能用于动作；
 * - 动作表按「下一档键」循环切档，每行输出引脚、每列一档；「上一档键」不使用
 *   （NULL）时固定开启越界重复。
 *
 * 排序用「上移/下移」按钮（桌面 Compose 不引入拖拽依赖）；复制插入到源项正下方，
 * 与 Flutter 的复制语义一致。编辑统一走 [EngineerEditor] + `controller.updateConfig`。
 *
 * @param state 应用状态快照（读取工程配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun EngineerMappingsPage(state: AppState, controller: AppController) {
    val config = state.document?.engineerConfig ?: return
    fun update(next: EngineerConfig) = controller.updateConfig(next)
    val available = EngineerEditor.availableModeCount(config)
    var selectedMode by remember { mutableIntStateOf(0) }
    val modeIndex = selectedMode.coerceIn(0, (available - 1).coerceAtLeast(0))

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        if (available == 0) {
            WizardSection(
                title = "动作映射",
                subtitle = "请先完成模式数量配置。",
            ) {
                WizardInfoNote("当前没有可编辑的模式，请返回「模式切换」页面设置模式数量（1–4）。")
            }
            return@Column
        }
        if (available > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                for (index in 0 until available) {
                    ExpressiveButton(
                        text = EngineerEditor.modeName(index),
                        onClick = { selectedMode = index },
                        variant = if (index == modeIndex) {
                            ExpressiveButtonVariant.Filled
                        } else {
                            ExpressiveButtonVariant.Outlined
                        },
                    )
                }
            }
        }

        val mode = config.modes.getOrNull(modeIndex)
        if (mode == null) {
            WizardWarningNote("模式 ${modeIndex + 1} 的配置缺失，请回到「模式切换」检查模式数量。")
            return@Column
        }

        EngineerModeCard(
            config = config,
            modeIndex = modeIndex,
            mode = mode,
            onUpdate = ::update,
        )

        mode.actions.forEachIndexed { actionIndex, action ->
            EngineerActionCard(
                config = config,
                modeIndex = modeIndex,
                actionIndex = actionIndex,
                action = action,
                canMoveUp = actionIndex > 0,
                canMoveDown = actionIndex < mode.actions.lastIndex,
                onUpdate = ::update,
            )
        }
        if (mode.actions.isEmpty()) {
            WizardInfoNote("这个模式还没有动作行。点击下方「添加动作」开始配置。")
        }

        mode.actionTables.forEachIndexed { tableIndex, table ->
            EngineerActionTableCard(
                config = config,
                modeIndex = modeIndex,
                tableIndex = tableIndex,
                table = table,
                canMoveUp = tableIndex > 0,
                canMoveDown = tableIndex < mode.actionTables.lastIndex,
                onUpdate = ::update,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            ExpressiveButton(
                text = "添加动作",
                onClick = { update(EngineerEditor.addAction(config, modeIndex)) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.Add,
            )
            ExpressiveButton(
                text = "添加动作表",
                onClick = { update(EngineerEditor.addActionTable(config, modeIndex)) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.TableChart,
            )
        }
    }
}

/** 模式卡片：保留底盘控制开关 + 本模式摘要。 */
@Composable
private fun EngineerModeCard(
    config: EngineerConfig,
    modeIndex: Int,
    mode: EngineerModeConfig,
    onUpdate: (EngineerConfig) -> Unit,
) {
    WizardSection(
        title = EngineerEditor.modeName(modeIndex),
        subtitle = EngineerEditor.modeSummary(config, modeIndex),
        trailing = { PillTag(text = "${mode.actions.size} 动作 / ${mode.actionTables.size} 表") },
    ) {
        if (config.chassis.enabled) {
            ToggleSettingRow(
                title = "保留左摇杆底盘控制",
                subtitle = "开启后 LX/LY 由底盘使用，不能再分配给动作行",
                checked = mode.preserveChassis,
                onCheckedChange = { preserve ->
                    onUpdate(EngineerEditor.withPreserveChassis(config, modeIndex, preserve))
                },
            )
        } else {
            WizardInfoNote("未启用底盘控制，本模式不保留底盘控制，LX/LY 可用于动作。")
        }
        VGap(AppSpacing.Sm)
        WizardInfoNote(
            "动作行按顺序执行：同一输出引脚被多行写入时，行序在后的赋值会覆盖前面的结果。",
        )
        if (EngineerEditor.frictionActionCount(mode) > 0) {
            VGap(AppSpacing.Sm)
            WizardInfoNote(
                "摩擦轮安全栈：本模式有 ${EngineerEditor.frictionActionCount(mode)} 行动作使用摩擦轮专用控制方式，" +
                    "固件按油门档位 + 满油 duty + 安全斜坡驱动，多个摩擦轮脚共享同一油门档位。",
            )
        }
    }
}

/** 单个动作行卡片。 */
@Composable
private fun EngineerActionCard(
    config: EngineerConfig,
    modeIndex: Int,
    actionIndex: Int,
    action: ActionMapping,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUpdate: (EngineerConfig) -> Unit,
) {
    val fieldPath = "modes.$modeIndex.actions.$actionIndex"
    val role = action.pin?.let { EngineerEditor.roleOf(config, it) }
    val pinOutput = EngineerEditor.isPinOutput(action)
    val inputUnspecified = EngineerEditor.isInputUnspecified(action)
    val preserveChassis = EngineerEditor.effectivePreserveChassis(config, modeIndex)
    fun edit(transform: (ActionMapping) -> ActionMapping) {
        onUpdate(EngineerEditor.withAction(config, modeIndex, actionIndex, transform(action)))
    }

    WizardSection(
        title = "动作 ${actionIndex + 1}",
        subtitle = actionSummary(action, role),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
        ) {
            ExpressiveButton(
                text = "上移",
                onClick = { onUpdate(EngineerEditor.moveAction(config, modeIndex, actionIndex, actionIndex - 1)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveUp,
                leadingIcon = Icons.Default.ArrowUpward,
            )
            ExpressiveButton(
                text = "下移",
                onClick = { onUpdate(EngineerEditor.moveAction(config, modeIndex, actionIndex, actionIndex + 1)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveDown,
                leadingIcon = Icons.Default.ArrowDownward,
            )
            ExpressiveButton(
                text = "复制",
                onClick = { onUpdate(EngineerEditor.duplicateAction(config, modeIndex, actionIndex)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.ContentCopy,
            )
            ExpressiveButton(
                text = "删除",
                onClick = { onUpdate(EngineerEditor.removeAction(config, modeIndex, actionIndex)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.DeleteOutline,
            )
        }
        VGap(AppSpacing.Md)

        WizardFieldTriple(
            first = {
                EngineerInputField(
                    action = action,
                    preserveChassis = preserveChassis,
                    fieldPath = fieldPath,
                    onValueChange = { choice ->
                        edit { action -> EngineerEditor.withInputChoice(action, choice) }
                    },
                )
            },
            second = {
                EngineerOutputField(
                    config = config,
                    action = action,
                    fieldPath = fieldPath,
                    onValueChange = { choice -> edit { action -> EngineerEditor.withOutputChoice(action, choice) } },
                )
            },
            third = {
                if (pinOutput && !inputUnspecified) {
                    val modes = EngineerEditor.visibleControlModes(action, role)
                    if (modes.isNotEmpty()) {
                        EngineerControlModeField(
                            action = action,
                            role = role,
                            fieldPath = fieldPath,
                            onValueChange = { mode -> edit { action -> EngineerEditor.withControlMode(action, mode) } },
                        )
                    }
                }
            },
        )

        if (pinOutput && !inputUnspecified) {
            VGap(AppSpacing.Md)
            EngineerParameterField(
                label = EngineerEditor.parameterLabel(action.mode, role),
                value = action.parameter,
                onValueChange = { parameter -> edit { action -> EngineerEditor.withParameter(action, parameter) } },
                fieldPath = "$fieldPath.parameter",
                signed = EngineerEditor.signedParameter(action.mode),
                decimal = EngineerEditor.isDecimalParameter(action.mode),
                supporting = parameterSupporting(action.mode, role),
            )
        }
        if (!pinOutput) {
            VGap(AppSpacing.Md)
            val variableOutput = action.outputKind != ActionOutputKind.Pin
            if (variableOutput && inputUnspecified) {
                WizardFieldPair(
                    first = {
                        EngineerTextField(
                            label = "变量名",
                            value = action.variableName,
                            onValueChange = { name -> edit { action -> EngineerEditor.withVariableName(action, name) } },
                            fieldPath = "$fieldPath.variable",
                            supporting = "合法 C 标识符；不能与内置输入/常量/函数重名",
                        )
                    },
                    second = {
                        EngineerTextField(
                            label = "表达式",
                            value = action.expression,
                            onValueChange = { expression -> edit { action -> EngineerEditor.withExpression(action, expression) } },
                            fieldPath = "$fieldPath.expression",
                            supporting = "例如 LX + LY、min(LX, 2047) * 4、sqrt(PI)",
                        )
                    },
                )
            } else {
                EngineerTextField(
                    label = "变量名",
                    value = action.variableName,
                    onValueChange = { name -> edit { action -> EngineerEditor.withVariableName(action, name) } },
                    fieldPath = "$fieldPath.variable",
                    supporting = "合法 C 标识符；不能与内置输入/常量/函数重名",
                )
            }
        } else if (inputUnspecified) {
            VGap(AppSpacing.Md)
            EngineerTextField(
                label = "表达式",
                value = action.expression,
                onValueChange = { expression -> edit { action -> EngineerEditor.withExpression(action, expression) } },
                fieldPath = "$fieldPath.expression",
                supporting = "例如 LX + LY、min(LX, 2047) * 4、sqrt(PI)",
            )
        }
        val hint = EngineerEditor.controlModeHint(action.mode, role, action.key)
        if (hint != null) {
            VGap(AppSpacing.Sm)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 输入下拉：遥控器输入 + 「未指定」（表达式行）。 */
@Composable
private fun EngineerInputField(
    action: ActionMapping,
    preserveChassis: Boolean,
    fieldPath: String,
    onValueChange: (EngineerInputChoice) -> Unit,
) {
    val unspecified = EngineerEditor.isInputUnspecified(action)
    val token = EngineerChoiceTokens.UnspecifiedInput
    val visibleInputs = EngineerEditor.visibleInputs(action.key, preserveChassis)
    val options = buildList<EngineerSelectOption<String>> {
        add(EngineerSelectOption(token, "未指定"))
        for (key in visibleInputs) add(EngineerSelectOption(key, key))
    }
    EngineerSelectField(
        label = "输入",
        value = if (unspecified) token else action.key,
        options = options,
        onValueChange = { choice ->
            when {
                choice == null -> Unit
                choice == token -> onValueChange(EngineerInputChoice.Unspecified)
                else -> onValueChange(EngineerInputChoice.RemoteKey(choice))
            }
        },
        fieldPath = "$fieldPath.key",
        nullLabel = "未选择按键",
        supporting = if (preserveChassis) "LX/LY 已被底盘占用" else null,
    )
}

/** 输出下拉：引脚 / 整数变量 / 有理数变量；引脚带备注显示。 */
@Composable
private fun EngineerOutputField(
    config: EngineerConfig,
    action: ActionMapping,
    fieldPath: String,
    onValueChange: (EngineerOutputChoice) -> Unit,
) {
    val integerToken = EngineerChoiceTokens.IntegerOutput
    val rationalToken = EngineerChoiceTokens.RationalOutput
    val pins = EngineerEditor.visibleActionPins(config, action.pin)
    val options = buildList<EngineerSelectOption<String>> {
        for (pin in pins) add(EngineerSelectOption(pin, EngineerEditor.pinLabel(config, pin)))
        add(EngineerSelectOption(integerToken, "整数"))
        add(EngineerSelectOption(rationalToken, "有理数"))
    }
    val value = when {
        action.outputKind == ActionOutputKind.Integer -> integerToken
        action.outputKind == ActionOutputKind.Rational -> rationalToken
        else -> action.pin
    }
    EngineerSelectField(
        label = "输出",
        value = value,
        options = options,
        onValueChange = { choice ->
            when {
                choice == null -> Unit
                choice == integerToken -> onValueChange(EngineerOutputChoice.IntegerVariable)
                choice == rationalToken -> onValueChange(EngineerOutputChoice.RationalVariable)
                else -> onValueChange(EngineerOutputChoice.Pin(choice))
            }
        },
        fieldPath = "$fieldPath.pin",
        nullLabel = "未选择输出",
    )
}

/** 动作行摘要文案。 */
private fun actionSummary(action: ActionMapping, role: PinRole?): String {
    val input = if (EngineerEditor.isInputUnspecified(action)) {
        "表达式输入"
    } else {
        "输入 ${action.key ?: "未指定"}"
    }
    val output = when (action.outputKind) {
        ActionOutputKind.Pin -> action.pin ?: "未选择引脚"
        ActionOutputKind.Integer -> "整数变量 ${action.variableName ?: ""}".trim()
        ActionOutputKind.Rational -> "有理数变量 ${action.variableName ?: ""}".trim()
    }
    val currentMode = action.mode
    val modeText = if (action.outputKind == ActionOutputKind.Pin &&
        !EngineerEditor.isInputUnspecified(action) &&
        currentMode != null
    ) {
        " · " + EngineerEditor.controlModeLabel(currentMode, role, action.key)
    } else {
        ""
    }
    return "$input → $output$modeText"
}

/** 参数说明（按控制方式给出取值范围/方向提示）。 */
private fun parameterSupporting(mode: ControlMode?, role: PinRole?): String? = when (mode) {
    ControlMode.Incremental -> "−90–90°，负数即反向"
    ControlMode.Direct -> if (role == PinRole.Servo) "负号即反向" else "摇杆跟随时的满值"
    ControlMode.Speed -> "0–10000"
    ControlMode.Accelerate -> "0–10000"
    ControlMode.Single, ControlMode.Continuous -> "绝对值 ≤ 20，两位小数，正负表示方向"
    ControlMode.FrictionToggle -> "1–100%"
    ControlMode.FrictionStep -> "−100–100%，正加负减"
    ControlMode.FrictionContinuous -> "−100–100% 每秒，正加负减"
    ControlMode.FrictionAxis -> "1–100% 每秒"
    null -> null
}

/** 动作表卡片：一个按键循环切档，表格的每一列是一档。 */
@Composable
private fun EngineerActionTableCard(
    config: EngineerConfig,
    modeIndex: Int,
    tableIndex: Int,
    table: ActionTable,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUpdate: (EngineerConfig) -> Unit,
) {
    val fieldPath = "modes.$modeIndex.action_tables.$tableIndex"
    var expanded by remember(table.id) { mutableStateOf(table.key == null) }
    fun edit(transform: (ActionTable) -> ActionTable) {
        onUpdate(EngineerEditor.withActionTable(config, modeIndex, tableIndex, transform))
    }

    WizardSection(
        title = "动作表 ${tableIndex + 1}",
        subtitle = EngineerEditor.tableSummary(table),
        trailing = { PillTag(text = if (expanded) "已展开" else "已收起") },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
        ) {
            ExpressiveButton(
                text = if (expanded) "收起" else "展开",
                onClick = { expanded = !expanded },
                variant = ExpressiveButtonVariant.Text,
            )
            ExpressiveButton(
                text = "上移",
                onClick = { onUpdate(EngineerEditor.swapActionTable(config, modeIndex, tableIndex, tableIndex - 1)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveUp,
                leadingIcon = Icons.Default.ArrowUpward,
            )
            ExpressiveButton(
                text = "下移",
                onClick = { onUpdate(EngineerEditor.swapActionTable(config, modeIndex, tableIndex, tableIndex + 1)) },
                variant = ExpressiveButtonVariant.Text,
                enabled = canMoveDown,
                leadingIcon = Icons.Default.ArrowDownward,
            )
            ExpressiveButton(
                text = "复制",
                onClick = { onUpdate(EngineerEditor.duplicateActionTable(config, modeIndex, tableIndex)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.ContentCopy,
            )
            ExpressiveButton(
                text = "删除",
                onClick = { onUpdate(EngineerEditor.removeActionTable(config, modeIndex, tableIndex)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.DeleteOutline,
            )
        }
        if (!expanded) return@WizardSection

        VGap(AppSpacing.Md)
        WizardFieldTriple(
            first = {
                EngineerSelectField(
                    label = "下一档键",
                    value = table.key,
                    options = DIGITAL_REMOTE_KEYS.map { EngineerSelectOption(it, it) },
                    onValueChange = { key -> edit { EngineerEditor.withTableNextKey(it, key) } },
                    fieldPath = "$fieldPath.key",
                    nullLabel = "未选择按键",
                    supporting = "按一下前进一档",
                )
            },
            second = {
                val previousOptions = buildList<EngineerSelectOption<String>> {
                    add(EngineerSelectOption(null, "不使用"))
                    for (key in DIGITAL_REMOTE_KEYS) add(EngineerSelectOption(key, key))
                }
                EngineerSelectField(
                    label = "上一档键",
                    value = table.previousKey,
                    options = previousOptions,
                    onValueChange = { key ->
                        edit { EngineerEditor.withTablePreviousKey(it, key) }
                    },
                    fieldPath = "$fieldPath.prev_key",
                    nullLabel = "不使用",
                    supporting = "选填；不使用时只能循环切档",
                )
            },
            third = {
                WizardNumberField(
                    label = "档位数",
                    value = table.steps,
                    onValueChange = { steps -> edit { EngineerEditor.withTableSteps(it, steps) } },
                    fieldPath = "$fieldPath.steps",
                    suffix = "档",
                    supporting = "2–8 档",
                )
            },
        )
        VGap(AppSpacing.Sm)
        ToggleSettingRow(
            title = "越界重复",
            subtitle = if (table.previousKey == null) {
                "只有下一档键时固定开启：最后一档后回到第一档"
            } else {
                "开启后到首尾档循环；关闭后到达首尾档时停住"
            },
            checked = EngineerEditor.effectiveWrap(table),
            enabled = table.previousKey != null,
            onCheckedChange = { wrap -> edit { EngineerEditor.withTableWrap(it, wrap) } },
        )

        val rawSteps = table.steps ?: 2
        val displaySteps = rawSteps.coerceIn(1, 12)
        if (rawSteps !in 2..8) {
            VGap(AppSpacing.Sm)
            WizardWarningNote("档位数 $rawSteps 超出 2–8 的范围，检查页会拦截；表格最多显示 12 档。")
        }
        VGap(AppSpacing.Lg)
        WizardSubHeading("档位表")
        VGap(AppSpacing.Xs)
        Column(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "引脚",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(220.dp).padding(horizontal = AppSpacing.Xs),
                )
                for (step in 0 until displaySteps) {
                    Text(
                        text = "档 ${step + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(132.dp).padding(horizontal = AppSpacing.Xs),
                    )
                }
                Box(Modifier.width(72.dp))
            }
            table.rows.forEachIndexed { rowIndex, row ->
                EngineerActionTableRow(
                    config = config,
                    rowIndex = rowIndex,
                    rowPin = row.pin,
                    values = row.values,
                    steps = displaySteps,
                    fieldPath = "$fieldPath.rows.$rowIndex",
                    onUpdate = { transform -> edit(transform) },
                )
            }
        }
        VGap(AppSpacing.Sm)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            ExpressiveButton(
                text = "添加引脚",
                onClick = { edit { EngineerEditor.addTableRow(it) } },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.Add,
            )
        }
        VGap(AppSpacing.Sm)
        Text(
            text = "按一下前进一档，最后一档后回到第一档；每档整列写入后保持。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 动作表的一行：引脚 + 逐档数值 + 删除。 */
@Composable
private fun EngineerActionTableRow(
    config: EngineerConfig,
    rowIndex: Int,
    rowPin: String?,
    values: List<Int?>,
    steps: Int,
    fieldPath: String,
    onUpdate: ((ActionTable) -> ActionTable) -> Unit,
) {
    val cellLabel = EngineerEditor.tableCellLabel(config, rowPin)
    Row(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(220.dp)) {
            EngineerTablePinField(
                config = config,
                pin = rowPin,
                fieldPath = "$fieldPath.pin",
                onValueChange = { pin -> onUpdate { EngineerEditor.withTableRowPin(it, rowIndex, pin) } },
            )
        }
        for (step in 0 until steps) {
            Box(Modifier.width(132.dp)) {
                WizardNumberField(
                    label = cellLabel,
                    value = values.getOrNull(step),
                    onValueChange = { value ->
                        onUpdate { EngineerEditor.withTableCell(it, rowIndex, step, value) }
                    },
                    fieldPath = "$fieldPath.values.$step",
                    signed = true,
                )
            }
        }
        Box(Modifier.width(72.dp)) {
            ExpressiveButton(
                text = "删",
                onClick = { onUpdate { EngineerEditor.removeTableRow(it, rowIndex) } },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.DeleteOutline,
            )
        }
    }
}

/** 动作表行内引脚下拉（排除摩擦轮/未使用口，标签带备注）。 */
@Composable
private fun EngineerTablePinField(
    config: EngineerConfig,
    pin: String?,
    fieldPath: String,
    onValueChange: (String?) -> Unit,
) {
    val choices = EngineerEditor.tablePinChoices(config)
    val options = buildList<EngineerSelectOption<String>> {
        for (choice in choices) add(EngineerSelectOption(choice, EngineerEditor.pinLabel(config, choice)))
        if (pin != null && pin !in choices) {
            add(EngineerSelectOption(pin, "$pin（当前配置，不支持）", enabled = false))
        }
    }
    EngineerSelectField(
        label = "输出引脚",
        value = pin,
        options = options,
        onValueChange = onValueChange,
        fieldPath = fieldPath,
        nullLabel = "未选择引脚",
        supporting = if (choices.isEmpty()) "没有可用的舵机/电机输出，请先在「PWM 与引脚」配置角色" else null,
    )
}
