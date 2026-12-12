package asia.pieblock.app.proposal

import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.proposal.ProjectProposal
import asia.pieblock.core.proposal.encodeProposal
import asia.pieblock.core.proposal.sha256Hex
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/** 测试里固定的文档时间戳（避免测试依赖真实时钟）。 */
internal const val FIXED_TIMESTAMP: String = "2026-01-01T00:00:00.000Z"

/** 测试里固定的提案/撤销时钟。 */
internal val FIXED_NOW: Instant = Instant.parse("2026-01-01T00:00:00Z")

/** 构造一份步兵工程（默认 `ProjectDocument.create`，可选设置遥控器通道/死区）。 */
internal fun infantryDocument(channel: Int? = null, deadzone: Int? = null): ProjectDocument {
    val base = ProjectDocument.create(ProjectKind.Infantry, timestamp = FIXED_TIMESTAMP)
    if (channel == null && deadzone == null) return base
    val config = (base.config as InfantryConfig).copy(
        remote = RemoteConfig(channel = channel, deadzone = deadzone),
    )
    return base.copyWith(config = config)
}

/** 把工程写盘（规范格式 23 文本，与 [asia.pieblock.core.model.ProjectRepository.save] 一致）。 */
internal fun writeProject(path: Path, document: ProjectDocument) {
    Files.writeString(path, document.toFileText(), Charsets.UTF_8)
}

/** 读回磁盘工程。 */
internal fun readProject(path: Path): ProjectDocument =
    ProjectDocument.fromJson(Files.readString(path, Charsets.UTF_8))

/** 把提案编码后写到 `<工程>.proposed`。 */
internal fun writeProposal(projectPath: Path, proposal: ProjectProposal) {
    Files.writeString(
        ProposalInspector.pathFor(projectPath),
        encodeProposal(proposal),
        Charsets.UTF_8,
    )
}

/**
 * 用 core-proposal 的正式构建流程生成一份提案并写盘（顺带验证 baseSha256）。
 *
 * [baseSha256] 为 `null` 时取当前工程文件内容的 SHA-256；传旧哈希可构造「基于旧版本」。
 */
internal fun createProposalFile(
    projectPath: Path,
    base: ProjectDocument,
    candidate: ProjectDocument,
    baseSha256: String? = null,
): ProjectProposal {
    val proposal = ProjectProposal.create(
        base = base,
        candidateJson = candidate.toJsonValue(),
        baseSha256 = baseSha256 ?: sha256Hex(Files.readAllBytes(projectPath)),
        tool = "pieblock-cli/1.10.0",
        now = FIXED_NOW,
    )
    writeProposal(projectPath, proposal)
    return proposal
}

/**
 * 手工构造一份提案并写盘（绕过 CLI 的四道检查，用来测应用侧拒绝非法提案）。
 */
internal fun manualProposalFile(
    projectPath: Path,
    document: ProjectDocument,
    baseSha256: String = sha256Hex(Files.readAllBytes(projectPath)),
): ProjectProposal {
    val proposal = ProjectProposal(
        baseSha256 = baseSha256,
        createdAt = FIXED_NOW,
        tool = null,
        changedPaths = emptyList(),
        document = document,
    )
    writeProposal(projectPath, proposal)
    return proposal
}
