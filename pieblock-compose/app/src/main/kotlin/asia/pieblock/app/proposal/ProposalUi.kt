package asia.pieblock.app.proposal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.navigation.AppScreenRegistry
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.ProposalBridge
import asia.pieblock.app.shell.ProposalListener
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.StatusBadge
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.launch

/**
 * AI 提案功能的对外接线入口（供外壳/根协调者接入，不改 shell 目录下的文件）。
 *
 * 典型接法（任选，两个都接也幂等）：
 * ```kotlin
 * // 1) Main.kt 创建控制器后安装服务（可省：ProposalBannerHost 首次组合时会自动安装）
 * remember(controller) { ProposalUi.install(controller) }
 *
 * // 2) AppShell 顶栏下方放横幅 + 撤销条
 * ProposalBannerHost(state = state, controller = controller)
 *
 * // 3) 让「AI 提案」路由显示完整页面（否则仍是占位页）
 * //    defaultAppScreenRegistry().apply { ProposalUi.register(this) }
 * ```
 *
 * - 服务是进程内单例（按 [AppController] 身份缓存），重复 [install] 返回同一个实例；
 * - [install] 会把 [ProposalListener] 注册到 [ProposalBridge]，外部 `dispatch` 时立即刷新；
 * - [uninstall] 停掉轮询并移除监听（窗口关闭/测试清理用，生产可不调用）。
 */
object ProposalUi {
    private val services = ConcurrentHashMap<AppController, ProposalService>()

    /** 安装（或取回）控制器对应的提案服务；同时把监听者注册到 [ProposalBridge]。 */
    fun install(controller: AppController): ProposalService = services.computeIfAbsent(controller) { key ->
        val service = ProposalService(AppControllerProposalHost(key))
        key.installProposalListener(
            ProposalListener { projectPath, proposalPath ->
                service.onProposalArrived(projectPath, proposalPath)
            },
        )
        service
    }

    /** 已安装的提案服务；尚未安装返回 `null`。 */
    fun serviceFor(controller: AppController): ProposalService? = services[controller]

    /** 卸载服务：停止轮询/撤销计时并移除 [ProposalBridge] 监听者。 */
    fun uninstall(controller: AppController) {
        val service = services.remove(controller) ?: return
        service.dispose()
        if (services.isEmpty()) ProposalBridge.uninstall()
    }

    /** 「AI 提案」路由的页面实现（根协调者注册到 [AppScreenRegistry]）。 */
    fun screen(): AppScreen = ProposalRouteScreen

    /** 便捷注册：把「AI 提案」路由接上真实页面。 */
    fun register(registry: AppScreenRegistry) {
        registry.register(AppRoute.Proposal, screen())
    }
}

/** 「AI 提案」路由页面。 */
private object ProposalRouteScreen : AppScreen {
    @Composable
    override fun Content(state: AppState, controller: AppController) {
        ProposalScreen(state, controller)
    }
}

/**
 * 编辑器顶部的提案横幅宿主：发现 AI 提案时显示「查看 / 应用 / 丢弃」，
 * 应用后显示 6 秒撤销条；差异对话框也由这里托管。
 *
 * 放在顶栏下方、页面内容上方（由根协调者在 `AppShell` 里接线）。没打开工程时不显示。
 * 横幅/撤销条都没有时完全不占高度。
 *
 * @param state 外壳状态。
 * @param controller 应用控制器。
 * @param service 可选注入（测试/预览用）；`null` 时自动 [ProposalUi.install]。
 */
@Composable
fun ProposalBannerHost(
    state: AppState,
    controller: AppController,
    service: ProposalService? = null,
) {
    val resolved = remember(controller, service) { service ?: ProposalUi.install(controller) }
    // 工程切换后重新开始监听（同路径重复调用是幂等的）。
    LaunchedEffect(resolved, state.path) { resolved.watch(state.path) }
    if (!state.hasProject) return
    ProposalBanner(state, controller, resolved)
}

