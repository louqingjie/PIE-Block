package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration

/** 目标文件缓存格式版本；修改缓存键或元数据格式时递增。 */
const val SDCC_OBJECT_CACHE_VERSION: String = "v1"

/** 命中的缓存对象：目标文件已复制到目标路径，附带当时的可见警告条数。 */
data class CachedSdccObject(
    val objectPath: String,
    val warningCount: Int,
)

/**
 * 按「工具链/固件指纹 + 工程 + 源文件相对路径」缓存 SDCC 目标文件。
 *
 * 只服务 `FirmwareBuilder` 的 SDCC 桌面构建：生成的 `main.c` 每次重建，其余固件源码
 * 在指纹不变时直接复用。对象与元数据都采用原子写入；复用前校验大小与 SHA-256，
 * 损坏时按未命中处理。与 Dart `sdcc_object_cache.dart` 对齐。
 */
class SdccObjectCache(
    runtimeRoot: String,
    val compilerFingerprint: String,
    val project: String,
) {
    val root: String = File(File(runtimeRoot, "object-cache"), SDCC_OBJECT_CACHE_VERSION).path

    val projectRoot: String get() = File(File(root, compilerFingerprint), project).path

    fun cachePath(relative: String): String {
        val normalized = relative.replace('\\', '/')
        return File(projectRoot, normalized.replace('/', File.separatorChar) + ".rel").path
    }

    fun listingCachePath(relative: String): String = replaceExtension(cachePath(relative), ".lst")

    fun metadataPath(objectPath: String): String = "$objectPath.json"

    /** 清理其它指纹目录，避免工具链/固件升级后旧目标文件无限累积。 */
    fun pruneOtherFingerprints() {
        val base = File(root)
        if (!base.isDirectory) return
        val children = try {
            base.listFiles()
        } catch (_: Exception) {
            null
        } ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            if (child.name == compilerFingerprint) continue
            try {
                child.deleteRecursively()
            } catch (_: IOException) {
                // 清理失败不影响构建。
            }
        }
    }

    /** 命中时把缓存对象与对应 `.lst` 复制到 [destination]，返回缓存对象。 */
    fun lookup(relative: String, destination: String): CachedSdccObject? = try {
        val source = File(cachePath(relative))
        val listing = File(listingCachePath(relative))
        val metadata = File(metadataPath(source.path))
        if (!source.isFile || !listing.isFile || !metadata.isFile) {
            null
        } else {
            val parsed = Json.parse(metadata.readText(Charsets.UTF_8)).jsonObject("对象缓存元数据")
            val size = parsed.optionalLong("size")
            val hash = parsed.optionalString("sha256")
            val listingSize = parsed.optionalLong("listing_size")
            val listingHash = parsed.optionalString("listing_sha256")
            val warningCount = parsed.optionalLong("warning_count")?.toInt() ?: 0
            if (size == null || hash == null || listingSize == null || listingHash == null) {
                null
            } else {
                val bytes = source.readBytes()
                val listingBytes = listing.readBytes()
                if (bytes.size.toLong() != size ||
                    sha256Bytes(bytes) != hash ||
                    listingBytes.size.toLong() != listingSize ||
                    sha256Bytes(listingBytes) != listingHash
                ) {
                    null
                } else {
                    File(destination).parentFile?.mkdirs()
                    atomicCopy(source, File(destination))
                    atomicCopy(listing, File(replaceExtension(destination, ".lst")))
                    CachedSdccObject(objectPath = destination, warningCount = warningCount)
                }
            }
        }
    } catch (_: Exception) {
        null
    }

    /** 编译成功后写回目标文件、`.lst` 与元数据。 */
    fun store(relative: String, objectPath: String, warningCount: Int) {
        val listingSource = File(replaceExtension(objectPath, ".lst"))
        if (!listingSource.isFile) {
            throw IllegalStateException("编译未产出 .lst：$objectPath")
        }
        val destination = File(cachePath(relative))
        val listingDestination = File(listingCachePath(relative))
        destination.parentFile?.mkdirs()
        atomicCopy(File(objectPath), destination)
        atomicCopy(listingSource, listingDestination)
        val bytes = destination.readBytes()
        val listingBytes = listingDestination.readBytes()
        val metadata = LinkedHashMap<String, Any?>()
        metadata["warning_count"] = warningCount.toLong()
        metadata["size"] = bytes.size.toLong()
        metadata["sha256"] = sha256Bytes(bytes)
        metadata["listing_size"] = listingBytes.size.toLong()
        metadata["listing_sha256"] = sha256Bytes(listingBytes)
        atomicWrite(File(metadataPath(destination.path)), Json.stringify(metadata, pretty = false))
    }

    private fun atomicCopy(source: File, destination: File) {
        retryFileSystem(sleep = ::sleep) {
            val temporary = File(temporaryPath(destination))
            try {
                source.copyTo(temporary, overwrite = true)
                if (destination.isFile) destination.delete()
                if (!temporary.renameTo(destination)) {
                    throw IOException("无法重命名临时文件到 ${destination.path}")
                }
            } finally {
                if (temporary.exists()) temporary.delete()
            }
        }
    }

    private fun atomicWrite(destination: File, contents: String) {
        retryFileSystem(sleep = ::sleep) {
            val temporary = File(temporaryPath(destination))
            try {
                temporary.writeText(contents, Charsets.UTF_8)
                if (destination.isFile) destination.delete()
                if (!temporary.renameTo(destination)) {
                    throw IOException("无法重命名临时文件到 ${destination.path}")
                }
            } finally {
                if (temporary.exists()) temporary.delete()
            }
        }
    }

    private companion object {
        fun sha256Bytes(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        fun replaceExtension(path: String, extension: String): String {
            val name = File(path).name
            val index = name.lastIndexOf('.')
            val base = if (index > 0) name.substring(0, index) else name
            return File(File(path).parentFile, base + extension).path
        }

        fun temporaryPath(destination: File): String =
            "${destination.path}.${ProcessHandle.current().pid()}-${System.nanoTime()}.tmp"

        fun sleep(duration: Duration) {
            Thread.sleep(duration.toMillis())
        }

        fun ByteArray.toHex(): String {
            val builder = StringBuilder(size * 2)
            for (byte in this) builder.append(String.format("%02x", byte.toInt() and 0xFF))
            return builder.toString()
        }
    }
}
