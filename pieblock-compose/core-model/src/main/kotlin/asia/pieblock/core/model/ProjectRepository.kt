package asia.pieblock.core.model

import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * 工程文件仓库：`.pieproj` 文件的打开 / 保存 / 新建（对齐 Dart `ProjectRepository`）。
 *
 * 行为约定：
 * - 读取按 UTF-8 解码，JSON 非法或根节点不是对象时抛 [ProjectFormatException]；
 * - 保存固定写出格式 23 的规范文本（[ProjectDocument.toFileText]：2 空格缩进 + 末尾 LF），
 *   先写 `<path>.tmp` 再改名，避免写一半损坏原文件；
 * - 文件扩展名必须是 `.pieproj`（大小写不敏感）。
 *
 * Flutter 侧桌面/移动端与 Web 的存储差异（content URI、浏览器存储）属于应用层，不在本类范围。
 */
class ProjectRepository {
    /** 新建工程并立即保存，返回内存里的文档。 */
    fun create(path: Path, kind: ProjectKind): ProjectDocument {
        val document = ProjectDocument.create(kind)
        save(path, document)
        return document
    }

    /**
     * 读取工程文件。
     *
     * @throws IOException 文件不存在或读取失败。
     * @throws ProjectFormatException JSON 非法、根节点不是对象、格式版本不在 17–23。
     */
    fun open(path: Path): ProjectDocument = ProjectDocument.fromJson(Files.readString(path, Charsets.UTF_8))

    /** 保存工程文件（覆盖写；先写临时文件再改名）。 */
    fun save(path: Path, document: ProjectDocument) {
        requireProjectExtension(path)
        val parent = path.toAbsolutePath().parent
        if (parent != null) Files.createDirectories(parent)
        val temporary = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.writeString(temporary, document.toFileText(), Charsets.UTF_8)
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        } catch (error: IOException) {
            // 与 Dart 侧一致：某些平台上覆盖打开中的文件会失败，删掉目标后再改名。
            Files.deleteIfExists(path)
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** 工程文件是否还在（最近项目列表据此过滤已删除的项目）。 */
    fun exists(path: Path): Boolean = Files.isRegularFile(path)

    /** 校验扩展名（保存前调用；Dart 文案逐字一致）。 */
    fun requireProjectExtension(path: Path) {
        if (!path.fileName.toString().lowercase().endsWith(".pieproj")) {
            throw ProjectFormatException("项目文件必须使用 .pieproj 扩展名")
        }
    }
}
