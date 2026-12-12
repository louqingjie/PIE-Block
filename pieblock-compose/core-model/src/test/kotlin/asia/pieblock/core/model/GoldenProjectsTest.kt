package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * core-model 行为基准对拍：`src/test/resources/golden/projects.json` 由
 * `pieblock-compose/tools/golden/bin/export_projects.dart`（Dart，开发期工具）生成，
 * 期望侧是 Flutter 实现的读取 / 17→23 迁移 / 写出结果。
 *
 * 契约（见导出脚本头注释）：
 * ```
 * val document = ProjectDocument.fromJson(case.sourceJson)
 * assertEquals(case.sourceFormatVersion, document.sourceFormatVersion)
 * assertEquals(case.migratedFormat23Json, document.toJson())  // 2 空格缩进、无末尾换行
 * ```
 */
class GoldenProjectsTest {
    private data class Case(
        val name: String,
        val kind: ProjectKind,
        val source: String?,
        val sourceFormatVersion: Int,
        val sourceJson: String,
        val migratedFormat23Json: String,
    )

    private val cases: List<Case> by lazy {
        val root = loadGolden()
        root.arrayOrEmpty("cases").objects().map { case ->
            Case(
                name = case["name"].asStringOrNull()!!,
                kind = ProjectKind.fromWireOr(case["kind"].asStringOrNull()),
                source = case["source"].asStringOrNull(),
                sourceFormatVersion = case["sourceFormatVersion"].asIntOrNull()!!,
                sourceJson = case["sourceJson"].asStringOrNull()!!,
                migratedFormat23Json = case["migratedFormat23Json"].asStringOrNull()!!,
            )
        }
    }

    @Test
    fun goldenFileCoversFixturesTemplatesAndDefaults() {
        assertEquals(17, cases.size, "9 份 fixture + 4 份模板 + 4 类默认文档")
        assertEquals(
            listOf(
                "format17_engineer_fixture",
                "format17_infantry_fixture",
                "format18_debug_fixture",
                "format18_engineer_fixture",
                "format19_engineer_fixture",
                "format20_engineer_fixture",
                "format21_engineer_fixture",
                "format22_engineer_fixture",
                "format22_infantry_fixture",
                "debug_template",
                "engineer_template",
                "infantry_template",
                "music_template",
                "infantry_default",
                "engineer_default",
                "debug_default",
                "music_default",
            ),
            cases.map { it.name },
        )
        assertEquals(13, cases.count { it.source != null }, "9 份 fixture + 4 份模板有源文件")
    }

    /** 全部 17 例：读取 + 迁移 + 写出与 Dart 逐字节一致。 */
    @Test
    fun everyCaseMigratesAndSerializesByteForByte() {
        for (case in cases) {
            val document = ProjectDocument.fromJson(case.sourceJson)
            assertEquals(case.kind, document.kind, "${case.name}: kind")
            assertEquals(
                case.sourceFormatVersion,
                document.sourceFormatVersion,
                "${case.name}: sourceFormatVersion",
            )
            assertEquals(
                case.migratedFormat23Json,
                document.toJson(),
                "${case.name}: 迁移后写出的格式 23 JSON 与 Dart 不一致",
            )
            // 读入后直接再读一遍写出文本，语义应保持不变（幂等）。
            val again = ProjectDocument.fromJson(document.toJson())
            assertEquals(
                case.migratedFormat23Json,
                again.toJson(),
                "${case.name}: 写回后再读取不应改变输出",
            )
            assertEquals(CURRENT_FORMAT_VERSION, again.sourceFormatVersion, "${case.name}: 重读后为当前格式")
        }
    }

    /** 每一例的迁移结果都是格式 23 文档（旧格式不会被原样写回）。 */
    @Test
    fun migratedJsonIsCurrentFormat() {
        for (case in cases) {
            val document = ProjectDocument.fromJson(case.sourceJson)
            assertEquals(CURRENT_FORMAT_VERSION, document.toJsonValue()["format_version"].asIntOrNull())
        }
        // fixture 的来源版本确实是 17–22（旧档必须被自动升级）。
        val fixtureVersions = cases.filter { it.source?.contains("/fixtures/") == true }.map { it.sourceFormatVersion }
        assertEquals(9, fixtureVersions.size)
        assertTrue(fixtureVersions.all { it in 17..22 }, "fixtures 应为旧格式：$fixtureVersions")
        assertEquals(listOf(23, 23, 23, 23), cases.filter { it.source?.contains("assets/templates") == true }.map { it.sourceFormatVersion })
    }

    /** 四类模板 round-trip：读入模板后按格式 23 写出的文本应稳定。 */
    @Test
    fun templateCasesRoundTrip() {
        for (name in listOf("infantry_template", "engineer_template", "debug_template", "music_template")) {
            val case = cases.single { it.name == name }
            val document = ProjectDocument.fromJson(case.sourceJson)
            assertEquals(case.kind, document.kind, name)
            assertEquals(case.migratedFormat23Json, document.toJson(), "$name: 模板写出应逐字节一致")
            assertEquals(
                case.migratedFormat23Json,
                ProjectDocument.fromJson(document.toFileText()).toJson(),
                "$name: 带末尾换行的保存文本应可重新读入",
            )
        }
    }

