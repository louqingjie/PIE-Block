package asia.pieblock.cli

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator

/** 一次进程内 CLI 调用的结果（UTF-8 文本，逐字节对拍用）。 */
internal data class CliRunResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    override fun toString(): String =
        "exit=$exitCode stdout=${stdout.length}B stderr=${stderr.length}B"
}

/**
 * 在进程内运行 [runCli]：注入 UTF-8 输出流、临时工作目录与空环境变量。
 *
 * 不 fork 子进程、不调用 `System.exit`，所以能直接断言退出码与逐字节输出；
 * 真实进程入口（`main`）只多一层 `exitProcess`，输出路径完全相同。
 */
internal fun invokeCli(
    args: List<String>,
    workingDirectory: Path,
    env: Map<String, String> = emptyMap(),
): CliRunResult {
    val stdout = ByteArrayOutputStream()
    val stderr = ByteArrayOutputStream()
    val out = PrintStream(stdout, true, StandardCharsets.UTF_8)
    val err = PrintStream(stderr, true, StandardCharsets.UTF_8)
    val exitCode = runCli(
        args = args,
        out = out,
        err = err,
        env = env,
        workingDirectory = workingDirectory,
    )
    out.flush()
    err.flush()
    return CliRunResult(
        exitCode = exitCode,
        stdout = stdout.toString(StandardCharsets.UTF_8),
        stderr = stderr.toString(StandardCharsets.UTF_8),
    )
}

/** 读取 `src/test/resources` 下的 UTF-8 文本资源。 */
internal fun readTestResource(path: String): String {
    val stream = JsonParser::class.java.getResourceAsStream(path)
        ?: error("缺少测试资源 $path")
    return stream.use { it.readBytes().toString(Charsets.UTF_8) }
}

/** 读取 golden JSON 根对象（`/golden/cli.json` / `/golden/cli_propose.json`）。 */
internal fun readGolden(name: String): JsonObject =
    JsonParser.parseObject(readTestResource("/golden/$name"))

internal fun JsonObject.stringField(key: String): String? = (this[key] as? JsonString)?.value

internal fun JsonObject.integerField(key: String): Int? =
    (this[key] as? JsonInteger)?.value?.toInt()

internal fun JsonObject.booleanField(key: String): Boolean? = (this[key] as? JsonBoolean)?.value

internal fun JsonObject.arrayField(key: String): List<JsonValue> =
    (this[key] as? JsonArray)?.items ?: error("字段 $key 不是数组")

internal fun JsonObject.objectListField(key: String): List<JsonObject> =
    arrayField(key).map { it as? JsonObject ?: error("字段 $key 的元素不是对象") }

internal fun JsonObject.stringListField(key: String): List<String> =
    arrayField(key).map { (it as? JsonString)?.value ?: error("字段 $key 的元素不是字符串") }

/** 把 golden `projects[]`（path/content）原样写进工作目录。 */
internal fun writeGoldenProjects(workingDirectory: Path, projects: List<JsonObject>) {
    for (project in projects) {
        val relative = project.stringField("path") ?: error("project 缺少 path")
        val content = project.stringField("content") ?: error("project 缺少 content")
        val file = workingDirectory.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, content, StandardCharsets.UTF_8)
    }
}

/** 在 `build/cli-test-tmp` 下建临时工作目录（不污染系统临时目录，便于失败后定位）。 */
internal fun createTempWorkDirectory(prefix: String): Path {
    val root = Path.of("build", "cli-test-tmp").toAbsolutePath()
    Files.createDirectories(root)
    return Files.createTempDirectory(root, prefix)
}

internal fun deleteRecursively(path: Path) {
    if (!Files.exists(path)) return
    Files.walk(path).use { stream ->
        stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
    }
}

/** 提案 `createdAt` 归一化（与 Dart exporter `_normalize` 的规则逐字一致）。 */
private val CREATED_AT_PATTERN = Regex("(\"createdAt\"\\s*:\\s*\")([^\"]+)(\")")

internal fun normalizeCreatedAt(text: String?): String? {
    if (text == null) return null
    return CREATED_AT_PATTERN.replace(text) { match ->
        "${match.groupValues[1]}<iso>${match.groupValues[3]}"
    }
}

/** 首个不同的字符下标；完全相同返回 -1。 */
private fun firstDifferenceIndex(expected: String, actual: String): Int {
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
            line += 1
            column = 1
        } else {
            column += 1
        }
    }
    return line to column
}

private fun snippet(text: String, index: Int): String =
    text.substring(index.coerceAtLeast(0), minOf(text.length, index + 60))
        .replace("\n", "\\n")
        .replace("\t", "\\t")

/**
 * 逐字节断言，失败时给出首个差异位置并把期望/实际文本写到
 * `build/cli-test-actual/`（可直接 `diff -u *.expected.txt *.actual.txt` 定位）。
 */
internal fun assertByteExact(
    label: String,
    field: String,
    expected: String,
    actual: String,
) {
    if (expected == actual) return
    val index = firstDifferenceIndex(expected, actual)
    val (line, column) = lineAndColumn(expected, index)
    val artifactDir = Path.of("build", "cli-test-actual").toAbsolutePath()
    try {
        Files.createDirectories(artifactDir)
        Files.writeString(
            artifactDir.resolve("${label.replace('/', '_')}.$field.expected.txt"),
            expected,
            StandardCharsets.UTF_8,
        )
        Files.writeString(
            artifactDir.resolve("${label.replace('/', '_')}.$field.actual.txt"),
            actual,
            StandardCharsets.UTF_8,
        )
    } catch (_: IOException) {
        // 写调试产物失败不应掩盖真正的断言错误。
    }
    throw AssertionError(
        "[$label] $field 与 Dart 基准不一致：\n" +
            "  首个差异：第 $line 行第 $column 列（字符下标 $index）\n" +
            "  期望：${snippet(expected, index)}\n" +
            "  实际：${snippet(actual, index)}\n" +
            "  长度：期望 ${expected.length}，实际 ${actual.length}\n" +
            "  期望/实际文本已写到 build/cli-test-actual/${label.replace('/', '_')}.$field.*.txt",
    )
}

/** 断言退出码（`expect` 为 null 表示此刻不关心）。 */
internal fun assertExitCode(label: String, expected: Int, actual: Int) {
    if (expected != actual) throw AssertionError("[$label] 退出码期望 $expected，实际 $actual")
}

/** 断言整个 CLI 结果（退出码 + stdout + stderr 逐字节）。 */
internal fun assertCliResult(
    label: String,
    expectedExitCode: Int,
    expectedStdout: String,
    expectedStderr: String,
    actual: CliRunResult,
) {
    assertExitCode(label, expectedExitCode, actual.exitCode)
    assertByteExact(label, "stdout", expectedStdout, actual.stdout)
    assertByteExact(label, "stderr", expectedStderr, actual.stderr)
}

/** 递归删除临时目录（忽略删除失败，避免掩盖测试断言）。 */
internal fun cleanupQuietly(path: Path) {
    try {
        deleteRecursively(path)
    } catch (_: IOException) {
        // 清理失败不影响测试结论。
    }
}