/**
 * 「AI 提案」页面：完整展示当前提案的摘要、改动字段、状态与操作。
 *
 * 点「查看差异」复用与横幅相同的 [ProposalDiffDialog]；应用/丢弃/撤销都走同一服务，
 * 因此横幅和本页看到的状态一致。
 */
@Composable
fun ProposalScreen(
    state: AppState,
    controller: AppController,
    service: ProposalService? = null,
) {
    val resolved = remember(controller, service) { service ?: ProposalUi.install(controller) }
    LaunchedEffect(resolved, state.path) { resolved.watch(state.path) }
    val scope = rememberCoroutineScope()
    val inspection = resolved.inspection
    val undo = resolved.undoSnapshot
    var showDiff by remember(resolved) { mutableStateOf(false) }
    val projectPath = state.path
    val document = state.document

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
    ) {
        PageHeader(
            title = AppRoute.Proposal.label,
            description = "外部 CLI/AI 生成的 .proposed 提案：查看逐字段差异、应用或丢弃。" +
                "应用是工程文件的唯一写者，写入后 6 秒内可撤销。",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(
                        label = inspection.statusLabel,
                        tone = inspection.statusTone,
                        animated = false,
                    )
                    HGap(AppSpacing.Sm)
                    ExpressiveButton(
                        text = "刷新",
                        onClick = { scope.launch { resolved.refresh() } },
                        variant = ExpressiveButtonVariant.Outlined,
                        leadingIcon = Icons.Outlined.Refresh,
                    )
                }
            },
        )

        if (projectPath == null || document == null) {
            EmptyState(
                title = "还没有打开工程",
                message = "打开一个 .pieproj 工程后，本页会自动检测同目录的 <工程>.proposed 提案。",
                icon = Icons.Outlined.AutoAwesome,
            )
        } else {
            ExpressiveCard(variant = ExpressiveCardVariant.Dense) {
                KeyValueRow(
                    label = "提案文件",
                    value = ProposalInspector.pathFor(projectPath).toString(),
                )
                KeyValueRow(
                    label = "工程文件",
                    value = projectPath.toString(),
                )
                KeyValueRow(
                    label = "轮询间隔",
                    value = "${PROPOSAL_POLL_INTERVAL_MILLIS}ms（应用是工程文件的唯一写者）",
                    mono = false,
                )
            }

            when {
                inspection.hasPending && inspection.proposal != null -> PendingProposalDetails(
                    inspection = inspection,
                    onReview = { showDiff = true },
                    onApply = { scope.launch { resolved.accept() } },
                    onDiscard = { scope.launch { resolved.discard() } },
                )

                inspection.isInvalid -> ExpressiveCard(
                    variant = ExpressiveCardVariant.Dense,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = "AI 提案无法读取：${inspection.error ?: "未知错误"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    VGap(AppSpacing.Md)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                        ExpressiveButton(
                            text = "丢弃",
                            onClick = { scope.launch { resolved.discard() } },
                            variant = ExpressiveButtonVariant.Tonal,
                        )
                        ExpressiveButton(
                            text = "刷新",
                            onClick = { scope.launch { resolved.refresh() } },
                            variant = ExpressiveButtonVariant.Outlined,
                        )
                    }
                }

                else -> EmptyState(
                    title = "当前没有待确认的 AI 提案",
                    message = "在工程副本上修改后运行 `pieblock-cli propose <工程.pieproj> " +
                        "--config <候选.pieproj>`；应用会自动检测同目录的 <工程>.proposed " +
                        "并在这里显示差异。",
                    icon = Icons.Outlined.AutoAwesome,
                    action = {
                        ExpressiveButton(
                            text = "立即刷新",
                            onClick = { scope.launch { resolved.refresh() } },
                            variant = ExpressiveButtonVariant.Tonal,
                            leadingIcon = Icons.Outlined.Refresh,
                        )
                    },
                )
            }

            if (undo != null) {
                ProposalUndoBar(
                    canUndo = resolved.canUndo(),
                    onUndo = { scope.launch { resolved.undo() } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            InlineNote(
                text = "CLI 只生成提案文件；只有本应用在用户确认后才写入工程，AI 不会直接改 .pieproj。",
                tone = StatusTone.Info,
            )

            if (showDiff && inspection.hasPending && inspection.proposal != null) {
                ProposalDiffDialog(
                    current = document.config,
                    proposal = inspection.proposal,
                    stale = inspection.stale,
                    dirty = inspection.dirty,
                    remainingErrors = inspection.remainingErrors,
                    onApply = {
                        showDiff = false
                        scope.launch { resolved.accept() }
                    },
                    onDismiss = { showDiff = false },
                )
            }
        }
    }
}

