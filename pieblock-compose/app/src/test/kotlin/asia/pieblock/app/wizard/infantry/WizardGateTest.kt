package asia.pieblock.app.wizard.infantry

import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.app.wizard.common.WizardGate
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.ValidationIssueKind
import asia.pieblock.core.validation.ProjectValidator
import asia.pieblock.core.validation.ValidationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 步骤推进/校验阻断的纯逻辑测试（步兵 6 步：remote/mechanism/controls/review/code/deploy）。
 *
 * 用真实的 core-validation 结果验证「往前推进被 error 挡住并跳到第一条错误」，
 * 再用手工构造的 [ValidationResult] 覆盖可见问题过滤等边界。
 */
class WizardGateTest {
    private val kind = ProjectKind.Infantry

    private fun defaultValidation(): ValidationResult =
        ProjectValidator.validate(ProjectDocument.create(kind, "2026-01-01T00:00:00.000Z"))

    private fun issue(
        message: String,
        stepId: String,
        severity: IssueSeverity = IssueSeverity.Error,
        kind: ValidationIssueKind = ValidationIssueKind.Invalid,
        fieldPath: String = "config.$stepId.field",
    ): ValidationIssue = ValidationIssue(severity, fieldPath, message, stepId, kind)

    @Test
    fun `unknown step ids fall back to the review step like the dart controller`() {
        assertEquals(0, WizardGate.stepIndex(kind, "remote"))
        assertEquals(3, WizardGate.stepIndex(kind, "review"))
        assertEquals(3, WizardGate.stepIndex(kind, "unknown-step"))
        assertEquals(4, WizardGate.stepIndex(kind, "code"))
    }

    @Test
    fun `default infantry config blocks forward navigation at the first remote error`() {
        val validation = defaultValidation()
        val remoteErrors = validation.issues.filter {
            it.severity == IssueSeverity.Error && it.stepId == "remote"
        }
        assertTrue(remoteErrors.isNotEmpty(), "默认步兵配置应有遥控器/底盘的必填错误")
        assertEquals(remoteErrors, WizardGate.blockingIssues(kind, 0, validation))

        val decision = WizardGate.decide(kind, currentIndex = 0, targetIndex = 1, validation = validation)
        assertEquals(false, decision.allowed)
        assertEquals(0, decision.jumpToStep)
        val message = assertNotNull(decision.message)
        assertTrue(message.contains("项错误"))
    }

    @Test
    fun `blocking issues only include steps up to the current one`() {
        val validation = defaultValidation()
        val upToMechanism = validation.issues.filter {
            it.severity == IssueSeverity.Error && WizardGate.stepIndex(kind, it.stepId) <= 1
        }
        assertEquals(upToMechanism, WizardGate.blockingIssues(kind, 1, validation))

        val laterDecision = WizardGate.decide(kind, currentIndex = 2, targetIndex = 3, validation)
        assertEquals(false, laterDecision.allowed)
        // 第一条阻断错误来自更早的步骤，跳回那里修正。
        assertEquals(WizardGate.stepIndex(kind, laterDecision.blocking.first().stepId), laterDecision.jumpToStep)
    }

    @Test
    fun `clean validation allows forward navigation`() {
        val clean = ValidationResult(emptyList(), emptyList())
        val decision = WizardGate.decide(kind, 0, 5, clean)
        assertEquals(true, decision.allowed)
        assertTrue(decision.blocking.isEmpty())
        assertNull(decision.jumpToStep)
    }

    @Test
    fun `backward and same step navigation is always allowed`() {
        val validation = defaultValidation()
        assertEquals(true, WizardGate.decide(kind, 3, 0, validation).allowed)
        assertEquals(true, WizardGate.decide(kind, 3, 3, validation).allowed)
    }

    @Test
    fun `out of range target is rejected`() {
        val validation = defaultValidation()
        assertEquals(false, WizardGate.decide(kind, 0, 6, validation).allowed)
        assertEquals(false, WizardGate.decide(kind, 0, -1, validation).allowed)
    }

    @Test
    fun `errors in later steps do not block going forward from this step`() {
        val validation = ValidationResult(
            issues = listOf(issue("later", stepId = "controls")),
            remoteIssues = emptyList(),
        )
        assertEquals(true, WizardGate.decide(kind, currentIndex = 1, targetIndex = 2, validation).allowed)
        assertEquals(false, WizardGate.decide(kind, currentIndex = 2, targetIndex = 3, validation).allowed)
    }

    @Test
    fun `next previous and labels follow the infantry step table`() {
        assertEquals("下一步", WizardGate.nextLabel(kind, 0))
        assertEquals("生成代码", WizardGate.nextLabel(kind, 3))
        assertEquals("烧录", WizardGate.nextLabel(kind, 4))
        assertEquals("完成", WizardGate.nextLabel(kind, 5))
        assertEquals(1, WizardGate.nextTarget(kind, 0))
        assertNull(WizardGate.nextTarget(kind, 5))
        assertNull(WizardGate.previousTarget(0))
        assertEquals(2, WizardGate.previousTarget(3))
    }

    @Test
    fun `visible issues hide required problems until the step was attempted`() {
        val requiredRemote = issue("必填 A", "remote", kind = ValidationIssueKind.Required)
        val invalidMechanism = issue("非法 B", "mechanism")
        val warningControls = issue(
            "警告 C",
            "controls",
            severity = IssueSeverity.Warning,
            kind = ValidationIssueKind.Required,
        )
        val validation = ValidationResult(listOf(requiredRemote, invalidMechanism, warningControls), emptyList())

        // 检查页之前：必填问题只在对应步骤被尝试过之后才显示（与 Dart 一样按 kind 过滤，
        // 与 severity 无关），非法取值问题始终可见。
        assertEquals(
            listOf(invalidMechanism),
            WizardGate.visibleIssues(kind, currentIndex = 0, validation, attemptedStepIds = emptySet()),
        )
        assertEquals(
            listOf(requiredRemote, invalidMechanism),
            WizardGate.visibleIssues(kind, currentIndex = 0, validation, attemptedStepIds = setOf("remote")),
        )
        // 检查页及之后：全量展示。
        assertEquals(
            3,
            WizardGate.visibleIssues(kind, currentIndex = 3, validation, attemptedStepIds = emptySet()).size,
        )
    }

    @Test
    fun `step problems only contain the current step and respect attempted filtering`() {
        val requiredMechanism = issue(
            "B 必填",
            "mechanism",
            kind = ValidationIssueKind.Required,
        )
        val invalidMechanism = issue("C 非法", "mechanism")
        val validation = ValidationResult(
            issues = listOf(issue("A", "remote"), requiredMechanism, invalidMechanism),
            remoteIssues = emptyList(),
        )
        // 未尝试过该步：必填问题隐藏，非法取值问题仍显示。
        assertEquals(
            listOf(invalidMechanism),
            WizardGate.stepProblems(kind, currentIndex = 1, validation, attemptedStepIds = emptySet()),
        )
        assertEquals(
            listOf(requiredMechanism, invalidMechanism),
            WizardGate.stepProblems(kind, currentIndex = 1, validation, attemptedStepIds = setOf("mechanism")),
        )
    }

    @Test
    fun `step table used for gating matches core-model`() {
        assertEquals(6, WizardSteps.count(kind))
        assertEquals(3, WizardSteps.reviewIndex(kind))
        assertEquals(4, WizardSteps.codeIndex(kind))
        assertEquals(5, WizardSteps.deployIndex(kind))
    }
}
