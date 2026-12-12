package asia.pieblock.app.platform

import java.awt.Component
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * JVM 文件对话框：打开 / 另存 `.pieproj`，以及给「工具链路径」占位设置选目录。
 *
 * 用 Swing `JFileChooser`（AWT `FileDialog` 的目录/过滤器能力受平台限制），
 * 对话框是模态的，阻塞期间用户无法操作主窗口——与 Flutter 的 `file_selector` 行为一致。
 *
 * 所有调用都确保落在 EDT：Compose Desktop 的输入事件本身在 EDT 上，直接调用即可；
 * 若从后台协程调用则切回 EDT，避免 Swing 线程约束。
 */
class ProjectFileDialogs {
    /** 打开已有工程；用户取消返回 `null`。 */
    fun chooseOpenProject(
        parent: Component? = null,
        initialDirectory: Path? = AppPaths.defaultProjectDirectory(),
    ): Path? = onSwingThread {
        val chooser = projectChooser("打开 PIE-Block 工程").apply {
            initialDirectory?.takeIf { Files.isDirectory(it) }?.let { currentDirectory = it.toFile() }
        }
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        chooser.selectedFile?.toPath()
    }

    /**
     * 另存工程：返回用户选择的完整路径（已自动补 `.pieproj` 后缀）；取消返回 `null`。
     *
     * @param suggestedName 默认文件名（可以不带扩展名）。
     * @param initialDirectory 初始目录；null 时用桌面。
     */
    fun chooseSaveProject(
        suggestedName: String,
        parent: Component? = null,
        initialDirectory: Path? = AppPaths.defaultProjectDirectory(),
    ): Path? = onSwingThread {
        val directory = initialDirectory?.takeIf { Files.isDirectory(it) }
            ?: AppPaths.defaultProjectDirectory()
        val chooser = projectChooser("保存 PIE-Block 工程").apply {
            currentDirectory = directory.toFile()
            selectedFile = directory.resolve(ProjectFiles.fileNameFor(suggestedName)).toFile()
        }
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        val target = chooser.selectedFile?.toPath() ?: return@onSwingThread null
        ProjectFiles.normalizeExtension(target)
    }

    /** 选择目录（工具链路径占位设置用）；取消返回 `null`。 */
    fun chooseDirectory(
        title: String = "选择目录",
        initialDirectory: Path? = AppPaths.defaultProjectDirectory(),
        parent: Component? = null,
    ): Path? = onSwingThread {
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
            initialDirectory?.takeIf { Files.isDirectory(it) }?.let { currentDirectory = it.toFile() }
        }
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        chooser.selectedFile?.toPath()
    }

    private fun projectChooser(title: String): JFileChooser = JFileChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.FILES_ONLY
        isAcceptAllFileFilterUsed = false
        fileFilter = FileNameExtensionFilter("PIE-Block 工程 (*.pieproj)", "pieproj")
    }

    private fun <T> onSwingThread(block: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return block()
        val result = AtomicReference<Result<T>?>(null)
        SwingUtilities.invokeAndWait { result.set(runCatching(block)) }
        return result.get()!!.getOrThrow()
    }
}
