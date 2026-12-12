package asia.pieblock.app.wizard.common

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.validation.ValidationResult
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.SelectField
import asia.pieblock.ui.kit.SelectOption
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.kit.ValueSlider
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors
import kotlinx.coroutines.delay

/**
 * 向导宿主状态：外壳算好的校验结果/可见问题 + 跨页动作，经 CompositionLocal 下发给页面。
 *
 * 页面里的字段组件用 [issueFor] 自动显示标红与提示；检查页/代码页用 [requestStep]、
 * [jumpToIssue] 完成「跳到对应步骤」的交互，不需要自己拼保存与步骤记录逻辑。
 *
 * @property validation 当前配置的完整校验结果。
 * @property visibleIssues 按「是否已尝试过该步」过滤后的可见问题（见 [WizardGate.visibleIssues]）。
 * @property highlightField 检查页跳转后需要高亮/滚动到的字段路径；一段时间后自动清除。
 * @property requestStep 请求切到某一步（内部走校验阻断判定）。
 * @property jumpToIssue 跳到问题所在步骤并高亮对应字段。
 */
class WizardHost(
    val validation: ValidationResult = ValidationResult(emptyList(), emptyList()),
    val visibleIssues: List<ValidationIssue> = emptyList(),
    val highlightField: String? = null,
    val requestStep: (Int) -> Unit = {},
    val jumpToIssue: (ValidationIssue) -> Unit = {},
) {
    /** 某字段当前可见的问题；有 error 优先，用于字段标红。 */
    fun issueFor(fieldPath: String): ValidationIssue? {
        val matches = visibleIssues.filter { it.fieldPath == fieldPath }
        if (matches.isEmpty()) return null
        return matches.firstOrNull { it.severity == IssueSeverity.Error } ?: matches.first()
    }
}

/** 向导宿主的 CompositionLocal；未在 [WizardShell] 内使用时返回空实现（不崩溃）。 */
val LocalWizardHost = staticCompositionLocalOf { WizardHost() }

 /** 渲染页面内容时注入宿主状态（外壳与任务 15 的工程/调试页共用）。 */
@Composable
fun ProvideWizardHost(host: WizardHost, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalWizardHost provides host, content = content)
}

// ---------------------------------------------------------------------------
// 表单容器
// ---------------------------------------------------------------------------

/**
 * 一个卡片分组（M3E Dense 卡片 + 分区标题），页面里所有字段都应放进分组。
 *
 * @param title 分组标题。
 * @param subtitle 分组说明（可选）。
 * @param trailing 标题右侧插槽（例如「共 4 个」标签）。
 * @param content 分组内容。
 */
@Composable
fun WizardSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ExpressiveCard(modifier = modifier.fillMaxWidth(), variant = ExpressiveCardVariant.Dense) {
        SectionHeader(title = title, subtitle = subtitle, trailing = trailing)
        VGap(AppSpacing.Lg)
        content()
    }
}

/** 卡片内的二级小标题（例如「执行器 2」「云台执行器」）。 */
@Composable
fun WizardSubHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

/** 分组内的小节分隔线（多条同组配置之间用）。 */
@Composable
fun WizardGroupDivider(modifier: Modifier = Modifier) {
    VGap(AppSpacing.Sm)
    Hairline(modifier = modifier, alpha = 0.3f)
    VGap(AppSpacing.Sm)
}

/** 信息提示条（说明取值范围/硬件约束）。 */
@Composable
fun WizardInfoNote(text: String, modifier: Modifier = Modifier) {
    InlineNote(text = text, modifier = modifier, tone = StatusTone.Info)
}

/** 警示提示条（配置组合会导致功能不可用）。 */
@Composable
fun WizardWarningNote(text: String, modifier: Modifier = Modifier) {
    InlineNote(text = text, modifier = modifier, tone = StatusTone.Warning)
}

