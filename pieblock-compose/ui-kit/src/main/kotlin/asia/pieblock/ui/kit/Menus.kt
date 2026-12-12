@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * 菜单项（数据描述，不含 UI）。
 *
 * @param label 菜单文字。
 * @param onClick 点击回调。
 * @param leadingIcon 前置图标。
 * @param trailingIcon 后置图标。
 * @param enabled 是否可用。
 * @param destructive 是否为破坏性操作（文字用 error 色）。
 */
@Immutable
data class MenuEntry(
    val label: String,
    val onClick: () -> Unit,
    val leadingIcon: ImageVector? = null,
    val trailingIcon: ImageVector? = null,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
)

/**
 * 下拉/菜单封装：统一 M3E 的容器色与中等圆角。
 *
 * @param expanded 是否展开（由调用方持有状态）。
 * @param onDismissRequest 关闭回调。
 * @param content 菜单内容（通常用 [PieBlockDropdownMenu] 或官方 `DropdownMenuItem`）。
 */
@Composable
fun PieBlockMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = content,
    )
}

/**
 * 数据驱动的下拉菜单：把 [MenuEntry] 列表渲染成官方 `DropdownMenuItem`。
 *
 * @param expanded 是否展开。
 * @param onDismissRequest 关闭回调。
 * @param entries 菜单项列表。
 */
@Composable
fun PieBlockDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
) {
    PieBlockMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
    ) {
        entries.forEach { entry ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (entry.destructive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            Color.Unspecified
                        },
                    )
                },
                onClick = {
                    onDismissRequest()
                    entry.onClick()
                },
                enabled = entry.enabled,
                leadingIcon = entry.leadingIcon?.let { icon ->
                    {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                trailingIcon = entry.trailingIcon?.let { icon ->
                    {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
            )
        }
    }
}

/** 下拉选项：值 + 展示文字 + 可用状态。 */
@Immutable
data class SelectOption<T>(
    val value: T,
    val label: String,
    val enabled: Boolean = true,
)

/**
 * 下拉选择字段：只读 [LabeledField] + 官方 `DropdownMenu` 的组合。
 *
 * 有意不使用 `ExposedDropdownMenuBox`：该 API 在 1.13 里仍在实验期，
 * 而「只读字段 + 锚定菜单」已经能覆盖桌面端的选择字段需求，且行为稳定。
 *
 * @param label 字段标签。
 * @param value 当前值。
 * @param options 选项列表。
 * @param onValueChange 选择回调。
 * @param enabled 是否可交互。
 * @param format 当前值的展示文本（默认寻找匹配选项的 label）。
 */
@Composable
fun <T> SelectField(
    label: String,
    value: T,
    options: List<SelectOption<T>>,
    onValueChange: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    format: (T) -> String = { current ->
        options.firstOrNull { it.value == current }?.label ?: current.toString()
    },
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        LabeledField(
            label = label,
            value = format(value),
            onValueChange = {},
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            readOnly = true,
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(enabled = enabled) { expanded = true },
        )
        PieBlockMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        expanded = false
                        if (option.enabled) onValueChange(option.value)
                    },
                    enabled = option.enabled,
                )
            }
        }
    }
}
