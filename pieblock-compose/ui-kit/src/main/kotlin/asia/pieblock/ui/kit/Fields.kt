@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 输入框语气：
 *
 * - [Filled]：M3 默认 filled 变体，填充 `surfaceContainerHighest`，用于页面画布。
 * - [Outlined]：描边变体，用于对话框（`surfaceContainerHigh` 容器）等
 *   「填充色与容器只差两个色阶」的场景；M3 对该场景的标准答案是 outlined。
 */
enum class LabeledFieldVariant {
    /** 填充容器 + 浮动 label。 */
    Filled,

    /** 静止描边 + 聚焦 primary 描边。 */
    Outlined,
}

/**
 * 当前组合内输入框的默认语气。
 *
 * [AppDialog] 会把它切到 [LabeledFieldVariant.Outlined]，这样对话框里的
 * [LabeledField] 无需逐个传参就自动可读。
 */
val LocalLabeledFieldVariant = compositionLocalOf { LabeledFieldVariant.Filled }

/**
 * 带浮动 label 的字段。
 *
 * @param label 浮动标签。
 * @param value 当前值。
 * @param onValueChange 值变化回调。
 * @param suffix 尾部单位后缀（例如 "ms"、"°"）。
 * @param supporting 辅助/错误说明文字。
 * @param singleLine 是否单行。
 * @param enabled 是否可编辑。
 * @param readOnly 只读（可选中复制，但不可编辑）。
 * @param isError 是否显示错误态。
 * @param variant 语气；默认取当前 `LocalLabeledFieldVariant`。
 */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    supporting: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    variant: LabeledFieldVariant = LocalLabeledFieldVariant.current,
) {
    val scheme = MaterialTheme.colorScheme
    when (variant) {
        LabeledFieldVariant.Filled -> TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            label = { Text(label) },
            suffix = suffix?.let { { Text(it, style = MaterialTheme.typography.labelMedium) } },
            supportingText = supporting?.let { { Text(it) } },
            trailingIcon = trailingIcon,
            singleLine = singleLine,
            isError = isError,
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHighest,
                unfocusedContainerColor = scheme.surfaceContainerHighest,
                focusedIndicatorColor = scheme.primary,
                unfocusedIndicatorColor = Color.Transparent,
                focusedLabelColor = scheme.primary,
                unfocusedLabelColor = scheme.onSurfaceVariant,
                cursorColor = scheme.primary,
            ),
        )
        LabeledFieldVariant.Outlined -> OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            readOnly = readOnly,
            label = { Text(label) },
            suffix = suffix?.let { { Text(it, style = MaterialTheme.typography.labelMedium) } },
            supportingText = supporting?.let { { Text(it) } },
            trailingIcon = trailingIcon,
            singleLine = singleLine,
            isError = isError,
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = scheme.primary,
                unfocusedBorderColor = scheme.outline,
                disabledBorderColor = scheme.outlineVariant,
                focusedLabelColor = scheme.primary,
                unfocusedLabelColor = scheme.onSurfaceVariant,
                cursorColor = scheme.primary,
            ),
        )
    }
}

/**
 * 滑块 + 实时值气泡。
 *
 * M3E 的滑块本身带 thumb 尺寸/形状动效；这里额外把当前值做成胶囊气泡，
 * 便于拖动时读数。
 *
 * @param title 滑块标题。
 * @param value 当前值。
 * @param range 取值区间。
 * @param onValueChange 值变化回调。
 * @param steps 中间档位数（0 表示连续）。
 * @param format 数值格式化函数，默认取整。
 * @param supporting 辅助说明。
 */
@Composable
fun ValueSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    format: (Float) -> String = { it.toInt().toString() },
    supporting: String? = null,
) {
    val sliderState = remember(range, steps) {
        SliderState(value, steps, range)
    }
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLargeEmphasized,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                },
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = format(value),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            enabled = enabled,
        )
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else 0.4f,
                ),
            )
        }
    }
}

/**
 * 开关设置行：左侧标题/副标题、右侧 M3 Switch。
 *
 * @param title 设置项标题。
 * @param subtitle 说明文字（可选）。
 * @param checked 当前开关状态。
 * @param onCheckedChange 状态变化回调。
 */
@Composable
fun ToggleSettingRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLargeEmphasized,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