/** 错误提示条（当前配置阻断生成/推进）。 */
@Composable
fun WizardErrorNote(text: String, modifier: Modifier = Modifier) {
    InlineNote(text = text, modifier = modifier, tone = StatusTone.Error)
}

// ---------------------------------------------------------------------------
// 响应式字段行
// ---------------------------------------------------------------------------

private val InlineFieldBreakpoint: Dp = 560.dp

 /**
 * 两个字段一行：宽窗口并排，窄窗口自动堆叠。
 *
 * 页面可以用它把「通道号 / 摇杆死区」这类成对字段并排，而不必自己写
 * `BoxWithConstraints` + 权重。
 */
@Composable
fun WizardFieldPair(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= InlineFieldBreakpoint) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(1f)) { first() }
                Box(Modifier.weight(1f)) { second() }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            ) {
                first()
                second()
            }
        }
    }
}

/** 三个字段一行：宽窗口并排，窄窗口自动堆叠。 */
@Composable
fun WizardFieldTriple(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    third: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= InlineFieldBreakpoint * 1.5f) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(1f)) { first() }
                Box(Modifier.weight(1f)) { second() }
                Box(Modifier.weight(1f)) { third() }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            ) {
                first()
                second()
                third()
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 输入字段
// ---------------------------------------------------------------------------

/**
 * 整数输入字段：空串/仅负号 → `null`（未填写），其余解析成 [Int]。
 *
 * 取值完全交给 core-model 的 `Int?` 字段；越界/必填由 core-validation 在检查页统一点名，
 * 字段这里只显示当前可见的问题，不重复实现范围规则。
 *
 * @param label 浮动标签。
 * @param value 当前值；`null` 表示未填写。
 * @param onValueChange 值变化回调。
 * @param fieldPath 字段路径（用于显示校验问题与检查页跳转高亮）。
 * @param suffix 单位后缀（如 `duty`、`ms`、`°`）。
 * @param supporting 额外说明文字（与校验问题二选一显示，问题优先）。
 * @param signed 是否允许负号（归中偏移/顺时针限幅用）。
 */
@Composable
fun WizardNumberField(
    label: String,
    value: Int?,
    onValueChange: (Int?) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    supporting: String? = null,
    signed: Boolean = false,
    enabled: Boolean = true,
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    var text by remember { mutableStateOf(value?.toString().orEmpty()) }
    // 外部值变化（检查页跳转/重置）时同步文本；用户正在输入的同值不会被覆盖。
    LaunchedEffect(value) {
        if (text.toIntOrNull() != value) text = value?.toString().orEmpty()
    }
    LabeledField(
        label = label,
        value = text,
        onValueChange = { raw ->
            val sanitized = sanitizeIntegerInput(raw, signed)
            text = sanitized
            val parsed = sanitized.toIntOrNull()
            if (parsed != null) {
                onValueChange(parsed)
            } else if (sanitized.isEmpty() || sanitized == "-") {
                onValueChange(null)
            }
        },
        modifier = modifier.wizardFieldHighlight(fieldPath),
        suffix = suffix,
        supporting = issue?.message ?: supporting,
        isError = issue?.severity == IssueSeverity.Error,
        enabled = enabled,
    )
    WizardIssueHint(issue)
}

/**
 * 下拉选择字段（枚举/字符串键）：值可以为 `null`（显示 [nullLabel]）。
 *
 * @param fieldPath 字段路径（显示校验问题与跳转高亮）。
 * @param allowNull 是否允许「未选择/不使用」选项；`false` 时只列出 [options]。
 * @param nullLabel 空值文案：必填项用「未选择」，可选项用「不使用」。
 */
@Composable
fun <T> WizardSelectField(
    label: String,
    value: T?,
    options: List<Pair<T?, String>>,
    onValueChange: (T?) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowNull: Boolean = true,
    nullLabel: String = "未选择",
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    Column(modifier) {
        val selectOptions = buildList {
            if (allowNull) add(SelectOption<T?>(null, nullLabel))
            for ((optionValue, optionLabel) in options) add(SelectOption<T?>(optionValue, optionLabel))
        }
        SelectField<T?>(
            label = label,
            value = value,
            options = selectOptions,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().wizardFieldHighlight(fieldPath),
            enabled = enabled,
            format = { current ->
                options.firstOrNull { it.first == current }?.second
                    ?: if (current == null) nullLabel else current.toString()
            },
        )
        WizardIssueHint(issue)
    }
}

/** 滑块字段（灵敏度/占空比等整数档位）：整数百分比范围用 `steps` 铺满。 */
@Composable
fun WizardSliderField(
    title: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    fieldPath: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    unit: String = "%",
) {
    val issue = LocalWizardHost.current.issueFor(fieldPath)
    // 档位跨度大时用连续滑块（如灵敏度 10–200），小跨度（≤ 20 档）才画离散刻度点，
    // 避免长刻度串在 M3E 轨道上显得像虚线。
    val span = range.last - range.first
    Column(modifier.wizardFieldHighlight(fieldPath)) {
        ValueSlider(
            title = title,
            value = value.toFloat(),
            range = range.first.toFloat()..range.last.toFloat(),
            onValueChange = { onValueChange(it.toInt().coerceIn(range.first, range.last)) },
            steps = if (span <= 20) (span - 1).coerceAtLeast(0) else 0,
            format = { "${it.toInt()}$unit" },
            supporting = issue?.message ?: supporting,
        )
    }
}

// ---------------------------------------------------------------------------
// 问题提示
// ---------------------------------------------------------------------------

/** 字段下方的校验问题提示；[issue] 为 `null` 时不占位。 */
@Composable
fun WizardIssueHint(issue: ValidationIssue?, modifier: Modifier = Modifier) {
    if (issue == null) return
    val colors = statusToneColors(issueTone(issue), MaterialTheme.colorScheme)
    Text(
        text = "${issueKindLabel(issue.kind)}：${issue.message}",
        style = MaterialTheme.typography.bodySmall,
        color = colors.content,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.Xs, top = AppSpacing.Xxs),
    )
}

