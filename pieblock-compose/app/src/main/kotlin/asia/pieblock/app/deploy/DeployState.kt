package asia.pieblock.app.deploy

import asia.pieblock.app.code.BuildFormat
import asia.pieblock.app.code.FirmwareToolchain
import asia.pieblock.app.code.HexCheck
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildEventLevel
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.hid.FlashEvent
import asia.pieblock.hid.FlashResult
import asia.pieblock.hid.FlashStage
import asia.pieblock.ui.kit.BuildLogLine
import asia.pieblock.ui.kit.BuildLogTone
import asia.pieblock.ui.kit.BuildStatus
import java.time.Instant

/** 烧录页当前正在执行的动作（对齐 Flutter `DeployActivity`）。 */
enum class DeployActivity {
    /** 空闲：可编译、可烧录。 */
    Idle,

    /** 正在解析编译器指纹 / 查找匹配产物。 */
    Preparing,

    /** 正在编译。 */
    Building,

    /** 正在烧录。 */
    Flashing,
}

/**
 * 烧录页状态快照。
 *
 * 与 Flutter `DeployState` 同构，额外带上 HEX 校验结果、构建耗时、Linux udev 状态与
 * 演示设备标记。所有迁移都由 [DeployReducer] 的纯函数驱动，测试不需要真实设备。
 *
 * @property activity 当前动作。
 * @property artifact 当前可烧录的固件产物（缓存命中或刚构建成功）。
 * @property log 构建/烧录日志（最多 [DeployReducer.MAX_LOG_LINES] 行）。
 * @property message 顶部一行状态文案。
 * @property deviceCount 处于 ISP 模式的主控板数量。
 * @property progress 编译/烧录进度 0..1；`null` 为不确定进度。
 * @property compiler 当前编译器。
 * @property demo 是否使用内置假设备演示（`PIEBLOCK_DEMO_HID=1`）。
 * @property compilerAvailable 编译器是否可用（Keil 未配置时为 false）。
 * @property licenseFailure Keil 日志是否命中许可证受限特征。
 * @property hex 当前产物的 HEX 应用区校验。
 * @property durationMillis 最近一次构建耗时。
 * @property udevInstalled Linux udev 规则是否已安装（`null` 为非 Linux/未检测）。
 * @property udevInstalling 是否正在执行应用内安装。
 * @property udevMessage 最近一次安装结果文案。
 */
data class DeployUiState(
    val activity: DeployActivity = DeployActivity.Idle,
    val artifact: ToolchainArtifact? = null,
    val log: List<BuildLogLine> = emptyList(),
    val message: String? = null,
    val deviceCount: Int = 0,
    val progress: Float? = null,
    val compiler: CompilerKind = CompilerKind.Sdcc,
    val demo: Boolean = false,
    val compilerAvailable: Boolean = true,
    val licenseFailure: Boolean = false,
    val hex: HexCheck? = null,
    val durationMillis: Long? = null,
    val udevInstalled: Boolean? = null,
    val udevInstalling: Boolean = false,
    val udevMessage: String? = null,
) {
    /** 是否有耗时动作在跑（编译/准备/烧录）。 */
    val busy: Boolean
        get() = activity != DeployActivity.Idle

    /** 是否可以点击「烧录当前固件」。 */
    val canFlash: Boolean
        get() = artifact != null && !busy && compilerAvailable

    /** 构建产物面板的状态；烧录阶段仍显示上一次构建结果。 */
    val buildPanelStatus: BuildStatus
        get() = when {
            activity == DeployActivity.Building || activity == DeployActivity.Preparing -> BuildStatus.Running
            artifact != null -> BuildStatus.Success
            log.isNotEmpty() -> BuildStatus.Failed
            else -> BuildStatus.Idle
        }

    /** 设备检测文案（对齐 Flutter `deviceText`）。 */
    val deviceLabel: String
        get() = when (deviceCount) {
            0 -> "未检测到 ISP 主控板"
            1 -> "已检测到 1 块 ISP 主控板"
            else -> "检测到 $deviceCount 块主控板，请只保留一块"
        }

    /** 准备/编译中的副标题（阶段文案优先）。 */
    val activityLabel: String?
        get() = when (activity) {
            DeployActivity.Idle -> message
            DeployActivity.Preparing -> message ?: "正在准备构建环境…"
            DeployActivity.Building -> message ?: "正在编译固件…"
            DeployActivity.Flashing -> message ?: "正在烧录固件…"
        }
}

