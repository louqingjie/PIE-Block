package asia.pieblock.core.proposal

import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.validation.ProjectValidator

/**
 * 候选相对基线**新增**的 error 级校验问题。
 *
 * 工程可能本来就处于「没配置完」的状态（用户填到一半就保存），所以提案不以
 * 「整体无错误」为前提，只禁止 AI 让工程变差。比较键是 `字段路径 + 错误文案`：
 * 既有错误原样保留不算新增；同一字段换成另一种错误仍算新增。
 *
 * 与 Dart `newValidationErrors` 一致；校验规则本身由 `core-validation` 提供。
 */
fun newValidationErrors(base: ProjectConfig, candidate: ProjectConfig): List<ValidationIssue> {
    val baseline = errorIssues(base).map(::issueKey).toSet()
    return errorIssues(candidate).filter { issueKey(it) !in baseline }
}

/** 某个配置的全部 error 级校验问题（顺序沿用校验器输出顺序）。 */
internal fun errorIssues(config: ProjectConfig): List<ValidationIssue> =
    ProjectValidator.validate(config).issues.filter { it.severity == IssueSeverity.Error }

/** 问题比较键：`字段路径 + 错误文案`（Dart 用 `\u0000` 分隔，避免文案拼接歧义）。 */
private fun issueKey(issue: ValidationIssue): String = "${issue.fieldPath}\u0000${issue.message}"
