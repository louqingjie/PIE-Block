package asia.pieblock.core.model

/** 校验问题级别（对齐 Dart `IssueSeverity`）。 */
enum class IssueSeverity(override val wireName: String) : WireEnum {
    Error("error"),
    Warning("warning"),
}

/**
 * 校验问题种类（对齐 Dart `ValidationIssueKind`）。
 *
 * `required`：该填没填；`invalid`：填了但值不合法。UI 的检查页按它决定提示文案前缀。
 */
enum class ValidationIssueKind(override val wireName: String) : WireEnum {
    Required("required"),
    Invalid("invalid"),
}

/**
 * 一条校验问题（对齐 Dart `ValidationIssue`）。
 *
 * [fieldPath] 是数据字段路径（如 `config.chassis.left_front.pin`），[stepId] 是
 * 问题所属向导步骤，便于检查页跳到对应步骤。
 */
data class ValidationIssue(
    val severity: IssueSeverity,
    val fieldPath: String,
    val message: String,
    val stepId: String,
    val kind: ValidationIssueKind = ValidationIssueKind.Invalid,
)
