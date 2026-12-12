package asia.pieblock.app.code

import asia.pieblock.app.deploy.DemoFirmware
import asia.pieblock.app.deploy.DemoMode
import asia.pieblock.app.deploy.FakeHidTransport
import asia.pieblock.app.deploy.UdevInstallResult
import asia.pieblock.app.deploy.UdevOutcome
import asia.pieblock.app.deploy.UdevRuleInstaller
import asia.pieblock.app.deploy.UdevRuleSupport
import asia.pieblock.hid.FlashStage
import asia.pieblock.hid.HexImage
import asia.pieblock.hid.HidFlasher
import asia.pieblock.toolchain.IntelHexValidator
import asia.pieblock.toolchain.ProcessOutput
import asia.pieblock.toolchain.ProcessRunner
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 演示固件、假 HID 设备与 Linux udev 支持的纯逻辑/离线测试（不启动真机）。 */
class DeploySupportTest {
    // ------------------------------------------------------------------ DemoMode

    @Test
    fun `demo mode parses common truthy values`() {
        assertTrue(DemoMode.enabled(env = "1", property = null))
        assertTrue(DemoMode.enabled(env = " true ", property = null))
        assertTrue(DemoMode.enabled(env = null, property = "YES"))
        assertTrue(DemoMode.enabled(env = null, property = "on"))
        assertFalse(DemoMode.enabled(env = "0", property = null))
        assertFalse(DemoMode.enabled(env = "off", property = null))
        assertFalse(DemoMode.enabled(env = null, property = null))
    }

    // ------------------------------------------------------------------ DemoFirmware