/** 横幅 + 撤销条（内部复用；横幅与提案页都读同一服务状态）。 */
@Composable
private fun ProposalBanner(state: AppState, controller: AppController, service: ProposalService) {
    val scope = rememberCoroutineScope()
    val inspection = service.inspection
    val undo = service.undoSnapshot
    val document = state.document
    val proposal = inspection.proposal
    var showDiff by remember(service) { mutableStateOf(false) }

    if (!inspection.hasPending && !inspection.isInvalid && undo == null) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        when {
            inspection.hasPending && document != null && proposal != null -> PendingProposalBanner(
                inspection = inspection,
                proposal = proposal,
                onReview = { showDiff = true },
                onApply = { scope.launch { service.accept() } },
                onDiscard = { scope.launch { service.discard() } },
            )

            inspection.isInvalid -> InvalidProposalBanner(
                message = inspection.error ?: "未知错误",
                onDiscard = { scope.launch { service.discard() } },
            )
        }

        if (undo != null) {
            ProposalUndoBar(canUndo = service.canUndo(), onUndo = { scope.launch { service.undo() } }, modifier = Modifier.fillMaxWidth())
        }
    }

    if (showDiff && inspection.hasPending && document != null && proposal != null) {
        ProposalDiffDialog(
            current = document.config,
            proposal = proposal,
            stale = inspection.stale,
            dirty = inspection.dirty,
            remainingErrors = inspection.remainingErrors,
            onApply = {
                showDiff = false
                scope.launch { service.accept() }
            },
            onDismiss = { showDiff = false },
        )
    }
}

/** 待确认提案的顶部横幅：图标 + 「N 处改动（标记）」 + 查看/应用/丢弃。 */
@Composable
private fun PendingProposalBanner(
    inspection: ProposalInspection,
    proposal: asia.pieblock.core.proposal.ProjectProposal,
    onReview: () -> Unit,
    onApply: () -> Unit,
    onDiscard: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.primary,
            )
            HGap(AppSpacing.Md)
            Text(
                text = inspection.summaryLine(proposal),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "查看",
                onClick = onReview,
                variant = ExpressiveButtonVariant.Text,
            )
            HGap(AppSpacing.Xs)
            ExpressiveButton(
                text = "应用",
                onClick = onApply,
                variant = ExpressiveButtonVariant.Filled,
            )
            HGap(AppSpacing.Xs)
            ExpressiveButton(
                text = "丢弃",
                onClick = onDiscard,
                variant = ExpressiveButtonVariant.Text,
            )
        }
    }
}

/** 提案文件损坏时的横幅：错误色 + 原因 + 丢弃。 */
@Composable
private fun InvalidProposalBanner(message: String, onDiscard: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onErrorContainer,
            )
            HGap(AppSpacing.Md)
            Text(
                text = "AI 提案无法读取：$message",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onErrorContainer,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "丢弃",
                onClick = onDiscard,
                variant = ExpressiveButtonVariant.Text,
            )
        }
    }
}

/** 应用提案后的撤销条：6 秒窗口内可点「撤销」原样恢复应用前文档。 */
@Composable
internal fun ProposalUndoBar(
    canUndo: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = scheme.primaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onPrimaryContainer,
            )
            HGap(AppSpacing.Md)
            Text(
                text = "已应用 AI 提案（${PROPOSAL_UNDO_WINDOW_MILLIS / 1000} 秒内可撤销）",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "撤销",
                onClick = onUndo,
                enabled = canUndo,
                variant = ExpressiveButtonVariant.Text,
            )
        }
    }
}

