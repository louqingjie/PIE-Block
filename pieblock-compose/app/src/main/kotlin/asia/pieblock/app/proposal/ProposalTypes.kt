package asia.pieblock.app.proposal

import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.proposal.ProjectProposal
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/**
 * 提案文件轮询间隔。
 *
 * 设计文档 `docs/design/ai-proposal-flow.md` 记录的是 1.5s；这里取 500ms 级，
 * 让 CLI `propose` 落盘后横幅更快出现（每次轮询只做 `stat` + 极少量读盘，
 * 没有提案文件时不读内容）。
 */
const val PROPOSAL_POLL_INTERVAL_MILLIS: Long = 500L

/**
 * 应用提案后可撤销的时间窗口（对齐 Flutter SnackBar 的 6 秒）。
 *
 * 窗口内横幅下方显示「撤销」条；过期后自动收起，撤销快照作废。
 */
const val PROPOSAL_UNDO_WINDOW_MILLIS: Long = 6_000L

/** 差异对话框最多展示的改动行数（对齐 Flutter `ProposalDiffDialog._maxRows`）。 */
const val PROPOSAL_DIFF_MAX_ROWS: Int = 200

/** 当前工程是否有待处理的 AI 提案（对齐 Dart `ProposalStatus`）。 */
enum class ProposalStatus {
    /** 没有提案（或提案已被应用/丢弃）。 */
    None,

    /** 有一份可应用的提案。 */
    Pending,

    /** 有提案文件，但读取/校验失败。 */
    Invalid,
}

/**
 * 一份提案的评估结果（对齐 Dart `ProposalInspection`）。
 *
 * @property status 提案状态。
 * @property proposal 解析成功的提案；[status] 不是 [ProposalStatus.Pending] 时为 `null`。
 * @property error 读取或校验失败的说明（invalid 时）。
 * @property stale 提案基于旧版本工程（`baseSha256` 与当前工程文件不一致）。
 * @property dirty 有未保存的内存改动（内存文档与磁盘不一致）。
 * @property remainingErrors 应用后工程仍会剩下的 error 级校验问题数。
 * @property proposalPath 提案文件路径（便于丢弃与排查）。
 */
data class ProposalInspection(
    val status: ProposalStatus = ProposalStatus.None,
    val proposal: ProjectProposal? = null,
    val error: String? = null,
    val stale: Boolean = false,
    val dirty: Boolean = false,
    val remainingErrors: Int = 0,
    val proposalPath: Path? = null,
) {
    /** 是否有可应用的提案。 */
    val hasPending: Boolean
        get() = status == ProposalStatus.Pending

    /** 提案文件是否存在但无法应用。 */
    val isInvalid: Boolean
        get() = status == ProposalStatus.Invalid

    companion object {
        /** 没有提案的空结果。 */
        val NONE: ProposalInspection = ProposalInspection()
    }
}

/** 应用提案的结果（对齐 Dart `ProposalApplyResult`）。 */
enum class ProposalApplyResult {
    /** 已写入并清理提案。 */
    Applied,

    /** 写盘失败，提案仍在。 */
    Failed,

    /** 当前没有可应用的提案。 */
    Unavailable,
}

/**
 * 一次应用之后的撤销快照（只支持一步）。
 *
 * @property document 应用提案前的文档（撤销时原样写回）。
 * @property appliedDocument 应用后的文档；用户再次编辑后撤销不再安全，用它与当前文档比较。
 * @property appliedAt 应用时刻，用来计算 6 秒撤销窗口（时钟可注入，便于测试）。
 */
data class ProposalUndoSnapshot(
    val document: ProjectDocument,
    val appliedDocument: ProjectDocument,
    val appliedAt: Instant,
) {
    /** 距离撤销窗口结束还剩多少毫秒（已过期返回 0）。 */
    fun remainingMillis(now: Instant): Long {
        val remaining = PROPOSAL_UNDO_WINDOW_MILLIS - Duration.between(appliedAt, now).toMillis()
        return remaining.coerceAtLeast(0L)
    }

    /** 撤销窗口是否已过期。 */
    fun isExpired(now: Instant): Boolean = remainingMillis(now) <= 0L
}

/**
 * 提案服务与外壳状态之间的接缝。
 *
 * 生产实现是 [AppControllerProposalHost]：把提案应用/撤销落成
 * `AppController.replaceDocument` + `AppController.saveNow`，从而复用控制器的
 * 写盘串行锁与原子替换——**应用始终是工程文件的唯一写者**，提案服务只读/删提案文件。
 *
 * 抽成接口是为了让服务逻辑可以在临时目录 + 内存主机上做纯 JVM 单元测试
 * （不启动 Compose 窗口、不碰用户设置目录）。
 */
interface ProposalHost {
    /** 当前打开的工程文档；未打开工程时为 `null`。 */
    val currentDocument: ProjectDocument?

    /** 当前工程文件路径；未打开工程时为 `null`。 */
    val projectPath: Path?

    /** 只替换内存文档（应用/撤销时先改内存，再由 [saveCurrentDocument] 写盘）。 */
    fun replaceDocument(document: ProjectDocument)

    /**
     * 把当前内存文档写盘。
     *
     * @return 成功返回 `null`；失败返回一句可展示的失败说明（错误已由外壳展示/记录）。
     */
    suspend fun saveCurrentDocument(): String?

    /** 顶部内联提示（不阻断操作），文案对齐 Flutter 的 `state.message`。 */
    fun reportMessage(text: String)
}
