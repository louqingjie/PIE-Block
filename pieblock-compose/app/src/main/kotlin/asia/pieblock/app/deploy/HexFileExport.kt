package asia.pieblock.app.deploy

import java.awt.Component
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * 「导出 HEX」的目标文件对话框（Swing，模态，与 platform 包同一套约定）。
 *
 * 只负责选路径；真正的复制/校验在 [DeployController.exportHex] 里（可在 IO 线程执行）。
 */
object HexFileExport {
    /** 弹出另存对话框并返回目标路径；取消返回 `null`，自动补 `.hex`。 */
    fun chooseTarget(parent: Component? = null): Path? = onSwingThread {
        val home = Path.of(System.getProperty("user.home") ?: ".")
        val desktop = home.resolve("Desktop")
        val initial = if (Files.isDirectory(desktop)) desktop else home
        val chooser = JFileChooser().apply {
            dialogTitle = "导出经过校验的 HEX 固件"
            fileSelectionMode = JFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter("HEX 固件 (*.hex)", "hex")
            currentDirectory = initial.toFile()
            selectedFile = initial.resolve("firmware.hex").toFile()
        }
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        val selected = chooser.selectedFile?.toPath() ?: return@onSwingThread null
        if (selected.fileName.toString().endsWith(".hex", ignoreCase = true)) {
            selected
        } else {
            selected.resolveSibling(selected.fileName.toString() + ".hex")
        }
    }

    private fun onSwingThread(block: () -> Path?): Path? {
        if (SwingUtilities.isEventDispatchThread()) return block()
        val result = AtomicReference<Result<Path?>?>(null)
        SwingUtilities.invokeAndWait { result.set(runCatching(block)) }
        return result.get()!!.getOrThrow()
    }
}
