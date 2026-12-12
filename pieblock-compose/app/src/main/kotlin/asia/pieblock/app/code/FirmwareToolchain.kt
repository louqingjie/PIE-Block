package asia.pieblock.app.code

import asia.pieblock.app.platform.AppPaths
import asia.pieblock.app.platform.AppSettings
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.BuildArtifactRepository
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildFingerprint
import asia.pieblock.toolchain.BuildRequest
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.toolchain.FirmwareBuilder
import asia.pieblock.toolchain.IntelHexValidator
import asia.pieblock.core.model.ProjectKind as CoreProjectKind
import asia.pieblock.toolchain.ProjectKind as ToolchainProjectKind
import java.io.File
import java.nio.file.Path

/** HEX 校验的界面结果：`ok` 为 false 时 [message] 是可直接展示的中文原因。 */
data class HexCheck(
    val ok: Boolean,
    val message: String,
    val byteCount: Int? = null,
) {
    /** 面板展示文案：`通过 · HEX 布局有效，共 4096 字节`。 */
    val label: String
        get() = if (ok) "通过 · $message" else "失败 · $message"

    companion object {
        val UNKNOWN: HexCheck = HexCheck(ok = false, message = "尚未校验")
    }
}

/** 构建产物面板的一行键值（ui-kit `KeyValueRow` 的数据源）。 */
data class ArtifactDetail(val label: String, val value: String)

/**
 * toolchain 模块与 app 页面之间的薄接线层。
 *
 * 职责：
 * 1. 按 [AppSettings] 构造 [FirmwareBuilder]（运行时/工作目录/产物仓库与工具链路径均可覆盖，
 *    开发环境默认从仓库根 `vendor/sdcc-toolchain`、`stc32g_sdcc` 自动定位）；
 * 2. 把 core-model 的 [CoreProjectKind] 转成 toolchain 的同名枚举（两端以 `wireName` 对齐）；
 * 3. 汇总编译器指纹、HEX 校验与产物展示信息（纯函数，测试可直接断言）。
 *
 * 所有构建/烧录动作仍由各自页面的 Controller 在后台线程执行，这里不启动任何线程。
 */
object FirmwareToolchain {
    /** 生成器工程类型 → 工具链工程类型（按 `wireName` 一一对应）。 */
    fun toToolchainKind(kind: CoreProjectKind): ToolchainProjectKind =
        ToolchainProjectKind.fromWireName(kind.wireName)

    /**
     * 构造桌面构建器。
     *
     * - 运行时目录：`<应用数据目录>/runtime`（内置 SDCC 首次部署到这里）；
     * - 工作目录：`<系统临时目录>/pieblock-compose-builds`（构建中间产物）；
     * - 产物仓库：`<应用数据目录>/builds`；
     * - `settings.toolchain.sdccPath` 若指向合法工具链根目录，则连同仓库内的固件/Keil
     *   资源一起显式注入；否则退回 [FirmwareBuilder] 的内置查找（`vendor/sdcc-toolchain`、
     *   `stc32g_sdcc`、`stc32g`）。
     */
    fun createBuilder(settings: AppSettings): FirmwareBuilder {
        val appData = AppPaths.appDataDirectory()
        val runtime = appData.resolve("runtime")
        val builds = appData.resolve("builds")
        val work = Path.of(System.getProperty("java.io.tmpdir") ?: ".", "pieblock-compose-builds")
        val explicit = explicitAssets(settings)
        return FirmwareBuilder(
            artifacts = BuildArtifactRepository(builds.toString()),
            runtimeRoot = runtime.toString(),
            workRoot = work.toString(),
            // 显式给出仓库根时优先于工作目录搜索；用 PIEBLOCK_REPO_ROOT / pieblock.repoRoot 可覆盖。
            assetsRoot = repositoryRoot()?.toString(),
            sdccToolchainRoot = explicit?.toolchain,
            sdccFirmwareRoot = explicit?.firmware,
            keilAssetsRoot = explicit?.keil,
        )
    }