/**
 * 烧录页状态机（纯函数，可单元测试）。
 *
 * 事件来源：toolchain 的 [BuildEvent]、hid 的 [FlashEvent]、设备轮询计数与 udev 检测结果。
 * 每个函数都先判断当前活动，避免「构建完成后迟到的日志事件」把状态改回 Running。
 */
object DeployReducer {
    /** 日志保留上限。 */
    const val MAX_LOG_LINES: Int = 500

    /** 选择编译器：清空产物与校验结果，等待重新 prepare。 */
    fun selectCompiler(state: DeployUiState, compiler: CompilerKind): DeployUiState =
        if (state.compiler == compiler) {
            state
        } else {
            state.copy(compiler = compiler, artifact = null, hex = null, licenseFailure = false)
        }

    /** 开始准备：出指纹、查缓存产物。 */
    fun preparing(state: DeployUiState): DeployUiState =
        state.copy(activity = DeployActivity.Preparing, message = "正在解析编译器指纹并查找构建产物…", progress = null)

    /** 准备阶段的一条进度说明（工具链部署/资源定位等）。 */
    fun preparingMessage(state: DeployUiState, message: String): DeployUiState {
        if (state.activity != DeployActivity.Preparing) return state
        return state.copy(log = appendLog(state.log, BuildLogLine(message, BuildLogTone.Info)))
    }

