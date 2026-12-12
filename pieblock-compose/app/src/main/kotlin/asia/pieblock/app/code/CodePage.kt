@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.code

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.ui.kit.BuildArtifact as UiBuildArtifact
import asia.pieblock.ui.kit.BuildArtifactPanel
import asia.pieblock.ui.kit.BuildStatus
import asia.pieblock.ui.kit.CodeText
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.LoadingSpinner
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.kit.WavyProgress
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「生成代码」页（对齐 Flutter `wizard_pages_code.dart`）。
 *
 * 布局：顶部页面标题 → 左侧代码区（C 代码 / 汇编列表切换、搜索、复制、导出、浮动工具栏）
 * → 右侧构建产物面板（编译日志 / HEX 校验 / 大小 / 耗时 / 失败态）。
 *
 * 进入页面只生成 C，不编译；点「汇编」才用内置 SDCC 做一次完整构建并显示链接后的
 * `main.rst` 列表（同一份源码切回汇编直接复用上次结果，「重新编译」可强制重跑）。
 * 构建/搜索/显现全部在后台或 Compose 帧内完成，不阻塞界面。
 */
@Composable
fun CodePage(state: AppState, controller: AppController) {
    val scope = rememberCoroutineScope()
    val settingsProvider = remember(controller) { { controller.state.settings } }
    val build = remember(scope) { CodeBuildController(scope, settingsProvider) }
    DisposableEffect(build) {
        onDispose { build.dispose() }
    }

    val document = state.document
    val preview = remember(document) { CodegenPreview.generate(document) }
    val buildState = build.state
    var showListing by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchIndex by remember { mutableStateOf(0) }

    val currentText = if (showListing) buildState.listing.orEmpty() else preview.source
    val currentLines = remember(currentText) { CodeText.splitLines(currentText) }
    val listingDocument = remember(buildState.listing) {
        buildState.listing?.let { ListingDocument.parse(it) }
    }
    val rawSearch = remember(currentLines, query) { CodeSearch.search(currentLines, query) }
    val search = remember(rawSearch, searchIndex) { CodeSearch.select(rawSearch, searchIndex) }
    LaunchedEffect(query, currentText) { searchIndex = 0 }

    // 逐行显现：文本变化（切 C/汇编、重新生成）时从头淡入。
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(currentText) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, animationSpec = tween(durationMillis = 650))
    }
    val revealProgress by reveal.asState()

    // 运行中的耗时读数，每 0.5 秒刷新一次。
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(buildState.running) {
        while (buildState.running) {
            nowMillis = System.currentTimeMillis()
            delay(500)
        }
    }

    val projectKind = document?.kind
    val fileName = if (showListing) "main.rst" else "main.c"
    val fileExtension = if (showListing) "rst" else "c"
    val errorText = preview.error

    fun compileListing(force: Boolean) {
        val kind = projectKind ?: return
        if (!preview.available) return
        build.build(kind, preview.source, force)
    }

    fun selectListing(target: Boolean) {
        showListing = target
        if (!target) return
        if (preview.available && !buildState.running &&
            (!buildState.hasListing || buildState.listingSource != preview.source)
        ) {
            compileListing(force = false)
        }
    }

    fun copyCurrent() {
        val text = currentText
        if (text.isEmpty()) return
        if (ClipboardSupport.copyText(text)) {
            controller.showMessage("已复制 $fileName（${currentLines.size} 行）")
        } else {
            controller.showError("复制失败", "当前环境无法访问系统剪贴板")
        }
    }

    fun exportCurrent() {
        val text = currentText
        if (text.isEmpty()) return
        val target = GeneratedTextExport.chooseSavePath(
            title = "导出 $fileName",
            suggestedName = GeneratedTextExport.suggestedName(state.projectName, fileExtension),
            extension = fileExtension,
        ) ?: return
        scope.launch {
            try {
                GeneratedTextExport.writeText(target, text)
                controller.showMessage("已导出 $fileName 到 $target")
            } catch (error: Throwable) {
                controller.showError("导出失败", error.message ?: error.toString())
            }
        }
    }

    fun backToReview() {
        val kind = projectKind ?: return
        val reviewIndex = kind.steps.indexOfFirst { it.id == "review" }
        controller.navigate(AppRoute.Wizard)
        if (reviewIndex >= 0) controller.goToStep(reviewIndex)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 1080.dp
        Column(
            Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (compact) AppSpacing.Xl else AppSpacing.Xxl,
                    vertical = AppSpacing.Xl,
                ),
        ) {
            PageHeader(
                title = "生成代码",
                description = "main.c 由当前配置实时生成、只读且不写回工程；汇编来自真实 SDCC 构建的 main.rst 列表。",
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillTag(
                            text = projectKind?.label ?: "未打开工程",
                            leading = Icons.Default.Code,
                        )
                    }
                },
            )
            VGap(AppSpacing.Xl)
            if (!preview.available) {
                CodeGenerationError(
                    message = errorText ?: "配置尚未完成，不能生成代码",
                    onBackToReview = ::backToReview,
                    modifier = Modifier.fillMaxSize(),
                )
                return@Column
            }
            val workspace = @Composable { modifier: Modifier ->
                CodeWorkspace(
                    modifier = modifier,
                    fileName = fileName,
                    showListing = showListing,
                    preview = preview,
                    buildState = buildState,
                    listingDocument = listingDocument,
                    lines = currentLines,
                    revealProgress = revealProgress,
                    search = search,
                    searchOpen = searchOpen,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleSearch = {
                        if (searchOpen) {
                            searchOpen = false
                            query = ""
                        } else {
                            searchOpen = true
                        }
                    },
                    onCloseSearch = {
                        searchOpen = false
                        query = ""
                    },
                    onSelectListing = ::selectListing,
                    onSearchPrevious = { searchIndex = CodeSearch.previous(search).currentIndex },
                    onSearchNext = { searchIndex = CodeSearch.next(search).currentIndex },
                    onCopy = ::copyCurrent,
                    onExport = ::exportCurrent,
                    onCompile = { compileListing(force = true) },
                    onCancelBuild = build::cancel,
                )
            }
            val sidebar = @Composable { modifier: Modifier ->
                CodeBuildSidebar(
                    modifier = modifier,
                    buildState = buildState,
                    listingDocument = listingDocument,
                    elapsedMillis = buildState.startedAtMillis?.let { started ->
                        if (buildState.running) (nowMillis - started).coerceAtLeast(0) else buildState.durationMillis
                    },
                    onCompile = { compileListing(force = true) },
                    onCancel = build::cancel,
                    canCompile = preview.available && projectKind != null,
                )
            }
            if (compact) {
                Column(Modifier.fillMaxSize()) {
                    workspace(Modifier.weight(1f).fillMaxWidth())
                    VGap(AppSpacing.Md)
                    Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        sidebar(Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    workspace(Modifier.weight(1f).fillMaxSize())
                    HGap(AppSpacing.Lg)
                    sidebar(Modifier.width(360.dp).fillMaxSize())
                }
            }
        }
    }
}

