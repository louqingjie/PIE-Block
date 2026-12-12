package asia.pieblock.app.shell

import java.nio.file.Path

/**
 * 外部 CLI / AI 生成 `.proposed` 提案后回调应用的入口（迁移期占位）。
 *
 * 背景：Flutter 端由 `platform/proposal_service` 监听工程目录里的 `.proposed` 文件，
 * 解析后弹「应用/撤销」横幅。Kotlin 侧 core-proposal 与提案 UI 任务尚未接入，
 * 这里先固定跨任务契约，避免提案任务再改外壳状态类：
 *
 * - 提案任务实现 [ProposalListener] 并调用 [AppController.installProposalListener]；
 * - 外壳负责把「当前工程路径 + 提案路径」转发给它；
 * - 提案页面本身注册到 [asia.pieblock.app.navigation.AppRoute.Proposal] 路由，
 *   应用提案时调用 [AppController.replaceDocument]（自动进入 500ms 防抖保存）。
 *
 * 尚未安装监听者时 [dispatch] 是安全的空操作，不会打断正常编辑流程。
 */
fun interface ProposalListener {
    /**
     * 收到一份外部提案。
     *
     * @param projectPath 当前打开的工程文件路径。
     * @param proposalPath 外部生成的 `.proposed` 文件路径。
     */
    suspend fun onProposalArrived(projectPath: Path, proposalPath: Path)
}

/**
 * 提案监听接线点（进程内单例）。
 *
 * 之所以不放在 [AppController] 字段里：提案监听与工程状态没有强耦合，
 * 后续任务可以在不修改控制器构造签名的情况下安装/替换自己的实现。
 */
object ProposalBridge {
    private var current: ProposalListener? = null

    /** 安装监听者（后续只会有一个提案页面，重复安装即覆盖）。 */
    fun install(listener: ProposalListener) {
        current = listener
    }

    /** 移除监听者（提案页面销毁时调用）。 */
    fun uninstall() {
        current = null
    }

    /** 当前安装的监听者（未接入时为 `null`）。 */
    val installed: ProposalListener?
        get() = current

    /** 分发一份提案；没有监听者时静默忽略。 */
    suspend fun dispatch(projectPath: Path, proposalPath: Path) {
        current?.onProposalArrived(projectPath, proposalPath)
    }
}
