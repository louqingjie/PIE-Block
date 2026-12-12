package asia.pieblock.core.model

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 模板加载：默认从仓库 `assets/templates` 读取，也可注入 baseDir / loader 便于测试。 */
class ProjectTemplatesTest {
    @Test
    fun assetPathsMatchFlutter() {
        assertEquals("assets/templates/infantry.pieproj", ProjectTemplates.assetPath(ProjectKind.Infantry))
        assertEquals("assets/templates/engineer.pieproj", ProjectTemplates.assetPath(ProjectKind.Engineer))
        assertEquals("assets/templates/debug.pieproj", ProjectTemplates.assetPath(ProjectKind.Debug))
        assertEquals("assets/templates/music.pieproj", ProjectTemplates.assetPath(ProjectKind.Music))
    }

    @Test
    fun defaultBaseDirLocatesRepositoryRoot() {
        val root = ProjectTemplates.defaultRepoRoot()
        assertTrue(ProjectTemplates.isRepoRoot(root), "默认仓库根应包含 packages/pieblock_core 与 assets/templates：$root")
        assertTrue(Files.isRegularFile(root.resolve("assets/templates/infantry.pieproj")))
    }

    @Test
    fun loadsAllFourTemplatesFromRepository() {
        val templates = ProjectTemplates()
        val docs = ProjectKind.entries.associateWith { templates.load(it) }
        assertEquals(ProjectKind.entries.toSet(), docs.keys)
        for ((kind, document) in docs) {
            assertEquals(kind, document.kind, "$kind: 模板类型")
            assertEquals(CURRENT_FORMAT_VERSION, document.sourceFormatVersion, "$kind: 模板应为当前格式")
            assertEquals(kind, document.config.kind, "$kind: config 类型")
            assertEquals(document.toJson(), ProjectDocument.fromJson(document.toFileText()).toJson())
        }
        // 模板带真实内容：步兵模板有云台舵机、音乐模板有音符。
        assertEquals(1, docs.getValue(ProjectKind.Infantry).infantryConfig!!.yawActuators.size)
        assertTrue(docs.getValue(ProjectKind.Music).musicConfig!!.notes.isNotEmpty())
        assertTrue(docs.getValue(ProjectKind.Engineer).engineerConfig!!.modes.isNotEmpty())
    }

    @Test
    fun templateConfigCanBeUsedForNewProject() {
        val templates = ProjectTemplates()
        for (kind in ProjectKind.entries) {
            val config = templates.config(kind)
            assertEquals(kind, config.kind)
            val document = ProjectTemplates.defaultDocument(kind, "2026-01-01T00:00:00.000Z").copyWith(config = config)
            assertEquals(kind, document.config.kind)
            // 新建工程 + 模板配置可写出并读回。
            assertEquals(document.toJson(), ProjectDocument.fromJson(document.toFileText()).toJson())
        }
    }

    @Test
    fun defaultDocumentAndConfigMatchCreate() {
        val fixed = "2026-01-01T00:00:00.000Z"
        for (kind in ProjectKind.entries) {
            val document = ProjectTemplates.defaultDocument(kind, fixed)
            assertEquals(
                JsonWriter.write(normalizeRuntimeIds(ProjectDocument.create(kind, fixed).toJsonValue())),
                JsonWriter.write(normalizeRuntimeIds(document.toJsonValue())),
                "$kind: 默认文档应等价于 ProjectDocument.create",
            )
            assertEquals(kind, ProjectTemplates.defaultConfig(kind).kind)
        }
    }

    @Test
    fun loaderIsInjectableForTests() {
        val templateText = Files.readString(
            ProjectTemplates.defaultRepoRoot().resolve("assets/templates/infantry.pieproj"),
            Charsets.UTF_8,
        )
        var requested: String? = null
        val templates = ProjectTemplates(
            baseDir = Path.of("/不存在的目录"),
            loader = { path ->
                requested = path
                templateText
            },
        )
        val document = templates.load(ProjectKind.Infantry)
        assertEquals("assets/templates/infantry.pieproj", requested)
        assertEquals(ProjectKind.Infantry, document.kind)
    }

    @Test
    fun baseDirIsInjectable() {
        val repoRoot = ProjectTemplates.defaultRepoRoot()
        val synthesized = ProjectTemplates(baseDir = repoRoot).load(ProjectKind.Debug)
        assertEquals(ProjectTemplates().load(ProjectKind.Debug).toJson(), synthesized.toJson(), "注入仓库根应与默认定位一致")

        // 注入一个只有模板文件的临时“仓库”。
        val temporary = Files.createTempDirectory("pieblock-templates-")
        try {
            val target = temporary.resolve("assets/templates/infantry.pieproj")
            Files.createDirectories(target.parent)
            Files.copy(repoRoot.resolve("assets/templates/infantry.pieproj"), target)
            val document = ProjectTemplates(baseDir = temporary).load(ProjectKind.Infantry)
            assertEquals(ProjectKind.Infantry, document.kind)
            assertEquals(ProjectTemplates().load(ProjectKind.Infantry).toJson(), document.toJson())
        } finally {
            Files.walk(temporary).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    @Test
    fun rejectsTemplateWithWrongKind() {
        val musicTemplate = Files.readString(
            ProjectTemplates.defaultRepoRoot().resolve("assets/templates/music.pieproj"),
            Charsets.UTF_8,
        )
        val templates = ProjectTemplates(loader = { musicTemplate })
        val error = assertFailsWith<IllegalStateException> { templates.load(ProjectKind.Debug) }
        assertEquals("模板类型与所选项目类型不一致", error.message)
    }

    @Test
    fun rejectsTemplateThatIsNotAJsonObject() {
        val templates = ProjectTemplates(loader = { "[]" })
        assertEquals(
            "模板文件不是有效的 JSON 对象",
            assertFailsWith<ProjectFormatException> { templates.load(ProjectKind.Infantry) }.message,
        )
    }

    @Test
    fun rejectsMalformedTemplateJson() {
        val templates = ProjectTemplates(loader = { "{" })
        val error = assertFailsWith<ProjectFormatException> { templates.load(ProjectKind.Infantry) }
        assertTrue(error.message!!.startsWith("模板文件不是有效的 JSON"), error.message)
    }

    @Test
    fun propagatesVersionErrorsFromTemplate() {
        val templates = ProjectTemplates(loader = { """{"format_version": 24, "project_kind": "debug"}""" })
        val error = assertFailsWith<ProjectFormatException> { templates.load(ProjectKind.Debug) }
        assertEquals(
            "工程由更新版本的 PIE-Block 创建（格式 24），请升级后再打开（本版本支持 17–23）",
            error.message,
        )
    }

    @Test
    fun missingTemplateFileReportsIoError() {
        val templates = ProjectTemplates(baseDir = Path.of("/definitely/not/a/repo"), loader = null)
        assertFailsWith<java.nio.file.NoSuchFileException> { templates.load(ProjectKind.Infantry) }
    }
}
