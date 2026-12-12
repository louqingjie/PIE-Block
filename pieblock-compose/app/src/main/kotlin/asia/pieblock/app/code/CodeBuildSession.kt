package asia.pieblock.app.code

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildOperation
import asia.pieblock.toolchain.BuildResult
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.toolchain.FirmwareBuilder
import asia.pieblock.ui.kit.BuildLogLine
import asia.pieblock.ui.kit.BuildLogTone
import asia.pieblock.ui.kit.BuildStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「生成代码」页的构建状态快照。
 *
 * 同时服务两件事：
 * - 汇编栏：需要构建产出 `main_*.rst` 列表文件（[listing]）；
 * - 构建产物面板：需要产物元数据（[artifact]）、HEX 校验（[hex]）、耗时（[durationMillis]）
 *   与完整日志（[log]）。
 *
 * 所有字段都由 [CodeBuildReducer] 的纯函数驱动，页面不做状态拼装；这样状态机可以在
 * 不启动真实 SDCC/UI 的单元测试里逐条断言。
 *
 * @property status ui-kit 的构建状态机（Idle / Running / Success / Failed）。
 * @property log 构建事件日志（最多 [CodeBuildReducer.MAX_LOG_LINES] 行）。
 * @property progress 当前进度 0..1；`null` 为不确定进度。
 * @property stage 最近一条事件的阶段文案/编号解析结果。
 * @property sourceCode 本次构建对应的 C 源码；用于「源码没变就不重复构建」。
 * @property listing 链接后产出的列表文件原文。
 * @property listingSource 产出 [listing] 的那份 C 源码。
 * @property listingError 构建成功但缺列表文件时的可操作提示。
 * @property artifact 产物元数据（复用缓存命中时也可能有）。
 * @property hex 产物 HEX 应用区校验结果。
 * @property durationMillis 本次构建耗时（毫秒）。
 * @property exitCode 编译器退出码；异常路径为 `null`。
 * @property canceled 是否用户取消。
 * @property error 失败原因（可直接展示的一句话）。
 * @property startedAtMillis 构建开始时间（用于耗时与运行时长展示）。
 */
data class CodeBuildState(
    val status: BuildStatus = BuildStatus.Idle,
    val log: List<BuildLogLine> = emptyList(),
    val progress: Float? = null,
    val stage: BuildStageProgress = BuildStageProgress(),
    val sourceCode: String? = null,
    val listing: String? = null,
    val listingSource: String? = null,
    val listingError: String? = null,
    val artifact: ToolchainArtifact? = null,
    val hex: HexCheck? = null,
    val durationMillis: Long? = null,
    val exitCode: Int? = null,
    val canceled: Boolean = false,
    val error: String? = null,
    val startedAtMillis: Long? = null,
) {
    /** 是否正在构建。 */
    val running: Boolean
        get() = status == BuildStatus.Running

    /** 是否有可显示的汇编列表。 */
    val hasListing: Boolean
        get() = !listing.isNullOrEmpty()

    /** 面板状态：有产物即成功；失败优先显示失败。 */
    val panelStatus: BuildStatus
        get() = when {
            running -> BuildStatus.Running
            status == BuildStatus.Failed -> BuildStatus.Failed
            artifact != null || hasListing -> BuildStatus.Success
            else -> BuildStatus.Idle
        }
}

/**
 * 构建状态机（纯函数）。
 *
 * 页面只调用这些函数，不在 Compose 里解释工具链事件；测试可以构造一条条
 * [BuildEvent]/[BuildResult] 断言日志增加、进度换算、成功/失败/取消的迁移。
 */
object CodeBuildReducer {
    /** 日志保留上限，避免长时间构建把内存撑爆。 */
    const val MAX_LOG_LINES: Int = 500

    /** 开始构建：清空日志与本次错误，保留上一次的列表（失败时可以继续看旧列表）。 */
    fun started(state: CodeBuildState, sourceCode: String, startedAtMillis: Long): CodeBuildState =
        state.copy(
            status = BuildStatus.Running,
            log = emptyList(),
            progress = null,
            stage = BuildStageProgress(),
            sourceCode = sourceCode,
            listingError = null,
            error = null,
            canceled = false,
            exitCode = null,
            durationMillis = null,
            startedAtMillis = startedAtMillis,
        )

