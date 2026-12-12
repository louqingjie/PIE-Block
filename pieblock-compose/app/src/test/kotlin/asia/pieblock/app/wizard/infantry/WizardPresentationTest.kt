package asia.pieblock.app.wizard.infantry

import asia.pieblock.app.shell.SaveStatus
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.app.wizard.common.arrowBehaviorLabel
import asia.pieblock.app.wizard.common.directionLabel
import asia.pieblock.app.wizard.common.driveLabel
import asia.pieblock.app.wizard.common.feedModeLabel
import asia.pieblock.app.wizard.common.frictionModeLabel
import asia.pieblock.app.wizard.common.intOrPlaceholder
import asia.pieblock.app.wizard.common.issueKindLabel
import asia.pieblock.app.wizard.common.issueTone
import asia.pieblock.app.wizard.common.pinRoleLabel
import asia.pieblock.app.wizard.common.saveStatusLabel
import asia.pieblock.app.wizard.common.saveStatusTone
import asia.pieblock.app.wizard.common.sanitizeIntegerInput
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.ValidationIssueKind
import asia.pieblock.ui.theme.StatusTone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 向导展示映射的纯逻辑测试：保存状态/枚举中文/问题色调/整数输入清理。 */
class WizardPresentationTest {
    @Test
    fun `save status maps to badge tone and label`() {
        assertEquals(StatusTone.Neutral, saveStatusTone(SaveStatus.Idle))
        assertEquals(StatusTone.Info, saveStatusTone(SaveStatus.Saving))
        assertEquals(StatusTone.Success, saveStatusTone(SaveStatus.Saved))
        assertEquals(StatusTone.Error, saveStatusTone(SaveStatus.Failed))

        assertEquals("自动保存", saveStatusLabel(SaveStatus.Idle))
        assertEquals("正在保存…", saveStatusLabel(SaveStatus.Saving))
        assertEquals("已保存", saveStatusLabel(SaveStatus.Saved))
        assertEquals("保存失败", saveStatusLabel(SaveStatus.Failed))
    }

    @Test
    fun `enum labels match the dart wording`() {
        assertEquals("正向", directionLabel(Direction.Forward))
        assertEquals("反向", directionLabel(Direction.Reverse))
        assertNull(directionLabel(null))

        assertEquals("舵机", driveLabel(DriveType.Servo))
        assertEquals("电机", driveLabel(DriveType.Motor))
        assertNull(driveLabel(null))

        assertEquals("移动", arrowBehaviorLabel(ArrowBehavior.Move))
        assertEquals("冲刺", arrowBehaviorLabel(ArrowBehavior.Sprint))
        assertEquals("其他", arrowBehaviorLabel(ArrowBehavior.Other))

        assertEquals("阻塞开环单发", feedModeLabel(FeedMode.BlockingOpenLoop))
        assertEquals("目视闭环连续拨弹", feedModeLabel(FeedMode.VisualClosedLoop))
        assertEquals("无刷电调", frictionModeLabel(FrictionMode.BrushlessEsc))
        assertEquals("不使用", frictionModeLabel(FrictionMode.Disabled))
        assertNull(frictionModeLabel(null))

        assertEquals("电机", pinRoleLabel(PinRole.Motor))
        assertEquals("舵机", pinRoleLabel(PinRole.Servo))
        assertEquals("摩擦轮", pinRoleLabel(PinRole.Friction))
        assertEquals("抖动电机", pinRoleLabel(PinRole.JitterMotor))
        assertEquals("未使用", pinRoleLabel(PinRole.Unused))
    }

    @Test
    fun `issue tone and kind labels split error from warning`() {
        val error = ValidationIssue(
            severity = IssueSeverity.Error,
            fieldPath = "remote.channel",
            message = "遥控器通道号尚未填写",
            stepId = "remote",
            kind = ValidationIssueKind.Required,
        )
        val warning = ValidationIssue(
            severity = IssueSeverity.Warning,
            fieldPath = "chassis.normal_speed",
            message = "普通速度低于 4000",
            stepId = "remote",
            kind = ValidationIssueKind.Invalid,
        )
        assertEquals(StatusTone.Error, issueTone(error))
        assertEquals(StatusTone.Warning, issueTone(warning))
        assertEquals("必填", issueKindLabel(error.kind))
        assertEquals("取值", issueKindLabel(warning.kind))
    }

    @Test
    fun `int placeholders show missing values`() {
        assertEquals("未填写", intOrPlaceholder(null))
        assertEquals("42", intOrPlaceholder(42))
        assertEquals("0", intOrPlaceholder(0))
    }

    @Test
    fun `integer input sanitizer keeps digits and optional leading sign`() {
        assertEquals("123", sanitizeIntegerInput("1a2b3", signed = false))
        assertEquals("-123", sanitizeIntegerInput("-123", signed = true))
        assertEquals("-123", sanitizeIntegerInput("--1-2-3", signed = true))
        assertEquals("-", sanitizeIntegerInput("-", signed = true))
        assertEquals("", sanitizeIntegerInput("abc", signed = true))
        assertEquals("12345678", sanitizeIntegerInput("123456789", signed = true))
        // 中间负号被丢弃，只保留开头的一个负号。
        assertEquals("123", sanitizeIntegerInput("12-3", signed = true))
        assertEquals("123", sanitizeIntegerInput("12-3", signed = false))
    }

    @Test
    fun `infantry page table matches core-model steps`() {
        val pages = InfantryWizardPages.pages()
        assertEquals(WizardSteps.ids(ProjectKind.Infantry), pages.map { it.stepId })
        pages.forEachIndexed { index, page ->
            assertEquals(WizardSteps.label(ProjectKind.Infantry, index), page.title)
        }
        // 代码页由外壳提供固定头/底栏，需要内部滚动的代码面板。
        assertEquals(false, pages.first { it.stepId == "code" }.scrollable)
        assertEquals(true, pages.first { it.stepId == "remote" }.scrollable)
    }
}
