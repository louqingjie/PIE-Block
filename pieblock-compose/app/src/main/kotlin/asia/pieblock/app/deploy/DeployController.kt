package asia.pieblock.app.deploy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.app.code.BuildFormat
import asia.pieblock.app.code.CodegenPreview
import asia.pieblock.app.code.FirmwareToolchain
import asia.pieblock.app.code.HexCheck
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.hid.FlashOperation
import asia.pieblock.hid.HidFlasher
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildOperation
import asia.pieblock.toolchain.BuildResult
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.toolchain.FirmwareBuilder
import asia.pieblock.toolchain.ToolchainDiscovery
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「烧录」页的后台动作控制器。
 *
 * 与 Flutter `DeployController` 对应，但改用挂起函数而不是事件流：
 * - [prepare]：解析编译器指纹、查构建缓存、HEX 校验；
 * - [buildFirmware]：后台构建（[FirmwareBuilder.start] 在自己的线程跑），结果写回状态；
 * - [flashFirmware]：后台烧录（[HidFlasher.start] 后台线程 + 90 秒硬超时），支持取消；
 * - [refreshDevices]：周期性检测 ISP 设备（IO 线程）；
 * - [exportHex] / [refreshUdev] / [installUdev] / [applyKeilLicense]。
 *
 * 依赖全部可注入：`builderFactory`、`flasherFactory`、`udevInstaller`、`ioDispatcher`。
 * 测试可在不启动真机/真工具链的前提下注入假实现；开发模式用 [FakeHidTransport] 演示。
 */
