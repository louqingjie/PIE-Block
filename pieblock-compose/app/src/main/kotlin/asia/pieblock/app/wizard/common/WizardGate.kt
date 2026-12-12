package asia.pieblock.app.wizard.common

import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.ValidationIssueKind
import asia.pieblock.core.validation.ValidationResult

/**
 * 向导步骤推进与校验阻断的纯逻辑（无 Compose、无文件 IO，可直接单测）。
 *
 * 语义对齐 Flutter `AppController.goToStep`：
 * - 往回走/跳到已到过的步骤不受校验影响；
 * - 往前走时，`stepIndex <= 当前步骤` 的 **error** 会阻断推进，并跳到第一条错误所在步骤；
 * - 「检查与摘要」步骤之后（含检查页）展示全量问题，之前只展示「已尝试过该步」的必填问题
 *   （`visibleIssues`，对齐 Flutter 的 `validationAttemptedStepIds` 过滤）。
 *
 * 应用外壳（`AppController.goToStep`）只做边界检查，阻断策略由这里决定，页面调用方
 * 先用 [decide] 判定、再决定是否调用控制器。
 */
object WizardGate {
    /**
     * 问题所属步骤 → 下标。
     *
     * 未知步骤 ID（旧存档/未来规则）回退到「检查与摘要」，与 Flutter `_stepIndex` 一致。
     */
    fun stepIndex(kind: ProjectKind, stepId: String): Int =
        WizardSteps.indexOf(kind, stepId).let { if (it >= 0) it else WizardSteps.reviewIndex(kind) }

    /** 阻断当前步骤前进的问题：`error` 且所属步骤不晚于当前步骤。 */
    fun blockingIssues(
        kind: ProjectKind,
        currentIndex: Int,
        validation: ValidationResult,
    ): List<ValidationIssue> = validation.issues.filter { issue ->
        issue.severity == IssueSeverity.Error && stepIndex(kind, issue.stepId) <= currentIndex
    }

    /**
     * 一次步骤切换的判定结果。
     *
     * @property allowed 是否允许切换。
     * @property blocking 阻断推进的问题（仅向后切换时可能非空）。
     * @property jumpToStep 被阻断时要跳到的步骤（第一条错误所在步骤）。
     * @property message 给用户看的阻断文案。
     */
    data class Decision(
        val allowed: Boolean,
        val blocking: List<ValidationIssue> = emptyList(),
        val jumpToStep: Int? = null,
        val message: String? = null,
    )

    /** 判定能否从 [currentIndex] 切到 [targetIndex]。 */
    fun decide(
        kind: ProjectKind,
        currentIndex: Int,
        targetIndex: Int,
        validation: ValidationResult,
    ): Decision {
        if (targetIndex !in 0 until WizardSteps.count(kind)) {
            return Decision(allowed = false, message = "步骤不存在")
        }
        if (targetIndex <= currentIndex) return Decision(allowed = true)
        val blocking = blockingIssues(kind, currentIndex, validation)
        if (blocking.isEmpty()) return Decision(allowed = true)
        val first = blocking.first()
        return Decision(
            allowed = false,
            blocking = blocking,
            jumpToStep = stepIndex(kind, first.stepId),
            message = "发现 ${blocking.size} 项错误，请修正标红的配置",
        )
    }

    /** 下一步下标；最后一步返回 `null`。 */
    fun nextTarget(kind: ProjectKind, currentIndex: Int): Int? =
        (currentIndex + 1).takeIf { it < WizardSteps.count(kind) }

    /** 上一步下标；第一步返回 `null`。 */
    fun previousTarget(currentIndex: Int): Int? = (currentIndex - 1).takeIf { it >= 0 }

    /**
     * 底部「下一步」按钮文案（对齐 Flutter `nextLabel`）。
     *
     * 检查页 → 「生成代码」，代码页 → 「烧录」，烧录页 → 「完成」。
     */
    fun nextLabel(kind: ProjectKind, currentIndex: Int): String = when (currentIndex) {
        WizardSteps.reviewIndex(kind) -> "生成代码"
        WizardSteps.codeIndex(kind) -> "烧录"
        WizardSteps.deployIndex(kind) -> "完成"
        else -> "下一步"
    }

    /**
     * 当前可见的问题列表。
     *
     * 检查页及其之后展示全量；之前只展示「非必填」问题 + 已尝试过步骤的必填问题，
     * 避免用户刚进入向导就被整页标红。
     */
    fun visibleIssues(
        kind: ProjectKind,
        currentIndex: Int,
        validation: ValidationResult,
        attemptedStepIds: Set<String>,
    ): List<ValidationIssue> {
        if (currentIndex >= WizardSteps.reviewIndex(kind)) return validation.issues
        return validation.issues.filter { issue ->
            issue.kind != ValidationIssueKind.Required || issue.stepId in attemptedStepIds
        }
    }

    /** 当前步骤自己的可见问题（底部问题提示条与字段标红用）。 */
    fun stepProblems(
        kind: ProjectKind,
        currentIndex: Int,
        validation: ValidationResult,
        attemptedStepIds: Set<String>,
    ): List<ValidationIssue> {
        val stepId = WizardSteps.stepId(kind, currentIndex) ?: return emptyList()
        return visibleIssues(kind, currentIndex, validation, attemptedStepIds)
            .filter { it.stepId == stepId }
    }
}
