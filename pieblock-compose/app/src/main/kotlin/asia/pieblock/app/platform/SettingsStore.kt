package asia.pieblock.app.platform

import asia.pieblock.core.model.JsonWriter
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * `settings.json` 的读写：应用是设置文件的唯一写者，写盘走「临时文件 + 原子改名」，
 * 避免崩溃/断电时留下半截 JSON（与 `ProjectRepository.save` 同一套策略）。
 *
 * 读失败返回 `null`、写失败返回 `false`：设置里只有主题、最近工程这类东西，
 * 不值得为了它们打断用户操作（对齐 Flutter `settings_store` 的「尽力而为」）。
 *
 * [file] 可注入，测试用临时目录；默认 `<应用数据目录>/settings.json`。
 */
class SettingsStore(
    val file: Path = AppPaths.settingsFile(),
) {
    /** 设置文件所在目录。 */
    val directory: Path get() = file.toAbsolutePath().parent ?: file.toAbsolutePath()

    /** 读取设置；文件不存在或内容损坏时返回 `null`。 */
    fun read(): AppSettings? = try {
        if (!Files.isRegularFile(file)) {
            null
        } else {
            AppSettings.fromText(Files.readString(file, Charsets.UTF_8))
        }
    } catch (_: Exception) {
        null
    }

    /** 写入设置；成功返回 `true`，任何 IO 失败静默返回 `false`。 */
    fun write(settings: AppSettings): Boolean = try {
        writeText(JsonWriter.write(settings.toJson()) + "\n")
        true
    } catch (_: Exception) {
        false
    }

    /** 原子写文本：先写同目录临时文件，再改名覆盖。 */
    @Throws(IOException::class)
    fun writeText(text: String) {
        val parent = file.toAbsolutePath().parent
        if (parent != null) Files.createDirectories(parent)
        val temporary = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.writeString(temporary, text, Charsets.UTF_8)
        try {
            Files.move(
                temporary,
                file,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
