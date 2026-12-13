@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.core.validation.ValidationResult
import asia.pieblock.ui.kit.CompactStepBar
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.WpieWordmark
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.StatusBadge
import asia.pieblock.ui.kit.StepRail
import asia.pieblock.ui.kit.StepRailStep
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import kotlinx.coroutines.delay

/**
 * 一个向导步骤页的声明：稳定步骤 ID（与 core-model `ProjectKind.steps` 一致）+ 标题 +
 * 渲染函数。
 *
 * 各工程类型的页面注册在同一个 [WizardShell] 里；工程/调试任务只需构造自己的
 * `List<WizardPageSpec>` 并复用 [WizardShell]，不用再实现顶栏/步骤栏/底部导航。
 *
 * @param stepId 稳定步骤 ID（`remote`/`mechanism`/`controls`/`review`/`code`/`deploy`…）。
 * @param title 步骤标题（显示在顶部信息条）。
 * @param subtitle 步骤说明（顶部信息条副标题 + 步骤栏当前项提示）。
 * @param scrollable 内容是否由外壳包一层纵向滚动；代码页这类需要内部滚动的页面传 `false`。
 * @param render 页面内容渲染函数。
 */
class WizardPageSpec(
    val stepId: String,
    val title: String,
    val subtitle: String? = null,
    val scrollable: Boolean = true,
    val render: @Composable (AppState, AppController) -> Unit,
)

private val WizardWideBreakpoint = 1000.dp
private val WizardRailWidth = 236.dp
private const val HighlightDurationMillis = 1800L

/**
 * 分步向导外壳（步兵/工程/调试共用）：
 *
 * - 步骤栏（宽窗口纵向 / 窄窗口横向紧凑条）+ 顶部信息条（工程信息、步骤序号、保存状态）；
 * - 「上一步 / 下一步」底部操作区，下一步文案按步骤自动切换（检查页→生成代码、代码页→烧录）；
 * - 步骤切换动效（淡入 + 轻微横向位移，方向随前进/后退变化）；
 * - 校验阻断推进：向前切换时 `stepIndex <= 当前步骤` 的 error 会挡下并跳到第一条错误所在步骤
 *   （判定逻辑见 [WizardGate]），当前页的可见问题显示在底部提示条与字段下方；
 * - 检查页跳转：页面通过 [LocalWizardHost] 的 `jumpToIssue` 切步骤并高亮字段。
 *
 * 页面内容只读写 [AppState] / [AppController]：编辑走 `controller.updateDocument/updateConfig`
 * （自动保存由外壳负责），步骤切换走 `controller.goToStep`。
 *
 * @param state 应用状态快照。
 * @param controller 应用控制器。
 * @param pages 步骤页列表（按步骤 ID 匹配）。
 * @param modifier 外壳修饰符。
 * @param showProjectInfo 顶部信息条是否显示工程名/类型；已由全局顶栏展示时可按需关闭。
 */