    @Test
    fun `demo hex is a valid application area image`() {
        val directory = Files.createTempDirectory("pieblock-demo-hex")
        try {
            val hexPath = directory.resolve(DemoFirmware.FILE_NAME)
            Files.writeString(hexPath, DemoFirmware.hexText(), Charsets.UTF_8)
            val validation = IntelHexValidator.validateApplication(hexPath.toString())
            assertTrue(validation.ok, validation.message)
            assertEquals(4, validation.image!!.bytes.size)
            assertEquals(0xFE0000L, validation.image!!.minAddress())
            assertEquals(0xFF0002L, validation.image!!.maxAddress())
            assertEquals(0x02, validation.image!!.bytes[0xFF0000L])
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `demo ensure writes matching sha and metadata`() {
        val directory = Files.createTempDirectory("pieblock-demo-firmware")
        try {
            val demo = DemoFirmware.ensure(directory)
            assertTrue(Files.isRegularFile(demo.hexPath))
            assertEquals(4, demo.artifact.byteCount)
            assertEquals(DemoFirmware.sha256Hex(DemoFirmware.hexText()), demo.artifact.hexSha256)
            assertEquals(64, demo.artifact.hexSha256.length)
            assertEquals("pieblock-demo", demo.artifact.compilerFingerprint)
            assertNull(demo.artifact.lastFlashedAt)
            assertTrue(demo.artifact.fingerprint.isNotEmpty())
            // SHA-256 对 LF/CRLF 归一化后一致。
            val crlf = DemoFirmware.hexText().replace("\n", "\r\n")
            assertEquals(demo.artifact.hexSha256, DemoFirmware.sha256Hex(crlf))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ FakeHidTransport

    private val demoImage = HexImage(
        mapOf(
            0xFE0000 to 0x00,
            0xFF0000 to 0x02,
            0xFF0001 to 0x00,
            0xFF0002 to 0x00,
        ),
    )

    @Test
    fun `fake device completes the flash state machine`() {
        val transport = FakeHidTransport()
        val events = mutableListOf<asia.pieblock.hid.FlashEvent>()
        val result = HidFlasher.flashWithTransport(
            image = demoImage,
            transport = transport,
            onEvent = { events.add(it) },
            reportGap = Duration.ZERO,
            writeAttempts = HidFlasher.DEFAULT_WRITE_ATTEMPTS,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertTrue(result.success, result.message)
        assertEquals(FlashStage.DONE, result.stage)
        assertEquals("烧录完成", result.message)
        assertTrue(events.any { it.stage == FlashStage.PROGRAMMING && it.current != null })
        val last = assertNotNull(events.lastOrNull())
        assertEquals(FlashStage.DONE, last.stage)
        assertTrue(transport.receivedFrames >= 5, "frames=${transport.receivedFrames}")
    }

    @Test
    fun `fake device reports no or multiple boards`() {
        val none = HidFlasher.flashWithTransport(
            demoImage,
            FakeHidTransport(devices = 0),
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(none.success)
        assertEquals(FlashStage.CONNECTING, none.stage)
        assertEquals("未找到处于 ISP 模式的主控板", none.message)

        val multiple = HidFlasher.flashWithTransport(
            demoImage,
            FakeHidTransport(devices = 2),
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(multiple.success)
        assertEquals("检测到多块主控板，请只连接一块", multiple.message)
    }

    @Test
    fun `fake device can simulate silent writes for retry demo`() {
        val transport = FakeHidTransport(respondToWrites = false)
        val events = mutableListOf<asia.pieblock.hid.FlashEvent>()
        val result = HidFlasher.flashWithTransport(
            image = demoImage,
            transport = transport,
            onEvent = { events.add(it) },
            reportGap = Duration.ZERO,
            writeAttempts = 3,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertTrue(events.any { it.message.contains("正在重发") }, events.toString())
        assertTrue(result.message.contains("可直接重试"), result.message)
    }

    // ------------------------------------------------------------------ UdevRuleSupport

    @Test
    fun `udev support detects linux and installed rule file`() {
        assertTrue(UdevRuleSupport.isLinux("Linux"))
        assertTrue(UdevRuleSupport.isLinux("linux 6.1.0"))
        assertFalse(UdevRuleSupport.isLinux("Windows 10"))
        assertFalse(UdevRuleSupport.isLinux("Mac OS X"))

        val directory = Files.createTempDirectory("pieblock-udev")
        try {
            val rule = directory.resolve(UdevRuleSupport.RULE_FILE_NAME)
            assertFalse(UdevRuleSupport.isInstalled(rule))
            Files.writeString(rule, "# rule", Charsets.UTF_8)
            assertTrue(UdevRuleSupport.isInstalled(rule))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `udev script is located by walking up directories`() {
        val directory = Files.createTempDirectory("pieblock-udev-script")
        try {
            val script = directory.resolve("tools/install_udev_rules.sh")
            Files.createDirectories(script.parent)
            Files.writeString(script, "#!/usr/bin/env bash\nexit 0\n", Charsets.UTF_8)
            val nested = Files.createDirectories(directory.resolve("app/build/tmp"))
            val located = UdevRuleSupport.locateInstallScript(start = nested, depth = 8)
            assertEquals(script, located)
            assertNull(UdevRuleSupport.locateInstallScript(start = Path.of("/tmp"), depth = 0))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `udev command and messages match documentation`() {
        val script = Path.of("/repo/tools/install_udev_rules.sh")
        assertEquals(listOf("pkexec", script.toAbsolutePath().toString()), UdevRuleSupport.installCommand(script))
        assertEquals("sudo /repo/tools/install_udev_rules.sh", UdevRuleSupport.commandLine(script))
        assertEquals("sudo tools/install_udev_rules.sh", UdevRuleSupport.commandLine(null))

        assertEquals(UdevOutcome.Success, UdevRuleSupport.outcomeFor(0, "[PASS] udev 规则已安装"))
        assertEquals(UdevOutcome.InstalledNoReload, UdevRuleSupport.outcomeFor(0, "未找到 udevadm（非 systemd 环境？）"))
        assertEquals(UdevOutcome.Canceled, UdevRuleSupport.outcomeFor(126, "Error executing command as another user: Request dismissed"))
        assertEquals(UdevOutcome.NotAuthorized, UdevRuleSupport.outcomeFor(1, "not authorized to perform operation"))
        assertEquals(UdevOutcome.TimedOut, UdevRuleSupport.outcomeFor(1, "authentication timed out"))
        assertEquals(UdevOutcome.Failed, UdevRuleSupport.outcomeFor(2, "permission denied"))

        assertTrue(UdevRuleSupport.message(UdevInstallResult(UdevOutcome.Success)).contains("已安装"))
        assertTrue(UdevRuleSupport.message(UdevInstallResult(UdevOutcome.MissingScript)).contains("install_udev_rules.sh"))
        val failed = UdevRuleSupport.message(UdevInstallResult(UdevOutcome.Failed, 2, "boom"))
        assertTrue(failed.contains("退出码 2"), failed)
        assertTrue(failed.contains("boom"), failed)
        assertTrue(UdevRuleSupport.isPkexecMissing(IOException("Cannot run program \"pkexec\": error=2, No such file or directory")))
        assertFalse(UdevRuleSupport.isPkexecMissing(IOException("permission denied")))
    }

    @Test
    fun `udev installer maps runner outcomes without touching the system`() {
        val directory = Files.createTempDirectory("pieblock-udev-installer")
        try {
            val rule = directory.resolve(UdevRuleSupport.RULE_FILE_NAME)
            val script = directory.resolve(UdevRuleSupport.SCRIPT_RELATIVE_PATH)
            Files.createDirectories(script.parent)
            Files.writeString(script, "#!/usr/bin/env bash\nexit 0\n", Charsets.UTF_8)
            val success = UdevRuleInstaller(
                runner = scriptedRunner(ProcessOutput(0, "[PASS] udev 规则已安装：/etc/udev/rules.d/x")),
                rulePath = rule,
                scriptLocator = { script },
                osName = "Linux",
            ).install()
            assertEquals(UdevOutcome.Success, success.outcome)
            assertEquals(script.toString(), success.scriptPath)

            val canceled = UdevRuleInstaller(
                runner = scriptedRunner(ProcessOutput(126, "Request dismissed")),
                rulePath = rule,
                scriptLocator = { script },
                osName = "Linux",
            ).install()
            assertEquals(UdevOutcome.Canceled, canceled.outcome)

            val missing = UdevRuleInstaller(
                runner = scriptedRunner(ProcessOutput(0, "")),
                rulePath = rule,
                scriptLocator = { null },
                osName = "Linux",
            ).install()
            assertEquals(UdevOutcome.MissingScript, missing.outcome)

            val unsupported = UdevRuleInstaller(
                runner = scriptedRunner(ProcessOutput(0, "")),
                rulePath = rule,
                scriptLocator = { script },
                osName = "Windows 10",
            ).install()
            assertEquals(UdevOutcome.Failed, unsupported.outcome)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun scriptedRunner(output: ProcessOutput): ProcessRunner = object : ProcessRunner {
        override fun run(
            executable: String,
            arguments: List<String>,
            workingDirectory: String?,
            onLine: (String) -> Unit,
        ): ProcessOutput = output

        override fun cancel() = Unit
    }
}
