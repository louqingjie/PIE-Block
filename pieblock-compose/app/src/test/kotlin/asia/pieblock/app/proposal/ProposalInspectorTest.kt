package asia.pieblock.app.proposal

import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.proposal.sha256Hex
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 提案检测与拒绝规则测试（临时目录，真实文件系统）。
 *
 * 覆盖：无提案 / 合法提案 / 基于旧版本（stale）/ 未保存改动（dirty）/
 * 新增校验错误 / 工程类型不符 / 不支持 schema / JSON 损坏 / 非对象。
 */
class ProposalInspectorTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-proposal-inspector")
    private lateinit var projectPath: Path
    private lateinit var base: ProjectDocument

    @BeforeTest
    fun setUp() {
        projectPath = tempDirectory.resolve("robot.pieproj")
        base = infantryDocument()
        writeProject(projectPath, base)
    }

    @AfterTest
    fun tearDown() {
        tempDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `no proposal file reports none`() {
        assertEquals(ProposalInspection.NONE, ProposalInspector.inspect(projectPath, base))
    }

    @Test
    fun `valid proposal becomes pending with flags computed`() {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        val inspection = ProposalInspector.inspect(projectPath, base)

        assertEquals(ProposalStatus.Pending, inspection.status)
        assertTrue(inspection.hasPending)
        assertFalse(inspection.isInvalid)
        assertNotNull(inspection.proposal)
        assertFalse(inspection.stale, "工程没变过，不应标记为旧版本")
        assertFalse(inspection.dirty, "内存与磁盘一致，不应标记未保存改动")
        // 默认步兵工程本来就没配置完：remainingErrors 应大于 0，但不算「提案新增错误」。
        assertTrue(inspection.remainingErrors > 0, "默认步兵工程应有既有校验错误")
        assertEquals(ProposalInspector.pathFor(projectPath), inspection.proposalPath)
        assertEquals(
            listOf("remote.channel"),
            inspection.proposal!!.changedPaths,
        )
    }

    @Test
    fun `stale when project was saved after proposal was generated`() {
        val shaOfFirstVersion = sha256Hex(Files.readAllBytes(projectPath))
        createProposalFile(
            projectPath = projectPath,
            base = base,
            candidate = infantryDocument(channel = 42),
            baseSha256 = shaOfFirstVersion,
        )
        // 提案生成后工程又被保存过（通道改成 7）。
        val edited = infantryDocument(channel = 7)
        writeProject(projectPath, edited)

        val inspection = ProposalInspector.inspect(projectPath, edited)
        assertTrue(inspection.hasPending)
        assertTrue(inspection.stale, "baseSha256 与工程文件不一致应标记旧版本")
        assertFalse(inspection.dirty, "内存与磁盘一致")
    }

    @Test
    fun `dirty when in-memory document differs from disk`() {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        // 用户编辑了内存文档但还没保存（磁盘仍是 base）。
        val unsavedEdit = infantryDocument(channel = 7)

        val inspection = ProposalInspector.inspect(projectPath, unsavedEdit)
        assertTrue(inspection.hasPending)
        assertTrue(inspection.dirty, "内存与磁盘不一致应标记未保存改动")
        assertFalse(inspection.stale)
    }

    @Test
    fun `proposal introducing new validation errors is rejected`() {
        // 通道 999 超出 0–125：CLI 会在落盘前拒绝，这里绕过 CLI 校验模拟坏提案。
        manualProposalFile(projectPath, infantryDocument(channel = 999))

        val inspection = ProposalInspector.inspect(projectPath, base)
        assertTrue(inspection.isInvalid)
        val error = assertNotNull(inspection.error)
        assertTrue(error.startsWith("提案引入了 "), "文案应以「提案引入了 N 个新的校验错误」开头：$error")
        assertTrue(
            error.startsWith("提案引入了 1 个新的校验错误："),
            "应报告新增错误数量与首条文案：$error",
        )
        assertTrue(error.contains("遥控器通道号"), "文案应带上首个错误的校验信息：$error")
        assertEquals(ProposalInspector.pathFor(projectPath), inspection.proposalPath)
    }

    @Test
    fun `proposal with different project kind is rejected`() {
        manualProposalFile(
            projectPath,
            ProjectDocument.create(ProjectKind.Music, timestamp = FIXED_TIMESTAMP),
        )

        val inspection = ProposalInspector.inspect(projectPath, base)
        assertTrue(inspection.isInvalid)
        assertEquals("提案的工程类型与当前工程不一致", inspection.error)
    }

    @Test
    fun `unsupported schema is rejected with dart text`() {
        Files.writeString(ProposalInspector.pathFor(projectPath), """{"schema": 2}""", Charsets.UTF_8)

        val inspection = ProposalInspector.inspect(projectPath, base)
        assertTrue(inspection.isInvalid)
        assertEquals("提案格式版本 2 不受支持（本版本支持 1）", inspection.error)
    }

    @Test
    fun `broken json is rejected with format prefix`() {
        Files.writeString(ProposalInspector.pathFor(projectPath), "{ 这不是 JSON", Charsets.UTF_8)

        val inspection = ProposalInspector.inspect(projectPath, base)
        assertTrue(inspection.isInvalid)
        val error = assertNotNull(inspection.error)
        assertTrue(error.startsWith("提案格式错误："), "文案应带「提案格式错误：」前缀：$error")
    }

    @Test
    fun `json array root is rejected as not object`() {
        Files.writeString(ProposalInspector.pathFor(projectPath), "[1,2,3]", Charsets.UTF_8)

        val inspection = ProposalInspector.inspect(projectPath, base)
        assertTrue(inspection.isInvalid)
        assertEquals("提案不是 JSON 对象", inspection.error)
    }

    @Test
    fun `signature combines modification time and size`() {
        createProposalFile(projectPath, base, infantryDocument(channel = 42))
        val file = ProposalInspector.pathFor(projectPath)
        val signature = assertNotNull(ProposalInspector.signatureOf(file))
        assertTrue(signature.endsWith(":${Files.size(file)}"), "签名应包含文件字节数：$signature")
        assertTrue(signature.substringBefore(':').toLongOrNull() != null, "签名应包含修改时间毫秒：$signature")
    }
}