    /** 准备完成：写入匹配产物与 HEX 校验；无产物时提示先编译。 */
    fun prepared(
        state: DeployUiState,
        artifact: ToolchainArtifact?,
        hex: HexCheck?,
        demo: Boolean = state.demo,
        compilerAvailable: Boolean = state.compilerAvailable,
    ): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        artifact = artifact,
        hex = hex,
        demo = demo,
        compilerAvailable = compilerAvailable,
        progress = null,
        licenseFailure = false,
        message = when {
            demo -> "演示模式：使用内置示例固件（假 HID 设备）"
            artifact != null -> "已找到与当前配置匹配的构建产物，可直接烧录"
            else -> "当前编译器还没有与配置匹配的固件，请先编译"
        },
    )

    /** 准备失败（工具链缺失、Keil 目录无效等）：给出可操作文案。 */
    fun prepareFailed(
        state: DeployUiState,
        message: String,
        compilerAvailable: Boolean = state.compilerAvailable,
    ): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        artifact = null,
        hex = null,
        compilerAvailable = compilerAvailable,
        progress = null,
        message = message,
    )

    /** 开始构建：清空日志与进度（对齐 Flutter `buildFirmware`）。 */
    fun buildStarted(state: DeployUiState): DeployUiState = state.copy(
        activity = DeployActivity.Building,
        log = emptyList(),
        message = "正在编译固件…",
        progress = null,
        licenseFailure = false,
        durationMillis = null,
    )

    /** 追加一条构建事件。 */
    fun buildEvent(state: DeployUiState, event: BuildEvent): DeployUiState {
        if (state.activity != DeployActivity.Building) return state
        val tone = FirmwareToolchain.eventTone(event)
        val progress = FirmwareToolchain.eventProgress(event)
        val message = if (event.level == BuildEventLevel.Error) state.message else event.message
        return state.copy(
            log = appendLog(state.log, BuildLogLine(event.message, tone)),
            progress = progress ?: state.progress,
            message = message,
        )
    }

    /**
     * 构建结束。
     *
     * @param artifact 产物（失败时为 `null`）。
     * @param hex 产物校验（失败时为 `null`）。
     * @param durationMillis 本次构建耗时。
     * @param success 是否成功。
     * @param canceled 是否取消。
     * @param licenseFailure Keil 许可证受限。
     */
    fun buildFinished(
        state: DeployUiState,
        artifact: ToolchainArtifact?,
        hex: HexCheck?,
        durationMillis: Long,
        success: Boolean,
        canceled: Boolean = false,
        licenseFailure: Boolean = false,
        logText: String = "",
    ): DeployUiState {
        val mergedLog = state.log.ifEmpty {
            logText.split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { BuildLogLine(it, BuildLogTone.Output) }
                .takeLast(MAX_LOG_LINES)
        }
        return state.copy(
            activity = DeployActivity.Idle,
            artifact = artifact,
            hex = if (success) hex else null,
            log = mergedLog,
            progress = null,
            durationMillis = durationMillis,
            licenseFailure = licenseFailure,
            message = when {
                success -> "编译成功，可以烧录或导出 HEX"
                canceled -> "已取消编译"
                else -> "编译失败，请查看构建日志"
            },
        )
    }

    /** 构建抛出异常（工具链缺失等）。 */
    fun buildFailed(
        state: DeployUiState,
        message: String,
        durationMillis: Long,
        compilerAvailable: Boolean = state.compilerAvailable,
    ): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        artifact = null,
        hex = null,
        progress = null,
        durationMillis = durationMillis,
        compilerAvailable = compilerAvailable,
        message = "编译失败：$message",
    )

    /** 开始烧录：进度归零，保留已有日志（烧录事件继续追加）。 */
    fun flashStarted(state: DeployUiState): DeployUiState = state.copy(
        activity = DeployActivity.Flashing,
        message = "正在校验待烧录固件…",
        progress = 0f,
    )

    /** 追加一条烧录事件。 */
    fun flashEvent(state: DeployUiState, event: FlashEvent): DeployUiState {
        if (state.activity != DeployActivity.Flashing) return state
        val progress = if (event.current != null && event.total != null && event.total!! > 0) {
            (event.current!!.toFloat() / event.total!!.toFloat()).coerceIn(0f, 1f)
        } else {
            state.progress
        }
        return state.copy(
            log = appendLog(state.log, BuildLogLine(event.message, flashTone(event))),
            progress = progress,
            message = event.message,
        )
    }

    /** 烧录结束：成功时把产物标记为已烧录并清零设备计数（设备会复位消失）。 */
    fun flashFinished(
        state: DeployUiState,
        result: FlashResult,
        durationMillis: Long,
        now: Instant = Instant.now(),
    ): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        progress = null,
        durationMillis = durationMillis,
        deviceCount = if (result.success) 0 else state.deviceCount,
        artifact = if (result.success) {
            state.artifact?.withLastFlashedAt(now)
        } else {
            state.artifact
        },
        message = result.message,
    )

    /** 烧录抛出异常（原生库缺失、权限不足等）。 */
    fun flashFailed(state: DeployUiState, message: String): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        progress = null,
        message = message,
    )

    /** 设备轮询结果：仅在空闲时更新，避免打断进行中的烧录提示。 */
    fun devicesChanged(state: DeployUiState, deviceCount: Int): DeployUiState =
        if (state.busy) state else state.copy(deviceCount = deviceCount)

    /** 更新 HEX 校验结果（准备/构建完成后写入）。 */
    fun hexChecked(state: DeployUiState, hex: HexCheck): DeployUiState = state.copy(hex = hex)

    /** 顶部一行提示。 */
    fun message(state: DeployUiState, message: String): DeployUiState = state.copy(message = message)

    /** 用户取消当前任务：活动归空闲，保留已产出的产物。 */
    fun canceled(state: DeployUiState): DeployUiState = state.copy(
        activity = DeployActivity.Idle,
        progress = null,
        message = "已取消当前任务",
    )

    /** udev 规则检测结果。 */
    fun udevScan(state: DeployUiState, installed: Boolean?): DeployUiState =
        state.copy(udevInstalled = installed, udevInstalling = false)

    /** 开始/结束 udev 安装。 */
    fun udevInstalling(state: DeployUiState, installing: Boolean): DeployUiState =
        state.copy(udevInstalling = installing)

    /** udev 安装结果文案。 */
    fun udevResult(state: DeployUiState, message: String): DeployUiState =
        state.copy(udevMessage = message, udevInstalling = false)

    /** 烧录事件 → 日志语气（纯函数，测试可直接断言）。 */
    fun flashTone(event: FlashEvent): BuildLogTone = when {
        event.stage == FlashStage.DONE -> BuildLogTone.Success
        event.stage == FlashStage.CANCELED -> BuildLogTone.Warning
        looksLikeFailure(event.message) -> BuildLogTone.Error
        else -> BuildLogTone.Info
    }

    /** 失败提示的关键词判定（hid 模块只给文案，不给 level）。 */
    fun looksLikeFailure(message: String): Boolean =
        FAILURE_HINTS.any { message.contains(it) }

    /** 格式化耗时（委托 [BuildFormat]，方便测试对同一口径断言）。 */
    fun durationText(millis: Long?): String = BuildFormat.duration(millis)

    private val FAILURE_HINTS = listOf(
        "失败", "中断", "无法打开", "未找到", "无响应", "异常", "不存在", "超出", "无效",
    )

    private fun appendLog(log: List<BuildLogLine>, line: BuildLogLine): List<BuildLogLine> {
        val next = ArrayList<BuildLogLine>(log.size + 1)
        next.addAll(log)
        next.add(line)
        return if (next.size <= MAX_LOG_LINES) next else next.subList(next.size - MAX_LOG_LINES, next.size)
    }
}
