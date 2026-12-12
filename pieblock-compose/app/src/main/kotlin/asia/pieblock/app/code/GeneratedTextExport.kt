package asia.pieblock.app.code

import java.awt.Component
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * 桌面剪贴板写入（AWT）。
 *
 * 不用 Compose 的 Clipboard 组合本地（不同 Compose 版本的 API 差异大），
 * 直接走 `Toolkit`：调用点都在按钮点击（EDT）上，不涉及单位测试。
 */
object ClipboardSupport {
    /** 复制文本；返回是否成功（无剪贴板/无头环境返回 false，不抛异常）。 */
    fun copyText(text: String): Boolean = try {
        if (text.isEmpty()) {
            false
        } else {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
            true
        }
    } catch (_: Throwable) {
        false
    }
}

/**
 * 文本文件导出对话框：生成代码页「另存为 main.c / main.rst」使用。
 *
 * 与 `platform/ProjectFileDialogs` 同一套 Swing 约定（模态、EDT、取消返回 null），
 * 这里只多了一个「扩展名过滤器 + 自动补扩展名」，避免再往 platform 包写本任务范围外的文件。
 */
object GeneratedTextExport {
    /** 弹出另存对话框；用户取消返回 `null`。 */
    fun chooseSavePath(
        title: String = "导出生成代码",
        suggestedName: String = "main.c",
        extension: String = "c",
        parent: Component? = null,
    ): Path? = onSwingThread {
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter("$extension 文本 (*.$extension)", extension)
            selectedFile = ProjectDirectory.default().resolve(suggestedName).toFile()
        }
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        val selected = chooser.selectedFile?.toPath() ?: return@onSwingThread null
        if (selected.fileName.toString().endsWith(".$extension", ignoreCase = true)) {
            selected
        } else {
            Path.of(selected.toString() + ".$extension")
        }
    }

    /** 写 UTF-8 文本（覆盖已有文件）；失败抛出异常由调用方展示。 */
    fun writeText(path: Path, text: String) {
        path.parent?.let { Files.createDirectories(it) }
        Files.writeString(path, text, Charsets.UTF_8)
    }

    /** `main.c` 的默认导出文件名（工程名 + 后缀，避免同名覆盖）。 */
    fun suggestedName(projectName: String?, extension: String): String {
        val base = projectName?.trim().orEmpty().ifEmpty { "main" }
        return "$base.$extension"
    }

    private fun onSwingThread(block: () -> Path?): Path? {
        if (SwingUtilities.isEventDispatchThread()) return block()
        val result = AtomicReference<Result<Path?>?>(null)
        SwingUtilities.invokeAndWait { result.set(runCatching(block)) }
        return result.get()!!.getOrThrow()
    }
}

/** 对话框初始目录（桌面优先，缺失退回主目录；与 platform 包口径一致）。 */
private object ProjectDirectory {
    fun default(): Path {
        val home = Path.of(System.getProperty("user.home") ?: ".")
        val desktop = home.resolve("Desktop")
        return if (Files.isDirectory(desktop)) desktop else home
    }
}
