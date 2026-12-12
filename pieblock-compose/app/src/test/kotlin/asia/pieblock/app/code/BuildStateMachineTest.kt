package asia.pieblock.app.code

import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.BuildEvent
import asia.pieblock.toolchain.BuildEventLevel
import asia.pieblock.toolchain.BuildResult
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

/** 构建进度解析、构建状态机与产物展示口径的纯逻辑测试。 */
class BuildStateMachineTest {
    // ------------------------------------------------------------------ BuildStageProgress

    @Test
    fun `stage message with index yields determinate progress`() {
        val stage = BuildStageProgress.parse("[7/22] 编译 libraries/boards/src/Encoder.c")
        assertEquals(7, stage.index)
        assertEquals(22, stage.total)
        assertEquals("编译 libraries/boards/src/Encoder.c", stage.detail)
        assertTrue(stage.determinate)
        assertNotNull(stage.fraction)
        assertEquals(7f / 22f, stage.fraction!!, 0.0001f)
        assertEquals("7 / 22", stage.counter)
    }

    @Test
    fun `stage message without index is indeterminate`() {
        val stage = BuildStageProgress.parse("正在链接 ROBOMASTER_INFANTRY.hex…")
        assertNull(stage.index)
        assertNull(stage.total)
        assertFalse(stage.determinate)
        assertEquals("正在链接 ROBOMASTER_INFANTRY.hex…", stage.detail)
        assertEquals(BuildStageProgress(), BuildStageProgress.parse(null))
        assertEquals(BuildStageProgress(), BuildStageProgress.parse("  "))
    }

    @Test
    fun `zero total never reports determinate progress`() {
        val stage = BuildStageProgress.parse("[1/0] 空任务")
        assertEquals(1, stage.index)
        assertEquals(0, stage.total)
        assertNull(stage.fraction)
        assertNull(stage.counter)
    }

    // ------------------------------------------------------------------ 格式化

    @Test
    fun `duration formatting covers milliseconds seconds and minutes`() {
        assertEquals("—", BuildFormat.duration(null))
        assertEquals("842 ms", BuildFormat.duration(842))
        assertEquals("1.5 秒", BuildFormat.duration(1_500))
        assertEquals("2 秒", BuildFormat.duration(2_000))
        assertEquals("1 分 5 秒", BuildFormat.duration(65_000))
    }

    @Test
    fun `byte and hash formatting keeps readable precision`() {
        assertEquals("—", BuildFormat.bytes(null))
        assertEquals("512 字节", BuildFormat.bytes(512))
        assertEquals("4096 字节（4 KB）", BuildFormat.bytes(4_096))
        assertEquals("—", BuildFormat.shortHash(""))
        assertEquals("0123456789ab…", BuildFormat.shortHash("0123456789abcdef"))
        assertEquals("0123456789ab", BuildFormat.shortHash("0123456789ab"))
    }

    @Test
    fun `last log line prefers the last non-blank content`() {
        assertEquals("error: boom", BuildFormat.lastLogLine("info\n   \nerror: boom\n"))
        assertEquals("请查看编译日志", BuildFormat.lastLogLine("\n \n"))
    }

    // ------------------------------------------------------------------ 状态机

    private fun artifact(byteCount: Int = 4, warningCount: Int = 1): ToolchainArtifact =
        ToolchainArtifact(
            hexPath = "/tmp/pieblock-test/firmware.hex",
            hexSha256 = "0102030405",
            fingerprint = "fingerprint-0123456789",
            sourceSha256 = "source-hash",
            compiler = CompilerKind.Sdcc,
            compilerFingerprint = "compiler-fingerprint",
            templateVersion = "flutter_build_v5",
            builtAt = Instant.parse("2026-01-01T00:00:00Z"),
            byteCount = byteCount,
            warningCount = warningCount,
        )

    @Test
    fun `started build clears log and marks running`() {
        val seeded = CodeBuildState(
            status = BuildStatus.Success,
            log = listOf(asia.pieblock.ui.kit.BuildLogLine("旧日志", BuildLogTone.Output)),
            listing = "old listing",
            listingSource = "old source",
            artifact = artifact(),
        )
        val started = CodeBuildReducer.started(seeded, sourceCode = "new source", startedAtMillis = 100)
        assertEquals(BuildStatus.Running, started.status)
        assertTrue(started.log.isEmpty())
        assertEquals("new source", started.sourceCode)
        assertEquals("old listing", started.listing)
        assertNull(started.error)
        assertNull(started.durationMillis)
        assertTrue(started.running)
    }

    @Test
    fun `build event appends colored log and progress`() {
        val running = CodeBuildReducer.started(CodeBuildState(), "src", 0)
        val updated = CodeBuildReducer.event(
            running,
            BuildEvent(BuildStage.Compiling, "[7/22] 编译 main.c", BuildEventLevel.Info, 7, 22),
        )
        assertEquals(1, updated.log.size)
        assertEquals("[7/22] 编译 main.c", updated.log.first().text)
        assertEquals(BuildLogTone.Info, updated.log.first().tone)
        assertEquals(7f / 22f, updated.progress!!, 0.0001f)
        assertEquals(7, updated.stage.index)
        assertEquals(22, updated.stage.total)

        val warning = CodeBuildReducer.event(
            updated,
            BuildEvent(BuildStage.Compiling, "warning: unused", BuildEventLevel.Warning, null, null),
        )
        assertEquals(BuildLogTone.Warning, warning.log.last().tone)
        assertEquals(updated.progress, warning.progress)
    }

    @Test
    fun `stale event after finish is ignored`() {
        val finished = CodeBuildReducer.started(CodeBuildState(), "src", 0).copy(status = BuildStatus.Success)
        assertSame(finished, CodeBuildReducer.event(finished, BuildEvent(BuildStage.Done, "late", BuildEventLevel.Info, null, null)))
    }