    /** 解析编译器指纹；Keil 需要先指定有效安装目录。 */
    fun compilerFingerprint(
        builder: FirmwareBuilder,
        compiler: CompilerKind,
        keilRoot: String?,
    ): String = when (compiler) {
        CompilerKind.Sdcc -> builder.resolveCompilerFingerprint(CompilerKind.Sdcc)
        CompilerKind.Keil -> {
            val root = keilRoot?.trim().orEmpty()
            if (root.isEmpty()) throw IllegalStateException("尚未指定 Keil 安装目录")
            builder.resolveCompilerFingerprint(CompilerKind.Keil, keilRoot = root)
        }
    }

    /** 构造一次构建请求（源码 + 工程类型 + 编译器 + 指纹）。 */
    fun buildRequest(
        kind: CoreProjectKind,
        sourceCode: String,
        compiler: CompilerKind,
        compilerFingerprint: String,
        keilRoot: String? = null,
    ): BuildRequest = BuildRequest(
        projectKind = toToolchainKind(kind),
        sourceCode = sourceCode,
        compiler = compiler,
        compilerFingerprint = compilerFingerprint,
        keilRoot = keilRoot,
    )

    /** 校验产物的 HEX 应用区布局（失败也不抛异常，返回可展示结果）。 */
    fun checkHex(hexPath: String?): HexCheck {
        if (hexPath.isNullOrBlank()) return HexCheck.UNKNOWN
        val file = File(hexPath)
        if (!file.isFile) return HexCheck(ok = false, message = "HEX 文件不存在：${file.path}")
        return try {
            val result = IntelHexValidator.validateApplication(hexPath)
            HexCheck(
                ok = result.ok,
                message = result.message,
                byteCount = result.image?.bytes?.size,
            )
        } catch (error: Throwable) {
            HexCheck(ok = false, message = error.message ?: error.toString())
        }
    }

    /**
     * 让「汇编列表」构建绕过产物缓存。
     *
     * [FirmwareBuilder] 的构建命中产物缓存时只返回元数据、不再执行链接，也就拿不到
     * `main_*.rst`；而汇编栏必须看到这次构建产出的真实列表。这里在构建前删掉该指纹
     * 的缓存目录（对象缓存仍在，只多一次链接），随后构建会重新产出 HEX 与列表。
     */
    fun invalidateArtifactCache(builder: FirmwareBuilder, fingerprint: BuildFingerprint) {
        val directory = File(builder.artifacts.root, fingerprint.value)
        if (!directory.exists()) return
        runCatching { directory.deleteRecursively() }
    }

    /**
     * 产物仓库里「当前工程 + 编译器指纹 + 源码」完全匹配的产物（失败返回 `null`）。
     *
     * 对应 Dart `deploy_controller.prepare` 的 `findFresh(FirmwareBuilder.fingerprint(request))`。
     */
    fun findFreshArtifact(builder: FirmwareBuilder, request: BuildRequest): ToolchainArtifact? =
        builder.artifacts.findFresh(builder.fingerprint(request))

    /** 按指纹在产物仓库里重新校验产物（导出 HEX 前再确认一次，防止缓存被外部改动）。 */
    fun findFreshByArtifact(builder: FirmwareBuilder, artifact: ToolchainArtifact): ToolchainArtifact? =
        builder.artifacts.findFresh(
            BuildFingerprint(value = artifact.fingerprint, sourceHash = artifact.sourceSha256),
        )

