package asia.pieblock.app.proposal

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonWriter
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectFormatException
import asia.pieblock.core.proposal.ProposalException
import asia.pieblock.core.proposal.ProjectProposal
import asia.pieblock.core.proposal.newValidationErrors
import asia.pieblock.core.proposal.proposalPathFor
import asia.pieblock.core.proposal.proposalResultPathFor
import asia.pieblock.core.proposal.sha256Hex
import asia.pieblock.core.validation.ProjectValidator
import java.nio.file.Files
import java.nio.file.Path

/**
 * 读取并评估工程旁边的 `<工程>.proposed` 提案文件（对齐 Dart `inspectProposalFile`）。
 *
 * 纯文件系统逻辑、没有轮询/状态，便于单测：给定「工程路径 + 当前内存文档」返回
 * [ProposalInspection]。提案服务（[ProposalService]）负责轮询与状态变更，本对象只做
 * 一次性的读盘与校验。
 *
 * 校验顺序对齐 Dart（任何一步失败都返回 invalid，且不修改任何文件）：
 * 1. 提案 JSON 必须是对象；
 * 2. `schema` / `kind` / `baseSha256` / `document` 结构（[ProjectProposal.fromJson]）；
 * 3. 提案的工程类型必须与当前工程一致；
 * 4. 候选**不得新增** error 级校验问题（工程本来就「配置到一半」时允许保留既有错误）；
 * 5. 计算 `stale`（`baseSha256` 与工程文件内容不一致）与 `dirty`（内存文档与磁盘不一致）。
 */
object ProposalInspector {
    /** 工程对应的提案文件路径：`<工程完整路径>.proposed`。 */
    fun pathFor(projectPath: Path): Path = Path.of(proposalPathFor(projectPath.toString()))

    /** 工程对应的提案结果文件路径：`<工程完整路径>.proposed.result`。 */
    fun resultPathFor(projectPath: Path): Path = Path.of(proposalResultPathFor(projectPath.toString()))

    /**
     * 提案文件的变更签名（`修改时间毫秒数:文件字节数`），用于避免重复解析。
     *
     * 对齐 Dart `_signature`；文件不存在或无法 `stat` 时返回 `null`。
     */
    fun signatureOf(proposalFile: Path): String? = try {
        val modified = Files.getLastModifiedTime(proposalFile).toMillis()
        val size = Files.size(proposalFile)
        "$modified:$size"
    } catch (_: Exception) {
        null
    }

    /**
     * 评估一份提案文件。
     *
     * @param projectPath 当前工程文件路径（提案文件就在它旁边）。
     * @param current 当前内存中的工程文档（用于类型一致性、新增错误与 dirty 判断）。
     * @return 提案状态；没有提案文件时返回 [ProposalInspection.NONE]。
     */
    fun inspect(projectPath: Path, current: ProjectDocument): ProposalInspection {
        val proposalPath = pathFor(projectPath)
        if (!Files.isRegularFile(proposalPath)) return ProposalInspection.NONE
        return try {
            val decoded = JsonParser.parse(Files.readString(proposalPath, Charsets.UTF_8))
            if (decoded !is JsonObject) {
                return invalid("提案不是 JSON 对象", proposalPath)
            }
            val proposal = ProjectProposal.fromJson(decoded)
            if (proposal.document.kind != current.kind) {
                return invalid("提案的工程类型与当前工程不一致", proposalPath)
            }
            // 工程可能本来就没配置完：只拒绝候选**新增**的校验错误。
            val newErrors = newValidationErrors(
                base = current.config,
                candidate = proposal.document.config,
            )
            if (newErrors.isNotEmpty()) {
                return invalid(
                    "提案引入了 ${newErrors.size} 个新的校验错误：${newErrors.first().message}",
                    proposalPath,
                )
            }
            val remainingErrors = ProjectValidator.validate(proposal.document.config).errorCount
            ProposalInspection(
                status = ProposalStatus.Pending,
                proposal = proposal,
                stale = isStale(projectPath, proposal.baseSha256),
                dirty = isDirty(projectPath, current),
                remainingErrors = remainingErrors,
                proposalPath = proposalPath,
            )
        } catch (error: ProposalException) {
            invalid(error.message, proposalPath)
        } catch (error: ProjectFormatException) {
            // Dart 侧 jsonDecode 抛 FormatException，文案前缀为「提案格式错误：」。
            invalid("提案格式错误：${error.message}", proposalPath)
        } catch (error: Exception) {
            invalid("提案无法读取：$error", proposalPath)
        }
    }

    /**
     * 提案是否基于旧版本工程：`baseSha256` 与工程文件当前内容不一致。
     *
     * 读不到工程文件时返回 `false`（对齐 Dart `_isStale` 的「尽力而为」）。
     */
    fun isStale(projectPath: Path, baseSha256: String): Boolean = try {
        sha256Hex(Files.readAllBytes(projectPath)) != baseSha256
    } catch (_: Exception) {
        false
    }

    /**
     * 是否有未保存的内存改动：内存文档的 config 与磁盘工程文件的 config 不一致。
     *
     * 与 Dart `_isDirty` 一样读盘比较（而不是用「是否触发了自动保存」标记），
     * 这样刚保存过的工程不会被误报；读盘失败时按「不可判定」返回 `false`。
     */
    fun isDirty(projectPath: Path, current: ProjectDocument): Boolean = try {
        val disk = readDocument(projectPath) ?: return false
        JsonWriter.write(disk.config.toJson()) != JsonWriter.write(current.config.toJson())
    } catch (_: Exception) {
        false
    }

    /** 读取磁盘上的工程文档；文件不存在/格式不合法返回 `null`。 */
    fun readDocument(projectPath: Path): ProjectDocument? = try {
        if (!Files.isRegularFile(projectPath)) {
            null
        } else {
            ProjectDocument.fromJson(Files.readString(projectPath, Charsets.UTF_8))
        }
    } catch (_: Exception) {
        null
    }

    private fun invalid(message: String, proposalPath: Path): ProposalInspection =
        ProposalInspection(
            status = ProposalStatus.Invalid,
            error = message,
            proposalPath = proposalPath,
        )
}
