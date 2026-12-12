package asia.pieblock.cli

import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.codegen.CodegenException
import asia.pieblock.core.model.CURRENT_FORMAT_VERSION
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectFormatException
import asia.pieblock.core.model.asObjectOrNull
import asia.pieblock.core.model.jsonObject
import asia.pieblock.core.proposal.ProjectProposal
import asia.pieblock.core.proposal.ProposalException
import asia.pieblock.core.proposal.encodeProposal
import asia.pieblock.core.proposal.proposalPathFor
import asia.pieblock.core.proposal.sha256Hex
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.core.validation.toJsonValue
import java.io.IOException
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

// 退出码：与 Dart CLI 的常量逐字一致（见 packages/pieblock_core/bin/pieblock.dart）。
const val EXIT_OK: Int = 0
const val EXIT_USAGE: Int = 1
const val EXIT_INVALID: Int = 2
const val EXIT_IO: Int = 3
const val EXIT_GENERATE: Int = 4
const val EXIT_INTERNAL: Int = 5
const val EXIT_CONFLICT: Int = 6

// 工具标识与版本：与 Dart CLI 的 `toolName` / `cliVersion` / `pieblockRelease` 对齐。
// 说明：Dart 侧 `pieblockRelease` 来自 `packages/pieblock_core/lib/src/release.dart`；
// Kotlin core-model 未移植该常量，故在此固定为对拍时的发布版本（describe 用例
// `CliContractTest` 以运行时 Dart describe 的抓取文本作 oracle）。
const val TOOL_NAME: String = "pieblock-cli"
const val CLI_VERSION: String = "1.1.0"
const val PIEBLOCK_RELEASE: String = "1.10.0"

/** 内部早退信号（对应 Dart CLI 里的 `exit(code)`）。 */
private class CliExit(val code: Int) : RuntimeException("cli exit $code")

/** 参数错误（对应 Dart CLI 里 `throw ArgumentError(...)` 的那类分支）。 */
private class CliArgumentError(message: String) : RuntimeException(message)

private data class ProjectArgs(val path: String, val out: String?)

private data class ProposalArgs(val path: String, val config: String, val force: Boolean)

/**
 * CLI 的一次运行：可注入输出流、环境变量、工作目录与资源路径，便于单元测试
 * 逐字节对拍（测试不 fork 进程，也不调用 `System.exit`）。
 */