    /**
     * 构建产物面板的展示信息（纯函数）。
     *
     * @param artifact 产物元数据；可为 `null`（构建失败/未构建）。
     * @param hex HEX 校验结果。
     * @param durationMillis 本次构建耗时。
     * @param listing 刚解析出的汇编列表；来自「汇编」构建时追加一行摘要。
     */
    fun artifactDetails(
        artifact: ToolchainArtifact?,
        hex: HexCheck?,
        durationMillis: Long?,
        listing: ListingDocument?,
    ): List<ArtifactDetail> {
        val details = ArrayList<ArtifactDetail>(8)
        if (artifact != null) {
            details.add(ArtifactDetail("固件大小", BuildFormat.bytes(artifact.byteCount)))
            details.add(ArtifactDetail("HEX 校验", hex?.label ?: "尚未校验"))
            details.add(ArtifactDetail("构建耗时", BuildFormat.duration(durationMillis)))
            details.add(ArtifactDetail("编译警告", "${artifact.warningCount} 条"))
            details.add(
                ArtifactDetail(
                    "编译器",
                    "${artifact.compiler.wireName.uppercase()} · ${BuildFormat.shortHash(artifact.compilerFingerprint)}",
                ),
            )
            details.add(ArtifactDetail("产物指纹", BuildFormat.shortHash(artifact.fingerprint)))
            details.add(ArtifactDetail("构建时间", BuildFormat.timestamp(artifact.builtAt)))
            if (artifact.lastFlashedAt != null) {
                details.add(ArtifactDetail("最近烧录", BuildFormat.timestamp(artifact.lastFlashedAt)))
            }
        }
        if (listing != null) {
            details.add(ArtifactDetail("汇编列表", listing.summary()))
        }
        return details
    }

    /** 构建事件 → 日志语气（不依赖 ui-kit，把映射留在这里以便复用）。 */
    fun eventTone(event: BuildEvent): asia.pieblock.ui.kit.BuildLogTone =
        when (event.level) {
            asia.pieblock.toolchain.BuildEventLevel.Error -> asia.pieblock.ui.kit.BuildLogTone.Error
            asia.pieblock.toolchain.BuildEventLevel.Warning -> asia.pieblock.ui.kit.BuildLogTone.Warning
            asia.pieblock.toolchain.BuildEventLevel.Info -> asia.pieblock.ui.kit.BuildLogTone.Info
        }

    /** 构建事件携带的进度（编号为空时按不确定进度）。 */
    fun eventProgress(event: BuildEvent): Float? {
        val current = event.current ?: return null
        val total = event.total ?: return null
        if (total <= 0) return null
        return (current.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    private data class ExplicitAssets(
        val toolchain: String,
        val firmware: String,
        val keil: String,
    )

    /** 设置里显式指定的 SDCC 根必须与仓库内的固件/Keil 资源一起注入才对 `locateAssets` 生效。 */
    private fun explicitAssets(settings: AppSettings): ExplicitAssets? {
        val configured = settings.toolchain.sdccPath?.trim().orEmpty()
        if (configured.isEmpty()) return null
        val toolchain = File(configured)
        if (!toolchain.isDirectory) return null
        val root = repositoryRoot() ?: return null
        val firmware = root.resolve("stc32g_sdcc").toFile()
        val keil = root.resolve("stc32g").toFile()
        if (!firmware.isDirectory || !keil.isDirectory) return null
        return ExplicitAssets(toolchain.path, firmware.path, keil.path)
    }

    /** 仓库根：`PIEBLOCK_REPO_ROOT` / `pieblock.repoRoot` / 从工作目录向上查找。 */
    private fun repositoryRoot(): Path? {
        System.getenv("PIEBLOCK_REPO_ROOT")?.takeIf { it.isNotBlank() }?.let { configured ->
            val candidate = Path.of(configured).toAbsolutePath()
            if (isRepositoryRoot(candidate)) return candidate
        }
        System.getProperty("pieblock.repoRoot")?.takeIf { it.isNotBlank() }?.let { configured ->
            val candidate = Path.of(configured).toAbsolutePath()
            if (isRepositoryRoot(candidate)) return candidate
        }
        var directory: Path? = Path.of(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        repeat(8) {
            val current = directory ?: return@repeat
            if (isRepositoryRoot(current)) return current
            directory = current.parent
        }
        return null
    }

    private fun isRepositoryRoot(directory: Path): Boolean =
        directory.resolve("stc32g_sdcc").toFile().isDirectory &&
            directory.resolve("stc32g").toFile().isDirectory &&
            (directory.resolve("vendor/sdcc-toolchain").toFile().isDirectory ||
                directory.resolve("sdcc-toolchain").toFile().isDirectory)
}
