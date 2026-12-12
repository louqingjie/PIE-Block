package asia.pieblock.core.proposal

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import asia.pieblock.core.model.JsonWriter
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectFormatException
import asia.pieblock.core.model.dartStringOrNull
import asia.pieblock.core.model.dartToString
import asia.pieblock.core.model.jsonObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * AI 改动提案：CLI 生成、应用确认后写入，应用始终是工程文件的唯一写者。
 *
 * 设计与 Dart `packages/pieblock_core/lib/src/proposal.dart` 对齐：
 * - 提案是独立文件，放在工程旁边（`<工程>.proposed`），AI 永远不直接改 `.pieproj`；
 * - 提案带 [ProjectProposal.baseSha256]，应用可以判断它是否基于旧版本；
 * - 「往返核对」保证模型写下的字段值能被项目模型原样读回，避免枚举拼错被静默回退成
 *   默认值；未知字段也会被拒绝；
 * - diff 只用于展示与摘要，应用会重新计算，不信任文件里的 `changedPaths`。
 */

/** 提案文件格式版本。 */
const val PROPOSAL_SCHEMA: Int = 1

/** 提案文件的 `kind` 标记，用来和普通 JSON 区分。 */
const val PROPOSAL_KIND: String = "pieblock-proposal"

/** 提案文件后缀：`robot.pieproj.proposed`。 */
const val PROPOSAL_SUFFIX: String = ".proposed"

/** 应用处理完提案后写回的结果文件后缀：`robot.pieproj.proposed.result`。 */
const val PROPOSAL_RESULT_SUFFIX: String = ".result"

/** 工程对应的提案文件路径。 */
fun proposalPathFor(projectPath: String): String = "$projectPath$PROPOSAL_SUFFIX"

/** 工程对应的提案结果文件路径。 */
fun proposalResultPathFor(projectPath: String): String = "$projectPath$PROPOSAL_SUFFIX$PROPOSAL_RESULT_SUFFIX"

private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")

/**
 * 提案构建或解析失败。
 *
 * [code] 供 CLI 映射退出码、供应用展示：
 * - `unsupported_schema` / `invalid_document`：文件结构问题；
 * - `kind_mismatch`：候选工程类型与目标工程不一致；
 * - `unroundtripped_value`：字段值无法被项目模型原样读回（拼错、类型不对等）；
 * - `invalid_config`：候选**新增**了 error 级校验问题；
 * - `empty_changes`：候选与目标没有差异。
 *
 * [fields] 是出问题的字段路径，便于 CLI 直接打印给 Agent。
 */
class ProposalException(
    val code: String,
    override val message: String,
    val fields: List<String> = emptyList(),
) : Exception(message) {
    /** 对齐 Dart `toString() => message`（CLI 直接打印文案，不带异常类名前缀）。 */
    override fun toString(): String = message
}

/**
 * 一处配置改动（用于展示）。
 *
 * [before] / [after] 是 JSON 值；缺失的键用 `JsonNull` 表示（对齐 Dart 的 `null`）。
 */
data class ProposalChange(
    val path: String,
    val before: JsonValue,
    val after: JsonValue,
) {
    fun toJson(): JsonObject = jsonObject {
        put("path", path)
        put("before", before)
        put("after", after)
    }
}