class Cli(
    private val out: PrintStream,
    private val err: PrintStream,
    private val env: Map<String, String>,
    private val workingDirectory: Path,
    private val runtimePaths: RuntimePaths,
) {
    private val debug: Boolean get() = env["PIEBLOCK_DEBUG"] == "1"

    /** 解析参数并用 [workingDirectory] 解析相对路径（对齐 Dart `File(path)` 语义）。 */
    private fun resolve(path: String): Path = workingDirectory.resolve(path)

    /** 执行命令行并返回退出码；不抛出内部早退信号。 */
    fun run(args: List<String>): Int = try {
        dispatch(args)
    } catch (exit: CliExit) {
        exit.code
    }

    private fun dispatch(args: List<String>): Int {
        if (args.isEmpty()) {
            printUsage()
            return EXIT_USAGE
        }
        val command = args.first()
        val rest = args.subList(1, args.size)
        return when (command) {
            "--help", "-h", "help" -> {
                printUsage()
                EXIT_OK
            }
            "describe" -> {
                printDescribe()
                EXIT_OK
            }
            "validate" -> validate(rest)
            "codegen" -> codegen(rest)
            "propose" -> propose(rest)
            else -> {
                err.print("未知命令：$command，见 --help。\n")
                EXIT_USAGE
            }
        }
    }

    private fun printUsage() {
        out.print(USAGE_TEXT + "\n")
    }

    private fun printDescribe() {
        out.print(CompactJson.encode(DescribeContract.json()) + "\n")
    }

    // ------------------------------------------------------------------ validate

    private fun validate(args: List<String>): Int {
        val parsed = parseProjectArgsOrExit(args)
        val document = loadProject(parsed.path)
        val result = ProjectValidator.validate(document)
        val errors = result.issues.filter { it.severity == IssueSeverity.Error }
        val warnings = result.issues.filter { it.severity == IssueSeverity.Warning }

        val json = jsonObject {
            put("ok", true)
            put("valid", errors.isEmpty())
            putObject("project") {
                put("kind", document.kind)
                put("format", CURRENT_FORMAT_VERSION)
                put("sourceFormat", document.sourceFormatVersion)
            }
            putObject("counts") {
                put("errors", errors.size)
                put("warnings", warnings.size)
            }
            putArray("issues", result.issues.map { it.toJsonValue() })
        }
        out.print(CompactJson.encode(json) + "\n")
        err.print(
            "校验完成：${document.kind.wireName} 工程，${errors.size} 个错误，${warnings.size} 个提醒。\n",
        )
        return if (errors.isEmpty()) EXIT_OK else EXIT_INVALID
    }

    // ------------------------------------------------------------------ codegen

    private fun codegen(args: List<String>): Int {
        val parsed = parseProjectArgsOrExit(args)
        val document = loadProject(parsed.path)
        val errors = ProjectValidator.validate(document).issues
            .filter { it.severity == IssueSeverity.Error }
        if (errors.isNotEmpty()) {
            err.print("配置有 ${errors.size} 个错误，不能生成代码（与 GUI 行为一致）：\n")
            for (issue in errors) {
                err.print("  · [${issue.fieldPath}] ${issue.message}\n")
            }
            return EXIT_INVALID
        }

        val code = try {
            CodeGenerator.generate(document.config)
        } catch (error: CodegenException) {
            err.print("生成失败：${error.message}\n")
            return EXIT_GENERATE
        } catch (error: Exception) {
            err.print("生成失败（内部错误）：$error\n")
            return EXIT_GENERATE
        }

        // Dart：`code.split('\n').length`（源码以换行结尾时行数 = 换行数 + 1）。
        val lineCount = code.count { it == '\n' } + 1
        val outPath = parsed.out
        if (outPath != null) {
            try {
                val target = resolve(outPath)
                target.parent?.let { Files.createDirectories(it) }
                Files.writeString(target, code, StandardCharsets.UTF_8)
            } catch (error: IOException) {
                err.print("写出失败：$outPath\n$error\n")
                return EXIT_IO
            }
            err.print("已生成 $lineCount 行代码 → $outPath\n")
        } else {
            out.print(code)
            err.print("已生成 $lineCount 行代码（${document.kind.wireName} 工程）。\n")
        }
        return EXIT_OK
    }

    // ------------------------------------------------------------------ propose

    private fun propose(args: List<String>): Int {
        val parsed = parseProposalArgsOrExit(args)
        val base = loadProject(parsed.path)

        val proposalPath = proposalPathFor(parsed.path)
        if (Files.exists(resolve(proposalPath)) && !parsed.force) {
            err.print("已存在待确认的提案：$proposalPath\n")
            err.print("确认覆盖请加 --force。\n")
            return EXIT_CONFLICT
        }

        val baseBytes = try {
            Files.readAllBytes(resolve(parsed.path))
        } catch (error: IOException) {
            err.print("读取工程失败：${parsed.path}\n$error\n")
            return EXIT_IO
        }
        val baseHash = sha256Hex(baseBytes)
        val candidateJson = readJsonObject(parsed.config, label = "候选工程")

        val proposal = try {
            ProjectProposal.create(
                base = base,
                candidateJson = candidateJson,
                baseSha256 = baseHash,
                tool = "$TOOL_NAME/$CLI_VERSION",
            )
        } catch (error: ProposalException) {
            // 结构性问题映射到退出码 3，内容/校验问题映射到 2（与 Dart CLI 一致）。
            val structural = error.code == "invalid_document" || error.code == "unsupported_schema"
            err.print("提案被拒绝：${error.message}\n")
            if (error.fields.isNotEmpty()) {
                err.print("涉及字段：\n")
                for (field in error.fields.take(20)) {
                    err.print("  · $field\n")
                }
                if (error.fields.size > 20) err.print("  · …\n")
            }
            return if (structural) EXIT_IO else EXIT_INVALID
        } catch (error: ProjectFormatException) {
            // Dart `ProjectProposal.create` 会把候选工程的版本/结构异常包成
            // ProposalException；保留该分支只为防御未来实现变化。
            err.print("候选工程格式错误：${error.message}\n")
            return EXIT_IO
        }

        try {
            writeFileAtomically(resolve(proposalPath), encodeProposal(proposal))
        } catch (error: IOException) {
            err.print("写入提案失败：$proposalPath\n$error\n")
            return EXIT_IO
        }

        val json = jsonObject {
            put("ok", true)
            put("proposal", proposalPath)
            put("changed", proposal.changedPaths.size)
            putArray("paths", proposal.changedPaths.map { JsonString(it) })
            put("baseSha256", proposal.baseSha256)
            put("createdAt", proposal.createdAtIso8601)
        }
        out.print(CompactJson.encode(json) + "\n")
        err.print("已生成提案：$proposalPath\n")
        err.print("共 ${proposal.changedPaths.size} 处改动，等待在 PIE-Block 中确认应用。\n")
        return EXIT_OK
    }

    // ------------------------------------------------------------------ 读取工程

    private fun loadProject(path: String): ProjectDocument {
        val file = resolve(path)
        // Dart `File(path).existsSync()` 只认普通文件：目录（含空路径解析出的工作目录）
        // 与缺失路径都报「工程文件不存在」。
        if (!Files.isRegularFile(file)) {
            err.print("工程文件不存在：$path\n")
            throw CliExit(EXIT_IO)
        }
        val text = try {
            Files.readString(file, StandardCharsets.UTF_8)
        } catch (error: IOException) {
            err.print("读取工程失败：$path\n$error\n")
            throw CliExit(EXIT_IO)
        }
        val decoded = try {
            JsonParser.parse(text)
        } catch (format: ProjectFormatException) {
            err.print("工程文件不是合法 JSON：$path\n${dartJsonDecodeError(text, format.message)}\n")
            throw CliExit(EXIT_IO)
        }
        val json = decoded.asObjectOrNull() ?: run {
            err.print("工程文件内容不是 JSON 对象：$path\n")
            throw CliExit(EXIT_IO)
        }
        return try {
            ProjectDocument.fromJson(json)
        } catch (format: ProjectFormatException) {
            // 版本门禁文案由 core-model 与 Dart `ProjectDocument.fromJson` 逐字对齐。
            err.print("工程格式错误：${format.message}\n")
            throw CliExit(EXIT_IO)
        } catch (error: Exception) {
            // 结构性错误（字段类型不对等）统一收成「内容无法解析」，与 Dart 一致。
            err.print("工程内容无法解析：$path（字段结构不符合工程格式）\n")
            if (debug) err.print("$error\n")
            throw CliExit(EXIT_IO)
        }
    }

    private fun readJsonObject(path: String, label: String): JsonObject {
        val file = resolve(path)
        if (!Files.isRegularFile(file)) {
            err.print("${label}不存在：$path\n")
            throw CliExit(EXIT_IO)
        }
        val text = try {
            Files.readString(file, StandardCharsets.UTF_8)
        } catch (error: IOException) {
            err.print("读取${label}失败：$path\n$error\n")
            throw CliExit(EXIT_IO)
        }
        val decoded = try {
            JsonParser.parse(text)
        } catch (format: ProjectFormatException) {
            err.print("${label}不是合法 JSON：$path\n${dartJsonDecodeError(text, format.message)}\n")
            throw CliExit(EXIT_IO)
        }
        return decoded.asObjectOrNull() ?: run {
            err.print("${label}内容不是 JSON 对象：$path\n")
            throw CliExit(EXIT_IO)
        }
    }

    // ------------------------------------------------------------------ 参数解析

    private fun parseProjectArgs(args: List<String>): ProjectArgs {
        var path: String? = null
        var outPath: String? = null
        var index = 0
        while (index < args.size) {
            when (args[index]) {
                "--out" -> {
                    if (index + 1 >= args.size) throw CliArgumentError("--out 缺少取值")
                    index += 1
                    outPath = args[index]
                }
                "--help", "-h" -> {
                    printUsage()
                    throw CliExit(EXIT_OK)
                }
                else -> {
                    val value = args[index]
                    if (value.startsWith("-")) throw CliArgumentError("未知参数 $value")
                    if (path != null) throw CliArgumentError("只允许指定一个工程文件")
                    path = value
                }
            }
            index += 1
        }
        val projectPath = path ?: throw CliArgumentError("缺少工程文件路径")
        return ProjectArgs(projectPath, outPath)
    }

    private fun parseProjectArgsOrExit(args: List<String>): ProjectArgs = try {
        parseProjectArgs(args)
    } catch (error: CliArgumentError) {
        err.print("参数错误：${error.message}\n")
        err.print("用法见 --help。\n")
        throw CliExit(EXIT_USAGE)
    }

    private fun parseProposalArgs(args: List<String>): ProposalArgs {
        var path: String? = null
        var config: String? = null
        var force = false
        var index = 0
        while (index < args.size) {
            when (args[index]) {
                "--config" -> {
                    if (index + 1 >= args.size) throw CliArgumentError("--config 缺少取值")
                    index += 1
                    config = args[index]
                }
                "--force" -> force = true
                "--help", "-h" -> {
                    printUsage()
                    throw CliExit(EXIT_OK)
                }
                else -> {
                    val value = args[index]
                    if (value.startsWith("-")) throw CliArgumentError("未知参数 $value")
                    if (path != null) throw CliArgumentError("只允许指定一个工程文件")
                    path = value
                }
            }
            index += 1
        }
        val projectPath = path ?: throw CliArgumentError("缺少工程文件路径")
        val candidate = config ?: throw CliArgumentError("缺少 --config 候选工程路径")
        return ProposalArgs(projectPath, candidate, force)
    }

    private fun parseProposalArgsOrExit(args: List<String>): ProposalArgs = try {
        parseProposalArgs(args)
    } catch (error: CliArgumentError) {
        err.print("参数错误：${error.message}\n")
        err.print("用法见 --help。\n")
        throw CliExit(EXIT_USAGE)
    }

    // ------------------------------------------------------------------ 写提案

    /** 先写临时文件再改名，避免应用轮询时读到半截提案（对齐 Dart `_writeFileAtomically`）。 */
    private fun writeFileAtomically(path: Path, content: String) {
        val temporary = path.resolveSibling("${path.fileName}.tmp-${ProcessHandle.current().pid()}")
        try {
            Files.writeString(
                temporary,
                content,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            )
            try {
                Files.move(
                    temporary,
                    path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: IOException) {
            try {
                Files.deleteIfExists(temporary)
            } catch (_: IOException) {
                // 删除临时文件失败不应掩盖原始错误。
            }
            throw error
        }
    }
}
