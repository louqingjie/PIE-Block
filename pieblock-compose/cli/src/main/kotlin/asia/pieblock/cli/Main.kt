package asia.pieblock.cli

import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * `pieblock-cli` 入口：把核心能力（读工程、校验、生成代码、提交改动提案）暴露给
 * 脚本与 AI Agent。契约与 Dart 基准 `packages/pieblock_core/bin/pieblock.dart`
 * 逐字节对齐（见 `cli/README.md` 与 `src/test/resources/golden/`）。
 *
 * 输出策略（与 Dart CLI 一致）：
 * - stdout 只输出机器可读数据：`validate` / `propose` / `describe` 为 JSON，
 *   `codegen` 为纯 C 源码；
 * - stderr 只输出人类可读的进度与错误；
 * - 退出码：0 成功 / 1 参数错误 / 2 校验失败 / 3 IO 或格式错误 / 4 生成失败 /
 *   5 内部错误 / 6 已有待处理提案（需 --force）。
 */
fun main(args: Array<String>) {
    // 固定 UTF-8：契约里的中文文案与错误信息必须与 Dart 侧逐字节一致，
    // 不能依赖平台默认字符集（JDK 17 的默认值跟随 locale）。
    val out = PrintStream(System.out, true, StandardCharsets.UTF_8)
    val err = PrintStream(System.err, true, StandardCharsets.UTF_8)
    val code = runCli(
        args = args.toList(),
        out = out,
        err = err,
        env = System.getenv(),
        workingDirectory = Path.of(System.getProperty("user.dir")),
    )
    out.flush()
    err.flush()
    exitProcess(code)
}

/**
 * 运行一次 CLI 并返回退出码，不调用 [exitProcess]，便于单元测试与应用内复用。
 *
 * 与 Dart `main` 的兜底语义一致：任何未预期异常都输出「内部错误」并返回
 * [EXIT_INTERNAL]（设置 `PIEBLOCK_DEBUG=1` 时额外输出调用栈）。
 */
fun runCli(
    args: List<String>,
    out: PrintStream,
    err: PrintStream,
    env: Map<String, String>,
    workingDirectory: Path,
    runtimePaths: RuntimePaths = RuntimePaths.detect(workingDirectory, env),
): Int {
    val cli = Cli(
        out = out,
        err = err,
        env = env,
        workingDirectory = workingDirectory,
        runtimePaths = runtimePaths,
    )
    return try {
        cli.run(args)
    } catch (error: Throwable) {
        // Dart main：PIEBLOCK_DEBUG=1 时打印 "$error\n$stack"，否则打印
        // 「内部错误」+ 提示；调用方是脚本/Agent，不应看到裸栈。
        if (env["PIEBLOCK_DEBUG"] == "1") {
            err.print("$error\n${error.stackTraceToString()}\n")
        } else {
            err.print("内部错误：$error\n")
            err.print("设置 PIEBLOCK_DEBUG=1 可查看调用栈。\n")
        }
        EXIT_INTERNAL
    }
}
