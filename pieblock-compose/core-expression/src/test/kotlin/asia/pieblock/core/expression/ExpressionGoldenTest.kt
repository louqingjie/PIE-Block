package asia.pieblock.core.expression

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 用 Dart 导出的 expression golden 逐字对拍：
 * 诊断（message/offset）、类型、C 代码、helpers、求值字符串、6 组 helper 代码、
 * 变量名合法性、工程模板逐模式试算。
 */
class ExpressionGoldenTest {
    private val scope = mapOf(
        "speed" to ExpressionType.Integer,
        "ratio" to ExpressionType.Rational,
    )

    private val inputs = mapOf(
        "LX" to ExpressionValue.of(120L),
        "LY" to ExpressionValue.of(-30L),
        "RX" to ExpressionValue.of(0L),
        "RY" to ExpressionValue.of(45L),
        "A" to ExpressionValue.of(1L),
        "B" to ExpressionValue.of(0L),
        "UP" to ExpressionValue.of(1L),
    )

    private val variableValues = mapOf(
        "speed" to ExpressionValue.of(50L),
        "ratio" to ExpressionValue.of(0.5),
    )

    @Test
    fun goldenDocumentIsComplete() {
        val golden = GoldenExpressionDocument.json
        GoldenExpressionDocument.recordOrigin()
        assertTrue(golden.getValue("cases").jsonArray.size >= 60, "golden 用例数不足")
        assertEquals(6, golden.getValue("runtime").jsonArray.size, "runtime helper 组数应为 6")
        assertTrue(golden.getValue("variableNames").jsonArray.isNotEmpty(), "缺少变量名用例")
        assertTrue(golden.getValue("engineerPreview").jsonArray.isNotEmpty(), "缺少模板试算用例")
    }

    @Test
    fun casesMatchDiagnosticsTypesCodeHelpersAndEval() {
        val cases = GoldenExpressionDocument.json.getValue("cases").jsonArray
        var okCount = 0
        var errorCount = 0
        for (caseElement in cases) {
            val case = caseElement.jsonObject
            val source = case.getValue("source").jsonPrimitive.content
            val parsed = ExpressionParser.parse(source, scope)
            val expectedOk = case.getValue("ok").jsonPrimitive.boolean
            assertEquals(expectedOk, parsed.ok, "ok: $source")
            if (!expectedOk) {
                errorCount++
                val diagnostics = case.getValue("diagnostics").jsonArray
                assertEquals(diagnostics.size, parsed.diagnostics.size, "diagnostics 数量: $source")
                for ((index, element) in diagnostics.withIndex()) {
                    val diagnostic = element.jsonObject
                    val actual = parsed.diagnostics[index]
                    assertEquals(
                        diagnostic.getValue("message").jsonPrimitive.content,
                        actual.message,
                        "诊断文案: $source",
                    )
                    assertEquals(
                        diagnostic.getValue("offset").jsonPrimitive.int,
                        actual.offset,
                        "诊断偏移: $source",
                    )
                    diagnostic["code"]?.let {
                        assertEquals(it.jsonPrimitive.content, actual.code.id, "错误码: $source")
                    }
                }
                continue
            }
            okCount++
            val root = assertNotNull(parsed.root, "root 不应为空: $source")
            assertEquals(
                case.getValue("type").jsonPrimitive.content,
                root.type.wireName,
                "类型: $source",
            )
            val emitter = ExpressionEmitter(
                inputCode = { "INPUT_$it" },
                variableCode = { "VAR_$it" },
            )
            assertEquals(
                case.getValue("code").jsonPrimitive.content,
                emitter.emit(root),
                "C 代码: $source",
            )
            val expectedHelpers = case.getValue("helpers").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(expectedHelpers.sorted(), emitter.helpers.sorted(), "helpers: $source")
            val value = ExpressionEvaluator.evaluate(root, inputs, variableValues)
            assertEquals(
                case.getValue("eval").jsonPrimitive.content,
                value.toDartString(),
                "求值: $source",
            )
        }
        assertEquals(38, okCount, "成功用例数应与 golden 一致")
        assertEquals(27, errorCount, "失败用例数应与 golden 一致")
    }

    @Test
    fun runtimeHelperCodeMatchesGolden() {
        for (element in GoldenExpressionDocument.json.getValue("runtime").jsonArray) {
            val entry = element.jsonObject
            val helpers = entry.getValue("helpers").jsonArray.map { it.jsonPrimitive.content }.toSet()
            assertEquals(
                entry.getValue("code").jsonPrimitive.content,
                ExpressionRuntime.code(helpers),
                "runtime helpers=$helpers",
            )
        }
    }

    @Test
    fun variableNameValidityMatchesGolden() {
        for (element in GoldenExpressionDocument.json.getValue("variableNames").jsonArray) {
            val entry = element.jsonObject
            val name = entry.getValue("name").jsonPrimitive.content
            val expected = entry.getValue("valid").jsonPrimitive.boolean
            assertEquals(expected, isValidVariableName(name), "变量名: \"$name\"")
        }
    }

