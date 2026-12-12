package asia.pieblock.core.expression

import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * golden 之外的语义补测：Dart 行为（运算符/类型/求值/helper/变量名/试算）的边界。
 */
class ExpressionSemanticsTest {
    private fun parse(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
    ): ParsedExpression = ExpressionParser.parse(source, variables)

    private fun parseOk(
        source: String,
        variables: Map<String, ExpressionType> = emptyMap(),
    ): ExpressionNode {
        val parsed = parse(source, variables)
        assertTrue(parsed.ok, "$source 应解析成功，实际诊断=${parsed.diagnostics}")
        return parsed.rootOrThrow()
    }

    @Test
    fun parsesOperatorPrecedenceAndTypes() {
        val root = parseOk("1+2*3") as ExpressionBinary
        assertEquals("+", root.operator)
        assertEquals(ExpressionType.Integer, root.type)
        assertEquals("*", (root.right as ExpressionBinary).operator)
        assertEquals(ExpressionType.Rational, parseOk("1+2.5").type)
        assertEquals(ExpressionType.Integer, parseOk("LX>100").type)
        assertEquals(ExpressionType.Rational, parseOk("sqrt(LX)").type)
    }

    @Test
    fun typeUnificationPromotesToRational() {
        assertEquals(ExpressionType.Rational, parseOk("1+2.5").type)
        assertEquals(ExpressionType.Rational, parseOk("LX?1:2.5").type)
        assertEquals(ExpressionType.Integer, parseOk("LX?1:2").type)
        assertEquals(ExpressionType.Rational, parseOk("max(1.5,2)").type)
        assertEquals(
            ExpressionType.Rational,
            parseOk("ratio*2", mapOf("ratio" to ExpressionType.Rational)).type,
        )
    }

    @Test
    fun divisionAndModuloConstantsAreChecked() {
        assertEquals(ExpressionErrorCode.DIVISION_BY_ZERO, parse("1/0").diagnostics[0].code)
        assertEquals(ExpressionErrorCode.MODULO_BY_ZERO, parse("1%0").diagnostics[0].code)
        assertEquals(
            ExpressionErrorCode.MODULO_REQUIRES_INTEGER,
            parse("1%2.0").diagnostics[0].code,
        )
        // 非常量除数为 0 不报错（Dart 只检查字面量/取负字面量）。
        assertTrue(parseOk("1/(LX-100)").type == ExpressionType.Integer)
    }

    @Test
    fun integerLiteralsFollowInt32Range() {
        assertEquals(
            ExpressionErrorCode.INTEGER_OUT_OF_RANGE,
            parse("99999999999999999999").diagnostics[0].code,
        )
        assertEquals(
            ExpressionErrorCode.INTEGER_OUT_OF_INT32_RANGE,
            parse("2147483648").diagnostics[0].code,
        )
        assertTrue(parseOk("2147483647").type == ExpressionType.Integer)
    }

    @Test
    fun rejectsNegativeSqrtLiteralButAllowsVariable() {
        assertEquals(ExpressionErrorCode.SQRT_NEGATIVE, parse("sqrt(-1)").diagnostics[0].code)
        assertEquals(ExpressionErrorCode.SQRT_NEGATIVE, parse("sqrt(-1.0)").diagnostics[0].code)
        assertTrue(parseOk("sqrt(LX-200)").type == ExpressionType.Rational)
    }

    @Test
    fun callAritiesFollowDartRules() {
        assertEquals("函数 atan2 需要 2 个参数", parse("atan2(1)").diagnostics[0].message)
        assertEquals("函数 min 需要 2–64 个参数", parse("min(1)").diagnostics[0].message)
        assertEquals("不支持的函数 \"unknown\"", parse("unknown(1)").diagnostics[0].message)
        assertTrue(parseOk("min(1,2,3,4,5)").type == ExpressionType.Integer)
    }

