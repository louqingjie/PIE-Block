package asia.pieblock.core.model

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 工程文件仓库：保存规范文本、读回迁移、扩展名校验。 */
class ProjectRepositoryTest {
    private fun <T> withTempDir(block: (java.nio.file.Path) -> T): T {
        val temporary = Files.createTempDirectory("pieblock-repo-")
        try {
            return block(temporary)
        } finally {
            Files.walk(temporary).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    @Test
    fun createWritesCanonicalFileText() = withTempDir { dir ->
        val repository = ProjectRepository()
        val path = dir.resolve("步兵项目.pieproj")
        val document = repository.create(path, ProjectKind.Infantry)
        assertTrue(repository.exists(path))
        val text = Files.readString(path, Charsets.UTF_8)
        assertEquals(document.toFileText(), text, "保存文本应与 toFileText 一致")
        assertTrue(text.endsWith("}\n"))
        assertTrue('\r' !in text, "文件使用 LF 换行")
        assertFalse(text.contains("\"name\""), "格式 23 不写项目名")
        assertEquals(document.toJson(), repository.open(path).toJson())
        assertEquals(ProjectKind.Infantry, repository.open(path).kind)
    }

    @Test
    fun saveRoundTripsTemplatesAndMigratesOldFixtures() = withTempDir { dir ->
        val repository = ProjectRepository()
        val templates = ProjectTemplates()
        for (kind in ProjectKind.entries) {
            val path = dir.resolve("${kind.wireName}.pieproj")
            repository.save(path, templates.load(kind))
            val document = repository.open(path)
            assertEquals(CURRENT_FORMAT_VERSION, document.sourceFormatVersion)
            assertEquals(templates.load(kind).toJson(), document.toJson(), "$kind: 模板保存后应一致")
        }

        val repoRoot = ProjectTemplates.defaultRepoRoot()
        val fixture = repoRoot.resolve("packages/pieblock_core/test/fixtures/format18_debug.pieproj")
        val path = dir.resolve("debug-old.pieproj")
        Files.copy(fixture, path)
        val migrated = repository.open(path)
        assertEquals(18, migrated.sourceFormatVersion)
        repository.save(path, migrated)
        assertEquals(CURRENT_FORMAT_VERSION, repository.open(path).sourceFormatVersion, "旧档保存后升级到 23")
    }

    @Test
    fun rejectsWrongExtensionWithDartMessage() = withTempDir { dir ->
        val repository = ProjectRepository()
        val error = assertFailsWith<ProjectFormatException> {
            repository.save(dir.resolve("project.json"), ProjectDocument.create(ProjectKind.Debug))
        }
        assertEquals("项目文件必须使用 .pieproj 扩展名", error.message)
    }

    @Test
    fun openRejectsInvalidJsonAndNonObject() = withTempDir { dir ->
        val repository = ProjectRepository()
        val invalid = dir.resolve("invalid.pieproj")
        Files.writeString(invalid, "{")
        assertFailsWith<ProjectFormatException> { repository.open(invalid) }
        val array = dir.resolve("array.pieproj")
        Files.writeString(array, "[]")
        assertEquals(
            "项目文件不是有效的 JSON 对象",
            assertFailsWith<ProjectFormatException> { repository.open(array) }.message,
        )
        val old = dir.resolve("old.pieproj")
        Files.writeString(old, """{"format_version": 16}""")
        assertEquals(
            "工程格式版本 16 过旧，请使用 PIE-Block 1.7 或更新版本打开（本版本支持 17–23）",
            assertFailsWith<ProjectFormatException> { repository.open(old) }.message,
        )
    }

    @Test
    fun missingFileThrowsIoException() = withTempDir { dir ->
        val repository = ProjectRepository()
        assertFailsWith<java.nio.file.NoSuchFileException> {
            repository.open(dir.resolve("missing.pieproj"))
        }
        assertFalse(repository.exists(dir.resolve("missing.pieproj")))
    }

    @Test
    fun saveCreatesParentDirectories() = withTempDir { dir ->
        val repository = ProjectRepository()
        val path = dir.resolve("a/b/c/工程.pieproj")
        repository.save(path, ProjectDocument.create(ProjectKind.Music, "2026-01-01T00:00:00.000Z"))
        assertTrue(Files.isRegularFile(path))
    }

    @Test
    fun upperCaseExtensionIsAccepted() = withTempDir { dir ->
        val repository = ProjectRepository()
        val path = dir.resolve("PROJECT.PIEPROJ")
        repository.save(path, ProjectDocument.create(ProjectKind.Debug, "2026-01-01T00:00:00.000Z"))
        assertTrue(repository.exists(path))
    }

    @Test
    fun noTemporaryFileLeftBehind() = withTempDir { dir ->
        val repository = ProjectRepository()
        val path = dir.resolve("clean.pieproj")
        repository.save(path, ProjectDocument.create(ProjectKind.Engineer, "2026-01-01T00:00:00.000Z"))
        assertFalse(Files.exists(path.resolveSibling("clean.pieproj.tmp")), "临时文件应已改名")
    }
}
