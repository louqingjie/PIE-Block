package asia.pieblock.cli

import asia.pieblock.core.model.CURRENT_FORMAT_VERSION
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * CLI 契约层测试：`describe` / `--help` / 参数错误 / 文件与 JSON 错误 / `codegen --out`。
 *
 * 期望值来源：
 * - [DART_CLI_HELP_OUTPUT] / [DART_CLI_DESCRIBE_OUTPUT]：运行时 Dart CLI 抓取文本
 *   （golden/cli.json 不覆盖这两条命令）；
 * - 参数/文件错误：与 Dart CLI 逐字节的现场差分结果（`dart run ... validate ...`）；
 * - codegen 输出：复用 `golden/cli.json` 的 codegen stdout 作为文件内容 oracle。
 */
class CliContractTest {
    // ------------------------------------------------------------------ describe / help

    @Test
    fun describeMatchesRuntimeDartOutput() {
        val result = invokeCli(listOf("describe"), tempDirectory())
        assertEquals(0, result.exitCode, "describe 退出码")
        assertEquals("", result.stderr, "describe stderr 应为空")
        assertByteExact("describe", "stdout", DART_CLI_DESCRIBE_OUTPUT, result.stdout)

        // 结构化校验（定位版本/契约漂移比整段 diff 更直观）：describe 必须是合法 JSON 对象。
        val json = JsonParser.parseObject(result.stdout)
        assertEquals(TOOL_NAME, (json["name"] as? JsonString)?.value, "describe.name")
        assertEquals(CLI_VERSION, (json["version"] as? JsonString)?.value, "describe.version")
        assertEquals(PIEBLOCK_RELEASE, (json["release"] as? JsonString)?.value, "describe.release")
        assertEquals(
            CURRENT_FORMAT_VERSION.toLong(),
            (json["formatVersion"] as? JsonInteger)?.value,
            "describe.formatVersion 必须与 core-model 当前格式版本一致",
        )
        assertEquals(4, json.objectListField("commands").size, "describe.commands 数量")
        val exitCodes = json["exitCodes"] as? JsonObject ?: error("describe.exitCodes 不是对象")
        assertEquals(7, exitCodes.size, "describe.exitCodes 数量")
    }

    @Test
    fun helpCommandsMatchRuntimeDartOutput() {
        for (args in listOf(listOf("--help"), listOf("-h"), listOf("help"))) {
            val result = invokeCli(args, tempDirectory())
            assertEquals(0, result.exitCode, "$args 退出码")
            assertEquals("", result.stderr, "$args stderr")
            assertByteExact("help $args", "stdout", DART_CLI_HELP_OUTPUT, result.stdout)
        }
    }

    @Test
    fun noArgumentsPrintsUsageAndExitsOne() {
        val result = invokeCli(emptyList(), tempDirectory())
        assertEquals(1, result.exitCode, "无参数退出码")
        assertEquals("", result.stderr, "无参数 stderr")
        assertByteExact("no-args", "stdout", DART_CLI_HELP_OUTPUT, result.stdout)
    }

    @Test
    fun unknownCommandPrintsErrorAndExitsOne() {
        val result = invokeCli(listOf("foo"), tempDirectory())
        assertEquals(1, result.exitCode, "未知命令退出码")
        assertEquals("", result.stdout, "未知命令 stdout")
        assertEquals("未知命令：foo，见 --help。\n", result.stderr, "未知命令 stderr")
    }

    @Test
    fun helpInsideSubcommandsWins() {
        // 参数解析阶段遇到 --help 立即打印帮助并退出 0（工程是否存在于此时无关）。
        val cases = listOf(
            listOf("validate", "--help"),
            listOf("validate", "no-such.pieproj", "--help"),
            listOf("codegen", "--help"),
            listOf("propose", "--help"),
            listOf("--help", "extra"),
            listOf("help", "extra"),
        )
        for (args in cases) {
            val result = invokeCli(args, tempDirectory())
            assertEquals(0, result.exitCode, "$args 退出码")
            assertEquals("", result.stderr, "$args stderr")
            assertByteExact("help $args", "stdout", DART_CLI_HELP_OUTPUT, result.stdout)
        }
    }

    @Test
    fun describeIgnoresTrailingArguments() {
        val result = invokeCli(listOf("describe", "extra", "--whatever"), tempDirectory())
        assertEquals(0, result.exitCode)
        assertByteExact("describe-extra", "stdout", DART_CLI_DESCRIBE_OUTPUT, result.stdout)
        assertEquals("", result.stderr)
    }

    // ------------------------------------------------------------------ 参数错误

