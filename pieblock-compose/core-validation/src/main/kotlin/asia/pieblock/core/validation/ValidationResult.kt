package asia.pieblock.core.validation

import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.jsonObject

/**
 * 校验结果（对齐 Dart 控制器侧把「全量问题」与「检查页-遥控器与底盘」子集
 * 分开使用的习惯）。
 *
 * [issues] 是 `ProjectValidator.validate(config)` 的完整列表；[remoteIssues] 是其中
 * `stepId == "remote"` 的子集（机器人工程的「遥控器与底盘」步骤；非机器人工程为空）。
 * 两个列表的元素与 Dart `ValidationIssue` 逐字段一致（`severity` / `kind` /
 * `fieldPath` / `message` / `stepId`）。
 */
data class ValidationResult(
    val issues: List<ValidationIssue>,
    val remoteIssues: List<ValidationIssue>,
) {
    val errorCount: Int get() = issues.count { it.severity == IssueSeverity.Error }

    val warningCount: Int get() = issues.count { it.severity == IssueSeverity.Warning }

    val hasErrors: Boolean get() = errorCount > 0

    /** 没有任何问题时为 true（可以生成代码/烧录）。 */
    val ok: Boolean get() = issues.isEmpty()

    /** golden/CLI 序列化形态：`{ "issues": [...], "remoteIssues": [...] }`。 */
    fun toJson(): JsonObject = jsonObject {
        putArray("issues", issues.map { it.toJsonValue() })
        putArray("remoteIssues", remoteIssues.map { it.toJsonValue() })
    }

    override fun toString(): String = toJson().toString()
}

/** 一条校验问题的 golden 序列化形态（字段顺序与 Dart `_issueJson` 一致）。 */
fun ValidationIssue.toJsonValue(): JsonObject = jsonObject {
    put("severity", severity.wireName)
    put("kind", kind.wireName)
    put("fieldPath", fieldPath)
    put("message", message)
    put("stepId", stepId)
}