/** 一份 AI 改动提案。 */
data class ProjectProposal(
    /** 提案生成时工程文件内容的 SHA-256。 */
    val baseSha256: String,
    /** 提案生成时间（UTC）。 */
    val createdAt: Instant,
    /** 生成提案的工具标识（例如 `pieblock-cli/1.0.0`），可为空。 */
    val tool: String?,
    /** 摘要用的改动路径；应用展示时会重新计算。 */
    val changedPaths: List<String>,
    /** 提案建议的完整工程文档。 */
    val document: ProjectDocument,
) {
    /**
     * [createdAt] 的 Dart `DateTime.toIso8601String()` 形态（UTC，毫秒/微秒按 Dart 规则）。
     *
     * 供 CLI 的 `propose` JSON 输出（`createdAt.toIso8601String()`）与 UI 展示复用，
     * 避免各调用方各自拼时间格式。
     */
    val createdAtIso8601: String
        get() = formatProposalTimestamp(createdAt)

    /** 提案的 JSON 结构（键序即写出顺序，与 Dart `toJson()` 一致）。 */
    fun toJson(): JsonObject = jsonObject {
        put("schema", PROPOSAL_SCHEMA)
        put("kind", PROPOSAL_KIND)
        put("baseSha256", baseSha256)
        put("createdAt", formatProposalTimestamp(createdAt))
        putIfNotNull("tool", tool)
        putArray("changedPaths", changedPaths.map(::JsonString))
        put("document", document.toJsonValue())
    }

    companion object {
        /**
         * 从提案文件内容还原；结构不合法时抛 [ProposalException]。
         *
         * 对齐 Dart `ProjectProposal.fromJson(Map)`：
         * - `schema` 必须是 1（Dart `num ==` 语义，`1.0` 也算）；
         * - `kind` 必须是 `pieblock-proposal`；
         * - `baseSha256` 必须是 64 位小写十六进制；
         * - `document` 必须是对象，且能按 `.pieproj` 规则解析；
         * - `createdAt` 缺失/无法解析时回退到当前时间（Dart `DateTime.now().toUtc()`）；
         * - `changedPaths` 只保留字符串项（非列表视为空）。
         */
        fun fromJson(json: JsonObject): ProjectProposal {
            if (!jsonNumberEqualsInt(json["schema"], PROPOSAL_SCHEMA.toLong())) {
                val schema = json["schema"].dartToString() ?: "null"
                throw ProposalException(
                    "unsupported_schema",
                    "提案格式版本 $schema 不受支持（本版本支持 $PROPOSAL_SCHEMA）",
                )
            }
            if ((json["kind"] as? JsonString)?.value != PROPOSAL_KIND) {
                throw ProposalException("invalid_document", "不是 PIE-Block 改动提案文件")
            }
            val base = (json["baseSha256"] as? JsonString)?.value
            if (base == null || !SHA256_PATTERN.matches(base)) {
                throw ProposalException("invalid_document", "提案缺少合法的 baseSha256")
            }
            val rawDocument = json["document"] as? JsonObject
                ?: throw ProposalException("invalid_document", "提案缺少 document 对象")
            val document = parseDocument(rawDocument)
            // Dart：`DateTime.tryParse(json['createdAt']?.toString() ?? '')?.toUtc() ??
            // DateTime.now().toUtc()`（JSON null 与缺失都回退到 now）。
            val createdAt = parseProposalTimestamp(json["createdAt"].dartStringOrNull() ?: "")
                ?: Instant.now()
            val tool = json["tool"].dartStringOrNull()
            val changedPaths = when (val rawPaths = json["changedPaths"]) {
                is JsonArray -> rawPaths.items.mapNotNull { (it as? JsonString)?.value }
                else -> emptyList()
            }
            return ProjectProposal(
                baseSha256 = base,
                createdAt = createdAt,
                tool = tool,
                changedPaths = changedPaths,
                document = document,
            )
        }

        /**
         * 用候选文档构建提案。
         *
         * [candidateJson] 必须是完整的 `.pieproj` JSON；[baseSha256] 是目标工程文件字节的
         * SHA-256。失败时抛 [ProposalException]（候选文件本身无法解析时也是它）。
         *
         * 检查顺序与 Dart 一致：结构 → 类型一致 → 往返核对 → 不新增 error → 有差异。
         */
        fun create(
            base: ProjectDocument,
            candidateJson: JsonObject,
            baseSha256: String,
            tool: String? = null,
            now: Instant? = null,
        ): ProjectProposal {
            val candidate = parseDocument(candidateJson)
            if (candidate.kind != base.kind) {
                throw ProposalException(
                    "kind_mismatch",
                    "候选工程类型（${candidate.kind.wireName}）与目标工程（${base.kind.wireName}）不一致",
                )
            }
            val rawConfig = candidateJson["config"] as? JsonObject
                ?: throw ProposalException("invalid_document", "候选工程缺少 config 对象")
            val fields = findUnroundtrippedFields(rawConfig, candidate.config.toJson())
            if (fields.isNotEmpty()) {
                throw ProposalException(
                    "unroundtripped_value",
                    "以下字段的取值无法被项目模型接受（拼写错误或类型不匹配）",
                    fields = fields,
                )
            }
            val newErrors = newValidationErrors(base = base.config, candidate = candidate.config)
            if (newErrors.isNotEmpty()) {
                val baseErrorCount = errorIssues(base.config).size
                throw ProposalException(
                    "invalid_config",
                    "候选引入了 ${newErrors.size} 个新的校验错误（工程原有 $baseErrorCount 个错误不算在内）",
                    fields = newErrors.map { it.fieldPath },
                )
            }
            val changes = diffConfigs(base.config.toJson(), candidate.config.toJson())
            if (changes.isEmpty()) {
                throw ProposalException("empty_changes", "候选配置与当前工程没有差异")
            }
            return ProjectProposal(
                baseSha256 = baseSha256,
                // Dart DateTime 只有微秒精度；截断保证时间戳与 Dart 写出形态一致。
                createdAt = (now ?: Instant.now()).truncatedTo(ChronoUnit.MICROS),
                tool = tool,
                changedPaths = changes.map { it.path },
                document = candidate,
            )
        }

        /**
         * 解析提案里的工程文档（对齐 Dart `_parseDocument`）：JSON 结构错误 → `invalid_document`。
         */
        private fun parseDocument(json: JsonObject): ProjectDocument = try {
            ProjectDocument.fromJson(json)
        } catch (error: ProjectFormatException) {
            throw ProposalException("invalid_document", error.message ?: "")
        } catch (error: Exception) {
            throw ProposalException(
                "invalid_document",
                "工程内容无法解析：${error.message ?: error.toString()}",
            )
        }
    }
}

/** 提案文件内容是否为合法提案（供应用快速判断，异常信息可展示）。 */
fun isValidProposalJson(json: JsonObject): Boolean = try {
    ProjectProposal.fromJson(json)
    true
} catch (_: ProposalException) {
    false
}

/** 把提案 JSON 编码成写入文件的文本（带缩进，便于用户直接查看；末尾带换行）。 */
fun encodeProposal(proposal: ProjectProposal): String = JsonWriter.write(proposal.toJson()) + "\n"
