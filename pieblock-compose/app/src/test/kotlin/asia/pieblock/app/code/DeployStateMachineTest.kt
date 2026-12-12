package asia.pieblock.app.code

import asia.pieblock.app.deploy.DeployActivity
import asia.pieblock.app.deploy.DeployReducer
import asia.pieblock.app.deploy.DeployUiState
import asia.pieblock.hid.FlashEvent
import asia.pieblock.hid.FlashResult
import asia.pieblock.hid.FlashStage
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildEventLevel
import asia.pieblock.toolchain.BuildStage
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.ui.kit.BuildLogTone
import asia.pieblock.ui.kit.BuildStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 烧录页状态机（构建与烧录事件）的纯逻辑测试；不启动真实设备/工具链。 */
class DeployStateMachineTest {
    private val artifact: ToolchainArtifact = ToolchainArtifact(
        hexPath = "/tmp/pieblock-test/firmware.hex",
        hexSha256 = "abc123",
        fingerprint = "fp",
        sourceSha256 = "src",
        compiler = CompilerKind.Sdcc,
        compilerFingerprint = "cf",
        templateVersion = "flutter_build_v5",
        builtAt = Instant.parse("2026-01-01T00:00:00Z"),
        byteCount = 4_096,
        warningCount = 2,
    )

    @Test
    fun `preparing then prepared with fresh artifact`() {
        val preparing = DeployReducer.preparing(DeployUiState())
        assertEquals(DeployActivity.Preparing, preparing.activity)
        assertTrue(preparing.busy)

        val hex = HexCheck(ok = true, message = "HEX 布局有效，共 4096 字节", byteCount = 4_096)
        val prepared = DeployReducer.prepared(preparing, artifact, hex)
        assertEquals(DeployActivity.Idle, prepared.activity)
        assertEquals(artifact, prepared.artifact)
        assertEquals(hex, prepared.hex)
        assertTrue(prepared.canFlash)
        assertTrue(prepared.message!!.contains("可直接烧录"), prepared.message)
        assertEquals(BuildStatus.Success, prepared.buildPanelStatus)
    }

    @Test
    fun `prepare without matching artifact asks for a build first`() {
        val prepared = DeployReducer.prepared(DeployReducer.preparing(DeployUiState()), null, null)
        assertNull(prepared.artifact)
        assertFalse(prepared.canFlash)
        assertTrue(prepared.message!!.contains("请先编译"), prepared.message)
        assertEquals(BuildStatus.Idle, prepared.buildPanelStatus)
    }

    @Test
    fun `prepare failure keeps readable reason and clears artifact`() {
        val failed = DeployReducer.prepareFailed(
            DeployUiState(artifact = artifact, hex = HexCheck(true, "ok")),
            "Keil 目录无效或缺少 C251",
        )
        assertEquals(DeployActivity.Idle, failed.activity)
        assertNull(failed.artifact)
        assertNull(failed.hex)
        assertEquals("Keil 目录无效或缺少 C251", failed.message)
    }

    @Test
    fun `build events append log and progress only while building`() {
        val building = DeployReducer.buildStarted(DeployUiState(artifact = artifact))
        assertEquals(DeployActivity.Building, building.activity)
        assertTrue(building.log.isEmpty())
        assertFalse(building.canFlash)

        val updated = DeployReducer.buildEvent(
            building,
            BuildEvent(BuildStage.Compiling, "[7/22] 编译 main.c", BuildEventLevel.Info, 7, 22),
        )
        assertEquals(1, updated.log.size)
        assertEquals(7f / 22f, updated.progress!!, 0.0001f)
        assertEquals("[7/22] 编译 main.c", updated.message)

        // 构建结束后迟到的事件被丢弃（避免状态回退到 Running）。
        val finished = DeployReducer.buildFinished(
            updated,
            artifact = artifact,
            hex = HexCheck(true, "ok"),
            durationMillis = 1_500,
            success = true,
        )
        val stale = DeployReducer.buildEvent(
            finished,
            BuildEvent(BuildStage.Done, "late", BuildEventLevel.Info, null, null),
        )
        assertSame(finished, stale)
    }

    @Test
    fun `build finished success shows artifact details and failure clears them`() {
        val success = DeployReducer.buildFinished(
            DeployReducer.buildStarted(DeployUiState()),
            artifact = artifact,
            hex = HexCheck(true, "HEX 布局有效，共 4096 字节", 4_096),
            durationMillis = 2_500,
            success = true,
            logText = "准备\n编译 libraries/…\n编译完成",
        )
        assertEquals(DeployActivity.Idle, success.activity)
        assertEquals(artifact, success.artifact)
        assertEquals(2_500, success.durationMillis)
        assertEquals(3, success.log.size)
        assertEquals("编译成功，可以烧录或导出 HEX", success.message)
        assertEquals(BuildStatus.Success, success.buildPanelStatus)

        val failure = DeployReducer.buildFinished(
            DeployReducer.buildStarted(DeployUiState(artifact = artifact)),
            artifact = null,
            hex = null,
            durationMillis = 800,
            success = false,
            logText = "error: boom",
        )
        assertNull(failure.artifact)
        assertNull(failure.hex)
        assertEquals(1, failure.log.size)
        assertEquals("编译失败，请查看构建日志", failure.message)
        assertEquals(BuildStatus.Failed, failure.buildPanelStatus)
    }