/** 「AI 提案」页面里待确认提案的详细卡片。 */
@Composable
private fun PendingProposalDetails(
    inspection: ProposalInspection,
    onReview: () -> Unit,
    onApply: () -> Unit,
    onDiscard: () -> Unit,
) {
    val proposal = inspection.proposal ?: return
    val scheme = MaterialTheme.colorScheme
    ExpressiveCard(variant = ExpressiveCardVariant.Dense) {
        SectionHeader(
            title = "AI 提交了改动提案",
            subtitle = inspection.summaryLine(proposal),
            trailing = {
                PillTag(
                    text = "${proposal.changedPaths.size} 处改动",
                    container = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                )
            },
        )
        VGap(AppSpacing.Md)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            if (inspection.stale) {
                PillTag(
                    text = "基于旧版本",
                    container = scheme.tertiaryContainer,
                    contentColor = scheme.onTertiaryContainer,
                )
            }
            if (inspection.dirty) {
                PillTag(
                    text = "你有未保存的改动",
                    container = scheme.errorContainer,
                    contentColor = scheme.onErrorContainer,
                )
            }
            if (inspection.remainingErrors > 0) {
                PillTag(
                    text = "工程仍有 ${inspection.remainingErrors} 个错误",
                    container = scheme.tertiaryContainer,
                    contentColor = scheme.onTertiaryContainer,
                )
            }
        }
        VGap(AppSpacing.Md)
        Text(
            text = "改动的字段",
            style = MaterialTheme.typography.titleSmall,
        )
        VGap(AppSpacing.Xs)
        if (proposal.changedPaths.isEmpty()) {
            Text(
                text = "（提案未给出字段摘要，请查看差异）",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            proposal.changedPaths.take(20).forEach { path ->
                Text(
                    text = path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            if (proposal.changedPaths.size > 20) {
                Text(
                    text = "还有 ${proposal.changedPaths.size - 20} 个字段…",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        VGap(AppSpacing.Lg)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            ExpressiveButton(
                text = "查看差异",
                onClick = onReview,
                variant = ExpressiveButtonVariant.Tonal,
            )
            ExpressiveButton(
                text = "应用",
                onClick = onApply,
                variant = ExpressiveButtonVariant.Filled,
            )
            ExpressiveButton(
                text = "丢弃",
                onClick = onDiscard,
                variant = ExpressiveButtonVariant.Text,
            )
        }
    }
}

/** 提案状态 → 页面徽章文案。 */
private val ProposalInspection.statusLabel: String
    get() = when (status) {
        ProposalStatus.None -> "无提案"
        ProposalStatus.Pending -> "待确认"
        ProposalStatus.Invalid -> "无法读取"
    }

/** 提案状态 → 页面徽章色调。 */
private val ProposalInspection.statusTone: StatusTone
    get() = when (status) {
        ProposalStatus.None -> StatusTone.Neutral
        ProposalStatus.Pending -> StatusTone.Info
        ProposalStatus.Invalid -> StatusTone.Error
    }

/**
 * 横幅摘要文案（与 Flutter `proposal_banner.dart` 逐字一致）：
 * `AI 提交了改动提案：N 处改动`，有标记时追加 `（基于旧版本，你有未保存的改动，工程仍有 K 个错误）`。
 */
internal fun ProposalInspection.summaryLine(proposal: asia.pieblock.core.proposal.ProjectProposal): String {
    val flags = buildList {
        if (stale) add("基于旧版本")
        if (dirty) add("你有未保存的改动")
        if (remainingErrors > 0) add("工程仍有 $remainingErrors 个错误")
    }
    val suffix = if (flags.isEmpty()) "" else "（${flags.joinToString("，")}）"
    return "AI 提交了改动提案：${proposal.changedPaths.size} 处改动$suffix"
}
