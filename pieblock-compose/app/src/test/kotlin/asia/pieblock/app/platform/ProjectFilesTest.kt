package asia.pieblock.app.platform

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 工程文件命名/路径纯逻辑测试（对齐 Flutter `home_screen.dart` 的同名辅助函数）。 */
class ProjectFilesTest {
    @Test
    fun `extension is appended only when missing`() {
        assertEquals(Path.of("/tmp/a.pieproj"), ProjectFiles.normalizeExtension(Path.of("/tmp/a")))
        assertEquals(Path.of("/tmp/a.pieproj"), ProjectFiles.normalizeExtension(Path.of("/tmp/a.pieproj")))
        // 已有扩展名时保留用户输入的大小写（保存前 ProjectRepository 会做大小写不敏感校验）。
        assertEquals(
            Path.of("/tmp/a.PIEPROJ"),
            ProjectFiles.normalizeExtension(Path.of("/tmp/a.PIEPROJ")),
        )
    }

    @Test
    fun `file name helper appends suffix case insensitively`() {
        assertEquals("我的机器人.pieproj", ProjectFiles.fileNameFor("我的机器人"))
        assertEquals("a.pieproj", ProjectFiles.fileNameFor("a.pieproj"))
        assertEquals("a.PIEPROJ", ProjectFiles.fileNameFor("a.PIEPROJ"))
        assertEquals("a.pieproj", ProjectFiles.fileNameFor("  a  "))
    }

    @Test
    fun `display name strips suffix and falls back to placeholder`() {
        assertEquals("步兵工程", ProjectFiles.displayName(Path.of("/tmp/步兵工程.pieproj")))
        assertEquals(ProjectFiles.UNNAMED_DISPLAY_NAME, ProjectFiles.displayName(null))
        assertEquals(ProjectFiles.UNNAMED_DISPLAY_NAME, ProjectFiles.displayName(Path.of("/tmp/.pieproj")))
        assertEquals("noext", ProjectFiles.displayName(Path.of("/tmp/noext")))
    }

    @Test
    fun `project name from path text supports both separators`() {
        assertEquals("a", ProjectFiles.projectNameFromPathText("/tmp/a.pieproj"))
        assertEquals("a", ProjectFiles.projectNameFromPathText("C:\\tmp\\a.pieproj"))
        assertEquals("a", ProjectFiles.projectNameFromPathText("a.pieproj"))
        assertNull(ProjectFiles.projectNameFromPathText("   "))
        assertNull(ProjectFiles.projectNameFromPathText("/tmp/"))
    }

    @Test
    fun `replace file name keeps directory part`() {
        assertEquals(
            "/tmp/新名字.pieproj",
            ProjectFiles.replaceFileName("/tmp/old.pieproj", "新名字"),
        )
        assertEquals(
            "C:\\tmp\\新名字.pieproj",
            ProjectFiles.replaceFileName("C:\\tmp\\old.pieproj", "新名字"),
        )
        // 只填了目录：保留目录，不发明文件名。
        assertEquals("/tmp/", ProjectFiles.replaceFileName("/tmp/old.pieproj", "  "))
        // 路径为空时不改动输入框。
        assertNull(ProjectFiles.replaceFileName("   ", "abc"))
    }

    @Test
    fun `suggested path joins directory and normalized file name`() {
        assertEquals(
            Path.of("/tmp/未命名工程.pieproj"),
            ProjectFiles.suggestedPath(Path.of("/tmp"), "未命名工程"),
        )
        assertEquals(
            Path.of("a.pieproj"),
            ProjectFiles.suggestedPath(null, "a"),
        )
    }

    @Test
    fun `extension check is used before writing`() {
        assertTrue(ProjectFiles.hasProjectExtension(Path.of("a.pieproj")))
        assertTrue(ProjectFiles.hasProjectExtension(Path.of("a.PIEPROJ")))
        assertFalse(ProjectFiles.hasProjectExtension(Path.of("a.json")))
        assertFalse(ProjectFiles.hasProjectExtension(Path.of("/tmp/dir")))
    }
}
