package asia.pieblock.app.deploy

import asia.pieblock.toolchain.JvmProcessRunner
import asia.pieblock.toolchain.ProcessOutput
import asia.pieblock.toolchain.ProcessRunner
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** udev 规则安装结果（对齐 Flutter `UdevInstallOutcome`）。 */
enum class UdevOutcome {
    /** 规则安装并重载成功。 */
    Success,

    /** 规则已写入，但环境里没有 udevadm（非 systemd）。 */
    InstalledNoReload,

    /** 用户取消/拒绝了系统授权。 */
    Canceled,

    /** 授权失败或不可用（无 polkit 认证代理等）。 */
    NotAuthorized,

    /** 找不到 pkexec。 */
    PkexecMissing,

    /** 授权超时。 */
    TimedOut,

    /** 其它失败。 */
    Failed,

    /** 仓库/发布包里找不到安装脚本。 */
    MissingScript,
}

/**
 * 一次 udev 安装的结果。
 *
 * @property outcome 结果分类。
 * @property exitCode 子进程退出码（未执行为 `null`）。
 * @property output 子进程输出（stdout+stderr 合并）。
 * @property scriptPath 使用的安装脚本路径。
 */
data class UdevInstallResult(
    val outcome: UdevOutcome,
    val exitCode: Int? = null,
    val output: String = "",
    val scriptPath: String? = null,
)

/**
 * Linux udev 规则的纯逻辑部分（路径、命令、是否已安装、结果文案）。
 *
 * 安装动作本身由 [UdevRuleInstaller] 调 `pkexec` 完成；这里不碰网络、不弹窗，
 * 便于单元测试断言命令与提示文案。
 */
object UdevRuleSupport {
    /** 规则文件名（与仓库 `linux/udev/` 下同名）。 */
    const val RULE_FILE_NAME: String = "70-pieblock-hid.rules"

    /** 仓库内安装脚本的相对路径。 */
    const val SCRIPT_RELATIVE_PATH: String = "tools/install_udev_rules.sh"

    /** 系统 udev 规则目录。 */
    val DEFAULT_RULE_PATH: Path = Path.of("/etc/udev/rules.d", RULE_FILE_NAME)

    /** 是否 Linux 平台（`os.name` 判定，与 hid 模块的 `JnaHidTransport.platformName` 同一口径）。 */
    fun isLinux(osName: String? = System.getProperty("os.name")): Boolean =
        osName?.startsWith("Linux", ignoreCase = true) == true

    /** 规则是否已安装（文件存在即视为已安装，与 Flutter `UdevRuleController` 同口径）。 */
    fun isInstalled(rulePath: Path = DEFAULT_RULE_PATH): Boolean =
        runCatching { Files.isRegularFile(rulePath) }.getOrDefault(false)

    /**
     * 从 [start] 向上查找 `tools/install_udev_rules.sh`（最多 [depth] 层）。
     *
     * 开发期应用从仓库根启动或在 `pieblock-compose` 内启动都能找到；
     * 发布包把脚本放在解压目录顶层时同样适用。
     */
    fun locateInstallScript(
        start: Path = Path.of(System.getProperty("user.dir") ?: ".").toAbsolutePath(),
        depth: Int = 8,
    ): Path? {
        var directory: Path? = start.toAbsolutePath()
        repeat(maxOf(depth, 1)) {
            val current = directory ?: return@repeat
            val candidate = current.resolve(SCRIPT_RELATIVE_PATH)
            if (Files.isRegularFile(candidate)) return candidate
            directory = current.parent
        }
        return null
    }

    /** 应用内安装命令：`pkexec <script>`（由 polkit 弹系统授权对话框）。 */
    fun installCommand(scriptPath: Path): List<String> =
        listOf("pkexec", scriptPath.toAbsolutePath().toString())

    /** 给用户复制的命令行（与文档一致）：`sudo tools/install_udev_rules.sh`。 */
    fun commandLine(scriptPath: Path?): String =
        "sudo " + (scriptPath?.toAbsolutePath()?.toString() ?: SCRIPT_RELATIVE_PATH)

    /** 结果 → 可展示的中文说明（逐字对齐 Flutter `_udevResultMessage`）。 */
    fun message(result: UdevInstallResult): String = when (result.outcome) {
        UdevOutcome.Success ->
            "udev 规则已安装。若主控板已插上，请拔出后重新插入（或断电重新上电进 ISP）再检测。"
        UdevOutcome.InstalledNoReload ->
            "规则已安装，但未找到 udevadm（可能是非 systemd 环境）。请手动重载 udev 或重新插拔设备。"
        UdevOutcome.Canceled -> "已取消安装（未通过系统授权）。"
        UdevOutcome.NotAuthorized ->
            "系统授权失败或不可用：可能缺少 polkit 认证代理，或在无图形会话中运行。" +
                "可改用命令行：sudo ${SCRIPT_RELATIVE_PATH}"
        UdevOutcome.PkexecMissing ->
            "未找到 pkexec，无法弹出系统授权对话框。请安装 polkit，或改用命令行：" +
                "sudo ${SCRIPT_RELATIVE_PATH}"
        UdevOutcome.TimedOut -> "系统授权超时，未安装 udev 规则。"
        UdevOutcome.MissingScript ->
            "未找到 ${SCRIPT_RELATIVE_PATH}；请在仓库/发布包目录运行 " +
                "sudo ${SCRIPT_RELATIVE_PATH}（详见烧录指南）。"
        UdevOutcome.Failed -> {
            val code = result.exitCode
            val detail = result.output.trim().ifEmpty { "无输出" }
            if (code != null) {
                "安装 udev 规则失败（退出码 $code）：$detail"
            } else {
                "安装 udev 规则失败：$detail"
            }
        }
    }