    @Test
    fun `successful result stores listing artifact and hex`() {
        val running = CodeBuildReducer.started(CodeBuildState(), "src", 1_000)
        val result = BuildResult(
            success = true,
            log = "准备\n编译完成",
            artifact = artifact(byteCount = 128),
            exitCode = 0,
            listing = padPrefix("00FE00 02 00 00   [4]     1") + "mov dptr,#0x0000",
        )
        val hex = HexCheck(ok = true, message = "HEX 布局有效，共 4 字节", byteCount = 4)
        val finished = CodeBuildReducer.finished(running, result, durationMillis = 2_500, hex = hex)
        assertEquals(BuildStatus.Success, finished.status)
        assertTrue(finished.hasListing)
        assertEquals("src", finished.listingSource)
        assertNull(finished.listingError)
        assertEquals(128, finished.artifact!!.byteCount)
        assertEquals(hex, finished.hex)
        assertEquals(2_500, finished.durationMillis)
        assertEquals(0, finished.exitCode)
        assertFalse(finished.canceled)
        assertNull(finished.error)
        assertEquals(BuildStatus.Success, finished.panelStatus)
        assertEquals(1f, finished.progress)
    }

    @Test
    fun `success without listing records actionable listing error`() {
        val running = CodeBuildReducer.started(CodeBuildState(), "src", 0)
        val result = BuildResult(success = true, log = "复用已有构建产物", artifact = artifact())
        val finished = CodeBuildReducer.finished(running, result, durationMillis = 10, hex = null)
        assertEquals(BuildStatus.Success, finished.status)
        assertFalse(finished.hasListing)
        assertNotNull(finished.listingError)
        assertTrue(finished.listingError!!.contains("main.rst"), finished.listingError)
    }

    @Test
    fun `failed result surfaces first error and keeps panel failed`() {
        val running = CodeBuildReducer.started(CodeBuildState(), "src", 0)
        val result = BuildResult(
            success = false,
            log = "编译开始\nmain.c(12): error 101: something\n编译失败",
            exitCode = 1,
        )
        val finished = CodeBuildReducer.finished(running, result, durationMillis = 900, hex = null)
        assertEquals(BuildStatus.Failed, finished.status)
        assertEquals("main.c(12): error 101: something", finished.error)
        assertEquals(1, finished.exitCode)
        assertEquals(BuildStatus.Failed, finished.panelStatus)
    }

    @Test
    fun `canceled result marks canceled and failed`() {
        val running = CodeBuildReducer.started(CodeBuildState(), "src", 0)
        val result = BuildResult(success = false, log = "", canceled = true)
        val canceled = CodeBuildReducer.finished(running, result, durationMillis = 300, hex = null)
        assertEquals(BuildStatus.Failed, canceled.status)
        assertEquals("已取消编译", canceled.error)
        assertTrue(canceled.canceled)

        val manual = CodeBuildReducer.canceled(
            CodeBuildReducer.started(CodeBuildState(), "src", 0),
            durationMillis = 120,
        )
        assertTrue(manual.canceled)
        assertEquals("已取消编译", manual.error)
        assertEquals(120, manual.durationMillis)
    }

    @Test
    fun `exception path stores message without throwing`() {
        val failed = CodeBuildReducer.failed(
            CodeBuildReducer.started(CodeBuildState(), "src", 0),
            message = "发布包缺少 C251 工具链资源",
            durationMillis = 42,
        )
        assertEquals(BuildStatus.Failed, failed.status)
        assertEquals("发布包缺少 C251 工具链资源", failed.error)
        assertEquals(42, failed.durationMillis)
        assertFalse(failed.running)
    }

    @Test
    fun `listing reuse only for same source when idle`() {
        val state = CodeBuildState(
            status = BuildStatus.Success,
            listing = "listing",
            listingSource = "source-a",
        )
        assertTrue(CodeBuildReducer.canReuseListing(state, "source-a"))
        assertFalse(CodeBuildReducer.canReuseListing(state, "source-b"))
        assertFalse(CodeBuildReducer.canReuseListing(state.copy(status = BuildStatus.Running), "source-a"))
    }

    // ------------------------------------------------------------------ 产物展示

    @Test
    fun `artifact details expose size hex duration and warnings`() {
        val details = FirmwareToolchain.artifactDetails(
            artifact = artifact(byteCount = 4_096, warningCount = 2),
            hex = HexCheck(ok = true, message = "HEX 布局有效，共 4096 字节", byteCount = 4_096),
            durationMillis = 1_200,
            listing = ListingDocument.parse(
                padPrefix("00FE00 02 00 00   [4]     1") + "mov dptr,#0x0000",
            ),
        )
        val labels = details.map { it.label }
        assertTrue(labels.contains("固件大小"), labels.toString())
        assertTrue(labels.contains("HEX 校验"))
        assertTrue(labels.contains("构建耗时"))
        assertTrue(labels.contains("编译警告"))
        assertTrue(labels.contains("汇编列表"))
        assertEquals("4096 字节（4 KB）", details.first { it.label == "固件大小" }.value)
        assertEquals("1.2 秒", details.first { it.label == "构建耗时" }.value)
    }

    @Test
    fun `checkHex reports missing files without throwing`() {
        val missing = FirmwareToolchain.checkHex("/tmp/pieblock-does-not-exist/firmware.hex")
        assertFalse(missing.ok)
        assertTrue(missing.message.contains("不存在"), missing.message)
        assertFalse(FirmwareToolchain.checkHex(null).ok)
    }

    private fun padPrefix(prefix: String): String = prefix.padEnd(40, ' ')
}
