package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration

/** 一份已部署且通过校验的内置 SDCC 运行时。 */
data class SdccRuntimeDeployment(
    val toolchain: String,
    val firmware: String,
)

/** 内置 SDCC 工具链部署失败；[hint] 给用户可操作的处理建议。 */
class SdccDeploymentException(
    message: String,
    val hint: String? = null,
) : Exception(message) {
    override fun toString(): String =
        if (hint == null) message ?: "SdccDeploymentException" else "${message}\n$hint"
}

/**
 * 把发布包里的 SDCC 工具链与固件源码复制到用户运行时目录。
 *
 * 部署坚持“先写唯一暂存目录、校验通过后再晋升”的顺序（与 Dart
 * `sdcc_runtime_deployer.dart` 对齐）：
 * - 暂存目录名带进程号与纳秒时间戳，避免两个 [FirmwareBuilder] 并发首次部署时互相
 *   删除/覆盖；
 * - 目标目录只有在 `.ready` 落盘后才可能被 rename 出来，半成品目标目录会被清理重装；
 * - 目录 rename 被杀毒软件等进程短暂占用时退避重试；仍失败则抛出带处理建议的异常。
 */
class SdccRuntimeDeployer(
    val runtimeRoot: String,
    /** 超过该时长的 `*.pending` / `*.staging-*` 视为崩溃残留并清理。 */
    val staleStagingAge: Duration = Duration.ofHours(1),
) {
    /** 确保 [fingerprint] 对应的运行时已就绪，返回工具链与固件源码路径。 */
    fun ensure(
        toolchainAssets: String,
        firmwareAssets: String,
        fingerprint: String,
        emit: BuildEventSink = NoopBuildEventSink,
    ): SdccRuntimeDeployment = synchronized(PROCESS_LOCK) {
        ensureLocked(toolchainAssets, firmwareAssets, fingerprint, emit)
    }

    private fun ensureLocked(
        toolchainAssets: String,
        firmwareAssets: String,
        fingerprint: String,
        emit: BuildEventSink,
    ): SdccRuntimeDeployment {
        val root = File(runtimeRoot, "sdcc")
        val destination = File(root, fingerprint)
        if (isReady(destination, fingerprint)) return deployment(destination)
        emit.emit(BuildStage.Preparing, "首次使用，正在部署内置 SDCC 工具链…")
        val staging = File(
            root,
            "$fingerprint.staging-${ProcessHandle.current().pid()}-${System.nanoTime()}",
        )
        try {
            pruneStaleStaging(root, staging)
            copyDirectory(
                File(toolchainAssets),
                File(staging, "toolchain"),
            )
            copyDirectory(
                File(firmwareAssets),
                File(staging, "firmware"),
            )
            validateBundle(File(staging, "toolchain"))
            File(staging, ".ready").writeText(fingerprint, Charsets.UTF_8)
            promote(staging, destination, fingerprint, emit)
            return deployment(destination)
        } catch (error: SdccDeploymentException) {
            throw error
        } catch (error: Exception) {
            throw SdccDeploymentException(
                "内置 SDCC 工具链部署失败：${describe(error)}",
                hint = deploymentHint(root),
            )
        } finally {
            bestEffortDelete(staging)
        }
    }

    private fun deploymentHint(root: File): String =
        "请关闭杀毒软件实时防护，或将 ${root.path} 加入白名单后重试；" +
            "若仍失败，可退出应用后删除该目录再重试。"

    private fun deployment(destination: File): SdccRuntimeDeployment =
        SdccRuntimeDeployment(
            toolchain = File(destination, "toolchain").path,
            firmware = File(destination, "firmware").path,
        )

    /** `.ready` 只在复制与校验全部完成后写入；同时检查关键文件，避免把半成品当可用部署。 */
    private fun isReady(destination: File, fingerprint: String): Boolean = try {
        val marker = File(destination, ".ready")
        if (!marker.isFile) {
            false
        } else if (marker.readText(Charsets.UTF_8).trim() != fingerprint) {
            false
        } else {
            val executable = File(
                File(File(destination, "toolchain"), "bin"),
                if (isWindows) "sdcc.exe" else "sdcc",
            )
            executable.isFile && File(File(destination, "firmware"), "build_manifest.json").isFile
        }
    } catch (_: IOException) {
        false
    }

    private fun pruneStaleStaging(root: File, current: File) {
        if (!root.isDirectory) return
        val children = root.listFiles() ?: return
        val now = System.currentTimeMillis()
        for (child in children) {
            if (!child.isDirectory || child.path == current.path) continue
            val name = child.name
            if (!name.endsWith(".pending") && !name.contains(".staging-")) continue
            try {
                if (now - child.lastModified() < staleStagingAge.toMillis()) continue
                child.deleteRecursively()
            } catch (_: IOException) {
                // 残留清理失败不影响本次部署。
            }
        }
    }

    /**
     * 晋升暂存目录。每一轮都先确认目标是否已被另一实例部署好，只有目标不可用时才
     * 删除，绝不主动删掉一份已就绪的部署。
     */
    private fun promote(
        staging: File,
        destination: File,
        fingerprint: String,
        emit: BuildEventSink,
    ) {
        var delay = INITIAL_RETRY_DELAY
        var attempt = 1
        while (attempt <= PROMOTE_ATTEMPTS) {
            if (isReady(destination, fingerprint)) {
                bestEffortDelete(staging)
                return
            }
            try {
                if (destination.exists()) destination.deleteRecursively()
                if (staging.renameTo(destination)) return
                throw IOException("无法重命名暂存目录到 ${destination.path}")
            } catch (_: IOException) {
                if (attempt == 1) {
                    emit.emit(
                        BuildStage.Preparing,
                        "内置 SDCC 工具链目录暂时被占用，正在重试…",
                        level = BuildEventLevel.Warning,
                    )
                }
                if (attempt < PROMOTE_ATTEMPTS) {
                    Thread.sleep(delay.toMillis())
                    val next = delay.toMillis() * 2
                    delay = Duration.ofMillis(next.coerceAtMost(MAX_RETRY_DELAY.toMillis()))
                }
            }
            attempt++
        }
        if (isReady(destination, fingerprint)) {
            bestEffortDelete(staging)
            return
        }
        throw SdccDeploymentException(
            "内置 SDCC 工具链部署失败：${destination.path} 无法替换（文件被其它进程占用）",
            hint = deploymentHint(File(runtimeRoot, "sdcc")),
        )
    }

    private fun validateBundle(toolchain: File) {
        val manifestFile = File(toolchain, "bundle_manifest.json")
        val manifest = Json.parse(manifestFile.readText(Charsets.UTF_8)).jsonObject("工具链清单")
        val files = manifest.requiredObject("files", "工具链清单")
        for ((relative, expected) in files) {
            val file = File(toolchain, relative.replace('/', File.separatorChar))
            if (!file.isFile) throw IllegalStateException("内置 SDCC 工具链文件缺失：$relative")
            val actual = sha256File(file)
            if (actual != expected) {
                throw IllegalStateException("内置 SDCC 工具链文件校验失败：$relative")
            }
        }
    }

    private fun bestEffortDelete(directory: File) {
        try {
            if (directory.exists()) directory.deleteRecursively()
        } catch (_: IOException) {
            // 尽力清理；失败则留待下次部署按 staleStagingAge 处理。
        }
    }

    private fun describe(error: Throwable): String = when (error) {
        is IllegalStateException -> error.message ?: error.toString()
        else -> error.toString()
    }

    private fun sha256File(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()))
            .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }

    private companion object {
        /** 同一进程内的部署串行化：烧录页与汇编栏共用同一个运行时目录。 */
        val PROCESS_LOCK = Any()
        const val PROMOTE_ATTEMPTS = 8
        val INITIAL_RETRY_DELAY: Duration = Duration.ofMillis(120)
        val MAX_RETRY_DELAY: Duration = Duration.ofSeconds(2)
        val isWindows: Boolean = System.getProperty("os.name", "").lowercase().contains("windows")
    }
}