    /** 追加一条构建事件：只更新阶段、进度与日志，不改最终状态。 */
    fun event(state: CodeBuildState, event: BuildEvent): CodeBuildState {
        if (!state.running) return state
        val line = BuildLogLine(
            text = event.message,
            tone = FirmwareToolchain.eventTone(event),
        )
        val log = appendLog(state.log, line)
        val progress = FirmwareToolchain.eventProgress(event) ?: state.progress
        return state.copy(
            log = log,
            progress = if (event.level == asia.pieblock.toolchain.BuildEventLevel.Error) {
                state.progress
            } else {
                progress
            },
            stage = BuildStageProgress.parse(event.message),
        )
    }

    /**
     * 构建结束：迁到 Success/Failed，写入列表、产物、HEX 校验与耗时。
     *
     * 工具链命中产物缓存时会返回 `listing=null` 的成功结果；页面需要能区分
     * 「构建成功」与「拿不到列表」，因此单独记录 [CodeBuildState.listingError]。
     */
    fun finished(
        state: CodeBuildState,
        result: BuildResult,
        durationMillis: Long,
        hex: HexCheck?,
    ): CodeBuildState {
        if (!state.running) return state
        val succeeded = result.success && !result.canceled
        val listing = result.listing
        val listingError = if (succeeded && listing == null) {
            "SDCC 未产出列表文件（main.rst）；点「重新编译」可绕过产物缓存重试"
        } else {
            null
        }
        val failureMessage = when {
            result.canceled -> "已取消编译"
            !result.success -> firstErrorOrLast(result.log)
            else -> null
        }
        val mergedLog = state.log.ifEmpty {
            result.log.split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { BuildLogLine(it, BuildLogTone.Output) }
                .takeLast(MAX_LOG_LINES)
        }
        return state.copy(
            status = if (succeeded) BuildStatus.Success else BuildStatus.Failed,
            log = mergedLog,
            progress = if (succeeded) 1f else state.progress,
            stage = if (succeeded) {
                BuildStageProgress(state.stage.index, state.stage.total, "构建完成")
            } else {
                BuildStageProgress(state.stage.index, state.stage.total, failureMessage.orEmpty())
            },
            listing = listing ?: state.listing,
            listingSource = if (listing != null) state.sourceCode else state.listingSource,
            listingError = listingError,
            artifact = result.artifact ?: state.artifact,
            hex = hex ?: state.hex,
            durationMillis = durationMillis,
            exitCode = result.exitCode,
            canceled = result.canceled,
            error = failureMessage,
        )
    }

    /** 构建抛出异常（工具链缺失、指纹解析失败等）：迁到 Failed 并保留原因。 */
    fun failed(state: CodeBuildState, message: String, durationMillis: Long? = null): CodeBuildState =
        state.copy(
            status = BuildStatus.Failed,
            error = message,
            progress = null,
            stage = BuildStageProgress(state.stage.index, state.stage.total, message),
            durationMillis = durationMillis ?: state.durationMillis,
            canceled = false,
        )

    /** 用户取消：立即结束状态机，后台线程随后退出。 */
    fun canceled(state: CodeBuildState, durationMillis: Long? = null): CodeBuildState =
        state.copy(
            status = BuildStatus.Failed,
            error = "已取消编译",
            progress = null,
            stage = BuildStageProgress(state.stage.index, state.stage.total, "已取消编译"),
            durationMillis = durationMillis ?: state.durationMillis,
            canceled = true,
        )

    /** 源码与上次产出一致且已有列表时可以跳过构建（对齐 Flutter `_selectListing` 的缓存判断）。 */
    fun canReuseListing(state: CodeBuildState, sourceCode: String): Boolean =
        !state.running && state.hasListing && state.listingSource == sourceCode

    private fun appendLog(log: List<BuildLogLine>, line: BuildLogLine): List<BuildLogLine> {
        val next = ArrayList<BuildLogLine>(log.size + 1)
        next.addAll(log)
        next.add(line)
        return if (next.size <= MAX_LOG_LINES) next else next.subList(next.size - MAX_LOG_LINES, next.size)
    }

    private fun firstErrorOrLast(log: String): String {
        val lines = log.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val errorLine = lines.firstOrNull { it.contains("error", ignoreCase = true) }
        return errorLine ?: lines.lastOrNull() ?: "编译失败，请查看构建日志"
    }
}