/** 配置错误时的整页空状态：说明第一条阻断错误并给出返回检查页入口。 */
@Composable
private fun CodeGenerationError(
    message: String,
    onBackToReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            InlineNote(
                text = "配置尚未通过阻断校验：$message",
                tone = StatusTone.Error,
                modifier = Modifier.widthIn(max = 760.dp),
            )
            VGap(AppSpacing.Lg)
            EmptyState(
                title = "无法生成代码",
                message = "返回检查页修正第一条错误后即可生成。",
                icon = Icons.Default.Warning,
                modifier = Modifier.widthIn(max = 640.dp),
                action = {
                    ExpressiveButton(
                        text = "返回检查页",
                        onClick = onBackToReview,
                        leadingIcon = Icons.Default.Rule,
                    )
                },
            )
        }
    }
}

/**
 * 左侧代码工作区：标题栏（C/汇编切换 + 编译按钮）、代码面板、搜索浮层、浮动工具栏。
 */
@Composable
private fun CodeWorkspace(
    modifier: Modifier,
    fileName: String,
    showListing: Boolean,
    preview: CodePreview,
    buildState: CodeBuildState,
    listingDocument: ListingDocument?,
    lines: List<String>,
    revealProgress: Float,
    search: SearchState,
    searchOpen: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSelectListing: (Boolean) -> Unit,
    onSearchPrevious: () -> Unit,
    onSearchNext: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onCompile: () -> Unit,
    onCancelBuild: () -> Unit,
) {
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        ) {
            Text(fileName, style = MaterialTheme.typography.titleMediumEmphasized)
            PillTag("只读")
            if (showListing && listingDocument != null) {
                PillTag("as251 列表 · ${listingDocument.instructionCount} 条指令")
            }
            Spacer(Modifier.weight(1f))
            ConnectedButtonGroup(
                segments = listOf(
                    ConnectedSegment(value = false, label = "C 代码", icon = Icons.Default.Code),
                    ConnectedSegment(value = true, label = "汇编", icon = Icons.Default.Memory),
                ),
                selected = showListing,
                onSelect = onSelectListing,
                modifier = Modifier.widthIn(max = 260.dp),
            )
            ExpressiveButton(
                text = if (showListing) "重新编译" else "编译并校验 HEX",
                onClick = onCompile,
                leadingIcon = Icons.Default.Build,
                enabled = preview.available,
                loading = buildState.running,
                variant = ExpressiveButtonVariant.Tonal,
            )
        }
        VGap(AppSpacing.Md)
        Box(Modifier.fillMaxSize()) {
            when {
                !showListing -> CodeSurfaceView(
                    lines = lines,
                    modifier = Modifier.fillMaxSize(),
                    listing = false,
                    revealProgress = revealProgress,
                    search = search,
                )

                buildState.running -> ListingPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    compiling = true,
                    message = buildState.stage.detail.ifEmpty { "正在编译汇编列表…" },
                    progress = buildState.stage.fraction,
                    counter = buildState.stage.counter,
                    onRetry = null,
                )

                buildState.status == BuildStatus.Failed -> ListingPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    compiling = false,
                    message = buildState.error ?: "构建失败，请查看右侧构建日志",
                    progress = null,
                    counter = null,
                    onRetry = onCompile,
                )

                buildState.listingError != null -> ListingPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    compiling = false,
                    message = buildState.listingError,
                    progress = null,
                    counter = null,
                    onRetry = onCompile,
                )

                buildState.hasListing -> CodeSurfaceView(
                    lines = lines,
                    modifier = Modifier.fillMaxSize(),
                    listing = true,
                    revealProgress = revealProgress,
                    search = search,
                )

                else -> ListingPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    compiling = false,
                    message = "汇编栏需要一次完整构建：编译全部模块并链接，链接器才会产出带真实地址与机器码的 main.rst。",
                    progress = null,
                    counter = null,
                    onRetry = onCompile,
                    retryLabel = "编译汇编列表",
                )
            }

            if (searchOpen && lines.isNotEmpty()) {
                SearchOverlay(
                    modifier = Modifier.align(Alignment.TopCenter).padding(AppSpacing.Md),
                    query = query,
                    search = search,
                    onQueryChange = onQueryChange,
                    onPrevious = onSearchPrevious,
                    onNext = onSearchNext,
                    onClose = onCloseSearch,
                )
            }

            FloatingCodeToolbar(
                modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpacing.Lg),
                enabled = lines.isNotEmpty(),
                running = buildState.running,
                searchOpen = searchOpen,
                onSearch = onToggleSearch,
                onCopy = onCopy,
                onExport = onExport,
                onRebuild = onCompile,
                onCancel = onCancelBuild,
            )
        }
    }
}

