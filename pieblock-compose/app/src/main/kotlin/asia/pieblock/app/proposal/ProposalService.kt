package asia.pieblock.app.proposal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.SaveStatus
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.JsonWriter
import asia.pieblock.core.model.jsonObject
import asia.pieblock.app.proposal.ProposalInspector.pathFor
import asia.pieblock.app.proposal.ProposalInspector.resultPathFor
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 改动提案服务（JVM）：轮询工程同目录的 `<工程>.proposed`，把评估结果交给横幅 UI。
 *
 * 与 Flutter `proposal_service_io.dart` 的行为对齐：
 * - **应用是工程文件的唯一写者**：本服务只读取/删除提案文件、写 `.proposed.result`，
 *   真正写入 `.pieproj` 一律通过 [ProposalHost]（生产实现走 [AppController] 的原子保存）；
 * - 轮询而不是文件监听：避开 Windows 上原子替换的事件抖动，且逻辑更容易测试；
 * - 用 `修改时间毫秒数:字节数` 签名去重，提案没变时只刷新 `stale`/`dirty` 标记；
 * - 丢弃失败（文件删不掉）时记住签名，本次会话不再反复提示同一份提案；
 * - 应用后保留 6 秒撤销窗口，撤销原样写回应用前的文档。
 *
 * 状态用 Compose `mutableStateOf` 持有，横幅/页面直接读 [inspection] 与 [undoSnapshot]
 * 即可参与重组；服务内部轮询协程在注入的 [scope] 里运行（测试可传自己的 scope 并取消）。
 *
 * @param host 文档/保存接缝（生产 [AppControllerProposalHost]，测试内存假实现）。
 * @param scope 轮询与撤销计时协程的作用域；为 `null` 时自建一个并在 [dispose] 时取消。
 * @param pollIntervalMillis 轮询间隔，默认 500ms。
 * @param undoWindowMillis 撤销窗口，默认 6 秒。
 * @param now 时钟（撤销窗口计算用，测试可注入假时钟）。
 * @param ioDispatcher 读盘/写结果文件所在的调度器。
 */
