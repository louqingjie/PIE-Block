package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture

/** 构建清单 schema 版本（与 Flutter 版一致，参与构建指纹）。 */
const val BUILD_SCHEMA_VERSION: String = "flutter_build_v5"

private const val TARGET_MCU = "STC32G12K128"

/** 工程类型对应的固件工程名（`build_manifest.json` 的 `projects` 键）。 */
fun firmwareProjectFor(kind: ProjectKind, compiler: CompilerKind): String = when (compiler) {
    CompilerKind.Sdcc -> when (kind) {
        ProjectKind.Infantry -> "ROBOMASTER_INFANTRY"
        ProjectKind.Engineer -> "ROBOMASTER_ENGINEER"
        ProjectKind.Debug -> "ROBOMASTER_INFANTRY"
        ProjectKind.Music -> "BUZZER_MUSIC_GENERATED"
    }
    CompilerKind.Keil -> when (kind) {
        ProjectKind.Engineer -> "ROBOMASTER_ENGINEER"
        ProjectKind.Infantry, ProjectKind.Debug, ProjectKind.Music -> "ROBOMASTER_INFANTRY"
    }
}

/**
 * 固件构建器：SDCC 编译/链接、增量对象缓存、HEX/MAP 校验、产物入库。
 *
 * 行为与 Dart `builder.dart` 的 SDCC 路径对齐；Keil 路径同样移植（可注入
 * [ProcessRunner] 用假 UV4 测试）。所有外部路径（运行时目录、工作目录、发布资源根、
 * 工具链）均可注入，不写死用户目录。
 *
 * 进程执行通过 [ProcessRunner] 注入；平台原生后端通过 [SdccCompilerBackend] 注入
 * （Android 等无法起子进程的宿主使用）。
 */
