package asia.pieblock.toolchain

/** 构建事件回调：对应 Dart `BuildEventSink`（stage, message, {level, current, total}）。 */
typealias BuildEventSink =
    (stage: BuildStage, message: String, level: BuildEventLevel, current: Int?, total: Int?) -> Unit

val NoopBuildEventSink: BuildEventSink = { _, _, _, _, _ -> }

/** 带默认参数的便捷调用（`emit(stage, message, current = n, total = m)`）。 */
internal fun BuildEventSink.emit(
    stage: BuildStage,
    message: String,
    level: BuildEventLevel = BuildEventLevel.Info,
    current: Int? = null,
    total: Int? = null,
) {
    this(stage, message, level, current, total)
}

/** 编译器后端返回的原始构建结果（对应 Dart `CompilerBackendResult`）。 */
data class CompilerBackendResult(
    val success: Boolean,
    val canceled: Boolean = false,
    val exitCode: Int? = null,
    val hexPath: String? = null,
    val mapPath: String? = null,
    val warningCount: Int = 0,
    val message: String? = null,
)

/**
 * 平台编译器后端（对应 Dart `SdccCompilerBackend`）。
 *
 * Windows/桌面默认走子进程实现；Android 等无法起子进程的宿主可注入由原生库支撑的
 * 实现。`FirmwareBuilder` 构建器只依赖本接口，因此测试可完全替换真实工具链。
 */
interface SdccCompilerBackend {
    /** 解析编译器指纹（参与构建缓存键与对象缓存键）。 */
    fun resolveFingerprint(): String

    /** 在 [workDirectory] 内执行一次完整 SDCC 构建，事件经 [emit] 推送。 */
    fun build(
        request: BuildRequest,
        workDirectory: String,
        emit: BuildEventSink,
    ): CompilerBackendResult

    /** 请求取消当前构建（后端应尽快终止正在执行的进程）。 */
    fun cancel()
}
