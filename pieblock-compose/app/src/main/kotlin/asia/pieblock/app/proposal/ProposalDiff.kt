package asia.pieblock.app.proposal

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonNull
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import asia.pieblock.core.model.JsonWriter
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.proposal.ProposalChange
import asia.pieblock.core.proposal.diffConfigs

/** 差异行的按类型分组（「新增 / 删除 / 修改」）。 */
enum class ProposalChangeKind(val label: String) {
    /** 提案新增了字段（before 缺失）。 */
    Added("新增"),

    /** 提案删除了字段（after 缺失）。 */
    Removed("删除"),

    /** 字段值被修改。 */
    Modified("修改"),
}

/** 一组同类型改动。 */
data class ProposalChangeGroup(
    val kind: ProposalChangeKind,
    val changes: List<ProposalChange>,
)

/**
 * 计算当前工程配置与提案文档的逐字段差异（展示用）。
 *
 * 与 Dart 差异对话框一致：应用时会用同一套 [diffConfigs] 重新计算，不信任提案文件里的
 * `changedPaths` 摘要。
 */
fun proposalChanges(current: ProjectConfig, proposal: ProjectDocument): List<ProposalChange> =
    diffConfigs(current.toJson(), proposal.config.toJson())

/** 计算两份配置之间的逐字段差异。 */
fun proposalChanges(current: ProjectConfig, candidate: ProjectConfig): List<ProposalChange> =
    diffConfigs(current.toJson(), candidate.toJson())

/**
 * 判断一处改动的类型：before/after 缺失用 JSON `null` 表示（对齐 Dart）。
 *
 * 只展示叶子值差异，所以不会出现「两边都是 null」的项。
 */
fun classifyChange(change: ProposalChange): ProposalChangeKind = when {
    change.before is JsonNull && change.after !is JsonNull -> ProposalChangeKind.Added
    change.after is JsonNull && change.before !is JsonNull -> ProposalChangeKind.Removed
    else -> ProposalChangeKind.Modified
}

/**
 * 按改动类型分组，保持离开顺序（先出现的类型先展示）。
 *
 * @param changes 差异列表。
 */
fun groupChanges(changes: List<ProposalChange>): List<ProposalChangeGroup> {
    val groups = LinkedHashMap<ProposalChangeKind, MutableList<ProposalChange>>()
    for (change in changes) {
        groups.getOrPut(classifyChange(change)) { mutableListOf() }.add(change)
    }
    return groups.map { (kind, items) -> ProposalChangeGroup(kind, items) }
}

/**
 * 差异行里展示的 JSON 值文本（对齐 Flutter `ProposalDiffDialog._format`）：
 * - JSON `null` → `（空）`（表示该键不存在）；
 * - 字符串带引号（`"value"`）；
 * - 其它值用单行紧凑 JSON（`1.0`、`true`、`{"a":1}`、`[1,2]`）；
 * - 超过 [maxLength] 个字符截断成 `…`（Dart：157 个字符 + `…`）。
 */
fun formatProposalValue(value: JsonValue, maxLength: Int = 160): String {
    val text = when (value) {
        is JsonNull -> "（空）"
        is JsonString -> "\"${value.value}\""
        else -> compactJsonValue(value)
    }
    return if (text.length <= maxLength) text else text.substring(0, maxLength - 3) + "…"
}

/**
 * 单行紧凑 JSON 编码（等价 Dart `JsonEncoder().convert(value)`，无空格、数字形态一致）。
 *
 * 差异行只展示单个 JSON 值；多行缩进会把对话框撑得很高，所以单独实现紧凑形态。
 */
fun compactJsonValue(value: JsonValue): String = when (value) {
    JsonNull -> "null"
    is JsonBoolean -> if (value.value) "true" else "false"
    is JsonString -> JsonWriter.write(value)
    is JsonInteger -> value.value.toString()
    is JsonDecimal -> JsonWriter.formatDartDouble(value.value)
    is JsonArray -> value.items.joinToString(",", "[", "]") { compactJsonValue(it) }
    is JsonObject -> value.entries().joinToString(",", "{", "}") { (key, item) ->
        "${JsonWriter.write(JsonString(key))}:${compactJsonValue(item)}"
    }
}
