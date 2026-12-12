package asia.pieblock.core.codegen

import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.PwmGroupConfig
import asia.pieblock.core.model.RemoteConfig
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 代码生成 golden 对拍：消费 `src/test/resources/golden/codegen.json` 的全部 17 例
 * （13 例 expectedMainC + 4 例 expectedError），逐字节比对生成的 C 源码。
 *
 * 失败时把实际输出写到 `build/codegen-actual/`，并用 `diff -u` 对照
 * （golden 原文可用 `python3` 从 JSON 提取到 `/tmp/golden-<name>.c`）。
 */
class CodeGeneratorGoldenTest {
    // ------------------------------------------------------------------ 工具

    private val actualDir = File("build/codegen-actual").apply { mkdirs() }

    private fun goldenCases(): List<JsonObject> {
        val resource = javaClass.getResourceAsStream("/golden/codegen.json")
        assertNotNull(resource, "缺少测试资源 golden/codegen.json")
        val text = resource.use { it.readBytes().toString(Charsets.UTF_8) }
        val root = JsonParser.parseObject(text)
        return (root["cases"] as JsonArray).items.map { it as JsonObject }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonString)?.value

    /** 首个不同字节的位置（0 起），完全相同返回 -1。 */
    private fun firstDifference(expected: String, actual: String): Int {
        val limit = minOf(expected.length, actual.length)
        for (index in 0 until limit) {
            if (expected[index] != actual[index]) return index
        }
        return if (expected.length == actual.length) -1 else limit
    }