    @Test
    fun diagnosticCodesCoverDartMessages() {
        val expectations = mapOf(
            "" to ExpressionErrorCode.EMPTY_EXPRESSION,
            "1+" to ExpressionErrorCode.INCOMPLETE_EXPRESSION,
            "foo" to ExpressionErrorCode.UNDEFINED_VARIABLE,
            "@" to ExpressionErrorCode.UNRECOGNIZED_CHARACTER,
            "." to ExpressionErrorCode.MALFORMED_NUMBER,
            "1e" to ExpressionErrorCode.MALFORMED_NUMBER,
            "1 & 2" to ExpressionErrorCode.TRAILING_CHARACTERS,
            "1 ? 2" to ExpressionErrorCode.MISSING_TOKEN,
            "(1+2" to ExpressionErrorCode.MISSING_TOKEN,
            "min(1,2" to ExpressionErrorCode.MISSING_TOKEN,
        )
        for ((source, code) in expectations) {
            val diagnostic = parse(source).diagnostics.first()
            assertEquals(code, diagnostic.code, "错误码: $source")
        }
    }

    @Test
    fun diagnosticMessagesAndOffsetsMatchDart() {
        assertEquals("表达式不能为空", parse("").diagnostics[0].message)
        assertEquals(0, parse("").diagnostics[0].offset)
        assertEquals("表达式末尾有多余字符", parse("1 & 2").diagnostics[0].message)
        assertEquals(2, parse("1 & 2").diagnostics[0].offset)
        assertEquals("取模运算只支持整数", parse("1%2.0").diagnostics[0].message)
        assertEquals(5, parse("1%2.0").diagnostics[0].offset)
        assertEquals("sqrt 的参数不能为负数", parse("sqrt(-1.0)").diagnostics[0].message)
        assertEquals(10, parse("sqrt(-1.0)").diagnostics[0].offset)
        assertEquals("缺少 \":\"", parse("1 ? 2").diagnostics[0].message)
        assertEquals("缺少 \",\"", parse("min(1,2").diagnostics[0].message)
    }

    @Test
    fun variableNameRulesMatchDart() {
        for (name in listOf("speed1", "a", "Abc_123", "speed_", "a".repeat(24))) {
            assertTrue(isValidVariableName(name), "$name 应合法")
        }
        for (name in listOf(
            "_x",
            "1x",
            "",
            "中文",
            "speed ",
            "speed-1",
            "a".repeat(25),
            "LX",
            "UP",
            "PI",
            "E",
            "abs",
            "int",
            "main",
            "true",
            "false",
        )) {
            assertTrue(!isValidVariableName(name), "$name 应非法")
        }
    }

    @Test
    fun inputAliasMappingMatchesDart() {
        assertEquals("↑", inputAlias("UP"))
        assertEquals("UP", aliasOfRemoteKey("↑"))
        assertEquals("LX", aliasOfRemoteKey("LX"))
        assertNull(aliasOfRemoteKey("?"))
        assertNull(aliasOfRemoteKey(null))
        assertTrue(isBuiltinInput("UP"))
        assertTrue(!isBuiltinInput("speed"))
    }

    @Test
    fun evaluatorMatchesDartNumericSemantics() {
        val inputs = mapOf(
            "LX" to ExpressionValue.of(120L),
            "A" to ExpressionValue.of(1L),
        )
        val variables = mapOf(
            "speed" to ExpressionValue.of(50L),
            "ratio" to ExpressionValue.of(0.5),
        )
        assertEquals("2", evaluate("-7%3", inputs, variables))
        assertEquals("1", evaluate("7%-3", inputs, variables))
        assertEquals("2", evaluate("-7%-3", inputs, variables))
        assertEquals("-2", evaluate("-7/3", inputs, variables))
        // 常量 0 除数在解析期就报错，这里用非常量（变量相减得到 0）验证求值兜底。
        assertEquals("0", evaluate("1/(speed-speed)", inputs, variables))
        assertEquals("0", evaluate("7%(speed-speed)", inputs, variables))
        assertEquals("0", evaluate("!A", inputs, variables))
        assertEquals("1", evaluate("1<2.5", inputs, variables))
        assertEquals("1", evaluate("speed>ratio", inputs, variables))
        assertEquals("1", evaluate("LX?1:2.5", inputs, variables))
        assertEquals("0.0", evaluate("atan2(0,0)", inputs, variables))
        assertEquals("0.0", evaluate("sqrt(LX-200)", inputs, variables))
        assertEquals("6.283185307179586", evaluate("PI*2", inputs, variables))
        assertEquals("5", evaluate("abs(-5)", inputs, variables))
        assertEquals("5.5", evaluate("abs(-5.5)", inputs, variables))
        assertEquals("0", evaluate("sign(0)", inputs, variables))
        assertEquals("-1", evaluate("sign(-3)", inputs, variables))
        assertEquals("1", evaluate("min(1,2)", inputs, variables))
        assertEquals("3.0", evaluate("max(1.5,2,3)", inputs, variables))
    }

