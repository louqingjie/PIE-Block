package asia.pieblock.cli

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * CLI golden 回放：消费 `src/test/resources/golden/cli.json` 与
 * `golden/cli_propose.json`（由 Dart CLI 现场导出，自包含工程内容），把内嵌工程
 * 原样写进临时目录后调用 Kotlin CLI，逐字节比较 stdout/stderr/退出码。
 *
 * 回放协议与 exporter 注释一致：
 * - `cli.json`：`projects[].content` 写入 `projects[].path`，工作目录 = 临时目录，
 *   命令 = `cases[].args`；38 条 = 19 份工程 × validate/codegen。
 * - `cli_propose.json`：同样写工程；每条用例先删除旧 `.proposed`，按
 *   `preCreateProposal` 需要时预写 `stale\n`；比对 stdout/stderr/退出码与
 *   `<工程>.proposed` 文件内容（`createdAt` 两边都归一化为 `<iso>` 后逐字节比较）。
 */
class CliGoldenReplayTest {
    @Test
    fun validateAndCodegenGoldenMatchesByteForByte() {
        val root = readGolden("cli.json")
        val projects = root.objectListField("projects")
        val cases = root.objectListField("cases")
        // 覆盖断言：19 份工程 × 2 条命令 = 38 条。
        assertEquals(19, projects.size, "cli.json projects 数量")
        assertEquals(38, cases.size, "cli.json cases 数量")

        val workDirectory = createTempWorkDirectory("cli-golden-")
        try {
            writeGoldenProjects(workDirectory, projects)
            var validateCases = 0
            var codegenCases = 0
            for (case in cases) {
                val name = case.stringField("name") ?: error("case 缺少 name")
                val args = case.stringListField("args")
                val expectedExitCode = case.integerField("exitCode")
                    ?: error("case $name 缺少 exitCode")
                val expectedStdout = case.stringField("stdout") ?: error("case $name 缺少 stdout")
                val expectedStderr = case.stringField("stderr") ?: error("case $name 缺少 stderr")

                val actual = invokeCli(args, workDirectory)
                assertCliResult(name, expectedExitCode, expectedStdout, expectedStderr, actual)
                when (args.first()) {
                    "validate" -> validateCases += 1
                    "codegen" -> codegenCases += 1
                    else -> error("case $name 的命令 ${args.first()} 不在 cli.json 覆盖范围内")
                }
            }
            assertEquals(19, validateCases, "validate 用例数量")
            assertEquals(19, codegenCases, "codegen 用例数量")
        } finally {
            cleanupQuietly(workDirectory)
        }
    }

    @Test
    fun proposeGoldenMatchesByteForByte() {
        val root = readGolden("cli_propose.json")
        val projects = root.objectListField("projects")
        val cases = root.objectListField("cases")
        assertEquals(5, projects.size, "cli_propose.json projects 数量")
        assertEquals(7, cases.size, "cli_propose.json cases 数量")

        val workDirectory = createTempWorkDirectory("cli-propose-golden-")
        // exporter 固定以 infantry 模板为 base，提案文件路径因此是确定的相对路径。
        val proposalFile = workDirectory.resolve(PROPOSAL_RELATIVE_PATH)
        try {
            writeGoldenProjects(workDirectory, projects)
            for (case in cases) {
                val name = case.stringField("name") ?: error("case 缺少 name")
                val args = case.stringListField("args")
                val expectedExitCode = case.integerField("exitCode")
                    ?: error("case $name 缺少 exitCode")
                val expectedStdout = normalizeCreatedAt(case.stringField("stdout"))
                    ?: error("case $name 缺少 stdout")
                val expectedStderr = case.stringField("stderr") ?: error("case $name 缺少 stderr")
                val expectedProposal = normalizeCreatedAt(case.stringField("proposal"))

                // 与 exporter 相同的准备动作：清掉旧提案，需要时预写占位内容。
                Files.deleteIfExists(proposalFile)
                if (case.booleanField("preCreateProposal") == true) {
                    Files.writeString(proposalFile, "stale\n", StandardCharsets.UTF_8)
                }

                val actual = invokeCli(args, workDirectory)
                val actualProposal = normalizeCreatedAt(
                    if (Files.exists(proposalFile)) {
                        Files.readString(proposalFile, StandardCharsets.UTF_8)
                    } else {
                        null
                    },
                )
                Files.deleteIfExists(proposalFile)

                assertEquals(expectedExitCode, actual.exitCode, "[$name] 退出码")
                // 时间戳两边都归一化为 <iso> 再逐字节比较；原始输出必须是 Dart ISO 形态。
                val actualStdout = normalizeCreatedAt(actual.stdout) ?: ""
                if (expectedExitCode == 0) {
                    assertTrue(
                        CREATED_AT_ISO_PATTERN.containsMatchIn(actual.stdout),
                        "[$name] stdout 的 createdAt 不是 Dart toIso8601String 形态：${actual.stdout}",
                    )
                }
                assertByteExact(name, "stdout", expectedStdout, actualStdout)
                assertByteExact(name, "stderr", expectedStderr, actual.stderr)
                assertByteExact(
                    name,
                    "proposal",
                    expectedProposal ?: "<无提案文件>",
                    actualProposal ?: "<无提案文件>",
                )
            }
        } finally {
            Files.deleteIfExists(proposalFile)
            cleanupQuietly(workDirectory)
        }
    }

    private companion object {
        /** export_cli_propose.dart 固定的 base 路径 + `.proposed` 后缀。 */
        const val PROPOSAL_RELATIVE_PATH = "projects/infantry_template.pieproj.proposed"

        /** Dart `DateTime.toIso8601String()` 的 UTC 形态（微秒为 0 时 3 位毫秒、否则 6 位）。 */
        val CREATED_AT_ISO_PATTERN =
            Regex(""""createdAt":"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{3}|\.\d{6})Z"""")

        /** 提案文件里的 createdAt 是 pretty JSON（键值间有空格）。 */
        // 与 stdout 相同的时间戳形态，只要出现一次即视为合法。
    }
}