class FirmwareBuilder(
    val artifacts: BuildArtifactRepository = BuildArtifactRepository(),
    val runtimeRoot: String = defaultRuntimeRoot(),
    val workRoot: String = defaultWorkRoot(),
    private val sdccBackend: SdccCompilerBackend? = null,
    private val assetsRoot: String? = null,
    /** 显式指定 SDCC 工具链根（含 `bin/sdcc`、`bundle_manifest.json`），优先于资源搜索。 */
    private val sdccToolchainRoot: String? = null,
    /** 显式指定固件源码根（含 `build_manifest.json`），优先于资源搜索。 */
    private val sdccFirmwareRoot: String? = null,
    /** 显式指定 Keil 工程资源根（含 `Libraries`/`Projects`），优先于资源搜索。 */
    private val keilAssetsRoot: String? = null,
    private val runner: ProcessRunner = JvmProcessRunner(),
    private val discovery: ToolchainDiscovery = ToolchainDiscovery(),
) {
    private val deployer: SdccRuntimeDeployer by lazy { SdccRuntimeDeployer(runtimeRoot) }

    @Volatile
    private var cancelRequested = false

    val isCancelled: Boolean get() = cancelRequested

    /** 构建指纹（schema/MCU/工程/编译器/编译器指纹/源码哈希）。 */
    fun fingerprint(request: BuildRequest): BuildFingerprint {
        val sourceHash = sha256Hex(request.sourceCode.toByteArray(Charsets.UTF_8))
        val value = sha256Hex(
            listOf(
                BUILD_SCHEMA_VERSION,
                TARGET_MCU,
                request.projectKind.wireName,
                request.compiler.wireName,
                request.compilerFingerprint,
                sourceHash,
            ).joinToString("|").toByteArray(Charsets.UTF_8),
        )
        return BuildFingerprint(value = value, sourceHash = sourceHash)
    }

    /** 解析编译器指纹；SDCC 使用内置资源清单 + 固件源码内容哈希。 */
    fun resolveCompilerFingerprint(
        compiler: CompilerKind,
        keilRoot: String? = null,
    ): String = when (compiler) {
        CompilerKind.Keil -> {
            val installation = discovery.validateKeil(keilRoot ?: "")
                ?: throw IllegalStateException("Keil 目录无效或缺少 C251")
            discovery.keilFingerprint(installation)
        }
        CompilerKind.Sdcc -> {
            val backend = sdccBackend
            if (backend != null) backend.resolveFingerprint() else toolchainFingerprint(locateAssets())
        }
    }

    /** 同步执行一次构建；事件通过 [emit] 回调推送，[BuildResult.log] 为完整日志。 */
    fun build(request: BuildRequest, emit: BuildEventSink = NoopBuildEventSink): BuildResult {
        cancelRequested = false
        val emitter = BuildEmitter(emit)
        return try {
            runBuild(request, emitter)
        } catch (error: Exception) {
            emitter.publish(
                BuildStage.Done,
                "编译失败：$error",
                BuildEventLevel.Error,
                null,
                null,
            )
            BuildResult(success = false, log = emitter.logText())
        }
    }

    /**
     * 异步执行构建（对应 Dart `BuildOperation`）。
     *
     * 事件从构建线程经 [onEvent] 推送；结果通过 [BuildOperation.await] 取出。同一实例
     * 同时只支持一个构建（与 Dart 一致）。
     */
    fun start(request: BuildRequest, onEvent: BuildEventSink = NoopBuildEventSink): BuildOperation {
        cancelRequested = false
        val future = CompletableFuture<BuildResult>()
        val thread = Thread(
            {
                try {
                    future.complete(build(request, onEvent))
                } catch (throwable: Throwable) {
                    future.completeExceptionally(throwable)
                }
            },
            "pieblock-build",
        )
        thread.isDaemon = true
        thread.start()
        return BuildOperation(future) { cancel() }
    }

    /** 请求取消当前构建：终止正在执行的进程树并标记取消。 */
    fun cancel() {
        cancelRequested = true
        sdccBackend?.cancel()
        runner.cancel()
    }

    private fun runBuild(request: BuildRequest, emitter: BuildEmitter): BuildResult {
        val fingerprintValue = fingerprint(request)
        artifacts.findFresh(fingerprintValue)?.let { fresh ->
            // 内容哈希与工具链指纹都没变：直接复用已验证过的产物。
            emitter.publish(BuildStage.Done, "复用已有构建产物", BuildEventLevel.Info, null, null)
            return BuildResult(
                success = true,
                artifact = fresh,
                log = emitter.logText(),
                exitCode = 0,
            )
        }
        val work = File(
            workRoot,
            "${fingerprintValue.value.take(16)}.${System.currentTimeMillis()}-${System.nanoTime()}",
        )
        try {
            if (!work.mkdirs() && !work.isDirectory) {
                throw IOException("无法创建构建工作目录：${work.path}")
            }
            emitter.publish(
                BuildStage.Preparing,
                "正在准备 ${if (request.compiler == CompilerKind.Sdcc) "SDCC" else "Keil"} 构建环境…",
                BuildEventLevel.Info,
                null,
                null,
            )
            val raw = if (request.compiler == CompilerKind.Sdcc) {
                buildSelectedSdcc(request, work.path, emitter)
            } else {
                buildKeil(request, work.path, emitter)
            }
            if (cancelRequested) {
                return BuildResult(success = false, canceled = true, log = emitter.logText())
            }
            val hexPath = raw.hexPath
            if (!raw.success || hexPath == null) {
                return BuildResult(
                    success = false,
                    log = emitter.logText(),
                    exitCode = raw.exitCode,
                    licenseFailure = raw.licenseFailure,
                )
            }
            emitter.publish(
                BuildStage.Validating,
                "正在校验 HEX 地址和校验和…",
                BuildEventLevel.Info,
                null,
                null,
            )
            val validation = IntelHexValidator.validateApplication(hexPath)
            emitter.publish(
                BuildStage.Validating,
                validation.message,
                if (validation.ok) BuildEventLevel.Info else BuildEventLevel.Error,
                null,
                null,
            )
            if (!validation.ok) {
                return BuildResult(success = false, log = emitter.logText())
            }
            val image = validation.image
                ?: return BuildResult(success = false, log = emitter.logText())
            val artifact = artifacts.store(
                sourceHex = hexPath,
                artifact = BuildArtifact(
                    hexPath = hexPath,
                    hexSha256 = "",
                    fingerprint = fingerprintValue.value,
                    sourceSha256 = fingerprintValue.sourceHash,
                    compiler = request.compiler,
                    compilerFingerprint = request.compilerFingerprint,
                    templateVersion = BUILD_SCHEMA_VERSION,
                    builtAt = java.time.Instant.now(),
                    byteCount = image.bytes.size,
                    warningCount = raw.warningCount,
                ),
                log = emitter.logText(),
            )
            emitter.publish(
                BuildStage.Done,
                "编译完成：${artifact.byteCount} 字节",
                BuildEventLevel.Info,
                null,
                null,
            )
            return BuildResult(
                success = true,
                artifact = artifact,
                log = emitter.logText(),
                exitCode = 0,
                listing = raw.listing,
            )
        } catch (error: Exception) {
            emitter.publish(
                BuildStage.Done,
                "编译失败：$error",
                BuildEventLevel.Error,
                null,
                null,
            )
            return BuildResult(success = false, log = emitter.logText())
        } finally {
            if (work.exists()) {
                try {
                    work.deleteRecursively()
                } catch (_: IOException) {
                    // 工作目录清理失败不影响构建结果。
                }
            }
        }
    }

    private fun buildSelectedSdcc(
        request: BuildRequest,
        work: String,
        emitter: BuildEmitter,
    ): RawBuildResult {
        val backend = sdccBackend ?: return buildSdcc(request, work, emitter)
        val result = backend.build(request, work, emitter.sink)
        var success = result.success
        if (success && result.hexPath != null && result.mapPath != null) {
            val layout = IntelHexValidator.validateSdccLayout(
                hexPath = result.hexPath,
                mapPath = result.mapPath,
            )
            emitter.publish(
                BuildStage.Validating,
                layout.message,
                if (layout.ok) BuildEventLevel.Info else BuildEventLevel.Error,
                null,
                null,
            )
            success = layout.ok
        } else if (success) {
            emitter.publish(
                BuildStage.Validating,
                "Android SDCC 未返回完整的 HEX/MAP 产物",
                BuildEventLevel.Error,
                null,
                null,
            )
            success = false
        }
        val message = result.message
        if (!message.isNullOrEmpty()) {
            emitter.publish(
                BuildStage.Done,
                message,
                when {
                    success -> BuildEventLevel.Info
                    result.canceled -> BuildEventLevel.Warning
                    else -> BuildEventLevel.Error
                },
                null,
                null,
            )
        }
        if (result.canceled) cancelRequested = true
        return RawBuildResult(
            success = success,
            exitCode = result.exitCode,
            hexPath = result.hexPath,
            warningCount = result.warningCount,
        )
    }

    private fun buildSdcc(
        request: BuildRequest,
        work: String,
        emitter: BuildEmitter,
    ): RawBuildResult {
        val assets = locateAssets()
        val deployment = try {
            deployer.ensure(
                toolchainAssets = assets.sdccToolchain,
                firmwareAssets = assets.sdccFirmware,
                fingerprint = toolchainFingerprint(assets),
                emit = emitter.sink,
            )
        } catch (error: SdccDeploymentException) {
            // 首次部署失败最常见的原因是被杀毒软件/索引器占用，给出可操作建议，
            // 而不是只显示裸异常。
            emitter.publish(
                BuildStage.Preparing,
                error.message ?: error.toString(),
                BuildEventLevel.Error,
                null,
                null,
            )
            error.hint?.let {
                emitter.publish(BuildStage.Preparing, it, BuildEventLevel.Error, null, null)
            }
            return RawBuildResult.failure()
        }
        val manifest = Json.parse(
            File(deployment.firmware, "build_manifest.json").readText(Charsets.UTF_8),
        ).jsonObject("固件构建清单")
        val project = firmwareProjectFor(request.projectKind, CompilerKind.Sdcc)
        val (sourceList, libraryList) = sourcesFor(manifest, project)
        val output = File(work, "output")
        output.mkdirs()
        val mainPath = File(work, "main.c")
        mainPath.writeText(request.sourceCode, Charsets.UTF_8)
        val interruptHeader = File(output, "generated_interrupt_declarations.h").path
        writeInterruptHeader(
            firmware = deployment.firmware,
            sources = sourceList,
            mainPath = mainPath.path,
            destination = interruptHeader,
        )
        val includeArgs = includeArgs(deployment, manifest, project)
        val directObjects = ArrayList<String>()
        val libraryObjects = ArrayList<String>()
        val librarySources = libraryList.toSet()
        val objectCache = SdccObjectCache(
            runtimeRoot = runtimeRoot,
            compilerFingerprint = request.compilerFingerprint,
            project = project,
        )
        objectCache.pruneOtherFingerprints()
        var warningCount = 0
        var reusedCount = 0
        var compiledCount = 0
        var cacheWriteWarningEmitted = false
        val sdccExecutable = File(
            File(deployment.toolchain, "bin"),
            if (isWindows) "sdcc.exe" else "sdcc",
        ).path
        val total = sourceList.size
        for (index in sourceList.indices) {
            val relative = sourceList[index]
            val isMain = relative.endsWith("/src/main.c")
            val source = if (isMain) {
                mainPath.path
            } else {
                File(deployment.firmware, relative.replace('/', File.separatorChar)).path
            }
            val objectPath = File(
                output,
                "${File(source).name.substringBeforeLast('.')}_$index.rel",
            ).path
            if (!isMain) {
                val cached = objectCache.lookup(relative, objectPath)
                if (cached != null) {
                    reusedCount++
                    warningCount += cached.warningCount
                    emitter.publish(
                        BuildStage.Compiling,
                        "[${index + 1}/$total] 复用缓存 $relative",
                        BuildEventLevel.Info,
                        index + 1,
                        total,
                    )
                    (if (librarySources.contains(relative)) libraryObjects else directObjects)
                        .add(objectPath)
                    continue
                }
            }
            emitter.publish(
                BuildStage.Compiling,
                "[${index + 1}/$total] 编译 $relative",
                BuildEventLevel.Info,
                index + 1,
                total,
            )
            val arguments = ArrayList<String>()
            manifest.requiredList("compile_flags", "固件构建清单").forEach {
                arguments.add(it.toString())
            }
            arguments.addAll(includeArgs)
            if (isMain) {
                arguments.add("--include")
                arguments.add(interruptHeader)
            }
            arguments.add("-o")
            arguments.add(objectPath)
            arguments.add(source)
            val run = runTool(
                executable = sdccExecutable,
                arguments = arguments,
                stage = BuildStage.Compiling,
                emitter = emitter,
            )
            val compileWarnings = visibleWarningCount(run.output)
            warningCount += compileWarnings
            compiledCount++
            if (run.exitCode != 0 || cancelRequested) {
                return RawBuildResult(
                    success = false,
                    exitCode = run.exitCode,
                    warningCount = warningCount,
                )
            }
            if (!isMain) {
                try {
                    objectCache.store(relative, objectPath, compileWarnings)
                } catch (error: Exception) {
                    if (!cacheWriteWarningEmitted) {
                        emitter.publish(
                            BuildStage.Compiling,
                            "目标文件缓存写入失败，本次构建继续：$error",
                            BuildEventLevel.Warning,
                            null,
                            null,
                        )
                        cacheWriteWarningEmitted = true
                    }
                }
            }
            (if (librarySources.contains(relative)) libraryObjects else directObjects).add(objectPath)
        }
        if (reusedCount > 0) {
            emitter.publish(
                BuildStage.Compiling,
                "增量编译：复用 $reusedCount 个模块，重新编译 $compiledCount 个模块",
                BuildEventLevel.Info,
                total,
                total,
            )
        }
        val sharedLibrary = File(output, "stc32g_shared.lib")
        sharedLibrary.writeText(
            libraryObjects.joinToString("\n") { File(it).name.substringBeforeLast('.') } + "\n",
            Charsets.UTF_8,
        )
        val libDir = File(File(deployment.toolchain, "lib"), "mcs251-large-stack-auto").path
        val hexPath = File(output, "$project.hex").path
        emitter.publish(
            BuildStage.Linking,
            "正在链接 $project.hex…",
            BuildEventLevel.Info,
            null,
            null,
        )
        val linkArguments = ArrayList<String>()
        manifest.requiredList("link_flags", "固件构建清单").forEach {
            linkArguments.add(it.toString())
        }
        linkArguments.add("-L${output.path}")
        linkArguments.add("-L$libDir")
        linkArguments.addAll(includeArgs)
        linkArguments.addAll(directObjects)
        linkArguments.add(sharedLibrary.name)
        manifest.requiredList("runtime_libraries", "固件构建清单").forEach {
            linkArguments.add(it.toString())
        }
        linkArguments.add("-o")
        linkArguments.add(hexPath)
        val linkRun = runTool(
            executable = sdccExecutable,
            arguments = linkArguments,
            stage = BuildStage.Linking,
            emitter = emitter,
            workingDirectory = output.path,
        )
        warningCount += visibleWarningCount(linkRun.output)
        if (linkRun.exitCode == 0 && !cancelRequested) {
            val layout = IntelHexValidator.validateSdccLayout(
                hexPath = hexPath,
                mapPath = replaceExtension(hexPath, ".map"),
            )
            emitter.publish(
                BuildStage.Validating,
                layout.message,
                if (layout.ok) BuildEventLevel.Info else BuildEventLevel.Error,
                null,
                null,
            )
            if (!layout.ok) {
                return RawBuildResult(
                    success = false,
                    exitCode = linkRun.exitCode,
                    warningCount = warningCount,
                )
            }
        }
        // 列表文件由链接器在 .lst 上回写（`ASlink >> -r`），只有链接成功才有；
        // 必须在工作目录删除之前读出来。
        val success = linkRun.exitCode == 0 && File(hexPath).isFile
        val listing = if (success) readListing(output.path) else null
        if (success && listing == null) {
            emitter.publish(
                BuildStage.Validating,
                "SDCC 未产出列表文件（main_*.rst）",
                BuildEventLevel.Warning,
                null,
                null,
            )
        }
        return RawBuildResult(
            success = success,
            exitCode = linkRun.exitCode,
            hexPath = hexPath,
            warningCount = warningCount,
            listing = listing,
        )
    }

    /** 读回生成模块的列表文件 `main_<序号>.rst`（地址 + 机器码 + 指令周期 + C 锚点）。 */
    private fun readListing(outputDirectory: String): String? {
        val directory = File(outputDirectory)
        if (!directory.isDirectory) return null
        val candidates = directory.listFiles()
            ?.filter { it.isFile && it.name.startsWith("main_") && it.name.endsWith(".rst") }
            ?.sortedBy { it.path }
        val first = candidates?.firstOrNull() ?: return null
        return readToolOutputText(first.path)
    }

    private fun buildKeil(
        request: BuildRequest,
        work: String,
        emitter: BuildEmitter,
    ): RawBuildResult {
        val installation = discovery.validateKeil(request.keilRoot ?: "")
            ?: run {
                emitter.publish(
                    BuildStage.Preparing,
                    "Keil 目录无效或缺少 C251",
                    BuildEventLevel.Error,
                    null,
                    null,
                )
                return RawBuildResult.failure()
            }
        val assets = locateAssets()
        val projectName = firmwareProjectFor(request.projectKind, CompilerKind.Keil)
        val workspace = File(work, "stc32g")
        copyDirectory(File(assets.keil, "Libraries"), File(workspace, "Libraries"))
        val projectDir = File(File(workspace, "Projects"), projectName)
        copyDirectory(File(File(assets.keil, "Projects"), projectName), projectDir)
        val mdk = File(projectDir, "MDK")
        for (generated in listOf(File(mdk, "Objects"), File(mdk, "Listings"))) {
            if (generated.exists()) generated.deleteRecursively()
        }
        val logFile = File(mdk, "pie_block_build.log")
        if (logFile.exists()) logFile.delete()
        val mainSource = File(File(File(projectDir, "USER"), "src"), "main.c")
        mainSource.parentFile?.mkdirs()
        mainSource.writeText(request.sourceCode, Charsets.UTF_8)
        val projectFile = File(mdk, "Project_Template.uvproj").path
        val logPath = logFile.path
        emitter.publish(
            BuildStage.Compiling,
            "正在调用 Keil C251 全量重建…",
            BuildEventLevel.Info,
            null,
            null,
        )
        val run = runTool(
            executable = installation.uv4,
            arguments = listOf("-r", projectFile, "-o", logPath),
            stage = BuildStage.Compiling,
            emitter = emitter,
            workingDirectory = mdk.path,
            publishOutput = false,
        )
        val log = if (File(logPath).isFile) readToolOutputText(logPath) else run.output
        for (line in log.split('\n')) {
            if (line.trim().isEmpty()) continue
            val lower = line.lowercase()
            emitter.publish(
                BuildStage.Compiling,
                line,
                when {
                    lower.contains("error") -> BuildEventLevel.Error
                    lower.contains("warning") -> BuildEventLevel.Warning
                    else -> BuildEventLevel.Info
                },
                null,
                null,
            )
        }
        val hexPath = File(File(mdk, "Objects"), "Project_Template.hex").path
        return RawBuildResult(
            success = log.contains("0 Error(s)") && File(hexPath).isFile,
            exitCode = run.exitCode,
            hexPath = hexPath,
            warningCount = Regex("\\bwarning\\b", RegexOption.IGNORE_CASE).findAll(log).count(),
            licenseFailure = ToolchainDiscovery.isLicenseFailure(log),
        )
    }

    private fun runTool(
        executable: String,
        arguments: List<String>,
        stage: BuildStage,
        emitter: BuildEmitter,
        workingDirectory: String? = null,
        publishOutput: Boolean = true,
    ): ProcessOutput {
        val onLine: (String) -> Unit = { line ->
            if (publishOutput && !isInternalCompilerNoise(line)) {
                val lower = line.lowercase()
                emitter.publish(
                    stage,
                    line,
                    when {
                        lower.contains("error") -> BuildEventLevel.Error
                        lower.contains("warning") -> BuildEventLevel.Warning
                        else -> BuildEventLevel.Info
                    },
                    null,
                    null,
                )
            }
        }
        return runner.run(executable, arguments, workingDirectory, onLine)
    }

    private fun locateAssets(): ToolchainAssets {
        val explicitToolchain = sdccToolchainRoot
        val explicitFirmware = sdccFirmwareRoot
        val explicitKeil = keilAssetsRoot
        if (explicitToolchain != null && explicitFirmware != null && explicitKeil != null) {
            return ToolchainAssets(
                sdccToolchain = explicitToolchain,
                sdccFirmware = explicitFirmware,
                keil = explicitKeil,
            )
        }
        val candidates = ArrayList<String>()
        System.getenv("PIEBLOCK_RUNTIME_ROOT")
            ?.takeIf { it.isNotEmpty() }
            ?.let { candidates.add(it) }
        assetsRoot?.let { candidates.add(it) }
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        for (depth in 0 until 8) {
            val directory = cursor ?: break
            candidates.add(directory.path)
            cursor = directory.parentFile
        }
        for (root in candidates) {
            val directToolchain = File(root, "sdcc-toolchain")
            val repoToolchain = File(File(root, "vendor"), "sdcc-toolchain")
            val firmware = File(root, "stc32g_sdcc")
            val keil = File(root, "stc32g")
            val toolchain = if (directToolchain.isDirectory) directToolchain else repoToolchain
            if (toolchain.isDirectory && firmware.isDirectory && keil.isDirectory) {
                return ToolchainAssets(
                    sdccToolchain = toolchain.path,
                    sdccFirmware = firmware.path,
                    keil = keil.path,
                )
            }
        }
        throw IllegalStateException("发布包缺少 C251 工具链资源")
    }

    /** 内置 SDCC 工具链指纹：工具链清单 + 固件清单 + 固件源码内容哈希。 */
    private fun toolchainFingerprint(assets: ToolchainAssets): String {
        val bundle = File(assets.sdccToolchain, "bundle_manifest.json")
            .readText(Charsets.UTF_8)
        val firmware = File(assets.sdccFirmware, "build_manifest.json")
            .readText(Charsets.UTF_8)
        val firmwareSources = firmwareContentHash(assets.sdccFirmware)
        return sha256Hex("$bundle\n$firmware\n$firmwareSources".toByteArray(Charsets.UTF_8))
    }

    // ------------------------------------------------------------------
    // 构建清单解析
    // ------------------------------------------------------------------

    private fun sourcesFor(
        manifest: Map<String, Any?>,
        project: String,
    ): Pair<List<String>, List<String>> {
        val groups = manifest.requiredObject("source_groups", "固件构建清单")
        val projects = manifest.requiredObject("projects", "固件构建清单")
        val spec = projects[project].jsonObject("固件构建清单项目 $project")
        val sources = ArrayList<String>()
        val libraries = ArrayList<String>()
        fun add(value: String) {
            if (!sources.contains(value)) sources.add(value)
        }
        groups.requiredList("common", "固件构建清单").forEach { add(it.toString()) }
        add("projects/$project/src/isr.c")
        add("projects/$project/src/main.c")
        for (groupValue in spec.requiredList("library_groups", "固件构建清单项目 $project")) {
            val groupName = groupValue.toString()
            val group = groups[groupName]?.jsonList("固件构建清单源码组 $groupName")
                ?: throw IllegalStateException("固件构建清单缺少源码组：$groupName")
            for (value in group) {
                val relative = value.toString()
                add(relative)
                if (!libraries.contains(relative)) libraries.add(relative)
            }
        }
        return sources to libraries
    }

    private fun includeArgs(
        deployment: SdccRuntimeDeployment,
        manifest: Map<String, Any?>,
        project: String,
    ): List<String> {
        val arguments = ArrayList<String>()
        arguments.add("-I${File(deployment.toolchain, "include").path}")
        arguments.add("-I${File(File(deployment.toolchain, "include"), "mcs51").path}")
        manifest.requiredList("include_dirs", "固件构建清单").forEach { directory ->
            arguments.add(
                "-I${File(deployment.firmware, directory.toString()).path}",
            )
        }
        arguments.add(
            "-I${File(File(File(deployment.firmware, "projects"), project), "inc").path}",
        )
        return arguments
    }

    private fun writeInterruptHeader(
        firmware: String,
        sources: List<String>,
        mainPath: String,
        destination: String,
    ) {
        val declarations = sortedSetOf<String>()
        for (relative in sources) {
            val source = if (relative.endsWith("/src/main.c")) {
                mainPath
            } else {
                File(firmware, relative.replace('/', File.separatorChar)).path
            }
            val text = File(source).readText(Charsets.UTF_8)
            for (match in INTERRUPT_PATTERN.findAll(text)) {
                declarations.add(
                    "void ${match.groupValues[1]}(void) __interrupt (" +
                        "${match.groupValues[2].trim()});",
                )
            }
        }
        File(destination).writeText(
            INTERRUPT_HEADER_PROLOGUE + declarations.joinToString("\n") + "\n#endif\n",
            Charsets.UTF_8,
        )
    }

    private fun isInternalCompilerNoise(line: String): Boolean =
        line.contains("__has_builtin") ||
            line.contains("__STDC_HOSTED__") ||
            line.contains("<built-in>: note:") ||
            line.startsWith("DPTR no-match:") ||
            line.contains("warning 110:") ||
            line.contains("warning 126:")

    private fun visibleWarningCount(output: String): Int = output.split('\n').count { line ->
        line.lowercase().contains("warning") && !isInternalCompilerNoise(line)
    }

    // ------------------------------------------------------------------
    // 内部类型
    // ------------------------------------------------------------------

    private class BuildEmitter(private val downstream: BuildEventSink) {
        private val logs = ArrayList<String>()

        val sink: BuildEventSink = { stage, message, level, current, total ->
            publish(stage, message, level, current, total)
        }

        fun publish(
            stage: BuildStage,
            message: String,
            level: BuildEventLevel,
            current: Int?,
            total: Int?,
        ) {
            logs.add(message)
            downstream(stage, message, level, current, total)
        }

        fun logText(): String = logs.joinToString("\n")
    }

    private data class RawBuildResult(
        val success: Boolean,
        val exitCode: Int? = null,
        val hexPath: String? = null,
        val warningCount: Int = 0,
        val licenseFailure: Boolean = false,
        val listing: String? = null,
    ) {
        companion object {
            fun failure(): RawBuildResult = RawBuildResult(success = false)
        }
    }

    private data class ToolchainAssets(
        val sdccToolchain: String,
        val sdccFirmware: String,
        val keil: String,
    )

    companion object {
        private val INTERRUPT_PATTERN = Regex(
            "^\\s*(?:static\\s+)?void\\s+([A-Za-z_]\\w*)\\s*\\(\\s*void\\s*\\)\\s*" +
                "__interrupt\\s*\\(\\s*([^)]*?)\\s*\\)",
            RegexOption.MULTILINE,
        )

        private const val INTERRUPT_HEADER_PROLOGUE =
            "#ifndef PIE_BLOCK_GENERATED_INTERRUPT_DECLARATIONS_H\n" +
                "#define PIE_BLOCK_GENERATED_INTERRUPT_DECLARATIONS_H\n" +
                "#include \"STC32Gxx.h\"\n#include <stdlib.h>\n"

        private val HASH_EXCLUDED_SEGMENTS =
            setOf("build", "__pycache__", ".git", ".dart_tool", ".tooling", "tmp")

        private val isWindows: Boolean =
            System.getProperty("os.name", "").lowercase().contains("windows")

        private fun defaultRuntimeRoot(): String {
            val base = System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir")
            return File(File(base, "PIE-Block"), "runtime").path
        }

        private fun defaultWorkRoot(): String {
            val base = System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir")
            return File(File(base, "PIE-Block"), "work").path
        }

        /**
         * 固件源码树的内容哈希。
         *
         * 构建缓存和运行时部署不能只看 `build_manifest.json`：新增源文件会改清单，
         * 但像 `MusicClock.c`/`OLED_Staff.c` 这种"只改实现、不改清单"的固件修复不会。
         * 不把 `build/` 等生成目录算进去，避免每次本机构建都让缓存失效。
         */
        fun firmwareContentHash(firmwareRoot: String): String {
            val root = File(firmwareRoot)
            val files = ArrayList<Pair<String, File>>()
            collectFiles(root, root, files)
            files.sortBy { it.first }
            val digest = MessageDigest.getInstance("SHA-256")
            val zero = byteArrayOf(0)
            for ((relative, file) in files) {
                digest.update(relative.toByteArray(Charsets.UTF_8))
                digest.update(zero)
                digest.update(Files.readAllBytes(file.toPath()))
                digest.update(zero)
            }
            return digest.digest().toHex()
        }

        private fun collectFiles(
            root: File,
            current: File,
            out: MutableList<Pair<String, File>>,
        ) {
            val children = try {
                current.listFiles()
            } catch (_: IOException) {
                null
            } ?: return
            for (child in children) {
                if (child.isDirectory) {
                    if (HASH_EXCLUDED_SEGMENTS.contains(child.name)) continue
                    collectFiles(root, child, out)
                } else if (child.isFile) {
                    val relative = child.relativeTo(root).path.replace('\\', '/')
                    if (firmwareHashExcluded(relative)) continue
                    out.add(relative to child)
                }
            }
        }

        private fun firmwareHashExcluded(relativePath: String): Boolean =
            relativePath.split('/').any { HASH_EXCLUDED_SEGMENTS.contains(it) }

        private fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        private fun ByteArray.toHex(): String {
            val builder = StringBuilder(size * 2)
            for (byte in this) builder.append(String.format("%02x", byte.toInt() and 0xFF))
            return builder.toString()
        }

        private fun replaceExtension(path: String, extension: String): String {
            val name = File(path).name
            val index = name.lastIndexOf('.')
            val base = if (index > 0) name.substring(0, index) else name
            return File(File(path).parentFile, base + extension).path
        }
    }
}
