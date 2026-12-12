package asia.pieblock.app.platform

import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.ProjectKind
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 最近工程记录与列表的纯逻辑测试（对齐 Flutter `recent_project.dart` /
 * `controller.dart` 的 `_adopt`、`_mergeRecent` 语义）。
 */
class RecentProjectsTest {
    @Test
    fun `new format entry keeps kind and path`() {
        val entry = RecentProject.fromJson(JsonParser.parse("""{"path": "/tmp/a.pieproj", "kind": "music"}"""))
        assertEquals(RecentProject("/tmp/a.pieproj", ProjectKind.Music), entry)
    }

    @Test
    fun `legacy string entry parses without kind`() {
        val entry = RecentProject.fromJson(opedString("/tmp/a.pieproj"))
        assertEquals(RecentProject("/tmp/a.pieproj", null), entry)
    }

    @Test
    fun `blank and malformed entries are dropped`() {
        assertNull(RecentProject.fromJson(JsonParser.parse("\"\"")))
        assertNull(RecentProject.fromJson(JsonParser.parse("{\"path\": \"   \"}")))
        assertNull(RecentProject.fromJson(null))
    }

    @Test
    fun `kind is omitted when unknown`() {
        val json = RecentProject("/tmp/a.pieproj").toJson()
        assertEquals(listOf("path"), json.keys())
        assertEquals("/tmp/a.pieproj", json.get("path")?.asStringOrNullForTest())
    }

    @Test
    fun `adopt puts the new project first and caps the list`() {
        val current = (1..8).map { RecentProject("/tmp/$it.pieproj", ProjectKind.Debug) }
        val next = RecentProjects.adopt(current, Path.of("/tmp/new.pieproj"), ProjectKind.Infantry)
        assertEquals(RecentProjects.MAX_ENTRIES, next.size)
        assertEquals("/tmp/new.pieproj", next.first().path)
        assertEquals(ProjectKind.Infantry, next.first().kind)
        assertEquals(8, next.count { it.path.startsWith("/tmp/") })
        assertEquals(listOf("/tmp/1.pieproj", "/tmp/2.pieproj"), next.drop(1).take(2).map { it.path })
    }

    @Test
    fun `adopt deduplicates an existing path and refreshes its kind`() {
        val current = listOf(
            RecentProject("/a.pieproj", ProjectKind.Debug),
            RecentProject("/b.pieproj", ProjectKind.Music),
        )
        val next = RecentProjects.adopt(current, Path.of("/a.pieproj"), ProjectKind.Engineer)
        assertEquals(2, next.size)
        assertEquals("/a.pieproj", next[0].path)
        assertEquals(ProjectKind.Engineer, next[0].kind)
        assertEquals("/b.pieproj", next[1].path)
    }

    @Test
    fun `merge keeps current entries first`() {
        val merged = RecentProjects.merge(
            current = listOf(RecentProject("/current.pieproj", ProjectKind.Infantry)),
            loaded = listOf(
                RecentProject("/current.pieproj", ProjectKind.Music),
                RecentProject("/loaded.pieproj", ProjectKind.Debug),
            ),
        )
        assertEquals(listOf("/current.pieproj", "/loaded.pieproj"), merged.map { it.path })
        assertEquals(ProjectKind.Infantry, merged.first().kind)
    }

    @Test
    fun `remove keeps the list without touching other entries`() {
        val list = listOf(
            RecentProject("/a.pieproj"),
            RecentProject("/b.pieproj"),
        )
        assertEquals(listOf("/b.pieproj"), RecentProjects.remove(list, "/a.pieproj").map { it.path })
    }

    @Test
    fun `filterMissing drops files that no longer exist`() {
        val list = listOf(
            RecentProject("/a.pieproj"),
            RecentProject("/gone.pieproj"),
            RecentProject("/b.pieproj"),
        )
        val filtered = RecentProjects.filterMissing(list) { path -> path != "/gone.pieproj" }
        assertEquals(listOf("/a.pieproj", "/b.pieproj"), filtered.map { it.path })
    }

    @Test
    fun `display name strips the project extension`() {
        assertEquals("我的机器人", RecentProject("/tmp/我的机器人.pieproj").displayName)
        assertEquals(ProjectFiles.UNNAMED_DISPLAY_NAME, RecentProject("/tmp/.pieproj").displayName)
    }

    @Test
    fun `absolute path is normalized when adopting`() {
        val adopted = RecentProject.of(Path.of("/tmp/a.pieproj"), ProjectKind.Infantry)
        assertTrue(adopted.path.startsWith("/tmp"))
        assertTrue(adopted.path.endsWith("a.pieproj"))
    }

    private fun opedString(value: String) = JsonParser.parse("\"$value\"")
}

/** 测试里直接取字符串值的轻量扩展（核心 JSON 值模型没有公开 asStringOrNullForTest）。 */
private fun asia.pieblock.core.model.JsonValue.asStringOrNullForTest(): String? =
    (this as? asia.pieblock.core.model.JsonString)?.value
