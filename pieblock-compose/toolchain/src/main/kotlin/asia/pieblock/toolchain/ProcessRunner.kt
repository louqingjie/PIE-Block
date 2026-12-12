package asia.pieblock.toolchain

import java.io.File

/** 一次工具进程执行结果：退出码 + 合并后的 stdout/stderr 文本。 */
data class ProcessOutput(
    val exitCode: Int,
    val output: String,
)

/**
 * 可注入的子进程执行器。
 *
 * 测试可注入脚本化的假编译器（在 [run] 里根据参数写出 `.rel/.hex/.map`），从而在
 * CI 里覆盖 SDCC/Keil 全流程而无需真实工具链；真实构建默认使用 [JvmProcessRunner]。
 */
interface ProcessRunner {
    /**
     * 执行 [executable]，逐行回调 [onLine]（stdout/stderr 合并），返回退出码与完整输出。
     *
     * @throws java.io.IOException 可执行文件无法启动时抛出（由构建器转换为失败结果）。
     */
    fun run(
        executable: String,
        arguments: List<String>,
        workingDirectory: String? = null,
        onLine: (String) -> Unit = {},
    ): ProcessOutput

    /** 请求取消：终止当前正在执行的进程（若存在）。 */
    fun cancel()
}

/** 默认 JVM 实现：`ProcessBuilder` + 合并 stderr、按行回调、支持取消。 */
class JvmProcessRunner : ProcessRunner {
    @Volatile
    private var current: Process? = null

    override fun run(
        executable: String,
        arguments: List<String>,
        workingDirectory: String?,
        onLine: (String) -> Unit,
    ): ProcessOutput {
        val command = ArrayList<String>(arguments.size + 1)
        command.add(executable)
        command.addAll(arguments)
        val builder = ProcessBuilder(command)
            .redirectErrorStream(true)
        workingDirectory?.let { builder.directory(File(it)) }
        val process = builder.start()
        current = process
        val output = StringBuilder()
        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    output.append(line).append('\n')
                    onLine(line)
                }
            }
            val exitCode = process.waitFor()
            return ProcessOutput(exitCode = exitCode, output = output.toString())
        } finally {
            if (current === process) current = null
        }
    }

    override fun cancel() {
        val process = current ?: return
        // 先结束子进程（SDCC 会启动 sdcpp 等子进程），再结束主进程，避免残留。
        try {
            process.descendants().forEach { it.destroyForcibly() }
        } catch (_: Exception) {
            // 进程可能已退出或无法枚举子进程。
        }
        process.destroy()
        try {
            process.destroyForcibly()
        } catch (_: Exception) {
            // 进程可能已退出。
        }
    }
}