    @Test
    fun engineerPreviewMatchesGoldenPerMode() {
        val preview = GoldenExpressionDocument.json.getValue("engineerPreview").jsonArray
        val config = loadEngineerPreviewConfig()
            ?: error(
                "缺少 assets/templates/engineer.pieproj，无法验证模板逐模式试算；" +
                    "TODO: 待 golden-oracle 补资源后复核",
            )
        for (element in preview) {
            val entry = element.jsonObject
            val modeIndex = entry.getValue("modeIndex").jsonPrimitive.int
            val modeInputs = entry.getValue("inputs").jsonObject.entries.associate { (key, value) ->
                key to expressionValueOf(value)
            }
            val result = EngineerPreview.evaluateMode(config, modeIndex, modeInputs)
            val expectedVariables = entry.getValue("variables").jsonObject
            assertEquals(
                expectedVariables.size,
                result.variables.size,
                "模式 $modeIndex 变量数量",
            )
            for ((name, value) in result.variables) {
                assertEquals(
                    expectedVariables.getValue(name).jsonPrimitive.content,
                    value.toDartString(),
                    "模式 $modeIndex 变量 $name",
                )
            }
            val expectedRows = entry.getValue("rows").jsonArray
            assertEquals(expectedRows.size, result.rows.size, "模式 $modeIndex 行数")
            for ((index, rowElement) in expectedRows.withIndex()) {
                val expectedRow = rowElement.jsonObject
                val actualRow = result.rows[index]
                assertEquals(
                    expectedRow.getValue("label").jsonPrimitive.content,
                    actualRow.label,
                    "模式 $modeIndex 行 $index label",
                )
                assertEquals(
                    expectedRow.getValue("fieldPath").jsonPrimitive.content,
                    actualRow.fieldPath,
                    "模式 $modeIndex 行 $index fieldPath",
                )
                assertEquals(
                    expectedRow.stringOrNull("value"),
                    actualRow.value?.toDartString(),
                    "模式 $modeIndex 行 $index value",
                )
                assertEquals(
                    expectedRow.stringOrNull("error"),
                    actualRow.error,
                    "模式 $modeIndex 行 $index error",
                )
            }
        }
    }

    private fun expressionValueOf(element: JsonElement): ExpressionValue {
        val primitive = element.jsonPrimitive
        primitive.longOrNull?.let { return ExpressionValue.of(it) }
        return ExpressionValue.of(primitive.content.toDouble())
    }

    private fun loadEngineerPreviewConfig(): PreviewConfig? {
        val file = findUp("assets/templates/engineer.pieproj") ?: return null
        val root = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        val config = root.getValue("config").jsonObject
        val modes = config.getValue("modes").jsonArray.mapIndexed { index, modeElement ->
            val mode = modeElement.jsonObject
            val actions = mode.getValue("actions").jsonArray.map { actionElement ->
                val action = actionElement.jsonObject
                PreviewAction(
                    inputKind = PreviewInputKind.fromWireName(
                        action.getValue("input_kind").jsonPrimitive.content,
                    ),
                    outputKind = PreviewOutputKind.fromWireName(
                        action.getValue("output_kind").jsonPrimitive.content,
                    ),
                    expression = action.stringOrNull("expression"),
                    variableName = action.stringOrNull("variable"),
                    key = action.stringOrNull("key"),
                )
            }
            PreviewMode(
                id = mode.stringOrNull("id") ?: "mode-$index",
                actions = actions,
            )
        }
        return PreviewConfig(modes)
    }
}

internal fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return element.jsonPrimitive.contentOrNull
}

internal fun findUp(relativePath: String): File? {
    var directory: File? = File(System.getProperty("user.dir")).absoluteFile
    var depth = 0
    while (directory != null && depth <= 6) {
        val candidate = File(directory, relativePath)
        if (candidate.isFile) return candidate
        directory = directory.parentFile
        depth++
    }
    return null
}

/**
 * golden 文档加载器：优先用模块内资源 `src/test/resources/golden/expression.json`
 * （由 golden-oracle 任务生成）；暂缺时回退到仓库自带快照 `tui/parity/golden/expression`。
 */
internal object GoldenExpressionDocument {
    private const val REPOSITORY_FALLBACK = "tui/parity/golden/expression/expression.json"

    private var origin: String = ""

    val json: JsonObject by lazy {
        val resource = javaClass.getResourceAsStream("/golden/expression.json")
        if (resource != null) {
            val text = resource.use { it.readBytes().toString(Charsets.UTF_8) }
            origin = "classpath:/golden/expression.json（golden-oracle 产出）"
            Json.parseToJsonElement(text).jsonObject
        } else {
            val file = findUp(REPOSITORY_FALLBACK)
                ?: error(
                    "找不到 golden：既没有 classpath:/golden/expression.json，" +
                        "也没有仓库快照 $REPOSITORY_FALLBACK" +
                        "（工作目录 ${System.getProperty("user.dir")}）",
                )
            origin = "${file.absolutePath}（TODO：golden-oracle 尚未生成 " +
                "src/test/resources/golden/expression.json，暂用仓库快照）"
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        }
    }

    fun recordOrigin() {
        // 触发加载并在测试报告里留下 golden 来源，便于区分是否用了回退快照。
        println("expression golden 来源：$origin")
    }
}