    private fun evaluate(
        source: String,
        inputs: Map<String, ExpressionValue>,
        variables: Map<String, ExpressionValue>,
    ): String {
        val scope = variables.entries.associate { (name, value) -> name to value.type }
        val root = parseOk(source, scope)
        return ExpressionEvaluator.evaluate(root, inputs, variables).toDartString()
    }

    @Test
    fun evaluatorTreatsMismatchedVariableValuesLikeDart() {
        val variables = mapOf("x" to ExpressionValue.of(2.9))
        val root = parseOk("x/1", mapOf("x" to ExpressionType.Integer))
        assertEquals("2", ExpressionEvaluator.evaluate(root, emptyMap(), variables).toDartString())
    }

    @Test
    fun emitterUsesDartHelperSetsAndOrder() {
        val emitter = ExpressionEmitter(
            inputCode = { "INPUT_$it" },
            variableCode = { "VAR_$it" },
        )
        val root = parseOk("sqrt(abs(sign(LX)))")
        emitter.emit(root)
        assertEquals(listOf("sign_i", "abs_i", "sqrt_f"), emitter.helpers.toList())

        val mathRuntime = ExpressionRuntime.code(setOf("sqrt_f"))
        assertTrue(mathRuntime.startsWith("#if defined(__SDCC)"), "sqrt_f 需要 math 头")
        val plainRuntime = ExpressionRuntime.code(setOf("div_i"))
        assertTrue(!plainRuntime.contains("#if defined(__SDCC)"), "div_i 不应带 math 头")
        assertEquals("", ExpressionRuntime.code(emptySet()))
    }

    @Test
    fun emitterCastsMixedTypesLikeDart() {
        val emitter = ExpressionEmitter(
            inputCode = { "INPUT_$it" },
            variableCode = { "VAR_$it" },
        )
        val literal = parseOk("2.5")
        assertEquals("(( int32_t)(((float)2.5)))", emitter.emitCast(literal, ExpressionType.Integer))
        assertEquals("((float)2.5)", emitter.emitCast(literal, ExpressionType.Rational))
        // max(1.5,2)：第二参数从整数提升为 float，对应 Dart `(( float)(...))`。
        val max = parseOk("max(1.5,2)")
        assertEquals(
            "pb_max_f(((float)1.5), (( float)(((int32_t)2L))))",
            emitter.emit(max),
        )
        assertEquals(setOf("max_f"), emitter.helpers)
    }

    @Test
    fun runtimeAllHelpersOrderMatchesDart() {
        val code = ExpressionRuntime.code(ExpressionRuntime.allHelperNames)
        assertTrue(code.startsWith("#if defined(__SDCC)\n#include <math.h>"))
        val helperFunctionNames = mapOf(
            "sqrt_f" to "pb_sqrt",
            "atan2_f" to "pb_atan2",
        )
        var lastIndex = -1
        for (name in ExpressionRuntime.orderedHelpers) {
            val marker = "${helperFunctionNames[name] ?: "pb_$name"}("
            val index = code.indexOf(marker)
            assertTrue(index > lastIndex, "helper $name 顺序错乱")
            lastIndex = index
        }
        assertEquals(16, ExpressionRuntime.orderedHelpers.size)
    }

