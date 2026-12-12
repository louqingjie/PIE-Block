package asia.pieblock.app.platform

import java.nio.file.Files
import java.nio.file.Path

/**
 * 应用自己的文件位置约定：设置/最近工程落系统应用数据目录，工程文件默认放桌面。
 *
 * 对齐 Flutter 端 `platform/paths.dart` 与 `settings_store_native.dart` 的语义：
 * 设置文件是 `settings.json`，读失败一律回退默认值（设置不值得打断用户操作）；
 * 文件对话框仍然是保存位置的唯一事实来源，这里只给对话框和新建工程一个初始目录。
 *
 * 所有方法都接受 `env` / `osName` 注入，便于纯逻辑单元测试（测试不依赖宿主 OS）。
 */
object AppPaths {
    /** 应用目录名（与 Gradle `packageName`、窗口标题保持一致的展示名）。 */
    const val APP_DIRECTORY_NAME: String = "PieBlock"

    /** 设置文件名（与 Flutter 端 `settings_store_native.dart` 一致）。 */
    const val SETTINGS_FILE_NAME: String = "settings.json"

    /**
     * 系统应用数据目录。
     *
     * - Linux：`$XDG_DATA_HOME/pieblock`（缺省 `~/.local/share/pieblock`）；
     * - macOS：`~/Library/Application Support/PieBlock`；
     * - Windows：`%APPDATA%\PieBlock`（缺省 `~/AppData/Roaming/PieBlock`）。
     */
    fun appDataDirectory(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: Map<String, String> = System.getenv(),
        home: Path = homeDirectory(env),
    ): Path {
        val os = osName.lowercase()
        return when {
            os.contains("win") -> {
                val roaming = env["APPDATA"].orEmpty().takeIf { it.isNotBlank() }
                (roaming?.let(Path::of) ?: home.resolve("AppData/Roaming"))
                    .resolve(APP_DIRECTORY_NAME)
            }

            os.contains("mac") || os.contains("darwin") ->
                home.resolve("Library/Application Support").resolve(APP_DIRECTORY_NAME)

            else -> {
                val dataHome = env["XDG_DATA_HOME"].orEmpty().takeIf { it.isNotBlank() }
                (dataHome?.let(Path::of) ?: home.resolve(".local/share"))
                    .resolve(APP_DIRECTORY_NAME.lowercase())
            }
        }.toAbsolutePath().normalize()
    }

    /** 设置文件路径：`<应用数据目录>/settings.json`。 */
    fun settingsFile(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: Map<String, String> = System.getenv(),
        home: Path = homeDirectory(env),
    ): Path = appDataDirectory(osName, env, home).resolve(SETTINGS_FILE_NAME)

    /** 用户主目录；优先环境变量，便于测试注入。 */
    fun homeDirectory(env: Map<String, String> = System.getenv()): Path {
        val raw = env["HOME"].orEmpty().takeIf { it.isNotBlank() }
            ?: env["USERPROFILE"].orEmpty().takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home").orEmpty()
        return Path.of(raw.ifBlank { "." }).toAbsolutePath().normalize()
    }

    /**
     * 新建工程对话框的初始目录：优先「桌面」目录，不存在时退回主目录。
     * 对应 Flutter `defaultDesktopDirectory()`；所有平台都返回非空路径，
     * 因为桌面端文件对话框需要一个可写的初始位置。
     */
    fun defaultProjectDirectory(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: Map<String, String> = System.getenv(),
        home: Path = homeDirectory(env),
    ): Path {
        // Windows 用户的实际桌面可能在 OneDrive 里，但 `~/Desktop` 仍是最稳定的猜测；
        // 对话框里用户可以随意改。
        val desktop = home.resolve("Desktop")
        if (Files.isDirectory(desktop)) return desktop.toAbsolutePath().normalize()
        return home.toAbsolutePath().normalize()
    }

    /** 确保目录存在；失败抛出 [java.io.IOException]（调用方决定是否提示）。 */
    fun ensureDirectory(directory: Path): Path {
        Files.createDirectories(directory)
        return directory
    }
}
