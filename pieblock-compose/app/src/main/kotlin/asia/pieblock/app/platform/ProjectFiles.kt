package asia.pieblock.app.platform

import java.nio.file.Path

/**
 * `.pieproj` 工程文件的命名/路径纯逻辑（不碰文件系统，可单测）。
 *
 * 对齐 Flutter `home_screen.dart` 里的 `_projectFileName` / `_projectNameFromPath`
 * 与 `controller.dart` 的 `projectDisplayName`：
 * - 工程名 → 文件名时自动补 `.pieproj`（已有后缀则不重复追加，大小写不敏感）；
 * - 文件名 → 展示名时剥掉后缀，空名回退「未命名工程」；
 * - 工程文件必须是 `.pieproj` 扩展名（保存前由 `ProjectRepository` 再次校验）。
 */
object ProjectFiles {
    /** 工程文件扩展名（含点）。 */
    const val EXTENSION: String = ".pieproj"

    /** 未命名工程的展示名。 */
    const val UNNAMED_DISPLAY_NAME: String = "未命名工程"

    /** 路径是否以 `.pieproj` 结尾（大小写不敏感）。 */
    fun hasProjectExtension(path: Path): Boolean =
        path.fileName?.toString()?.lowercase()?.endsWith(EXTENSION) == true

    /** 确保路径带 `.pieproj` 扩展名；已有则原样返回。 */
    fun normalizeExtension(path: Path): Path {
        if (hasProjectExtension(path)) return path
        val fileName = path.fileName?.toString() ?: throw IllegalArgumentException("工程路径缺少文件名：$path")
        return path.resolveSibling(fileName + EXTENSION)
    }

    /** 工程名 → 文件名（自动补扩展名）。 */
    fun fileNameFor(projectName: String): String {
        val trimmed = projectName.trim()
        return if (trimmed.lowercase().endsWith(EXTENSION)) trimmed else trimmed + EXTENSION
    }

    /** 工程文件的展示名：剥掉 `.pieproj` 后缀；路径为空时回退 [UNNAMED_DISPLAY_NAME]。 */
    fun displayName(path: Path?): String {
        val fileName = path?.fileName?.toString()?.trim().orEmpty()
        if (fileName.isEmpty()) return UNNAMED_DISPLAY_NAME
        val name = if (fileName.lowercase().endsWith(EXTENSION)) {
            fileName.substring(0, fileName.length - EXTENSION.length)
        } else {
            fileName
        }
        return name.ifEmpty { UNNAMED_DISPLAY_NAME }
    }

    /** 从路径里取工程名；没有文件名时返回 `null`（用于「保存位置 ↔ 工程名」双向同步）。 */
    fun projectNameFromPath(path: Path?): String? {
        val fileName = path?.fileName?.toString()?.trim().orEmpty()
        if (fileName.isEmpty()) return null
        return fileName.removeSuffixIgnoringCase(EXTENSION).ifEmpty { null }
    }

    /** 从用户输入的路径文本里取工程名；兼容 `/` 与 `\` 两种分隔符。 */
    fun projectNameFromPathText(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val slash = trimmed.lastIndexOf('/')
        val backslash = trimmed.lastIndexOf('\\')
        val separator = maxOf(slash, backslash)
        val fileName = trimmed.substring(separator + 1).trim()
        if (fileName.isEmpty()) return null
        return fileName.removeSuffixIgnoringCase(EXTENSION).ifEmpty { null }
    }

    /**
     * 把路径文本末尾的文件名替换成 [projectName]（保留目录部分）。
     *
     * 路径文本为空时返回 `null`，调用方据此不修改输入框（与 Flutter 行为一致：
     * 保存位置还是空的就不要替用户发明一个目录）。
     */
    fun replaceFileName(pathText: String, projectName: String): String? {
        val trimmed = pathText.trim()
        if (trimmed.isEmpty()) return null
        val slash = trimmed.lastIndexOf('/')
        val backslash = trimmed.lastIndexOf('\\')
        val separator = maxOf(slash, backslash)
        val directory = trimmed.substring(0, separator + 1)
        if (projectName.trim().isEmpty()) return directory
        return directory + fileNameFor(projectName)
    }

    /** 建议的保存路径：目录 + 工程文件名。 */
    fun suggestedPath(directory: Path?, projectName: String): Path {
        val name = fileNameFor(projectName.ifBlank { "未命名工程" })
        return directory?.resolve(name) ?: Path.of(name)
    }

    /** 路径字符串 → [Path]；非法路径返回 `null`（Windows 非法字符等）。 */
    fun parsePathOrNull(text: String): Path? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return try {
            Path.of(trimmed)
        } catch (_: Exception) {
            null
        }
    }

    private fun String.removeSuffixIgnoringCase(suffix: String): String =
        if (lowercase().endsWith(suffix.lowercase())) {
            substring(0, length - suffix.length)
        } else {
            this
        }
}
