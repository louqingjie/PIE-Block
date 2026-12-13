package asia.pieblock.app.shell

import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.app.platform.ProjectFiles
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import java.nio.file.Path

/**
 * 工程文件的保存状态（对齐 Flutter `controller.dart` 的 `SaveStatus`）。
 *
 * [label] 是顶部状态徽章的文案；`null` 表示还没有打开工程/还没修改。
 */
enum class SaveStatus(val label: String?) {
    /** 未打开工程，或工程刚保存过且没有新修改。 */
    Idle(null),

    /** 有修改等待写盘（500ms 防抖窗口内或写盘中）。 */
    Saving("正在保存…"),

    /** 已写入磁盘。 */
    Saved("已保存"),

    /** 写盘失败；通常同时带一条 [AppError]。 */
    Failed("保存失败"),
}

/** 需要用户确认的模态错误（格式不兼容、读写失败等）；由外壳统一弹错误对话框。 */
data class AppError(
    val title: String,
    val message: String,
)

/**
 * 应用外壳状态快照，供所有页面读取（后续 wizard/code/deploy/music/proposal 共用）。
 *
 * 状态本身不可变，由 [AppController] 通过 `copy` 更新；页面只读 [AppState]，
 * 修改一律走控制器方法，避免各页面自行拼装保存/最近工程等副作用。
 *
 * @property route 当前路由（[AppRoute]）。
 * @property document 当前打开的工程（未打开为 `null`）。
 * @property path 工程文件路径（未打开为 `null`）。
 * @property stepIndex 当前向导步骤下标（对应 [WizardSteps.steps]）。
 * @property maxVisitedStep 已访问的最大步骤下标（步骤栏解锁用）。
 * @property saveStatus 保存状态。
 * @property settings 应用设置（主题/动效/动态配色/工具链/最近工程/窗口）。
 * @property themeRevision 动态配色刷新计数（壁纸变化/手动取色时递增，仅作重组信号）。
 * @property message 顶部内联提示（成功/警告信息，非阻断）。
 * @property error 模态错误（阻断操作，需用户关闭）。
 * @property busy 是否正在执行打开/保存等耗时操作。
 */
data class AppState(
    val route: AppRoute = AppRoute.Home,
    val document: ProjectDocument? = null,
    val path: Path? = null,
    val stepIndex: Int = 0,
    val maxVisitedStep: Int = 0,
    val saveStatus: SaveStatus = SaveStatus.Idle,
    val settings: AppSettings = AppSettings.DEFAULT,
    val themeRevision: Int = 0,
    val message: String? = null,
    val error: AppError? = null,
    val busy: Boolean = false,
) {
    /** 是否打开了工程。 */
    val hasProject: Boolean
        get() = document != null

    /** 工程展示名（文件名去掉 `.pieproj`；未打开时为「未命名工程」）。 */
    val projectName: String
        get() = ProjectFiles.displayName(path)

    /** 当前工程类型；未打开为 `null`。 */
    val projectKind: ProjectKind?
        get() = document?.kind

    /** 当前步骤的稳定 ID（未打开工程为 `null`）。 */
    val currentStepId: String?
        get() = document?.let { WizardSteps.stepId(it.kind, stepIndex) }
}