    private fun lineAndColumn(text: String, index: Int): Pair<Int, Int> {
        var line = 1
        var column = 1
        for (i in 0 until minOf(index, text.length)) {
            if (text[i] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
        }
        return line to column
    }

    private fun snippet(text: String, index: Int): String =
        text.substring(index.coerceAtLeast(0), minOf(text.length, index + 40))
            .replace("\n", "\\n")

    private fun assertByteEqual(name: String, expected: String, actual: String) {
        val diff = firstDifference(expected, actual)
        if (diff < 0) return
        File(actualDir, "$name.actual.c").writeText(actual, Charsets.UTF_8)
        File(actualDir, "$name.expected.c").writeText(expected, Charsets.UTF_8)
        val (line, column) = lineAndColumn(expected, diff)
        throw AssertionError(
            "用例 $name 生成结果与 Dart golden 不一致：\n" +
                "  首个差异：第 $line 行第 $column 列（字符下标 $diff）\n" +
                "  期望：${snippet(expected, diff)}\n" +
                "  实际：${snippet(actual, diff)}\n" +
                "  长度：期望 ${expected.length}，实际 ${actual.length}\n" +
                "  实际输出已写到 build/codegen-actual/$name.actual.c",
        )
    }

    // ------------------------------------------------------------------ golden 17 例

    @Test
    fun allGoldenCasesMatchDartByteForByte() {
        var compared = 0
        var errors = 0
        for (case in goldenCases()) {
            val name = case.string("name")!!
            val document = ProjectDocument.fromJson(
                JsonParser.parseObject(case.string("documentJson")!!),
                17,
            )
            val expectedError = case.string("expectedError")
            if (expectedError != null) {
                errors++
                val thrown = assertFailsWith<CodegenException>("用例 $name 应当拒绝生成") {
                    CodeGenerator.generateProgram(document.config)
                }
                assertEquals(expectedError, thrown.message, "用例 $name 的错误文案")
                continue
            }
            compared++
            val expectedMainC = case.string("expectedMainC")!!
            val program = CodeGenerator.generateProgram(document.config)
            assertByteEqual(name, expectedMainC, program.source)
            // golden 的 lineMap 均为空；表达式行号映射必须同样为空。
            val expectedLineMap = (case["lineMap"] as? JsonObject)?.entries().orEmpty()
                .associate { (key, value) -> key.toInt() to (value as JsonString).value }
            assertEquals(
                expectedLineMap,
                program.expressionLineFields,
                "用例 $name 的表达式行号映射",
            )
        }
        assertEquals(13, compared, "expectedMainC 用例数")
        assertEquals(4, errors, "expectedError 用例数")
    }

    // ------------------------------------------------------------------ 端到端：真实 fixture 文件

    /** 从仓库里的真实 `.pieproj` 文件读入 → 迁移 → 生成 → 与 golden 对拍。 */
    @Test
    fun fixtureFileEndToEndMatchesGolden() {
        val repoRoot = File("../..")
        val fixture = File(repoRoot, "packages/pieblock_core/test/fixtures/format17_infantry.pieproj")
        assertTrue(fixture.isFile, "真实 fixture 文件不存在：${fixture.absolutePath}")
        val document = ProjectDocument.fromJson(fixture.readText(Charsets.UTF_8), 17)
        val program = CodeGenerator.generateProgram(document.config)
        val caseName = "format17_infantry_fixture"
        val gold = goldenCases().first { it.string("name") == caseName }
        assertByteEqual(caseName, gold.string("expectedMainC")!!, program.source)
        // 端到端也应与 golden 记录的文档 JSON 一致（确认读入路径没有丢字段）。
        assertEquals(
            gold.string("documentJson")!!,
            document.toJson(),
            "端到端读入的工程文档与 golden 文档 JSON 不一致",
        )
    }

    /** 音乐模板从真实模板文件读入 → 生成（覆盖五线谱数据 + 音乐段全链路）。 */
    @Test
    fun musicTemplateFileEndToEndMatchesGolden() {
        val repoRoot = File("../..")
        val template = File(repoRoot, "assets/templates/music.pieproj")
        assertTrue(template.isFile, "音乐模板文件不存在：${template.absolutePath}")
        val document = ProjectDocument.fromJson(template.readText(Charsets.UTF_8), 17)
        val program = CodeGenerator.generateProgram(document.config)
        val caseName = "music_template"
        val gold = goldenCases().first { it.string("name") == caseName }
        assertByteEqual(caseName, gold.string("expectedMainC")!!, program.source)
        assertEquals(gold.string("documentJson")!!, document.toJson(), "音乐模板文档 JSON")
    }

    // ------------------------------------------------------------------ 表达式行号映射

    /**
     * 自造表达式用例：工程模式的变量动作生成形如 `@expr:路径` 的行内注释标记，
     * [CodeGenerator.generateProgram] 必须把它回填成「行号 → 字段路径」。
     */
    @Test
    fun expressionLineMapPointsAtFieldPath() {
        val action = ActionMapping(
            inputKind = ActionInputKind.Unspecified,
            outputKind = ActionOutputKind.Integer,
            variableName = "speed",
            expression = "LX + 1",
            mode = ControlMode.Direct,
        )
        val engineer = EngineerConfig(
            remote = RemoteConfig(channel = 36, deadzone = 100),
            chassis = ChassisConfig(enabled = false),
            pwm = PwmGroupConfig(
                pwma = PwmFrequency.Hz50,
                pwmb = PwmFrequency.Hz10000,
                pinRoles = mapOf("P60" to PinRole.Motor),
            ),
            modeCount = 1,
            modes = listOf(EngineerModeConfig(actions = listOf(action), preserveChassis = false)),
        )
        val program = CodeGenerator.generateProgram(engineer)
        val entries = program.expressionLineFields.entries.toList()
        assertEquals(1, entries.size, "应只有一条表达式行映射")
        assertEquals("modes.0.actions.0.expression", entries[0].value)
        val line = program.source.split("\n")[entries[0].key - 1]
        assertTrue(line.contains("pbv_speed"), "标记行应包含变量赋值：$line")
        assertTrue(line.contains("/*@expr:modes.0.actions.0.expression*/"), "标记行：$line")
        // 与 Dart 一致：整数表达式按 int32_t 语义发射（LX 读取带 int32_t 强转）。
        assertTrue(line.contains("int32_t"), "整数表达式应走 int32_t 语义：$line")
    }

    /** 无表达式时 lineMap 为空（旧配置源码文本逐字节不变的前提）。 */
    @Test
    fun lineMapIsEmptyWithoutExpressions() {
        val debug = DebugConfig(
            tests = listOf(
                DebugTestItem(
                    pin = "P60",
                    enabled = true,
                    driveType = asia.pieblock.core.model.DebugDriveType.Motor,
                    value = 3000,
                    durationMs = 2000,
                ),
            ),
        )
        val program = CodeGenerator.generateProgram(debug)
        assertTrue(program.expressionLineFields.isEmpty())
    }
}
