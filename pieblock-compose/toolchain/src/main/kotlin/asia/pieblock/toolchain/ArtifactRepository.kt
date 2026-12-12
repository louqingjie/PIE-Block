package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/**
 * 构建产物仓库：按构建指纹持久化 HEX、构建日志与产物元数据。
 *
 * 与 Dart `artifact_repository.dart` 对齐。HEX 哈希按 LF 规范化内容计算
 * （CRLF→LF）：Intel HEX 是纯文本，Windows 工具链以 CRLF 写出、Android 宿主以 LF
 * 写出，统一定义为去掉 CRLF 后的 SHA-256，保证两端固件字节级一致。
 */
class BuildArtifactRepository(val root: String = defaultRoot()) {
    /** 命中且校验通过时返回产物；任何异常都按未命中处理。 */
    fun findFresh(fingerprint: BuildFingerprint): BuildArtifact? = try {
        val metadata = File(File(root, fingerprint.value), "artifact.json")
        if (!metadata.isFile) {
            null
        } else {
            val artifact = BuildArtifact.fromJson(
                Json.parse(metadata.readText(Charsets.UTF_8)).jsonObject("artifact.json"),
            )
            when {
                artifact.fingerprint != fingerprint.value -> null
                artifact.sourceSha256 != fingerprint.sourceHash -> null
                else -> {
                    val hex = File(artifact.hexPath)
                    if (!hex.isFile || shaFile(hex) != artifact.hexSha256) {
                        null
                    } else if (!IntelHexValidator.validateApplication(hex.path).ok) {
                        null
                    } else {
                        artifact
                    }
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    /** 把构建产物复制进仓库并写元数据/日志，返回落盘后的产物元数据。 */
    fun store(sourceHex: String, artifact: BuildArtifact, log: String): BuildArtifact {
        val directory = File(root, artifact.fingerprint)
        directory.mkdirs()
        val destination = File(directory, "firmware.hex")
        atomicCopy(File(sourceHex), destination)
        val stored = artifact.copy(
            hexPath = destination.path,
            hexSha256 = shaFile(destination),
        )
        atomicWrite(File(directory, "build.log"), log)
        atomicWrite(File(directory, "artifact.json"), Json.stringify(stored.toJson()))
        return stored
    }

    /** 更新最近烧录时间，并写回 artifact.json。 */
    fun markFlashed(artifact: BuildArtifact, now: Instant = Instant.now()): BuildArtifact {
        val updated = artifact.withLastFlashedAt(now)
        atomicWrite(
            File(File(root, artifact.fingerprint), "artifact.json"),
            Json.stringify(updated.toJson()),
        )
        return updated
    }

    /** 清理过期/超限产物；`protectedFingerprints` 指向正在使用的产物不会被删除。 */
    fun prune(
        maxAge: Duration = Duration.ofDays(30),
        maxBytes: Long = 1L shl 30,
        protectedFingerprints: Set<String> = emptySet(),
    ) {
        val base = File(root)
        if (!base.isDirectory) return
        val directories = base.listFiles()?.filter { it.isDirectory } ?: return
        val now = System.currentTimeMillis()
        val infoList = ArrayList<Triple<File, Long, Long>>()
        for (directory in directories) {
            val protected = protectedFingerprints.contains(directory.name)
            var size = 0L
            var modified = 0L
            val files = directory.walkTopDown().filter { it.isFile }.toList()
            for (file in files) {
                size += file.length()
                if (file.lastModified() > modified) modified = file.lastModified()
            }
            if (!protected && now - modified > maxAge.toMillis()) {
                directory.deleteRecursively()
            } else {
                infoList.add(Triple(directory, modified, size))
            }
        }
        infoList.sortByDescending { it.second }
        var retained = 0L
        for ((directory, _, size) in infoList) {
            retained += size
            if (retained > maxBytes && !protectedFingerprints.contains(directory.name)) {
                directory.deleteRecursively()
            }
        }
    }

    private fun atomicCopy(source: File, destination: File) {
        retryFileSystem(sleep = ::sleep) {
            val temporary = File("${destination.path}.tmp")
            if (temporary.exists()) temporary.delete()
            source.copyTo(temporary, overwrite = true)
            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                throw IOException("无法重命名临时文件到 ${destination.path}")
            }
        }
    }

    private fun atomicWrite(destination: File, contents: String) {
        retryFileSystem(sleep = ::sleep) {
            val temporary = File("${destination.path}.tmp")
            temporary.writeText(contents, Charsets.UTF_8)
            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                throw IOException("无法重命名临时文件到 ${destination.path}")
            }
        }
    }

    companion object {
        private fun defaultRoot(): String {
            val base = System.getenv("LOCALAPPDATA")
                ?: System.getProperty("java.io.tmpdir")
            return File(File(base, "PIE-Block"), "builds").path
        }

        /** 黄金哈希采用 LF 规范化内容。 */
        fun shaFile(file: File): String {
            val text = String(
                Files.readAllBytes(file.toPath()),
                StandardCharsets.UTF_8,
            )
            return MessageDigest.getInstance("SHA-256")
                .digest(text.replace("\r\n", "\n").toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
        }

        private fun sleep(duration: Duration) {
            Thread.sleep(duration.toMillis())
        }
    }
}