    /** 退出码映射（pkexec：126=未授权/被拒，127=找不到命令/脚本）。 */
    fun outcomeFor(exitCode: Int, output: String): UdevOutcome {
        val lower = output.lowercase()
        return when {
            exitCode == 0 && lower.contains("未找到 udevadm") -> UdevOutcome.InstalledNoReload
            exitCode == 0 -> UdevOutcome.Success
            exitCode == 126 -> UdevOutcome.Canceled
            lower.contains("not authorized") || lower.contains("授权失败") -> UdevOutcome.NotAuthorized
            lower.contains("dismissed") || lower.contains("canceled") || lower.contains("cancelled") ->
                UdevOutcome.Canceled
            lower.contains("timed out") || lower.contains("timeout") -> UdevOutcome.TimedOut
            else -> UdevOutcome.Failed
        }
    }

    /** `ProcessRunner` 抛出的 IOException 是否为「找不到 pkexec」。 */
    fun isPkexecMissing(error: IOException): Boolean {
        val text = (error.message ?: "").lowercase()
        return text.contains("cannot run program \"pkexec\"") || text.contains("no such file")
    }
}

/**
 * Linux udev 规则安装器。
 *
 * 通过注入的 [ProcessRunner] 执行 `pkexec tools/install_udev_rules.sh`：
 * 应用本身不接触管理员密码（polkit 弹系统授权对话框）。
 * 测试只断言纯逻辑部分（[UdevRuleSupport]），不会真的执行 pkexec。
 *
 * @param runner 子进程执行器（可注入）。
 * @param rulePath 规则文件路径（测试可指向临时目录）。
 * @param scriptLocator 安装脚本定位函数（测试可注入固定路径）。
 * @param osName 平台名（测试可注入）。
 */
class UdevRuleInstaller(
    private val runner: ProcessRunner = JvmProcessRunner(),
    private val rulePath: Path = UdevRuleSupport.DEFAULT_RULE_PATH,
    private val scriptLocator: () -> Path? = { UdevRuleSupport.locateInstallScript() },
    private val osName: String? = System.getProperty("os.name"),
) {
    /** 当前平台是否支持 udev（仅 Linux）。 */
    fun isSupported(): Boolean = UdevRuleSupport.isLinux(osName)

    /** 规则是否已安装。 */
    fun isInstalled(): Boolean = UdevRuleSupport.isInstalled(rulePath)

    /** 可直接展示给用户的命令行。 */
    fun suggestedCommand(): String = UdevRuleSupport.commandLine(scriptLocator())

    /** 安装脚本路径（找不到为 `null`）。 */
    fun scriptPath(): Path? = scriptLocator()

    /**
     * 执行应用内安装（阻塞，调用方应在 IO 线程调用）。
     *
     * @return 结果分类与输出；不会抛异常（异常折叠为 [UdevOutcome.Failed]）。
     */
    fun install(): UdevInstallResult {
        if (!isSupported()) {
            return UdevInstallResult(
                outcome = UdevOutcome.Failed,
                output = "当前平台不是 Linux，无需 udev 规则",
            )
        }
        val script = scriptLocator()
            ?: return UdevInstallResult(outcome = UdevOutcome.MissingScript)
        val command = UdevRuleSupport.installCommand(script)
        return try {
            val output: ProcessOutput = runner.run(command.first(), command.drop(1))
            UdevInstallResult(
                outcome = UdevRuleSupport.outcomeFor(output.exitCode, output.output),
                exitCode = output.exitCode,
                output = output.output,
                scriptPath = script.toString(),
            )
        } catch (error: IOException) {
            UdevInstallResult(
                outcome = if (UdevRuleSupport.isPkexecMissing(error)) {
                    UdevOutcome.PkexecMissing
                } else {
                    UdevOutcome.Failed
                },
                output = error.message ?: error.toString(),
                scriptPath = script.toString(),
            )
        } catch (error: Throwable) {
            UdevInstallResult(
                outcome = UdevOutcome.Failed,
                output = error.message ?: error.toString(),
                scriptPath = script.toString(),
            )
        }
    }

    /** 打断正在等待授权/执行的安装进程（离开页面时调用）。 */
    fun cancel() {
        runCatching { runner.cancel() }
    }
}