    /**
     * 四类默认文档：`ProjectDocument.create(kind)` 的默认值应与 Dart 一致。
     *
     * golden 的默认文档把时间戳钉在 2026-01-01；工程项目的默认模式 id 是
     * `DateTime.now().microsecondsSinceEpoch`（每次生成 golden 会变），因此比较时
     * 把「纯数字 id」归一化后再比，其余字段要求完全一致。
     */
    @Test
    fun defaultDocumentsMatchDartDefaults() {
        val fixedTimestamp = "2026-01-01T00:00:00.000Z"
        for (kind in ProjectKind.entries) {
            val case = cases.single { it.name == "${kind.wireName}_default" }
            val created = ProjectDocument.create(kind, fixedTimestamp)
            assertEquals(kind, created.kind, "${case.name}: kind")
            assertEquals(fixedTimestamp, created.toJsonValue()["created_at"].asStringOrNull())
            assertEquals(fixedTimestamp, created.toJsonValue()["updated_at"].asStringOrNull())
            // golden 把运行时生成 id 归一化成 fixed-id-N，这里同口径归一化后逐字节比较。
            assertEquals(
                case.migratedFormat23Json,
                JsonWriter.write(normalizeRuntimeIds(created.toJsonValue())),
                "${case.name}: 默认文档字段与 Dart 默认值不一致",
            )
            // 读入 golden 的规范保存文本后再写回：应与 golden 完全一致。
            assertEquals(
                case.migratedFormat23Json,
                ProjectDocument.fromJson(case.sourceJson).toJson(),
                "${case.name}: golden 默认文档可读入并写回",
            )
            if (kind != ProjectKind.Engineer) {
                assertEquals(case.sourceJson, created.toFileText(), "${case.name}: 规范保存文本（含末尾换行）")
            }
        }
    }

    /** 模板文件真实路径读取：`ProjectTemplates` 默认定位仓库根后读出的内容与 golden 一致。 */
    @Test
    fun projectTemplatesReadRepositoryAssets() {
        val templates = ProjectTemplates()
        for (kind in ProjectKind.entries) {
            val case = cases.single { it.name == "${kind.wireName}_template" }
            val document = templates.load(kind)
            assertEquals(kind, document.kind, "${case.name}: kind")
            assertEquals(CURRENT_FORMAT_VERSION, document.sourceFormatVersion, "${case.name}: 模板为当前格式")
            assertEquals(case.migratedFormat23Json, document.toJson(), "${case.name}: 模板写出应逐字节一致")
        }
    }

    /** 读取真实 fixture 文件并迁移：输出与 golden 一致（同时验证仓库内样本未被改动）。 */
    @Test
    fun repositoryFixturesMigrateLikeGolden() {
        val repoRoot = ProjectTemplates.defaultRepoRoot()
        val fixturesDir = repoRoot.resolve("packages/pieblock_core/test/fixtures")
        assertTrue(java.nio.file.Files.isDirectory(fixturesDir), "找不到 fixtures 目录：$fixturesDir")
        val fixtureFiles = java.nio.file.Files.list(fixturesDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".pieproj") }
                .sorted()
                .toList()
        }
        assertEquals(9, fixtureFiles.size, "fixtures 数量应为 9")
        for (file in fixtureFiles) {
            val name = file.fileName.toString().removeSuffix(".pieproj") + "_fixture"
            val case = cases.single { it.name == name }
            val text = java.nio.file.Files.readString(file, Charsets.UTF_8)
            assertEquals(case.sourceJson, text, "$name: golden 的源文本应与仓库文件一致")
            val document = ProjectDocument.fromJson(text)
            assertEquals(case.sourceFormatVersion, document.sourceFormatVersion, "${name}: 源格式")
            assertEquals(case.migratedFormat23Json, document.toJson(), "${name}: 迁移输出")
        }
    }

    /** 工程项目的默认模式 id 是每次创建时生成的纯数字串。 */
    @Test
    fun engineerDefaultModeIdIsGeneratedNumericId() {
        val engineer = ProjectDocument.create(ProjectKind.Engineer, "2026-01-01T00:00:00.000Z")
        val mode = engineer.engineerConfig!!.modes.single()
        assertTrue(mode.id.isNotEmpty(), "默认模式 id 不应为空")
        assertTrue(mode.id.all { it in '0'..'9' }, "默认模式 id 应为微秒时间戳数字串：${mode.id}")
        assertNotEquals("template-mode-1", mode.id)
    }

    private fun loadGolden(): JsonObject {
        val stream = javaClass.getResourceAsStream("/golden/projects.json")
            ?: error("缺少测试资源 golden/projects.json（由 pieblock-compose/tools/golden 生成）")
        return stream.use { JsonParser.parseObject(it.readBytes().toString(Charsets.UTF_8)) }
    }
}

private val RUNTIME_ID_PATTERN = Regex("""^\d{10,}$""")

/**
 * 把对象树里「运行时生成的纯数字 id」归一化成 `fixed-id-N`。
 *
 * 与 `pieblock-compose/tools/golden/bin/golden_common.dart` 的
 * `normalizeRuntimeIds` 同口径（Dart 用 `DateTime.now().microsecondsSinceEpoch`
 * 生成默认 id，每次生成 golden 都会变）；具名 id（如 `template-mode-1`）原样保留。
 */
internal fun normalizeRuntimeIds(value: JsonValue): JsonValue {
    var serial = 0
    fun walk(item: JsonValue): JsonValue = when (item) {
        is JsonArray -> JsonArray(item.items.map { walk(it) })
        is JsonObject -> jsonObject {
            for ((key, child) in item.entries()) {
                if (key == "id" && child is JsonString && RUNTIME_ID_PATTERN.matches(child.value)) {
                    put(key, JsonString("fixed-id-${++serial}"))
                } else {
                    put(key, walk(child))
                }
            }
        }
        else -> item
    }
    return walk(value)
}