@Composable
fun WizardShell(
    state: AppState,
    controller: AppController,
    pages: List<WizardPageSpec>,
    modifier: Modifier = Modifier,
    showProjectInfo: Boolean = true,
) {
    val document = state.document
    val kind: ProjectKind? = document?.kind
    if (document == null || kind == null || pages.isEmpty()) {
        NoProjectPlaceholder(controller = controller, modifier = modifier)
        return
    }
    val totalSteps = WizardSteps.count(kind)
    val currentIndex = state.stepIndex.coerceIn(0, totalSteps - 1)
    val steps = remember(kind) { WizardSteps.steps(kind) }
    // 校验结果只在配置变化时重算：步兵配置很小，重算成本可忽略。
    val validation: ValidationResult = remember(document.config) { ProjectValidator.validate(document) }
    var attemptedStepIds by remember(kind) { mutableStateOf(emptySet<String>()) }
    var highlightedField by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(highlightedField) {
        if (highlightedField == null) return@LaunchedEffect
        delay(HighlightDurationMillis)
        highlightedField = null
    }

    val requestStep: (Int) -> Unit = { target ->
        val decision = WizardGate.decide(kind, currentIndex, target, validation)
        if (decision.allowed) {
            controller.goToStep(target)
        } else {
            decision.jumpToStep
                ?.takeIf { it != currentIndex }
                ?.let { controller.goToStep(it) }
            controller.showMessage(decision.message ?: "当前步骤存在未修正的错误")
        }
    }
    val jumpToIssue: (ValidationIssue) -> Unit = { issue ->
        val target = WizardGate.stepIndex(kind, issue.stepId)
        attemptedStepIds = attemptedStepIds + issue.stepId
        controller.goToStep(target)
        highlightedField = issue.fieldPath
    }
    val host = WizardHost(
        validation = validation,
        visibleIssues = WizardGate.visibleIssues(kind, currentIndex, validation, attemptedStepIds),
        highlightField = highlightedField,
        requestStep = requestStep,
        jumpToIssue = jumpToIssue,
    )

    val stepIds = steps.map { it.id }
    val maxVisited = maxOf(state.maxVisitedStep, currentIndex)
    val railSteps = steps.map { step ->
        StepRailStep(
            title = step.label,
            subtitle = pages.firstOrNull { it.stepId == step.id }?.subtitle,
        )
    }

    ProvideWizardHost(host) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val wide = maxWidth >= WizardWideBreakpoint
            val onAttemptCurrentStep: () -> Unit = {
                stepIds.getOrNull(currentIndex)?.let { attemptedStepIds = attemptedStepIds + it }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    StepRail(
                        steps = railSteps,
                        current = currentIndex,
                        onSelect = requestStep,
                        modifier = Modifier.width(WizardRailWidth),
                        maxVisited = maxVisited,
                        header = "配置步骤",
                        footer = { WizardRailFooter(kind) },
                    )
                    WizardStepPane(
                        state = state,
                        controller = controller,
                        pages = pages,
                        currentIndex = currentIndex,
                        totalSteps = totalSteps,
                        stepIds = stepIds,
                        kind = kind,
                        validation = validation,
                        attemptedStepIds = attemptedStepIds,
                        showProjectInfo = showProjectInfo,
                        onRequestStep = requestStep,
                        onAttemptCurrentStep = onAttemptCurrentStep,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    CompactStepBar(
                        steps = railSteps,
                        current = currentIndex,
                        onSelect = requestStep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Sm),
                        maxVisited = maxVisited,
                    )
                    WizardStepPane(
                        state = state,
                        controller = controller,
                        pages = pages,
                        currentIndex = currentIndex,
                        totalSteps = totalSteps,
                        stepIds = stepIds,
                        kind = kind,
                        validation = validation,
                        attemptedStepIds = attemptedStepIds,
                        showProjectInfo = showProjectInfo,
                        onRequestStep = requestStep,
                        onAttemptCurrentStep = onAttemptCurrentStep,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 步骤面板：标题条 + 动效内容 + 底部导航
// ---------------------------------------------------------------------------

@Composable
private fun WizardStepPane(
    state: AppState,
    controller: AppController,
    pages: List<WizardPageSpec>,
    currentIndex: Int,
    totalSteps: Int,
    stepIds: List<String>,
    kind: ProjectKind,
    validation: ValidationResult,
    attemptedStepIds: Set<String>,
    showProjectInfo: Boolean,
    onRequestStep: (Int) -> Unit,
    onAttemptCurrentStep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    fun pageAt(index: Int): WizardPageSpec? =
        pages.firstOrNull { it.stepId == stepIds.getOrNull(index) }
            ?: pages.firstOrNull { it.stepId == "review" }
            ?: pages.firstOrNull()

    Column(modifier) {
        pageAt(currentIndex)?.let { page ->
            WizardHeader(
                state = state,
                kind = kind,
                page = page,
                currentIndex = currentIndex,
                totalSteps = totalSteps,
                showProjectInfo = showProjectInfo,
            )
        }
        Hairline(alpha = 0.35f)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = currentIndex,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val enter = fadeIn(animationSpec = tween(220)) +
                        slideInHorizontally(animationSpec = tween(260)) { width ->
                            if (forward) width / 7 else -width / 7
                        }
                    val exit = fadeOut(animationSpec = tween(130)) +
                        slideOutHorizontally(animationSpec = tween(200)) { width ->
                            if (forward) -width / 9 else width / 9
                        }
                    enter togetherWith exit
                },
                label = "wizard-step-content",
            ) { index ->
                val page = pageAt(index)
                if (page == null) {
                    Box(Modifier.fillMaxSize())
                } else if (page.scrollable) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = AppSpacing.Xl, vertical = AppSpacing.Lg),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
                    ) {
                        page.render(state, controller)
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(AppSpacing.Lg)) {
                        page.render(state, controller)
                    }
                }
            }
        }
        Hairline(alpha = 0.35f)
        WizardBottomBar(
            currentIndex = currentIndex,
            totalSteps = totalSteps,
            kind = kind,
            validation = validation,
            attemptedStepIds = attemptedStepIds,
            onPrevious = WizardGate.previousTarget(currentIndex)?.let { target ->
                { onRequestStep(target) }
            },
            onNext = WizardGate.nextTarget(kind, currentIndex)?.let { target ->
                {
                    onAttemptCurrentStep()
                    onRequestStep(target)
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 顶部信息条
// ---------------------------------------------------------------------------

@Composable
private fun WizardHeader(
    state: AppState,
    kind: ProjectKind,
    page: WizardPageSpec,
    currentIndex: Int,
    totalSteps: Int,
    showProjectInfo: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Xl, vertical = AppSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
    ) {
        Column(Modifier.weight(1f)) {
            if (showProjectInfo) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    PillTag(text = kind.label)
                    Text(
                        text = state.projectName,
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                VGap(AppSpacing.Xs)
            }
            Text(page.title, style = MaterialTheme.typography.headlineSmallEmphasized)
            page.subtitle?.let { subtitle ->
                VGap(AppSpacing.Xxs)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
            PillTag(text = "步骤 ${currentIndex + 1} / $totalSteps")
            StatusBadge(
                label = saveStatusLabel(state.saveStatus),
                tone = saveStatusTone(state.saveStatus),
                animated = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 底部导航
// ---------------------------------------------------------------------------

@Composable
private fun WizardBottomBar(
    currentIndex: Int,
    totalSteps: Int,
    kind: ProjectKind,
    validation: ValidationResult,
    attemptedStepIds: Set<String>,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
) {
    val reviewIndex = WizardSteps.reviewIndex(kind)
    val problems = if (currentIndex < reviewIndex) {
        WizardGate.stepProblems(kind, currentIndex, validation, attemptedStepIds)
    } else {
        emptyList()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Xl, vertical = AppSpacing.Md),
    ) {
        if (problems.isNotEmpty()) {
            val hasError = problems.any { it.severity == IssueSeverity.Error }
            InlineNote(
                text = "本页有 ${problems.size} 项待修正：" +
                    problems.take(2).joinToString("；") { it.message } +
                    if (problems.size > 2) " 等" else "",
                tone = if (hasError) StatusTone.Error else StatusTone.Warning,
            )
            VGap(AppSpacing.Sm)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            Text(
                text = "步骤 ${currentIndex + 1} / $totalSteps",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            ExpressiveButton(
                text = "上一步",
                onClick = onPrevious ?: {},
                variant = ExpressiveButtonVariant.Outlined,
                enabled = onPrevious != null,
                leadingIcon = Icons.AutoMirrored.Filled.ArrowBack,
            )
            ExpressiveButton(
                text = WizardGate.nextLabel(kind, currentIndex),
                onClick = onNext ?: {},
                variant = ExpressiveButtonVariant.Filled,
                enabled = onNext != null,
                trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 步骤栏底部标识与无工程占位
// ---------------------------------------------------------------------------

@Composable
private fun WizardRailFooter(kind: ProjectKind) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(AppSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        WpieWordmark(height = 22.dp)
        Column {
            Text("PIE-Block", style = MaterialTheme.typography.labelMedium)
            Text(
                text = kind.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoProjectPlaceholder(controller: AppController, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(AppSpacing.Xxl), contentAlignment = Alignment.Center) {
        EmptyState(
            title = "尚未打开工程",
            message = "分步向导需要先新建或打开一份 .pieproj 工程。",
            icon = Icons.Default.FolderOpen,
            action = {
                ExpressiveButton(
                    text = "返回工作台",
                    onClick = controller::goHome,
                    variant = ExpressiveButtonVariant.Filled,
                )
            },
        )
    }
}
