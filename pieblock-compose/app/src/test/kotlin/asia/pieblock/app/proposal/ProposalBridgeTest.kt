package asia.pieblock.app.proposal

import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.navigation.AppScreenRegistry
import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.ProposalBridge
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.ProjectKind
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 接线测试：`ProposalUi` ↔ 外壳 `ProposalBridge` ↔ 真实 [AppController]。
 *
 * 验证根协调者接线所需的三件事：安装幂等、`ProposalBridge.dispatch` 能触发检测、
 * 应用/撤销通过控制器原子写盘（应用是工程文件的唯一写者）。
 */
class ProposalBridgeTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-proposal-bridge")
    private var controller: AppController? = null
    private var projectPath: Path = tempDirectory.resolve("robot.pieproj")

    @AfterTest
    fun tearDown() {
        controller?.let(ProposalUi::uninstall)
        tempDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `install is idempotent and registers the shell bridge listener`() = runBlocking {
        val app = AppController(this, settingsStore = SettingsStore(tempDirectory.resolve("settings.json")))
        controller = app
        assertTrue(app.createProject(projectPath, ProjectKind.Infantry))
        assertTrue(app.state.hasProject)

        val service = ProposalUi.install(app)
        assertSame(service, ProposalUi.install(app), "重复安装应返回同一服务")
        assertSame(service, ProposalUi.serviceFor(app))
        assertNotNull(ProposalBridge.installed, "install 应把 ProposalListener 注册到 ProposalBridge")
        Unit
    }

    @Test
    fun `dispatch detects proposal and apply undo go through the controller`() = runBlocking {
        val app = AppController(this, settingsStore = SettingsStore(tempDirectory.resolve("settings.json")))
        controller = app
        assertTrue(app.createProject(projectPath, ProjectKind.Infantry))
        val base = assertNotNull(app.state.document)
        val service = ProposalUi.install(app)

        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        // 模拟 CLI 落盘后外壳分发：服务应立即检测到提案（无需等轮询）。
        ProposalBridge.dispatch(projectPath, ProposalInspector.pathFor(projectPath))
        assertTrue(service.inspection.hasPending, "dispatch 后应检测到待确认提案")
        assertEquals(ProposalStatus.Pending, service.inspection.status)

        assertEquals(ProposalApplyResult.Applied, service.accept())
        assertEquals(42, controllerChannel(app), "应用后控制器内存应更新")
        assertEquals(42, diskChannel(), "应用后磁盘工程应更新")
        assertTrue(Files.exists(ProposalInspector.resultPathFor(projectPath)))

        assertTrue(service.undo(), "应用后窗口内应能撤销")
        assertNull(controllerChannel(app), "撤销后控制器内存应恢复")
        assertNull(diskChannel(), "撤销后磁盘工程应恢复")
        assertNull(service.undoSnapshot)
    }

    @Test
    fun `register wires the AI proposal route into the screen registry`() {
        val registry = AppScreenRegistry()
        ProposalUi.register(registry)
        assertEquals(listOf(AppRoute.Proposal), registry.routes)
        assertNotNull(registry.screenFor(AppRoute.Proposal))
    }

    @Test
    fun `banner summary line matches flutter wording`() {
        val proposal = infantryProposal(changedPaths = listOf("remote.channel", "chassis.enabled"))
        val plain = ProposalInspection(
            status = ProposalStatus.Pending,
            proposal = proposal,
            remainingErrors = 0,
        )
        assertEquals("AI 提交了改动提案：2 处改动", plain.summaryLine(proposal))

        val flagged = ProposalInspection(
            status = ProposalStatus.Pending,
            proposal = proposal,
            stale = true,
            dirty = true,
            remainingErrors = 3,
        )
        assertEquals(
            "AI 提交了改动提案：2 处改动（基于旧版本，你有未保存的改动，工程仍有 3 个错误）",
            flagged.summaryLine(proposal),
        )
    }

    // ------------------------------------------------------------------

    private fun controllerChannel(app: AppController): Int? =
        ((app.state.document?.config as? InfantryConfig)?.remote?.channel)

    private fun diskChannel(): Int? =
        ((readProject(projectPath).config as? InfantryConfig)?.remote?.channel)

    private fun infantryProposal(changedPaths: List<String>) = asia.pieblock.core.proposal.ProjectProposal(
        baseSha256 = "0".repeat(64),
        createdAt = FIXED_NOW,
        tool = null,
        changedPaths = changedPaths,
        document = infantryDocument(),
    )
}