    @Test
    fun compilerFacadeMatchesDartEmitterOutput() {
        val compiler = ExpressionCompiler(
            inputCode = { "INPUT_$it" },
            variableCode = { "VAR_$it" },
        )
        val compiled = compiler.compile("10/3")
        assertEquals(ExpressionType.Integer, compiled.type)
        assertEquals(
            "pb_div_i(((int32_t)(((int32_t)10L))), ((int32_t)(((int32_t)3L))))",
            compiled.code,
        )
        assertEquals(setOf("div_i"), compiled.helpers)
        assertTrue(compiled.runtimeCode.contains("pb_div_i"))

        val comparison = compiler.compile("LX>100")
        assertEquals(
            "((int32_t)((int32_t)(((int32_t)(INPUT_LX))) > (int32_t)(((int32_t)100L))))",
            comparison.code,
        )
        assertEquals("", comparison.runtimeCode)

        val literal = compiler.compile("1e3").root as ExpressionLiteral
        assertEquals(1000.0, literal.value.toDouble())
    }

    @Test
    fun compilerFacadeSurfacesDiagnostics() {
        val compiler = ExpressionCompiler()
        val error = assertFailsWith<ExpressionException> { compiler.compile("1/0") }
        assertEquals("除法 的除数不能为 0", error.diagnostic.message)
        assertEquals(ExpressionErrorCode.DIVISION_BY_ZERO, error.diagnostic.code)
        assertEquals("除法 的除数不能为 0", error.message)
        assertNull(compiler.compileOrNull("1/0"))
        assertNotNull(compiler.compileOrNull("1+2"))
    }

    @Test
    fun analyzerAttachesFieldPath() {
        val parsed = ExpressionAnalyzer.analyze(
            "foo",
            fieldPath = "modes.1.actions.2.expression",
            variables = mapOf("speed" to ExpressionType.Integer),
        )
        assertEquals("modes.1.actions.2.expression", parsed.diagnostics[0].fieldPath)
        assertEquals("未定义变量 \"foo\"", parsed.diagnostics[0].message)
        assertEquals(3, parsed.diagnostics[0].offset)
        val ok = ExpressionAnalyzer.analyze("1+2", fieldPath = "modes.0.actions.0.expression")
        assertTrue(ok.ok)
        assertTrue(ok.diagnostics.isEmpty())
    }

