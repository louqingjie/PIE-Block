package asia.pieblock.app.platform

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `settings.json` 读写（临时目录）测试：往返、缺失、损坏与原子写。 */
class SettingsStoreTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-settings-test")
    private val store = SettingsStore(tempDirectory.resolve(AppPaths.SETTINGS_FILE_NAME))

    @AfterTest
    fun cleanup() {
        tempDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `missing file reads as null`() {
        assertNull(store.read())
    }

    @Test
    fun `write then read round trips settings`() {
        val settings = AppSettings(
            theme = ThemePreference.Dark,
            motion = MotionPreference.Standard,
            recentProjects = listOf(RecentProject("/tmp/a.pieproj", asia.pieblock.core.model.ProjectKind.Music)),
        )
        assertTrue(store.write(settings))
        assertEquals(settings, store.read())
    }

    @Test
    fun `corrupt file reads as null`() {
        Files.createDirectories(tempDirectory)
        Files.writeString(store.file, "{oops")
        assertNull(store.read())
    }

    @Test
    fun `write is atomic and leaves no temp file`() {
        assertTrue(store.write(AppSettings.DEFAULT))
        val leftovers = Files.list(tempDirectory).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".tmp") }.toList()
        }
        assertTrue(leftovers.isEmpty())
        assertTrue(Files.isRegularFile(store.file))
    }

    @Test
    fun `directory property points at the settings file parent`() {
        assertEquals(tempDirectory.toAbsolutePath(), store.directory)
        assertFalse(store.file.fileName.toString().contains("settings.json.tmp"))
    }
}