// ---------------------------------------------------------------------------
// 字段高亮/滚动
// ---------------------------------------------------------------------------

/**
 * 给字段加「检查页跳转高亮」：命中当前高亮路径时描边并滚动进视口。
 *
 * 只在 [LocalWizardHost] 的 `highlightField` 等于 [fieldPath] 时生效；外壳会在
 * 约 1.8 秒后自动清除高亮，避免一直闪。
 */
@Composable
fun Modifier.wizardFieldHighlight(fieldPath: String): Modifier {
    val host = LocalWizardHost.current
    val highlighted = host.highlightField == fieldPath
    val requester = remember(fieldPath) { BringIntoViewRequester() }
    LaunchedEffect(highlighted, fieldPath) {
        if (!highlighted) return@LaunchedEffect
        delay(60)
        try {
            requester.bringIntoView()
        } catch (_: Exception) {
            // 字段不在可滚动容器里时 bringIntoView 会失败；只影响高亮定位，不阻断渲染。
        }
    }
    val base = this.bringIntoViewRequester(requester)
    if (!highlighted) return base
    return base.border(
        width = 2.dp,
        color = MaterialTheme.colorScheme.tertiary,
        shape = MaterialTheme.shapes.medium,
    )
}

/** 把整数输入框的文本清理成「可选负号 + 数字」，避免中文/字母混入存档。 */
internal fun sanitizeIntegerInput(raw: String, signed: Boolean): String {
    val digits = raw.filter { it.isDigit() }.take(8)
    if (!signed) return digits
    val negative = raw.trimStart().startsWith("-")
    return if (negative) "-$digits" else digits
}

/** 页面顶部「当前步骤」标题块；供代码页等非滚动页自行摆放（外壳已统一渲染标题）。 */
@Composable
fun WizardInlineTitle(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized)
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = AppSpacing.Xs),
            )
        }
    }
}
