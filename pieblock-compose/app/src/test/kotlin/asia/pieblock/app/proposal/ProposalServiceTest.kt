package asia.pieblock.app.proposal

import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectRepository
import asia.pieblock.core.model.dartStringOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * 提案服务的端到端逻辑测试：临时目录 + 内存假主机 + 注入假时钟。
 *
 * 覆盖：轮询检测/提案消失、接受写盘、6 秒撤销窗口、撤销恢复、用户编辑后快照失效、
 * 丢弃写 `.result` 并删除提案、写盘失败回滚并保留提案。
 */
class ProposalServiceTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-proposal-service")
    private lateinit var projectPath: Path
    private lateinit var base: ProjectDocument
    private lateinit var host: FakeProposalHost
    private lateinit var scope: CoroutineScope
    private lateinit var service: ProposalService
    private var fakeNow: Instant = FIXED_NOW

    @BeforeTest
    fun setUp() {
        projectPath = tempDirectory.resolve("robot.pieproj")
        base = infantryDocument()
        writeProject(projectPath, base)
        host = FakeProposalHost(base, projectPath)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        service = ProposalService(
            host = host,
            scope = scope,
            pollIntervalMillis = 20,
            now = { fakeNow },
        )
        // 服务默认就在监听当前工程；各用例写入提案文件后等轮询或强制 refresh 即可。
        service.watch(projectPath)
    }

    @AfterTest
    fun tearDown() {
        service.dispose()
        scope.cancel()
        tempDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `polling detects a proposal and clears it when the file is removed`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.watch(projectPath)
        withTimeout(3_000) {
            while (!service.inspection.hasPending) delay(10)
        }
        assertEquals(ProposalStatus.Pending, service.inspection.status)

        Files.delete(ProposalInspector.pathFor(projectPath))
        withTimeout(3_000) {
            while (service.inspection.hasPending) delay(10)
        }
        assertEquals(ProposalInspection.NONE, service.inspection)
    }

    @Test
    fun `refresh forces a re-inspection even when the signature is unchanged`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.watch(projectPath)
        service.refresh()
        assertTrue(service.inspection.hasPending)

        // 覆盖成另一份提案（通道 43），签名可能相同，强制刷新必须读到新内容。
        Files.delete(ProposalInspector.pathFor(projectPath))
        createProposalFile(projectPath, base, infantryDocument(channel = 43))
        service.refresh()
        assertEquals(
            listOf("remote.channel"),
            service.inspection.proposal!!.changedPaths,
        )
        assertEquals(
            43,
            ((service.inspection.proposal!!.document.config as InfantryConfig).remote?.channel),
        )
    }

    @Test
    fun `accept writes the project and starts a six second undo window`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.refresh()
        assertTrue(service.inspection.hasPending)

        assertEquals(ProposalApplyResult.Applied, service.accept())

        assertEquals(42, diskInfantryChannel())
        assertFalse(Files.exists(ProposalInspector.pathFor(projectPath)), "应用成功后应删除提案文件")
        val result = readResultFile()
        assertEquals("applied", result.dartStringOrNull("status"))
        assertTrue(service.canUndo())

        fakeNow = FIXED_NOW.plusSeconds(5)
        assertTrue(service.canUndo(), "5 秒仍在撤销窗口内")
        assertEquals(1_000L, service.undoRemainingMillis())

        fakeNow = FIXED_NOW.plusMillis(5_999)
        assertTrue(service.canUndo(), "窗口边界前 1ms 仍可撤销")
        assertEquals(1L, service.undoRemainingMillis())

        fakeNow = FIXED_NOW.plusSeconds(6)
        assertFalse(service.canUndo(), "恰好 6 秒窗口结束，撤销失效")
        assertEquals(0L, service.undoRemainingMillis())

        fakeNow = FIXED_NOW.plusSeconds(7)
        assertFalse(service.canUndo(), "7 秒已超出 6 秒撤销窗口")
        assertFalse(service.undo(), "窗口过期后撤销必须失败")
        assertEquals(42, diskInfantryChannel(), "撤销失败不应改动磁盘")
        assertEquals(ProposalInspection.NONE, service.inspection)
    }

    @Test
    fun `undo within the window restores the previous document`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.refresh()
        assertEquals(ProposalApplyResult.Applied, service.accept())
        assertEquals(42, diskInfantryChannel())

        fakeNow = FIXED_NOW.plusSeconds(2)
        assertTrue(service.undo(), "2 秒内应能撤销")
        assertEquals(base, host.currentDocument)
        assertEquals(base, readProject(projectPath))
        assertNull(diskInfantryChannel(), "撤销应恢复应用前的通道值")
        assertNull(service.undoSnapshot)
        assertFalse(service.canUndo())
    }

    @Test
    fun `editing after apply invalidates the undo snapshot`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.refresh()
        assertEquals(ProposalApplyResult.Applied, service.accept())

        // 用户继续编辑（自动保存后磁盘也会变化），旧撤销快照不再安全。
        host.replaceDocument(infantryDocument(channel = 7))
        assertFalse(service.canUndo())
        assertFalse(service.undo())
        assertEquals(42, diskInfantryChannel(), "失效后撤销不应覆盖用户编辑")
    }

    @Test
    fun `discard writes the result file and removes the proposal`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.refresh()
        assertTrue(service.inspection.hasPending)

        service.discard()

        assertFalse(Files.exists(ProposalInspector.pathFor(projectPath)))
        assertEquals("discarded", readResultFile().dartStringOrNull("status"))
        assertEquals(ProposalInspection.NONE, service.inspection)
        assertNull(diskInfantryChannel(), "丢弃不应改动工程")
    }

    @Test
    fun `discard works for an invalid proposal file`() = runBlocking {
        // 坏 JSON：无法解析，但用户仍应能丢弃。
        Files.writeString(ProposalInspector.pathFor(projectPath), "{ 坏提案", Charsets.UTF_8)
        service.refresh()
        assertTrue(service.inspection.isInvalid)

        service.discard()
        assertFalse(Files.exists(ProposalInspector.pathFor(projectPath)))
        assertEquals("discarded", readResultFile().dartStringOrNull("status"))
        assertEquals(ProposalInspection.NONE, service.inspection)
    }

    @Test
    fun `failed save keeps the proposal and rolls back memory`() = runBlocking {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        service.refresh()
        host.failSaves = true

        assertEquals(ProposalApplyResult.Failed, service.accept())

        assertTrue(Files.exists(ProposalInspector.pathFor(projectPath)), "写盘失败时提案应保留")
        assertTrue(host.messages.any { it.startsWith("应用 AI 提案失败：") }, "应内联提示失败原因")
        assertEquals(base, host.currentDocument, "写盘失败应回滚内存文档")
        assertEquals(ProposalStatus.Pending, service.inspection.status)
        assertNull(diskInfantryChannel(), "磁盘应保持应用前内容")
    }

    @Test
    fun `accept without a pending proposal is unavailable`() = runBlocking {
        assertEquals(ProposalApplyResult.Unavailable, service.accept())
        assertFalse(service.canUndo())
        assertFalse(service.undo())
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private fun diskInfantryChannel(): Int? =
        ((readProject(projectPath).config as InfantryConfig).remote?.channel)

    private fun readResultFile() = JsonParser.parseObject(
        Files.readString(ProposalInspector.resultPathFor(projectPath), Charsets.UTF_8),
    )

    /** 内存假主机：写盘直接落临时目录，便于断言「应用是唯一写者」的落盘结果。 */
    private class FakeProposalHost(
        var document: ProjectDocument?,
        override val projectPath: Path,
    ) : ProposalHost {
        var failSaves: Boolean = false
        val messages: MutableList<String> = mutableListOf()

        override val currentDocument: ProjectDocument?
            get() = document

        override fun replaceDocument(document: ProjectDocument) {
            this.document = document
        }

        override suspend fun saveCurrentDocument(): String? {
            if (failSaves) return "磁盘写入失败（测试）"
            val current = document ?: return "没有可保存的文档"
            ProjectRepository().save(projectPath, current)
            return null
        }

        override fun reportMessage(text: String) {
            messages.add(text)
        }
    }
}