/** 代码区浮动的圆角工具栏：搜索 / 复制 / 导出 / 重新编译 / 取消。 */
@Composable
private fun FloatingCodeToolbar(
    modifier: Modifier,
    enabled: Boolean,
    running: Boolean,
    searchOpen: Boolean,
    onSearch: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onRebuild: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconActionButton(
                icon = Icons.Default.Search,
                contentDescription = if (searchOpen) "关闭搜索" else "在代码中搜索",
                onClick = onSearch,
                enabled = enabled,
                containerColor = if (searchOpen) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
            )
            IconActionButton(
                icon = Icons.Default.ContentCopy,
                contentDescription = "复制全部",
                onClick = onCopy,
                enabled = enabled,
            )
            IconActionButton(
                icon = Icons.Default.SaveAlt,
                contentDescription = "导出当前文件",
                onClick = onExport,
                enabled = enabled,
            )
            IconActionButton(
                icon = Icons.Default.Refresh,
                contentDescription = "重新编译",
                onClick = onRebuild,
                enabled = !running,
            )
            if (running) {
                IconActionButton(
                    icon = Icons.Default.StopCircle,
                    contentDescription = "取消编译",
                    onClick = onCancel,
                    contentColor = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** 搜索浮层：输入框 + 命中计数 + 上一个/下一个 + 关闭。 */
@Composable
private fun SearchOverlay(
    modifier: Modifier,
    query: String,
    search: SearchState,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            LabeledField(
                label = "在代码中搜索",
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.width(280.dp),
                singleLine = true,
                trailingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
            Text(
                text = search.counter,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(56.dp),
            )
            IconActionButton(
                icon = Icons.Default.ArrowUpward,
                contentDescription = "上一个匹配",
                onClick = onPrevious,
                enabled = search.matches.isNotEmpty(),
            )
            IconActionButton(
                icon = Icons.Default.ArrowDownward,
                contentDescription = "下一个匹配",
                onClick = onNext,
                enabled = search.matches.isNotEmpty(),
            )
            IconActionButton(
                icon = Icons.Default.Close,
                contentDescription = "关闭搜索",
                onClick = onClose,
            )
        }
    }
}

/** 汇编栏未就绪时的占位：编译中显示进度与阶段，失败/缺列表时给出原因与重试。 */
@Composable
private fun ListingPlaceholder(
    modifier: Modifier,
    compiling: Boolean,
    message: String,
    progress: Float?,
    counter: String?,
    onRetry: (() -> Unit)?,
    retryLabel: String = "重试",
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(AppSpacing.Xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (compiling) {
                LoadingSpinner(contained = true)
                VGap(AppSpacing.Lg)
            } else {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = scheme.onSurfaceVariant,
                )
                VGap(AppSpacing.Md)
            }
            Text(
                text = if (compiling) "正在编译汇编列表" else "汇编列表不可用",
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            VGap(AppSpacing.Sm)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (counter != null) {
                VGap(AppSpacing.Md)
                WavyProgress(progress = progress, contentDescription = "编译进度")
                VGap(AppSpacing.Xs)
                Text(
                    text = counter,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (onRetry != null) {
                VGap(AppSpacing.Lg)
                ExpressiveButton(
                    text = retryLabel,
                    onClick = onRetry,
                    leadingIcon = Icons.Default.Build,
                    variant = ExpressiveButtonVariant.Tonal,
                )
            }
        }
    }
}

/**
 * 右侧构建产物面板：编译日志 / HEX 校验 / 固件大小 / 耗时 / 失败态。
 *
 * 直接复用 ui-kit [BuildArtifactPanel]，产物明细通过 `KeyValueRow` 呈现；
 * 失败时在面板下方补一条真实错误文案（面板本身只给通用提示）。
 */
@Composable
private fun CodeBuildSidebar(
    modifier: Modifier,
    buildState: CodeBuildState,
    listingDocument: ListingDocument?,
    elapsedMillis: Long?,
    onCompile: () -> Unit,
    onCancel: () -> Unit,
    canCompile: Boolean,
) {
    val status = buildState.panelStatus
    val details = FirmwareToolchain.artifactDetails(
        artifact = buildState.artifact,
        hex = buildState.hex,
        durationMillis = elapsedMillis,
        listing = listingDocument,
    ).map { UiBuildArtifact(name = it.label, detail = it.value) }
    val subtitle = when {
        buildState.running -> buildState.stage.detail.ifEmpty { "正在准备内置 SDCC 工具链…" }
        buildState.artifact != null -> "内置 SDCC C251 · 产物已通过 HEX 布局校验"
        buildState.status == BuildStatus.Failed -> "构建失败"
        else -> "切到「汇编」或点「编译」后显示产物"
    }
    Column(modifier) {
        BuildArtifactPanel(
            status = status,
            modifier = Modifier.fillMaxWidth(),
            title = "构建产物",
            subtitle = subtitle,
            progress = if (buildState.running) buildState.stage.fraction else null,
            log = buildState.log,
            artifacts = details,
            placeholder = "尚未编译。点右上角「编译并校验 HEX」或切到「汇编」即可生成 main.rst 与可烧录 HEX。",
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    ExpressiveButton(
                        text = when {
                            buildState.running -> "正在构建…"
                            buildState.hasListing -> "重新构建"
                            else -> "编译汇编列表"
                        },
                        onClick = onCompile,
                        leadingIcon = Icons.Default.Build,
                        enabled = canCompile && !buildState.running,
                        loading = buildState.running,
                    )
                    if (buildState.running) {
                        ExpressiveButton(
                            text = "取消",
                            onClick = onCancel,
                            leadingIcon = Icons.Default.StopCircle,
                            variant = ExpressiveButtonVariant.Text,
                        )
                    }
                }
            },
        )
        if (buildState.status == BuildStatus.Failed && !buildState.error.isNullOrBlank()) {
            VGap(AppSpacing.Md)
            InlineNote(
                text = buildState.error!!,
                tone = StatusTone.Error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (buildState.hasListing && listingDocument != null) {
            VGap(AppSpacing.Md)
            InlineNote(
                text = "汇编列表解析：${listingDocument.summary()}。每行前 40 列是地址/机器码/周期/行号，正文按 as251 语法着色。",
                tone = StatusTone.Info,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