class DeployController(
    private val scope: CoroutineScope,
    private val settingsProvider: () -> AppSettings,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val builderFactory: (AppSettings) -> FirmwareBuilder = FirmwareToolchain::createBuilder,
    private val flasherFactory: () -> HidFlasher = {
        HidFlasher(transportFactory = { HidTransportProvider.create() })
    },
    private val udevInstaller: UdevRuleInstaller = UdevRuleInstaller(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** 当前状态；页面只读。 */
    var state by mutableStateOf(DeployUiState(demo = DemoMode.enabled()))
        private set

    private var builder: FirmwareBuilder? = null
    private var flasher: HidFlasher? = null
    private var buildOperation: BuildOperation? = null
    private var flashOperation: FlashOperation? = null
    private var generation: Int = 0

    /** 页面是否仍在显示（离开后停止把事件写回状态）。 */
    private var active: Boolean = true

    // ------------------------------------------------------------------
    // 准备
    // ------------------------------------------------------------------

    /**
     * 进入页面/切换编译器时调用：解析指纹、查缓存产物并校验 HEX。
     *
     * 命中缓存直接可烧录；未命中则提示先编译。演示模式下跳过工具链，直接写内置示例固件。
     *
     * @return 是否找到可烧录产物或演示固件。
     */
    suspend fun prepare(config: ProjectConfig, compiler: CompilerKind, keilRoot: String?): Boolean {
        if (state.busy) return false
        val demo = DemoMode.enabled()
        val currentGeneration = ++generation
        state = DeployReducer.selectCompiler(state, compiler).copy(demo = demo)
        state = DeployReducer.preparing(state)
        return try {
            if (demo) {
                val demoArtifact = withContext(ioDispatcher) { DemoFirmware.ensure() }
                if (currentGeneration != generation) return false
                val hex = withContext(ioDispatcher) {
                    FirmwareToolchain.checkHex(demoArtifact.hexPath.toString())
                }
                state = DeployReducer.prepared(
                    state = state,
                    artifact = demoArtifact.artifact,
                    hex = hex,
                    demo = true,
                    compilerAvailable = true,
                )
                refreshDevices()
                refreshUdev()
                return true
            }
            val builder = ensureBuilder()
            val preview = CodegenPreview.generate(config)
            if (!preview.available) {
                state = DeployReducer.prepareFailed(
                    state,
                    message = preview.error ?: "配置尚未完成，不能生成代码",
                )
                refreshDevices()
                return false
            }
            val fingerprint = withContext(ioDispatcher) {
                FirmwareToolchain.compilerFingerprint(builder, compiler, keilRoot)
            }
            val request = FirmwareToolchain.buildRequest(
                kind = config.kind,
                sourceCode = preview.source,
                compiler = compiler,
                compilerFingerprint = fingerprint,
                keilRoot = keilRoot,
            )
            val found = withContext(ioDispatcher) {
                val artifact = FirmwareToolchain.findFreshArtifact(builder, request)
                if (artifact != null) {
                    runCatching {
                        builder.artifacts.prune(protectedFingerprints = setOf(artifact.fingerprint))
                    }
                }
                artifact
            }
            if (currentGeneration != generation) return false
            val hex = found?.let { artifact ->
                withContext(ioDispatcher) { FirmwareToolchain.checkHex(artifact.hexPath) }
            }
            state = DeployReducer.prepared(
                state = state,
                artifact = found,
                hex = hex,
                demo = false,
                compilerAvailable = true,
            )
            refreshDevices()
            refreshUdev()
            found != null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (currentGeneration != generation) return false
            state = DeployReducer.prepareFailed(
                state = state,
                message = describe(error),
                compilerAvailable = !(compiler == CompilerKind.Keil && keilRoot.isNullOrBlank()),
            )
            refreshDevices()
            false
        }
    }

    // ------------------------------------------------------------------
    // 编译
    // ------------------------------------------------------------------

    /**
     * 后台构建当前配置的固件（对应 Flutter「仅编译」）。
     *
     * @return 是否构建成功并拿到了产物。
     */
    suspend fun buildFirmware(
        config: ProjectConfig,
        compiler: CompilerKind,
        keilRoot: String?,
    ): Boolean {
        if (state.busy) return false
        val demo = DemoMode.enabled()
        val currentGeneration = ++generation
        val startedAt = clock()
        state = DeployReducer.selectCompiler(state, compiler).copy(demo = demo)
        state = DeployReducer.buildStarted(state)
        return try {
            if (demo) {
                val demoArtifact = withContext(ioDispatcher) { DemoFirmware.ensure() }
                val hex = withContext(ioDispatcher) {
                    FirmwareToolchain.checkHex(demoArtifact.hexPath.toString())
                }
                if (currentGeneration != generation) return false
                state = DeployReducer.buildFinished(
                    state = state,
                    artifact = demoArtifact.artifact,
                    hex = hex,
                    durationMillis = clock() - startedAt,
                    success = true,
                )
                refreshDevices()
                return true
            }
            val builder = ensureBuilder()
            val preview = CodegenPreview.generate(config)
            if (!preview.available) {
                state = DeployReducer.buildFailed(
                    state = state,
                    message = preview.error ?: "配置尚未完成，不能生成代码",
                    durationMillis = clock() - startedAt,
                )
                return false
            }
            val fingerprint = withContext(ioDispatcher) {
                FirmwareToolchain.compilerFingerprint(builder, compiler, keilRoot)
            }
            val request = FirmwareToolchain.buildRequest(
                kind = config.kind,
                sourceCode = preview.source,
                compiler = compiler,
                compilerFingerprint = fingerprint,
                keilRoot = keilRoot,
            )
            val operation = builder.start(request) { stage, message, level, current, total ->
                if (currentGeneration != generation) return@start
                val event = BuildEvent(stage, message, level, current, total)
                scope.launch {
                    if (!active || currentGeneration != generation) return@launch
                    state = DeployReducer.buildEvent(state, event)
                }
            }
            buildOperation = operation
            val result = withContext(ioDispatcher) { operation.await() }
            buildOperation = null
            if (currentGeneration != generation) return false
            val hex = resolveBuildHex(builder, request, result)
            state = DeployReducer.buildFinished(
                state = state,
                artifact = result.artifact ?: if (result.success) {
                    withContext(ioDispatcher) { FirmwareToolchain.findFreshArtifact(builder, request) }
                } else {
                    null
                },
                hex = hex,
                durationMillis = clock() - startedAt,
                success = result.success,
                canceled = result.canceled,
                licenseFailure = result.licenseFailure,
                logText = result.log,
            )
            if (result.success) refreshDevices()
            result.success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            buildOperation = null
            if (currentGeneration != generation) return false
            state = DeployReducer.buildFailed(
                state = state,
                message = describe(error),
                durationMillis = clock() - startedAt,
                compilerAvailable = !(compiler == CompilerKind.Keil && keilRoot.isNullOrBlank()),
            )
            false
        }
    }

    /** 构建结果 → HEX 校验；构建成功但产物元数据缺失时按指纹再查一次缓存。 */
    private suspend fun resolveBuildHex(
        builder: FirmwareBuilder,
        request: asia.pieblock.toolchain.BuildRequest,
        result: BuildResult,
    ): HexCheck? {
        val artifact = result.artifact
            ?: if (result.success) {
                withContext(ioDispatcher) { FirmwareToolchain.findFreshArtifact(builder, request) }
            } else {
                null
            }
        return artifact?.let { withContext(ioDispatcher) { FirmwareToolchain.checkHex(it.hexPath) } }
    }

    // ------------------------------------------------------------------
    // 烧录
    // ------------------------------------------------------------------

    /**
     * 烧录当前产物（对应 Flutter「烧录当前固件」）。
     *
     * 先由 [HidFlasher.start] 校验 HEX 哈希与应用区布局，再进后台状态机；
     * 成功时更新产物仓库的 `last_flashed_at`。
     *
     * @return 是否烧录成功。
     */
    suspend fun flashFirmware(): Boolean {
        val artifact = state.artifact
        if (artifact == null) {
            state = DeployReducer.message(state, "没有可烧录的固件，请先编译")
            return false
        }
        if (state.busy) return false
        val currentGeneration = ++generation
        val demo = state.demo || DemoMode.enabled()
        val startedAt = clock()
        state = DeployReducer.flashStarted(state)
        return try {
            val flasher = ensureFlasher()
            val operation = withContext(ioDispatcher) {
                flasher.start(Path.of(artifact.hexPath), artifact.hexSha256) { event ->
                    if (currentGeneration != generation) return@start
                    scope.launch {
                        if (!active || currentGeneration != generation) return@launch
                        state = DeployReducer.flashEvent(state, event)
                    }
                }
            }
            flashOperation = operation
            val result = withContext(ioDispatcher) { operation.awaitResult() }
            flashOperation = null
            if (currentGeneration != generation) return false
            val now = Instant.now()
            if (result.success && !demo) {
                withContext(ioDispatcher) {
                    runCatching { builder?.artifacts?.markFlashed(artifact, now) }
                }
            }
            state = DeployReducer.flashFinished(state, result, clock() - startedAt, now)
            if (result.success) refreshDevices()
            result.success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            flashOperation = null
            if (currentGeneration != generation) return false
            state = DeployReducer.flashFailed(state, describeFlashError(error))
            false
        }
    }

    // ------------------------------------------------------------------
    // 设备与 udev
    // ------------------------------------------------------------------

    /** 检测 ISP 设备数量（IO 线程执行，任何异常按 0 返回由 HidFlasher 处理）。 */
    suspend fun refreshDevices() {
        if (state.busy) return
        val count = withContext(ioDispatcher) {
            runCatching { ensureFlasher().detectDeviceCount() }.getOrDefault(0)
        }
        state = DeployReducer.devicesChanged(state, count)
    }

    /** 检测 Linux udev 规则是否已安装（非 Linux 返回 null）。 */
    suspend fun refreshUdev() {
        val installed = if (!udevInstaller.isSupported()) {
            null
        } else {
            withContext(ioDispatcher) { runCatching { udevInstaller.isInstalled() }.getOrDefault(false) }
        }
        state = DeployReducer.udevScan(state, installed)
    }

    /** 应用内安装 udev 规则（pkexec 系统授权）；返回是否可能成功。 */
    suspend fun installUdev(): Boolean {
        if (state.udevInstalling) return false
        state = DeployReducer.udevInstalling(state, true)
        val result = withContext(ioDispatcher) { udevInstaller.install() }
        state = DeployReducer.udevResult(state, UdevRuleSupport.message(result))
        val installed = withContext(ioDispatcher) { runCatching { udevInstaller.isInstalled() }.getOrDefault(false) }
        state = DeployReducer.udevScan(state, installed)
        if (result.outcome == UdevOutcome.Success || result.outcome == UdevOutcome.InstalledNoReload) {
            refreshDevices()
            return true
        }
        return false
    }

    /** 可直接复制的命令行提示。 */
    fun udevCommandLine(): String = udevInstaller.suggestedCommand()

    // ------------------------------------------------------------------
    // HEX 导出与 Keil 许可证
    // ------------------------------------------------------------------

    /**
     * 把经过校验的当前产物导出到 [target]（对应 Flutter「导出 HEX」）。
     *
     * 不信任页面状态里的旧路径：非演示模式会按指纹重新查一次产物仓库并重新校验布局，
     * 缓存被外部改动/删除时给出「请重新编译」的提示。
     */
    suspend fun exportHex(target: Path): Boolean {
        val artifact = state.artifact ?: return false
        return try {
            withContext(ioDispatcher) {
                val source = if (state.demo) {
                    artifact
                } else {
                    val builder = ensureBuilder()
                    FirmwareToolchain.findFreshByArtifact(builder, artifact)
                        ?: throw IllegalStateException("HEX 已丢失、被修改或布局无效，请重新编译")
                }
                val check = FirmwareToolchain.checkHex(source.hexPath)
                if (!check.ok) throw IllegalStateException(check.message)
                val destination = normalizeHexTarget(target)
                val temporary = destination.resolveSibling(destination.fileName.toString() + ".pieblock.tmp")
                Files.copy(
                    Path.of(source.hexPath),
                    temporary,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                runCatching {
                    Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                }.getOrElse {
                    Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING)
                }
                destination
            }.let { destination ->
                state = DeployReducer.message(state, "HEX 已导出到 $destination")
                true
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            state = DeployReducer.message(state, "HEX 导出失败：${describe(error)}")
            false
        }
    }

    /** 应用 Keil C251 许可证密钥（只写 Keil 的 `TOOLS.INI`，不落 PIE-Block 设置）。 */
    suspend fun applyKeilLicense(key: String): Boolean {
        val root = settingsProvider().toolchain.keilPath
        if (root.isNullOrBlank()) {
            state = DeployReducer.message(state, "尚未指定 Keil 安装目录")
            return false
        }
        return try {
            withContext(ioDispatcher) {
                val discovery = ToolchainDiscovery()
                val installation = discovery.validateKeil(root)
                    ?: throw IllegalStateException("Keil 目录无效或缺少 C251")
                discovery.applyKeilLicense(installation, key)
            }
            state = DeployReducer.message(state, "许可证已应用，请重新编译")
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            state = DeployReducer.message(state, "应用许可证失败：${describe(error)}")
            false
        }
    }

    // ------------------------------------------------------------------
    // 取消与清理
    // ------------------------------------------------------------------

    /** 取消编译/烧录/udev 安装（对应 Flutter「取消任务」）。 */
    fun cancel() {
        generation++
        runCatching { buildOperation?.cancel() }
        runCatching { flashOperation?.cancel() }
        buildOperation = null
        flashOperation = null
        runCatching { builder?.cancel() }
        runCatching { udevInstaller.cancel() }
        state = DeployReducer.canceled(state)
    }

    /** 页面离开时调用：停止事件回流并终止后台任务。 */
    fun dispose() {
        active = false
        cancel()
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private suspend fun ensureBuilder(): FirmwareBuilder {
        builder?.let { return it }
        val settings = settingsProvider()
        return withContext(ioDispatcher) {
            builderFactory(settings).also { created -> builder = created }
        }
    }

    private fun ensureFlasher(): HidFlasher = flasher ?: flasherFactory().also { flasher = it }

    private fun normalizeHexTarget(target: Path): Path =
        if (target.fileName.toString().endsWith(".hex", ignoreCase = true)) {
            target
        } else {
            target.resolveSibling(target.fileName.toString() + ".hex")
        }

    /** 异常 → 用户能看懂的一句话；原生库缺失附上可操作提示。 */
    private fun describeFlashError(error: Throwable): String = when (error) {
        is UnsatisfiedLinkError -> buildString {
            append("无法加载 USB-HID 原生库：")
            append(error.message ?: "未知错误")
            append("。请确认发布包包含 pieblock_hid 原生库")
            if (UdevRuleSupport.isLinux()) append("，并在 Linux 上先安装 udev 规则")
        }

        else -> describe(error)
    }

    private fun describe(error: Throwable): String {
        val message = error.message?.trim()
        if (message.isNullOrEmpty()) return error.toString()
        if (error is IOException && UdevRuleSupport.isLinux()) {
            return "$message（Linux 下多为 hidraw 权限问题，请安装 udev 规则）"
        }
        return message
    }

    /** 供页面展示的耗时口径。 */
    fun durationText(): String = BuildFormat.duration(state.durationMillis)
}