class ProposalService(
    private val host: ProposalHost,
    scope: CoroutineScope? = null,
    private val pollIntervalMillis: Long = PROPOSAL_POLL_INTERVAL_MILLIS,
    private val undoWindowMillis: Long = PROPOSAL_UNDO_WINDOW_MILLIS,
    private val now: () -> Instant = Instant::now,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** 服务自己的协程作用域；外部注入时由调用方负责取消。 */
    private val coroutineScope: CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ownsScope: Boolean = scope == null

    private var watchJob: Job? = null
    private var undoJob: Job? = null
    private var watchedPath: Path? = null
    private var signature: String? = null
    private var dismissedSignature: String? = null

    /**
     * 状态版本号：应用/丢弃/切换工程时 +1，让在途轮询结果作废。
     *
     * 轮询协程与 accept/discard 并发时，旧轮询可能在提案文件已被删除后仍把
     * 「pending」写回状态；用版本号守卫避免横幅短暂重现。
     */
    private var epoch: Int = 0

    /** 当前提案评估结果；UI 直接读取。 */
    var inspection by mutableStateOf(ProposalInspection.NONE)
        private set

    /** 应用提案后的撤销快照；UI 用它显示「撤销」条（过期/再次编辑后为 `null`）。 */
    var undoSnapshot by mutableStateOf<ProposalUndoSnapshot?>(null)
        private set

    /** 当前正在监听的工程路径（规范化绝对路径）。 */
    val projectPath: Path?
        get() = watchedPath

    // ------------------------------------------------------------------
    // 监听
    // ------------------------------------------------------------------

    /**
     * 开始监听某个工程（传 `null` 停止）。
     *
     * 重复以同一路径调用是幂等的：横幅页面与提案页都可能调用，不会起两个轮询协程。
     * 切换工程时清空上一份提案状态。
     */
    fun watch(projectPath: Path?) {
        val target = projectPath?.toAbsolutePath()?.normalize()
        if (target == watchedPath && watchJob?.isActive == true) return
        watchJob?.cancel()
        watchJob = null
        watchedPath = target
        epoch += 1
        signature = null
        if (inspection != ProposalInspection.NONE) inspection = ProposalInspection.NONE
        if (target == null || !supportsProposals(target)) return
        watchJob = coroutineScope.launch {
            while (isActive) {
                // 单次轮询失败（磁盘抖动/权限）不能打断监听循环；取消则正常退出。
                try {
                    check()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 忽略单次读盘失败，下一轮继续。
                }
                delay(pollIntervalMillis)
            }
        }
    }

    /** 立即刷新一次（跳过签名去重；提案页的「刷新」按钮用）。 */
    suspend fun refresh() {
        check(force = true)
    }

    /**
     * 外壳 [asia.pieblock.app.shell.ProposalBridge] 的分发入口。
     *
     * 外部 CLI 用 `ProposalBridge.dispatch` 通知提案到达时，如果当前正在监听同一工程就
     * 立即刷新；不在监听的工程直接忽略（提案文件留待下次打开工程时检测）。
     */
    suspend fun onProposalArrived(projectPath: Path, proposalPath: Path) {
        val target = projectPath.toAbsolutePath().normalize()
        if (watchedPath != target) watch(target)
        check(force = true)
    }

    // ------------------------------------------------------------------
    // 应用 / 撤销 / 丢弃
    // ------------------------------------------------------------------

    /**
     * 应用当前提案：重新解析校验一次 → 改内存 → 通过 [ProposalHost] 原子写盘 →
     * 写 `.result`、删除提案、进入 6 秒撤销窗口。
     *
     * 写盘失败时恢复应用前的内存文档并把提案留在磁盘上，返回 [ProposalApplyResult.Failed]。
     */
    suspend fun accept(): ProposalApplyResult {
        val projectPath = watchedPath ?: host.projectPath?.toAbsolutePath()?.normalize()
            ?: return ProposalApplyResult.Unavailable
        val current = host.currentDocument ?: return ProposalApplyResult.Unavailable
        if (!inspection.hasPending) return ProposalApplyResult.Unavailable
        val startEpoch = epoch

        // 用户确认前工程可能又被编辑/提案文件可能已变化，应用前重新读盘校验一次
        //（对齐 design doc「用户确认后应用会重新解析校验一次」）。
        val fresh = withContext(ioDispatcher) {
            ProposalInspector.inspect(projectPath, current)
        }
        if (!fresh.hasPending) {
            if (epoch == startEpoch) inspection = fresh
            return if (fresh.isInvalid) ProposalApplyResult.Failed else ProposalApplyResult.Unavailable
        }
        // 应用期间切换了工程：放弃本次应用，状态交给新工程重新评估。
        if (epoch != startEpoch) return ProposalApplyResult.Unavailable
        val proposalDocument = fresh.proposal?.document ?: return ProposalApplyResult.Unavailable

        val next = current.copyWith(config = proposalDocument.config)
        host.replaceDocument(next)
        val failure = host.saveCurrentDocument()
        if (failure != null) {
            // 写盘失败：恢复应用前的内存文档（磁盘仍是旧内容），提案保留、等用户重试。
            host.replaceDocument(current)
            host.reportMessage("应用 AI 提案失败：$failure")
            inspection = fresh
            return ProposalApplyResult.Failed
        }

        undoSnapshot = ProposalUndoSnapshot(
            document = current,
            appliedDocument = next,
            appliedAt = now(),
        )
        scheduleUndoExpiry()
        withContext(ioDispatcher) {
            writeResult(projectPath, "applied")
            deleteProposal(projectPath)
        }
        // 提案文件已删除：作废在途轮询结果，再清空状态。
        epoch += 1
        signature = null
        inspection = ProposalInspection.NONE
        return ProposalApplyResult.Applied
    }

    /** 撤销是否仍可用（窗口内 + 用户没有继续编辑）。 */
    fun canUndo(): Boolean {
        val snapshot = undoSnapshot ?: return false
        if (snapshot.isExpired(now())) return false
        return host.currentDocument == snapshot.appliedDocument
    }

    /** 撤销窗口剩余毫秒数（0 表示已过期/没有可撤销的提案）。 */
    fun undoRemainingMillis(): Long = undoSnapshot?.remainingMillis(now()) ?: 0L

    /**
     * 撤销最近一次应用的提案（只支持一步）：原样写回应用前的文档并保存。
     *
     * 窗口过期、用户已继续编辑、写盘失败都返回 `false`（失败时提示并保留当前状态）。
     */
    suspend fun undo(): Boolean {
        val snapshot = undoSnapshot ?: return false
        if (snapshot.isExpired(now())) {
            undoSnapshot = null
            undoJob?.cancel()
            undoJob = null
            return false
        }
        val current = host.currentDocument ?: return false
        if (current != snapshot.appliedDocument) {
            // 用户再次编辑后上一份提案的撤销快照失效（对齐 Dart `updateConfig` 清空快照）。
            undoSnapshot = null
            undoJob?.cancel()
            undoJob = null
            return false
        }
        host.replaceDocument(snapshot.document)
        val failure = host.saveCurrentDocument()
        if (failure != null) {
            host.replaceDocument(current)
            host.reportMessage("撤销 AI 提案失败：$failure")
            return false
        }
        undoSnapshot = null
        undoJob?.cancel()
        undoJob = null
        return true
    }

    /**
     * 丢弃当前提案（包括无法读取的提案）：写 `.result`、删除提案文件。
     *
     * 删除失败时记住签名，本次会话不再提示同一份提案（提案文件仍在，用户可手动清理）。
     */
    suspend fun discard() {
        val projectPath = watchedPath ?: host.projectPath?.toAbsolutePath()?.normalize() ?: return
        epoch += 1
        val proposalFile = pathFor(projectPath)
        val currentSignature = signature
            ?: withContext(ioDispatcher) { ProposalInspector.signatureOf(proposalFile) }
        dismissedSignature = currentSignature
        withContext(ioDispatcher) {
            writeResult(projectPath, "discarded")
            deleteProposal(projectPath)
        }
        epoch += 1
        signature = null
        inspection = ProposalInspection.NONE
    }

    /** 停止轮询并取消撤销计时；外部注入 scope 时不会取消调用方的 scope。 */
    fun dispose() {
        watchJob?.cancel()
        watchJob = null
        undoJob?.cancel()
        undoJob = null
        undoSnapshot = null
        if (ownsScope) coroutineScope.cancel()
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 一次轮询检查（对齐 Dart `_check`）。 */
    private suspend fun check(force: Boolean = false) {
        val startEpoch = epoch
        val projectPath = watchedPath ?: return
        val current = host.currentDocument ?: return
        val proposalFile = pathFor(projectPath)

        val signatureNow = withContext(ioDispatcher) {
            if (!Files.isRegularFile(proposalFile)) null else ProposalInspector.signatureOf(proposalFile)
        }
        if (epoch != startEpoch) return
        if (signatureNow == null) {
            // 提案被应用/丢弃/外部清理：清空状态。
            signature = null
            if (inspection != ProposalInspection.NONE) inspection = ProposalInspection.NONE
            return
        }
        if (!force) {
            if (signatureNow == dismissedSignature) return
            if (signatureNow == signature) {
                // 提案没变，但工程可能被保存过，刷新「基于旧版本 / 有未保存改动」标记。
                if (inspection.hasPending) {
                    val refreshed = withContext(ioDispatcher) {
                        ProposalInspector.inspect(projectPath, current)
                    }
                    if (epoch != startEpoch) return
                    if (refreshed.hasPending) {
                        if (refreshed.stale != inspection.stale || refreshed.dirty != inspection.dirty) {
                            inspection = refreshed
                        }
                    } else if (refreshed.status == ProposalStatus.None) {
                        signature = null
                        inspection = ProposalInspection.NONE
                    }
                }
                return
            }
        }
        val inspected = withContext(ioDispatcher) { ProposalInspector.inspect(projectPath, current) }
        if (epoch != startEpoch) return
        signature = signatureNow
        inspection = inspected
    }

    /** 撤销窗口到期自动收起撤销条（生产用真实时钟；测试读 [canUndo] 的假时钟判断）。 */
    private fun scheduleUndoExpiry() {
        undoJob?.cancel()
        undoJob = coroutineScope.launch {
            delay(undoWindowMillis)
            if (undoSnapshot != null) undoSnapshot = null
        }
    }

    /** 写提案结果文件（`{"schema":1,"status":...,"at":...}`，给 Agent 的可选反馈）。 */
    private fun writeResult(projectPath: Path, status: String) {
        try {
            val text = JsonWriter.write(
                jsonObject {
                    put("schema", 1)
                    put("status", status)
                    put("at", utcIso8601(now()))
                },
            ) + "\n"
            Files.writeString(resultPathFor(projectPath), text, Charsets.UTF_8)
        } catch (_: Exception) {
            // 结果文件只是给 Agent 的可选反馈，写失败不影响应用逻辑。
        }
    }

    /** 删除提案文件；删除失败保留 [dismissedSignature]，本次会话不再反复提示同一份提案。 */
    private fun deleteProposal(projectPath: Path) {
        try {
            Files.deleteIfExists(pathFor(projectPath))
        } catch (_: Exception) {
            // 同上：UI 已清空，签名去重保证不会反复弹横幅。
        }
    }

    /** 工程文件后缀判断（对齐 Dart `_supportsProposals`，桌面端只支持本地 `.pieproj`）。 */
    private fun supportsProposals(path: Path): Boolean =
        path.fileName?.toString()?.lowercase()?.endsWith(".pieproj") == true

    private companion object {
        /** Dart `DateTime.toUtc().toIso8601String()` 的 UTC 形态（3/6 位小数，与 core-proposal 一致）。 */
        fun utcIso8601(instant: Instant): String {
            val truncated = instant.truncatedTo(ChronoUnit.MICROS)
            val micros = truncated.nano / 1_000
            val fraction = if (micros % 1_000 == 0) {
                (micros / 1_000).toString().padStart(3, '0')
            } else {
                micros.toString().padStart(6, '0')
            }
            return UTC_SECONDS_FORMATTER.format(truncated) + ".$fraction" + "Z"
        }

        val UTC_SECONDS_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)
    }
}

/**
 * 生产环境的提案接缝：把应用/撤销落到 [AppController] 上。
 *
 * 是工程文件的唯一写者（通过控制器 500ms 防抖/手动保存共用的写盘串行锁 + 原子替换）。
 * 写盘失败时控制器已经把错误弹窗/状态记录下来；这里取出文案、关掉弹窗，改成一条
 * 不阻断的内联提示（对齐 Flutter 的 `state.message = '应用 AI 提案失败：…'`）。
 */
class AppControllerProposalHost(private val controller: AppController) : ProposalHost {
    override val currentDocument: ProjectDocument?
        get() = controller.state.document

    override val projectPath: Path?
        get() = controller.state.path

    override fun replaceDocument(document: ProjectDocument) {
        controller.replaceDocument(document)
    }

    override suspend fun saveCurrentDocument(): String? {
        controller.saveNow()
        if (controller.state.saveStatus != SaveStatus.Failed) return null
        val detail = controller.state.error?.message
        controller.dismissError()
        return detail ?: "写入工程文件失败"
    }

    override fun reportMessage(text: String) {
        controller.showMessage(text)
    }
}