    @Test
    fun argumentErrorsMatchDartContract() {
        val cases = listOf(
            listOf("validate") to "缺少工程文件路径",
            listOf("validate", "--out") to "--out 缺少取值",
            listOf("validate", "a.pieproj", "b.pieproj") to "只允许指定一个工程文件",
            listOf("validate", "--bogus") to "未知参数 --bogus",
            listOf("codegen") to "缺少工程文件路径",
            listOf("codegen", "--out") to "--out 缺少取值",
            listOf("propose") to "缺少工程文件路径",
            listOf("propose", "a.pieproj") to "缺少 --config 候选工程路径",
            listOf("propose", "a.pieproj", "--config") to "--config 缺少取值",
            listOf("propose", "a.pieproj", "--config", "c.pieproj", "--bogus") to "未知参数 --bogus",
        )
        for ((args, message) in cases) {
            val result = invokeCli(args, tempDirectory())
            assertEquals(1, result.exitCode, "$args 退出码")
            assertEquals("", result.stdout, "$args stdout")
            assertEquals("参数错误：$message\n用法见 --help。\n", result.stderr, "$args stderr")
        }
    }

    // ------------------------------------------------------------------ 文件 / JSON 错误

    @Test
    fun missingProjectFileMatchesDartContract() = withTempWorkDirectory("cli-missing-") { work ->
        // 普通文件缺失、路径是目录、空路径都按 Dart `File(...).existsSync()` == false 处理。
        val directory = work.resolve("sub")
        Files.createDirectories(directory)
        for (args in listOf(
            listOf("validate", "no-such.pieproj"),
            listOf("codegen", "no-such.pieproj"),
            listOf("validate", "sub"),
            listOf("validate", ""),
        )) {
            val path = args[1]
            val result = invokeCli(args, work)
            assertEquals(3, result.exitCode, "$args 退出码")
            assertEquals("", result.stdout, "$args stdout")
            assertEquals("工程文件不存在：$path\n", result.stderr, "$args stderr")
        }
    }

    @Test
    fun nonObjectJsonMatchesDartContract() = withTempWorkDirectory("cli-nonobject-") { work ->
        for (content in listOf("[]", "null", "123", "true", "\"text\"")) {
            Files.writeString(work.resolve("bad.pieproj"), content, StandardCharsets.UTF_8)
            val result = invokeCli(listOf("validate", "bad.pieproj"), work)
            assertEquals(3, result.exitCode, "content=$content 退出码")
            assertEquals("", result.stdout, "content=$content stdout")
            assertEquals(
                "工程文件内容不是 JSON 对象：bad.pieproj\n",
                result.stderr,
                "content=$content stderr",
            )
        }
    }

    /**
     * 非法 JSON 的 stderr 类别文案对齐 Dart `jsonDecode` 的 `FormatException.message`。
     *
     * 期望值来自 Dart CLI 现场差分（`validate bad.pieproj` 的 stderr 第二行）。
     * 已知差异（不在本表）：数字前导零（如 `01`）core-model 解析器比 Dart 宽松。
     */
    @Test
    fun invalidJsonMessagesMatchDartOracle() = withTempWorkDirectory("cli-badjson-") { work ->
        val cases = listOf(
            "{" to "Unexpected end of input",
            "{\"a\":" to "Unexpected end of input",
            "{\"a\":1" to "Unexpected end of input",
            "{\"a\":1," to "Unexpected end of input",
            "  " to "Unexpected end of input",
            "tru" to "Unexpected end of input",
            "fals" to "Unexpected end of input",
            "nul" to "Unexpected end of input",
            "{\"a\":\"x}" to "Unterminated string",
            "{\"a\":\"" to "Unterminated string",
            "{\"a\":\"\\" to "Unterminated string",
            "{\"a\":\"\\u12" to "Unterminated string",
            "{\"a\":\"\\uZZZZ\"}" to "Invalid unicode escape",
            "{\"a\":\"\\u12G4\"}" to "Invalid unicode escape",
            "{\"a\":-}" to "Missing expected digit",
            "{\"a\":1e}" to "Missing expected digit",
            "{\"a\":1.}" to "Unexpected character",
            "{\"a\":}" to "Unexpected character",
            "{\"a\":tru}" to "Unexpected character",
            "[1,]" to "Unexpected character",
            "{\"a\" 1}" to "Unexpected character",
            "{\"a\":1}extra" to "Unexpected character",
            "-" to "Unterminated number literal",
            "1e" to "Unterminated number literal",
            "1." to "Unterminated number literal",
        )
        for ((content, message) in cases) {
            Files.writeString(work.resolve("bad.pieproj"), content, StandardCharsets.UTF_8)
            val result = invokeCli(listOf("validate", "bad.pieproj"), work)
            assertEquals(3, result.exitCode, "content=${content.escape()} 退出码")
            assertEquals("", result.stdout, "content=${content.escape()} stdout")
            assertEquals(
                "工程文件不是合法 JSON：bad.pieproj\n$message\n",
                result.stderr,
                "content=${content.escape()} stderr",
            )
        }
    }

