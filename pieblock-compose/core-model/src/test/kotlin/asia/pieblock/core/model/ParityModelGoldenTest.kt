package asia.pieblock.core.model

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 与 Rust/TUI 共用的 model golden 交叉验证：`tui/parity/golden/model` 下的 json 快照
 * 是 Dart 侧导出的包装快照（`{source, kind, sourceFormatVersion, document}`），
 * 由 Rust 侧逐字节对拍过。这里对 Kotlin 实现做同样的检查：
 *
 * 1. 读仓库内源文件 → `fromJson` → `toJson()` 与 golden 的 `document` 一致；
 * 2. `goldenWrapper(...)` 序列化 + 末尾换行后与 golden 文件逐字节一致。
 */
class ParityModelGoldenTest {
    @Test
    fun modelGoldensMatchByteForByte() {
        val repoRoot = ProjectTemplates.defaultRepoRoot()
        val goldenDir = repoRoot.resolve("tui/parity/golden/model")
        assertTrue(Files.isDirectory(goldenDir), "缺少 Rust/TUI model golden：$goldenDir")
        val files = Files.list(goldenDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".json") }.sorted().toList()
        }
        assertEquals(13, files.size, "应为 9 份 fixture + 4 份模板 golden")

        for (file in files) {
            val expectedText = Files.readString(file, Charsets.UTF_8)
            val wrapper = JsonParser.parseObject(expectedText)
            val source = wrapper["source"].asStringOrNull()!!
            val raw = Files.readString(repoRoot.resolve(source), Charsets.UTF_8)
            val document = ProjectDocument.fromJson(raw)
            assertEquals(wrapper["kind"].asStringOrNull(), document.kind.wireName, "$source: kind")
            assertEquals(
                wrapper["sourceFormatVersion"].asIntOrNull(),
                document.sourceFormatVersion,
                "$source: source format version",
            )
            assertEquals(
                wrapper["document"].asObjectOrNull(),
                document.toJsonValue(),
                "$source: 文档语义应与 Dart golden 一致",
            )
            assertEquals(
                expectedText,
                JsonWriter.write(goldenWrapper(source, document)) + "\n",
                "${file.fileName}: golden 包装文本应逐字节一致",
            )
            assertEquals(
                wrapper["document"].asObjectOrNull(),
                JsonParser.parseObject(document.toJson()),
                "$source: 写出文本再解析应等于文档语义",
            )
        }
    }

    @Test
    fun goldenDocumentsAreCurrentFormatAndReadable() {
        val repoRoot = ProjectTemplates.defaultRepoRoot()
        val goldenDir = repoRoot.resolve("tui/parity/golden/model")
        val files = Files.list(goldenDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".json") }.sorted().toList()
        }
        for (file in files) {
            val wrapper = JsonParser.parseObject(Files.readString(file, Charsets.UTF_8))
            val payload = wrapper["document"].asObjectOrNull()!!
            assertEquals(CURRENT_FORMAT_VERSION, payload.intOrNull("format_version"), "${file.fileName}: 格式版本")
            val document = ProjectDocument.fromJson(payload)
            assertEquals(CURRENT_FORMAT_VERSION, document.sourceFormatVersion, "${file.fileName}: 读回当前格式")
            assertEquals(payload, document.toJsonValue(), "${file.fileName}: 读回后语义不变")
        }
    }
}
