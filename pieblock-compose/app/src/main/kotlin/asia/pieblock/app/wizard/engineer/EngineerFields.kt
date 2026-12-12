@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.engineer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import asia.pieblock.app.wizard.common.LocalWizardHost
import asia.pieblock.app.wizard.common.WizardIssueHint
import asia.pieblock.app.wizard.common.wizardFieldHighlight
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.SelectField
import asia.pieblock.ui.kit.SelectOption

/**
 * 下拉选项（工程页专用）：支持「禁用项」与「空值项」。
 *
 * 与 common 的 `WizardSelectField` 的区别：
 * - 可把旧存档里的非法当前值作为禁用项置顶显示（对齐 Flutter 的「当前配置，不支持」）；
 * - 可显式提供 `value == null` 的选项（例如动作表的「上一档键：不使用」）。
 *
 * @param value 选项值；`null` 表示空值选项。
 * @param label 展示文字。
 * @param enabled 是否可选（false 只用于展示当前非法值）。
 */
@Immutable
data class EngineerSelectOption<T>(
    val value: T?,
    val label: String,
    val enabled: Boolean = true,
)

/**
 * 工程页通用下拉字段：只读输入框 + 菜单 + 校验问题 + 检查页跳转高亮。
 *
 * @param label 字段标签。
 * @param value 当前值。
 * @param options 候选（可含禁用项/空值项）。
 * @param onValueChange 选择回调；选中空值项时传 `null`。
 * @param fieldPath 字段路径（显示校验问题与检查页高亮）。
 * @param nullLabel 当前值为 `null` 且没有空值选项时的展示文字。
 * @param supporting 额外说明（校验问题优先）。
 */
@Composable
fun <T> EngineerSelectField(
    label: String,
    value: T?,
    options: List<EngineerSelectOption<T>>,
    onValueChange: (T?) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    nullLabel: String = "未选择",
    supporting: String? = null,
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    Column(modifier) {
        SelectField<T?>(
            label = label,
            value = value,
            options = options.map { option ->
                SelectOption<T?>(value = option.value, label = option.label, enabled = option.enabled)
            },
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().wizardFieldHighlight(fieldPath),
            enabled = enabled,
            format = { current ->
                options.firstOrNull { it.value == current }?.label
                    ?: if (current == null) nullLabel else current.toString()
            },
        )
        WizardIssueHint(issue)
        if (issue == null && supporting != null) {
            androidx.compose.material3.Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 引脚输出角色下拉：只列硬件能力允许的角色；当前非法角色禁用并说明。
 *
 * @param config 当前工程配置。
 * @param pin 引脚名（P60/MP03…）。
 * @param onValueChange 选中新角色后的回调。
 */
@Composable
fun EngineerRoleField(
    config: asia.pieblock.core.model.EngineerConfig,
    pin: String,
    onValueChange: (PinRole) -> Unit,
    modifier: Modifier = Modifier,
) {
    EngineerSelectField(
        label = pin,
        value = EngineerEditor.roleOf(config, pin),
        options = EngineerEditor.roleOptions(config, pin).map { option ->
            EngineerSelectOption(option.role, option.label, option.enabled)
        },
        onValueChange = { role -> if (role != null) onValueChange(role) },
        fieldPath = "pwm.pin_roles.$pin",
        modifier = modifier,
        nullLabel = "未选择角色",
    )
}

/**
 * 动作行「控制方式」下拉：候选由输入类型（按键/摇杆）与输出角色决定；
 * 当前值不在候选里时置顶禁用，提示「当前配置，不支持」。
 *
 * @param action 当前动作行。
 * @param role 输出引脚角色。
 * @param fieldPath 动作行字段路径（`modes.0.actions.0`）。
 * @param onValueChange 选中回调（`null` 表示未选择）。
 */
@Composable
fun EngineerControlModeField(
    action: asia.pieblock.core.model.ActionMapping,
    role: PinRole?,
    fieldPath: String,
    onValueChange: (asia.pieblock.core.model.ControlMode?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = EngineerEditor.visibleControlModes(action, role)
    EngineerSelectField(
        label = "控制方式",
        value = action.mode,
        options = modes.map { mode ->
            val supported = EngineerEditor.isControlModeSupported(mode, role, action.key)
            EngineerSelectOption(
                value = mode,
                label = EngineerEditor.controlModeLabel(mode, role, action.key) +
                    if (supported) "" else "（当前配置，不支持）",
                enabled = supported,
            )
        },
        onValueChange = onValueChange,
        fieldPath = "$fieldPath.mode",
        modifier = modifier,
        nullLabel = "未选择控制方式",
    )
}

/**
 * 动作参数输入框：支持整数与两位小数、带符号参数。
 *
 * 输入校验整串匹配（对齐 Flutter `_NumberField`）：不合法的新文本不会写回输入框，
 * 也不会写进配置；空串/单独负号按「未填写」存 `null`。
 *
 * @param label 浮动标签。
 * @param value 当前参数（`null` 未填写）。
 * @param onValueChange 合法输入后的回调。
 * @param fieldPath 字段路径（`modes.0.actions.0.parameter`）。
 * @param signed 是否允许负号（方向并入参数正负的控制方式）。
 * @param decimal 是否按两位小数编辑（舵机灵敏度）。
 * @param supporting 额外说明。
 */
@Composable
fun EngineerParameterField(
    label: String,
    value: NumberValue?,
    onValueChange: (NumberValue?) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
    decimal: Boolean = false,
    supporting: String? = null,
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    var text by remember { mutableStateOf(EngineerEditor.formatParameter(value)) }
    // 外部值变化（检查页跳转、切换控制方式后的取绝对值）时同步文本；
    // 用户正在输入的同值（如 "1.5" 与 Decimal(1.5)）不会被覆盖。
    LaunchedEffect(value, signed, decimal) {
        val parsed = EngineerEditor.parseParameterText(text, signed, decimal)
        if (parsed != value) text = EngineerEditor.formatParameter(value)
    }
    LabeledField(
        label = label,
        value = text,
        onValueChange = { raw ->
            if (EngineerEditor.isParameterTextValid(raw, signed, decimal)) {
                text = raw
                onValueChange(EngineerEditor.parseParameterText(raw, signed, decimal))
            }
        },
        modifier = modifier.wizardFieldHighlight(fieldPath),
        supporting = issue?.message ?: supporting,
        isError = issue?.severity == IssueSeverity.Error,
    )
    WizardIssueHint(issue)
}

/**
 * 单行文本输入框（表达式/变量名/引脚备注）：受控输入 + 校验问题 + 跳转高亮。
 *
 * @param label 浮动标签。
 * @param value 当前文本；`null` 显示空串。
 * @param onValueChange 文本变化回调（调用方决定空串是否存 `null`）。
 * @param fieldPath 字段路径。
 * @param supporting 额外说明（校验问题优先）。
 */
@Composable
fun EngineerTextField(
    label: String,
    value: String?,
    onValueChange: (String) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    var text by remember { mutableStateOf(value.orEmpty()) }
    LaunchedEffect(value) {
        val next = value.orEmpty()
        if (text != next) text = next
    }
    Column(modifier) {
        LabeledField(
            label = label,
            value = text,
            onValueChange = { raw ->
                text = raw
                onValueChange(raw)
            },
            modifier = Modifier.fillMaxWidth().wizardFieldHighlight(fieldPath),
            supporting = issue?.message ?: supporting,
            isError = issue?.severity == IssueSeverity.Error,
            singleLine = true,
            variant = asia.pieblock.ui.kit.LabeledFieldVariant.Filled,
        )
        WizardIssueHint(issue)
    }
}