/**
 * 「汇编」栏的后台构建控制器。
 *
 * 生命周期交给 Compose（`rememberCoroutineScope` + `DisposableEffect`）：
 * - [build] 立即返回，真正的 SDCC 构建在 [FirmwareBuilder] 的后台线程里执行；
 * - 事件经 `onEvent`（构建线程）转发到 UI 协程，再走 [CodeBuildReducer] 更新状态；
 * - [cancel]/[dispose] 终止正在执行的进程树，页面离开时不再回调 UI。
 *
 * 工具链路径来自 `settingsProvider()`（`state.settings.toolchain.sdccPath`）；
 * 未配置时退回 [FirmwareBuilder] 的仓库内查找。测试可注入 `builderFactory`。
 */
class CodeBuildController(
    private val scope: CoroutineScope,
    private val settingsProvider: () -> AppSettings,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val builderFactory: (AppSettings) -> FirmwareBuilder = FirmwareToolchain::createBuilder,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** 当前构建状态；页面只读。 */
    var state by mutableStateOf(CodeBuildState())
        private set

    private var builder: FirmwareBuilder? = null
    private var job: Job? = null
    private var generation: Int = 0

    @Volatile
    private var operation: BuildOperation? = null

    /**
     * 构建 main.c 并取回汇编列表。
     *
     * @param projectKind 工程类型。
     * @param sourceCode 已生成的 C 源码（必须与页面展示一致）。
     * @param force 为 true 时忽略页内缓存；无论如何都会绕过产物缓存以拿到列表。
     */
    fun build(projectKind: ProjectKind, sourceCode: String, force: Boolean = false) {
        if (state.running) return
        if (!force && CodeBuildReducer.canReuseListing(state, sourceCode)) return
        val currentGeneration = ++generation
        val startedAt = clock()
        state = CodeBuildReducer.started(state, sourceCode, startedAt)
        job = scope.launch {
            runBuild(currentGeneration, projectKind, sourceCode, startedAt)
        }
    }

    /** 取消构建：终止 SDCC 进程树并把状态迁到「已取消」。 */
    fun cancel() {
        generation++
        runCatching { operation?.cancel() }
        operation = null
        state = CodeBuildReducer.canceled(state, state.startedAtMillis?.let { clock() - it })
    }

    /** 页面离开时调用：取消后台构建、释放协程，不阻塞 UI。 */
    fun dispose() {
        generation++
        runCatching { operation?.cancel() }
        operation = null
        runCatching { builder?.cancel() }
        job?.cancel()
        job = null
    }

    private suspend fun runBuild(
        currentGeneration: Int,
        projectKind: ProjectKind,
        sourceCode: String,
        startedAt: Long,
    ) {
        try {
            val settings = settingsProvider()
            val builder = ensureBuilder(settings)
            val fingerprint = withContext(ioDispatcher) {
                FirmwareToolchain.compilerFingerprint(builder, CompilerKind.Sdcc, keilRoot = null)
            }
            val request = FirmwareToolchain.buildRequest(
                kind = projectKind,
                sourceCode = sourceCode,
                compiler = CompilerKind.Sdcc,
                compilerFingerprint = fingerprint,
            )
            // 汇编列表只能由真实链接产出：先删掉该指纹的产物缓存，避免直接命中缓存。
            withContext(ioDispatcher) {
                FirmwareToolchain.invalidateArtifactCache(builder, builder.fingerprint(request))
            }
            val buildOperation = builder.start(request) { stage, message, level, current, total ->
                if (currentGeneration != generation) return@start
                val event = BuildEvent(stage, message, level, current, total)
                scope.launch {
                    if (currentGeneration != generation) return@launch
                    state = CodeBuildReducer.event(state, event)
                }
            }
            operation = buildOperation
            val result = withContext(ioDispatcher) { buildOperation.await() }
            operation = null
            if (currentGeneration != generation) return
            val hex = result.artifact?.let { artifact ->
                withContext(ioDispatcher) { FirmwareToolchain.checkHex(artifact.hexPath) }
            }
            state = CodeBuildReducer.finished(state, result, clock() - startedAt, hex)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            operation = null
            if (currentGeneration != generation) return
            state = CodeBuildReducer.failed(
                state = state,
                message = error.message ?: error.toString(),
                durationMillis = clock() - startedAt,
            )
        }
    }

    private suspend fun ensureBuilder(settings: AppSettings): FirmwareBuilder {
        builder?.let { return it }
        return withContext(ioDispatcher) {
            builderFactory(settings).also { created ->
                builder = created
                runCatching { created.artifacts.prune() }
            }
        }
    }
}
