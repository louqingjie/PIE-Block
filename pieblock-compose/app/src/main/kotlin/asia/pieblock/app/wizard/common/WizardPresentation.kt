package asia.pieblock.app.wizard.common

import asia.pieblock.app.shell.SaveStatus
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.ValidationIssueKind
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.ui.theme.StatusTone

/**
 * 向导壳里的展示映射：枚举 → 中文、保存状态 → 徽章色调、校验问题 → 色/前缀。
 *
 * 全部是纯函数，便于单测；页面只消费这些映射，不在各处重复 when。
 */

/** 保存状态 → 徽章色调（与外壳顶栏同一口径）。 */
fun saveStatusTone(status: SaveStatus): StatusTone = when (status) {
    SaveStatus.Saving -> StatusTone.Info
    SaveStatus.Saved -> StatusTone.Success
    SaveStatus.Failed -> StatusTone.Error
    SaveStatus.Idle -> StatusTone.Neutral
}

/** 保存状态 → 徽章文案；[SaveStatus.Idle] 时没有文案，退回「自动保存」。 */
fun saveStatusLabel(status: SaveStatus): String = status.label ?: "自动保存"

/** 校验问题 → 语义色调：error 用 Error，warning 用 Warning。 */
fun issueTone(issue: ValidationIssue): StatusTone =
    if (issue.severity == IssueSeverity.Error) StatusTone.Error else StatusTone.Warning

/** 校验问题种类 → 中文前缀（如「必填」「取值」）。 */
fun issueKindLabel(kind: ValidationIssueKind): String = when (kind) {
    ValidationIssueKind.Required -> "必填"
    ValidationIssueKind.Invalid -> "取值"
}

/** 方向枚举 → 中文；`null`（未选择）返回 `null`。 */
fun directionLabel(direction: Direction?): String? = when (direction) {
    Direction.Forward -> "正向"
    Direction.Reverse -> "反向"
    null -> null
}

/** 驱动类型 → 中文；`null` 返回 `null`。 */
fun driveLabel(drive: DriveType?): String? = when (drive) {
    DriveType.Servo -> "舵机"
    DriveType.Motor -> "电机"
    null -> null
}

/** 方向键用途 → 中文；`null` 返回 `null`。 */
fun arrowBehaviorLabel(behavior: ArrowBehavior?): String? = when (behavior) {
    ArrowBehavior.Move -> "移动"
    ArrowBehavior.Sprint -> "冲刺"
    ArrowBehavior.Other -> "其他"
    null -> null
}

/** 拨弹模式 → 中文；`null` 返回 `null`。 */
fun feedModeLabel(mode: FeedMode?): String? = when (mode) {
    FeedMode.BlockingOpenLoop -> "阻塞开环单发"
    FeedMode.VisualClosedLoop -> "目视闭环连续拨弹"
    null -> null
}

/** 摩擦轮类型 → 中文；`null` 返回 `null`。 */
fun frictionModeLabel(mode: FrictionMode?): String? = when (mode) {
    FrictionMode.BrushlessEsc -> "无刷电调"
    FrictionMode.Disabled -> "不使用"
    null -> null
}

/** 引脚角色 → 中文（引脚占用提示与摘要用）。 */
fun pinRoleLabel(role: PinRole): String = when (role) {
    PinRole.Motor -> "电机"
    PinRole.Servo -> "舵机"
    PinRole.Friction -> "摩擦轮"
    PinRole.JitterMotor -> "抖动电机"
    PinRole.Unused -> "未使用"
}

/** 数值展示：有值显示数字，`null` 显示「未填写」（摘要/检查页用）。 */
fun intOrPlaceholder(value: Int?): String = value?.toString() ?: "未填写"
