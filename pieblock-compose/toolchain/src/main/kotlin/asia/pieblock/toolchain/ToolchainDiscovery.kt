package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

/** 校验通过的 Keil C251 安装。 */
data class KeilInstallation(
    val root: String,
    val uv4: String,
    val c251: String,
    val toolsIni: String? = null,
)

/**
 * Keil C251 发现、指纹与许可证处理（对应 Dart `ToolchainDiscovery`）。
 *
 * 只做文件存在性检查与授权文件读写，不依赖 Windows API，因此可在 Linux CI 上用
 * 假目录结构测试；真实 Keil 构建路径见 [FirmwareBuilder]。
 */
class ToolchainDiscovery {
    /** 校验 Keil 安装根目录；无效时返回 null。 */
    fun validateKeil(root: String): KeilInstallation? {
        if (root.trim().isEmpty()) return null
        val normalized = File(root).absoluteFile
        if (!normalized.isDirectory) return null
        val uv4 = findFirst(
            normalized,
            listOf("UV4/uVision.com", "UV4/UV4.exe"),
            listOf("uVision.com", "UV4.exe"),
        ) ?: return null
        val c251 = findFirst(
            normalized,
            listOf("C251/BIN/C251.EXE"),
            listOf("C251.EXE"),
        ) ?: return null
        val toolsIni = File(normalized, "TOOLS.INI")
        return KeilInstallation(
            root = normalized.path,
            uv4 = uv4,
            c251 = c251,
            toolsIni = if (toolsIni.isFile) toolsIni.path else null,
        )
    }

    /** 按「环境变量 → 配置路径 → 常见安装位置」的顺序发现 Keil。 */
    fun resolveKeil(configuredPath: String? = null): KeilInstallation? {
        val candidates = LinkedHashSet<String>()
        System.getenv("PIEBLOCK_KEIL")?.trim()?.takeIf { it.isNotEmpty() }?.let { candidates.add(it) }
        configuredPath?.trim()?.takeIf { it.isNotEmpty() }?.let { candidates.add(it) }
        candidates.add("C:\\Keil_v5")
        candidates.add("C:\\Keil")
        for (candidate in candidates) {
            validateKeil(candidate)?.let { return it }
        }
        return null
    }

    /** Keil 指纹：uVision/C251 可执行文件内容 + 文件名，用于构建缓存键。 */
    fun keilFingerprint(installation: KeilInstallation): String {
        val bytes = ArrayList<Byte>()
        for (filePath in listOf(installation.uv4, installation.c251)) {
            bytes.addAll(File(filePath).name.lowercase().toByteArray(Charsets.UTF_8).toList())
            bytes.addAll(Files.readAllBytes(File(filePath).toPath()).toList())
        }
        return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArrayCompat())
            .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }

    /**
     * 把 C251 许可证写入 `TOOLS.INI` 的 `[C251]` 段（Lic0=）。
     *
     * 只在用户明确提交密钥时调用；写入前创建 `.pieblock.bak`，写入后再替换原文件。
     */
    fun applyKeilLicense(installation: KeilInstallation, key: String): Boolean {
        val iniPath = installation.toolsIni ?: return false
        if (key.trim().isEmpty()) return false
        val file = File(iniPath)
        val original = file.readText(Charsets.UTF_8)
        val lineSeparator = if (original.contains("\r\n")) "\r\n" else "\n"
        val lines = original.split(lineSeparator).toMutableList()
        var inC251 = false
        var replaced = false
        var section = -1
        for (index in lines.indices) {
            val trimmed = lines[index].trim()
            if (trimmed.uppercase() == "[C251]") {
                inC251 = true
                section = index
                continue
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) inC251 = false
            if (inC251 && trimmed.uppercase().startsWith("LIC0=")) {
                lines[index] = "LIC0=${key.trim()}"
                replaced = true
            }
        }
        if (!replaced) {
            if (section < 0) {
                lines.addAll(listOf("[C251]", "LIC0=${key.trim()}"))
            } else {
                lines.add(section + 1, "LIC0=${key.trim()}")
            }
        }
        val backup = File("$iniPath.pieblock.bak")
        if (!backup.exists()) file.copyTo(backup, overwrite = true)
        val temporary = File("$iniPath.pieblock.tmp")
        temporary.writeText(lines.joinToString("\r\n") + "\r\n", Charsets.UTF_8)
        if (!file.delete()) throw IOException("无法删除 ${file.path}")
        if (!temporary.renameTo(file)) throw IOException("无法重命名 ${temporary.path}")
        return true
    }

    fun findFirst(root: File, preferred: List<String>, names: List<String>): String? {
        for (relative in preferred) {
            val candidate = File(root, relative)
            if (candidate.isFile) return candidate.path
        }
        val lowerNames = names.map { it.lowercase() }.toSet()
        return walk(root, lowerNames, 0)
    }

    private fun walk(directory: File, lowerNames: Set<String>, depth: Int): String? {
        if (depth > 8) return null
        val children = try {
            directory.listFiles()
        } catch (_: IOException) {
            null
        } ?: return null
        for (child in children) {
            if (child.isFile && lowerNames.contains(child.name.lowercase())) return child.path
        }
        for (child in children) {
            if (child.isDirectory) walk(child, lowerNames, depth + 1)?.let { return it }
        }
        return null
    }

    companion object {
        private fun ArrayList<Byte>.toByteArrayCompat(): ByteArray {
            val result = ByteArray(size)
            for (index in indices) result[index] = this[index]
            return result
        }

        /** Keil 受限版本的日志特征。 */
        fun isLicenseFailure(log: String): Boolean =
            log.contains("RESTRICTED VERSION") ||
                log.contains("LICENSE ERROR") ||
                log.contains("ERROR L250")
    }
}