    @Test
    fun formatDartDoubleMatchesDart() {
        val cases = listOf(
            3.0 to "3.0",
            2.5 to "2.5",
            1000.0 to "1000.0",
            0.015 to "0.015",
            0.0 to "0.0",
            -0.0 to "-0.0",
            1e-6 to "0.000001",
            1e-7 to "1e-7",
            1e20 to "100000000000000000000.0",
            1e21 to "1e+21",
            Math.PI to "3.141592653589793",
            sqrt(2.0) to "1.4142135623730951",
            atan2(1.0, 3.0) to "0.3217505543966422",
            -2.5 to "-2.5",
        )
        for ((value, expected) in cases) {
            assertEquals(expected, formatDartDouble(value), "formatDartDouble($value)")
        }
        assertEquals("NaN", formatDartDouble(Double.NaN))
        assertEquals("Infinity", formatDartDouble(Double.POSITIVE_INFINITY))
        assertEquals("-Infinity", formatDartDouble(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun previewSeedsCrossModeVariablesAndEvaluatesRows() {
        val config = PreviewConfig(
            modes = listOf(
                PreviewMode(
                    id = "m0",
                    actions = listOf(
                        PreviewAction(
                            inputKind = PreviewInputKind.Remote,
                            outputKind = PreviewOutputKind.Integer,
                            key = "A",
                            variableName = "speed",
                        ),
                        PreviewAction(
                            inputKind = PreviewInputKind.Unspecified,
                            outputKind = PreviewOutputKind.Pin,
                            expression = "speed+1",
                        ),
                        PreviewAction(
                            inputKind = PreviewInputKind.Unspecified,
                            outputKind = PreviewOutputKind.Rational,
                            expression = "speed/2.0",
                            variableName = "speed",
                        ),
                    ),
                ),
                PreviewMode(
                    id = "m1",
                    actions = listOf(
                        PreviewAction(
                            inputKind = PreviewInputKind.Remote,
                            outputKind = PreviewOutputKind.Integer,
                            key = "↑",
                            variableName = "speed",
                        ),
                    ),
                ),
            ),
        )
        val inputs = mapOf(
            "A" to ExpressionValue.of(5L),
            "UP" to ExpressionValue.of(1L),
        )
        val mode0 = EngineerPreview.evaluateMode(config, 0, inputs)
        assertEquals(1, mode0.variables.size)
        assertEquals("2.5", mode0.variables["speed"]!!.toDartString())
        assertEquals(3, mode0.rows.size)
        assertEquals("第 1 行", mode0.rows[0].label)
        assertEquals("modes.0.actions.0.variable", mode0.rows[0].fieldPath)
        assertEquals("5", mode0.rows[0].value!!.toDartString())
        assertEquals("第 2 行", mode0.rows[1].label)
        assertEquals("modes.0.actions.1.expression", mode0.rows[1].fieldPath)
        assertEquals("6", mode0.rows[1].value!!.toDartString())
        assertEquals("第 3 行", mode0.rows[2].label)
        assertEquals("modes.0.actions.2.variable", mode0.rows[2].fieldPath)
        assertEquals("2.5", mode0.rows[2].value!!.toDartString())

        val mode1 = EngineerPreview.evaluateMode(config, 1, inputs)
        assertEquals("1", mode1.variables["speed"]!!.toDartString())
        assertEquals(1, mode1.rows.size)
    }

    @Test
    fun previewReportsExpressionErrorsAndSkipsPinRows() {
        val config = PreviewConfig(
            modes = listOf(
                PreviewMode(
                    id = "m0",
                    actions = listOf(
                        PreviewAction(
                            inputKind = PreviewInputKind.Unspecified,
                            outputKind = PreviewOutputKind.Integer,
                            expression = "foo",
                            variableName = "out",
                        ),
                        PreviewAction(
                            inputKind = PreviewInputKind.Remote,
                            outputKind = PreviewOutputKind.Pin,
                            key = "A",
                        ),
                        PreviewAction(
                            inputKind = PreviewInputKind.Remote,
                            outputKind = PreviewOutputKind.Rational,
                            key = "↑",
                            variableName = "out",
                        ),
                    ),
                ),
            ),
        )
        val result = EngineerPreview.evaluateMode(config, 0, emptyMap())
        assertEquals(1, result.variables.size, "pin 行不应产生变量，远程 ↑ 行写入 out")
        assertEquals("0", result.variables["out"]!!.toDartString())
        assertEquals(2, result.rows.size, "pin 行不产生试算行")
        assertEquals("modes.0.actions.0.expression", result.rows[0].fieldPath)
        assertEquals("未定义变量 \"foo\"", result.rows[0].error)
        assertNull(result.rows[0].value)
        assertEquals("modes.0.actions.2.variable", result.rows[1].fieldPath)
        assertEquals("0", result.rows[1].value!!.toDartString())
    }

    @Test
    fun previewReturnsEmptyForInvalidModeIndex() {
        val config = PreviewConfig(modes = listOf(PreviewMode("m0", emptyList())))
        for (modeIndex in listOf(-1, 1, 10)) {
            val result = EngineerPreview.evaluateMode(config, modeIndex)
            assertTrue(result.variables.isEmpty())
            assertTrue(result.rows.isEmpty())
        }
    }

    @Test
    fun runtimeHelperSourcesAreStable() {
        assertEquals(16, ExpressionRuntime.allHelperNames.size)
        assertTrue("pb_servo_duty" in ExpressionRuntime.code(setOf("servo_duty")))
        assertTrue("pb_clamp_f" in ExpressionRuntime.code(setOf("clamp_f")))
        assertEquals(
            ExpressionRuntime.code(setOf("div_i", "sqrt_f")),
            ExpressionRuntime.code(setOf("sqrt_f", "div_i")),
            "helper 源码顺序与传入集合顺序无关",
        )
    }
}