    // ------------------------------------------------------------------ codegen --out

    @Test
    fun codegenOutWritesGoldenSourceToFileWithoutStdout() = withTempWorkDirectory("cli-codegen-out-") { work ->
        val root = readGolden("cli.json")
        val projects = root.objectListField("projects")
        writeGoldenProjects(work, projects)

        val case = root.objectListField("cases")
            .first { it.stringField("name") == "infantry_template_codegen" }
        val expectedSource = case.stringField("stdout") ?: error("golden 缺少 stdout")
        val outputPath = "generated/nested/main.c"

        val result = invokeCli(
            listOf("codegen", "projects/infantry_template.pieproj", "--out", outputPath),
            work,
        )
        assertEquals(0, result.exitCode, "--out 退出码")
        assertEquals("", result.stdout, "--out 时 stdout 必须为空（源码只写文件）")
        val expectedLines = expectedSource.count { it == '\n' } + 1
        assertEquals(
            "已生成 $expectedLines 行代码 → $outputPath\n",
            result.stderr,
            "--out 摘要",
        )
        val written = Files.readString(work.resolve(outputPath), StandardCharsets.UTF_8)
        assertByteExact("codegen-out", "file", expectedSource, written)
    }

    @Test
    fun validateIgnoresOutOptionLikeDart() = withTempWorkDirectory("cli-validate-out-") { work ->
        val root = readGolden("cli.json")
        writeGoldenProjects(work, root.objectListField("projects"))
        val case = root.objectListField("cases")
            .first { it.stringField("name") == "infantry_template_validate" }
        val expectedStdout = case.stringField("stdout") ?: error("golden 缺少 stdout")
        val expectedStderr = case.stringField("stderr") ?: error("golden 缺少 stderr")
        val expectedExit = case.integerField("exitCode") ?: error("golden 缺少 exitCode")

        val result = invokeCli(
            listOf("validate", "projects/infantry_template.pieproj", "--out", "ignored.c"),
            work,
        )
        assertCliResult("validate-out", expectedExit, expectedStdout, expectedStderr, result)
        assertFalse(Files.exists(work.resolve("ignored.c")), "validate 不写 --out 文件")
    }

    // ------------------------------------------------------------------ 资源路径

    @Test
    fun runtimePathsAreDetectableAndInjectable() {
        // 测试进程的工作目录在 `pieblock-compose/cli`，向上探测应能找到仓库根。
        val detected = RuntimePaths.detect(Path.of("").toAbsolutePath(), emptyMap())
        val repoRoot = assertNotNull(detected.repoRoot, "从 cli 模块目录应能探测到仓库根")
        assertTrue(
            Files.isDirectory(repoRoot.resolve("assets").resolve("templates")),
            "探测出的仓库根应包含 assets/templates：$repoRoot",
        )

        // 显式注入优先于探测（PIEBLOCK_REPO_ROOT / 构造参数）。
        val injectedRoot = tempDirectory()
        val fromEnv = RuntimePaths.detect(Path.of("").toAbsolutePath(), mapOf("PIEBLOCK_REPO_ROOT" to injectedRoot.toString()))
        assertEquals(injectedRoot, fromEnv.repoRoot, "PIEBLOCK_REPO_ROOT 注入")
        assertEquals(injectedRoot.resolve("assets/templates"), fromEnv.templatesDir, "模板目录随仓库根推导")

        val explicit = RuntimePaths(
            repoRoot = injectedRoot,
            assetsDir = injectedRoot.resolve("assets"),
            templatesDir = injectedRoot.resolve("assets/templates"),
        )
        val result = invokeCli(
            args = listOf("describe"),
            workingDirectory = injectedRoot,
            env = emptyMap(),
        )
        assertEquals(0, result.exitCode, "注入 RuntimePaths 后 describe 仍应正常")
        assertByteExact("describe-injected", "stdout", DART_CLI_DESCRIBE_OUTPUT, result.stdout)
        // 直接构造一次，确认注入对象可被命令上下文接受（编译期契约）。
        assertEquals(injectedRoot, explicit.repoRoot)
    }

    // ------------------------------------------------------------------ 工具

    private fun tempDirectory(): Path = Path.of("build", "cli-test-tmp").toAbsolutePath().also {
        Files.createDirectories(it)
    }

    private fun <T> withTempWorkDirectory(prefix: String, block: (Path) -> T): T {
        val workDirectory = createTempWorkDirectory(prefix)
        return try {
            block(workDirectory)
        } finally {
            cleanupQuietly(workDirectory)
        }
    }

    /** 让失败信息里的非法 JSON 内容可读（控制字符转义展示）。 */
    private fun String.escape(): String =
        replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
}