    @Test
    fun `license failure flag is propagated on build finish`() {
        val failed = DeployReducer.buildFinished(
            DeployReducer.buildStarted(DeployUiState()),
            artifact = null,
            hex = null,
            durationMillis = 100,
            success = false,
            licenseFailure = true,
        )
        assertTrue(failed.licenseFailure)
    }

    @Test
    fun `flash events update progress and final success resets device count`() {
        val flashing = DeployReducer.flashStarted(
            DeployReducer.buildFinished(
                DeployReducer.buildStarted(DeployUiState()),
                artifact,
                HexCheck(true, "ok"),
                1_000,
                success = true,
            ),
        )
        assertEquals(DeployActivity.Flashing, flashing.activity)
        assertEquals(0f, flashing.progress)
        assertFalse(flashing.canFlash)

        val programming = DeployReducer.flashEvent(
            flashing,
            FlashEvent(FlashStage.PROGRAMMING, "正在写入固件 3/10", current = 3, total = 10),
        )
        assertEquals(0.3f, programming.progress!!, 0.0001f)
        assertEquals("正在写入固件 3/10", programming.message)
        assertEquals(BuildLogTone.Info, programming.log.last().tone)

        val now = Instant.parse("2026-01-02T03:04:05Z")
        val done = DeployReducer.flashFinished(
            programming,
            FlashResult(success = true, stage = FlashStage.DONE, message = "烧录完成"),
            durationMillis = 6_330,
            now = now,
        )
        assertEquals(DeployActivity.Idle, done.activity)
        assertNull(done.progress)
        assertEquals(0, done.deviceCount)
        assertEquals(now, done.artifact!!.lastFlashedAt)
        assertEquals("烧录完成", done.message)
    }

    @Test
    fun `flash failure keeps artifact and device count`() {
        val flashing = DeployReducer.flashStarted(DeployUiState(artifact = artifact, deviceCount = 1))
        val failed = DeployReducer.flashFinished(
            flashing,
            FlashResult(
                success = false,
                stage = FlashStage.PROGRAMMING,
                message = "烧录中断：第 3/10 块（写入 0x0100）无响应，设备仍在 ISP 模式，可直接重试",
            ),
            durationMillis = 3_000,
        )
        assertEquals(DeployActivity.Idle, failed.activity)
        assertEquals(1, failed.deviceCount)
        assertNull(failed.artifact!!.lastFlashedAt)
        assertTrue(failed.message!!.contains("可直接重试"), failed.message)
    }

    @Test
    fun `device polling does not disturb busy activities`() {
        val building = DeployReducer.buildStarted(DeployUiState())
        assertSame(building, DeployReducer.devicesChanged(building, 1))
        val idle = DeployReducer.devicesChanged(DeployUiState(), 2)
        assertEquals(2, idle.deviceCount)
        assertEquals("检测到 2 块主控板，请只保留一块", idle.deviceLabel)
        assertEquals("未检测到 ISP 主控板", DeployUiState().deviceLabel)
        assertEquals("已检测到 1 块 ISP 主控板", DeployUiState(deviceCount = 1).deviceLabel)
    }

    @Test
    fun `flash tone classifies success warnings and failures`() {
        assertEquals(
            BuildLogTone.Success,
            DeployReducer.flashTone(FlashEvent(FlashStage.DONE, "烧录完成，主控板已运行新程序")),
        )
        assertEquals(
            BuildLogTone.Warning,
            DeployReducer.flashTone(FlashEvent(FlashStage.CANCELED, "已取消烧录")),
        )
        assertEquals(
            BuildLogTone.Error,
            DeployReducer.flashTone(FlashEvent(FlashStage.CONNECTING, "未找到处于 ISP 模式的主控板")),
        )
        assertEquals(
            BuildLogTone.Info,
            DeployReducer.flashTone(FlashEvent(FlashStage.ERASING, "正在擦除主控板程序区…")),
        )
    }

    @Test
    fun `compiler selection clears stale artifact`() {
        val keil = DeployReducer.selectCompiler(DeployUiState(artifact = artifact), CompilerKind.Keil)
        assertEquals(CompilerKind.Keil, keil.compiler)
        assertNull(keil.artifact)
        assertNull(keil.hex)
        assertSame(keil, DeployReducer.selectCompiler(keil, CompilerKind.Keil))
    }

    @Test
    fun `cancel and udev helpers update state`() {
        val canceled = DeployReducer.canceled(DeployReducer.buildStarted(DeployUiState()))
        assertEquals(DeployActivity.Idle, canceled.activity)
        assertEquals("已取消当前任务", canceled.message)

        val scanned = DeployReducer.udevScan(DeployUiState(), installed = false)
        assertFalse(scanned.udevInstalled!!)
        assertFalse(scanned.udevInstalling)
        val installing = DeployReducer.udevInstalling(DeployUiState(), true)
        assertTrue(installing.udevInstalling)
        val result = DeployReducer.udevResult(installing, "规则已安装")
        assertEquals("规则已安装", result.udevMessage)
        assertFalse(result.udevInstalling)
        assertNotNull(DeployReducer.message(DeployUiState(), "hello").message)
    }
}
