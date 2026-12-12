package asia.pieblock.app.wizard.infantry

import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.AxisActuator
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.core.model.InfantryPinReassignmentOption
import asia.pieblock.core.model.InfantryPinReassignmentPlan
import asia.pieblock.core.model.InfantryPinReassignmentStrategy
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.WheelConfig

/** 当前工程的步兵配置；未打开工程或不是步兵工程时为 `null`（页面据此直接跳过渲染）。 */
val AppState.infantryConfig: InfantryConfig?
    get() = document?.infantryConfig

/**
 * 四轮底盘里的一只轮子。
 *
 * 字段路径与 core-model/校验器/引脚规划器一致（如 `chassis.left_front.pin`），
 * 页面按 [WheelPosition] 寻址，不再手写四份几乎相同的 copy 代码。
 */
enum class WheelPosition(val label: String, val fieldBase: String) {
    LeftFront("左前轮", "chassis.left_front"),
    LeftRear("左后轮", "chassis.left_rear"),
    RightFront("右前轮", "chassis.right_front"),
    RightRear("右后轮", "chassis.right_rear"),
    ;

    /** IO 字段路径（`chassis.left_front.pin`）。 */
    val pinField: String get() = "$fieldBase.pin"

    /** 方向字段路径（`chassis.left_front.direction`）。 */
    val directionField: String get() = "$fieldBase.direction"

    companion object {
        /** 按配置顺序排列的四只轮子（页面按它渲染）。 */
        val ALL: List<WheelPosition> = listOf(LeftFront, LeftRear, RightFront, RightRear)
    }
}

/**
 * 步兵配置的纯编辑函数（无 Compose、无 IO）：返回新的不可变 [InfantryConfig]。
 *
 * 页面只负责「读字段 → 调这里 → `controller.updateConfig`」，字段绑定与配置转换
 * 全部集中在本对象，便于 kotlin.test 直接断言（不需要启动 Compose）。
 */
object InfantryEditor {
    // ------------------------------------------------------------- 遥控器与底盘

    /** 改遥控器配置。 */
    fun withRemote(config: InfantryConfig, transform: (RemoteConfig) -> RemoteConfig): InfantryConfig =
        config.copy(remote = transform(config.remote))

    /** 遥控器通道号（0–125）。 */
    fun withChannel(config: InfantryConfig, channel: Int?): InfantryConfig =
        withRemote(config) { it.copy(channel = channel) }

    /** 摇杆死区（0–2047）。 */
    fun withDeadzone(config: InfantryConfig, deadzone: Int?): InfantryConfig =
        withRemote(config) { it.copy(deadzone = deadzone) }

    /** 改四轮底盘配置。 */
    fun withChassis(config: InfantryConfig, transform: (ChassisConfig) -> ChassisConfig): InfantryConfig =
        config.copy(chassis = transform(config.chassis))

    /** 步兵项目必须启用底盘；这里仍允许关闭，交给校验器给出阻断错误。 */
    fun withChassisEnabled(config: InfantryConfig, enabled: Boolean): InfantryConfig =
        withChassis(config) { it.copy(enabled = enabled) }

    /** 取某只轮子的配置（页面渲染用）。 */
    fun wheel(config: InfantryConfig, position: WheelPosition): WheelConfig =
        config.chassis.wheelOf(position)

    /** 改某只轮子的配置。 */
    fun withWheel(
        config: InfantryConfig,
        position: WheelPosition,
        transform: (WheelConfig) -> WheelConfig,
    ): InfantryConfig = withChassis(config) { chassis ->
        val wheel = transform(chassis.wheelOf(position))
        chassis.copyWheel(position, wheel)
    }

    /** 改某只轮子的 IO（底盘 IO 是「P60 P61」形式的引脚对）。 */
    fun withWheelPin(config: InfantryConfig, position: WheelPosition, pin: String?): InfantryConfig =
        withWheel(config, position) { it.copy(pin = pin) }

    /** 改某只轮子的方向。 */
    fun withWheelDirection(
        config: InfantryConfig,
        position: WheelPosition,
        direction: Direction?,
    ): InfantryConfig = withWheel(config, position) { it.copy(direction = direction) }

    /** 普通速度（duty，0–10000）。 */
    fun withNormalSpeed(config: InfantryConfig, speed: Int?): InfantryConfig =
        withChassis(config) { it.copy(normalSpeed = speed) }

    /** 冲刺速度（duty，0–10000）。 */
    fun withSprintSpeed(config: InfantryConfig, speed: Int?): InfantryConfig =
        withChassis(config) { it.copy(sprintSpeed = speed) }

    /** 按下左摇杆启用冲刺。 */
    fun withSprintEnabled(config: InfantryConfig, enabled: Boolean): InfantryConfig =
        withChassis(config) { it.copy(sprintEnabled = enabled) }

    /** 反转左右转向。 */
    fun withTurnReversed(config: InfantryConfig, reversed: Boolean): InfantryConfig =
        withChassis(config) { it.copy(turnReversed = reversed) }

    /** 转向灵敏度（10–200%）。 */
    fun withTurnSensitivity(config: InfantryConfig, sensitivity: Int): InfantryConfig =
        withChassis(config) { it.copy(turnSensitivity = sensitivity) }

    // ------------------------------------------------------------- 云台与拨弹

    /** 改某轴某个执行器。 */
    fun withActuator(
        config: InfantryConfig,
        yaw: Boolean,
        index: Int,
        transform: (AxisActuator) -> AxisActuator,
    ): InfantryConfig {
        val actuators = config.actuators(yaw).toMutableList()
        if (index !in actuators.indices) return config
        actuators[index] = transform(actuators[index])
        return if (yaw) config.copy(yawActuators = actuators) else config.copy(pitchActuators = actuators)
    }

    /** 追加一个空执行器（默认舵机，与 Flutter「添加执行器」一致）。 */
    fun addActuator(config: InfantryConfig, yaw: Boolean): InfantryConfig {
        val next = config.actuators(yaw) + AxisActuator(drive = DriveType.Servo)
        return if (yaw) config.copy(yawActuators = next) else config.copy(pitchActuators = next)
    }

    /** 删除某轴的一个执行器；越界时原样返回。 */
    fun removeActuator(config: InfantryConfig, yaw: Boolean, index: Int): InfantryConfig {
        val actuators = config.actuators(yaw)
        if (index !in actuators.indices) return config
        val next = actuators.toMutableList().apply { removeAt(index) }
        return if (yaw) config.copy(yawActuators = next) else config.copy(pitchActuators = next)
    }

    /** 云台轴灵敏度（10–200%）。 */
    fun withAxisSensitivity(config: InfantryConfig, yaw: Boolean, sensitivity: Int): InfantryConfig =
        if (yaw) config.copy(yawSensitivity = sensitivity) else config.copy(pitchSensitivity = sensitivity)

    /** 拨弹电机 IO。 */
    fun withFeederPin(config: InfantryConfig, pin: String?): InfantryConfig = config.copy(feederPin = pin)

    /** 拨弹电机方向。 */
    fun withFeederDirection(config: InfantryConfig, direction: Direction?): InfantryConfig =
        config.copy(feederDirection = direction)

    // ------------------------------------------------------------- 控制与摩擦轮

    /** 方向键用途。 */
    fun withArrowBehavior(config: InfantryConfig, behavior: ArrowBehavior?): InfantryConfig =
        config.copy(arrowBehavior = behavior)

    /** 拨弹模式。 */
    fun withFeedMode(config: InfantryConfig, mode: FeedMode?): InfantryConfig = config.copy(feedMode = mode)

    /** 扳机键。 */
    fun withTriggerKey(config: InfantryConfig, key: String?): InfantryConfig = config.copy(triggerKey = key)

    /** 反向拨弹键（`null` 表示不使用）。 */
    fun withReverseFeedKey(config: InfantryConfig, key: String?): InfantryConfig =
        config.copy(reverseFeedKey = key)

    /** 拨弹速度（duty，0–10000）。 */
    fun withTriggerSpeed(config: InfantryConfig, speed: Int?): InfantryConfig =
        config.copy(triggerSpeed = speed)

    /** 阻塞开环单发时长（ms，0–65535）。 */
    fun withTriggerTimeMs(config: InfantryConfig, timeMs: Int?): InfantryConfig =
        config.copy(triggerTimeMs = timeMs)

    /** 直接替换摩擦轮类型（不处理 P64/P66 占用；页面用 [selectFrictionMode] 走接管流程）。 */
    fun withFrictionMode(config: InfantryConfig, mode: FrictionMode?): InfantryConfig =
        config.copy(frictionMode = mode)

    /** 摩擦轮开关键。 */
    fun withFrictionKey(config: InfantryConfig, key: String?): InfantryConfig =
        config.copy(frictionKey = key)

    /** 摩擦轮增速键。 */
    fun withFrictionUpKey(config: InfantryConfig, key: String?): InfantryConfig =
        config.copy(frictionUpKey = key)

    /** 摩擦轮减速键。 */
    fun withFrictionDownKey(config: InfantryConfig, key: String?): InfantryConfig =
        config.copy(frictionDownKey = key)

    /**
     * 设置 P64/P66 的满油占空比上限。
     *
     * @param pin 只接受 `P64` / `P66`；其它引脚原样返回配置。
     */
    fun withFrictionMaxDuty(config: InfantryConfig, pin: String, maxDuty: Int?): InfantryConfig =
        when (pin) {
            "P64" -> config.copy(frictionP64MaxDuty = maxDuty)
            "P66" -> config.copy(frictionP66MaxDuty = maxDuty)
            else -> config
        }

    /** 摩擦轮油门步长（1–100%）。 */
    fun withFrictionLevelStep(config: InfantryConfig, step: Int?): InfantryConfig =
        config.copy(frictionLevelStep = step)

    /** 按下右摇杆让云台归中。 */
    fun withZeroEnabled(config: InfantryConfig, enabled: Boolean): InfantryConfig =
        config.copy(zeroEnabled = enabled)

    /** 禁用蜂鸣器反馈。 */
    fun withBuzzerDisabled(config: InfantryConfig, disabled: Boolean): InfantryConfig =
        config.copy(buzzerDisabled = disabled)

    // ------------------------------------------------------------- 引脚分配

    /** 某字段可选引脚（委托 [InfantryPinPlanner.allowedPins]）。 */
    fun pinChoices(config: InfantryConfig, fieldPath: String, driveType: DriveType? = null): List<String> =
        InfantryPinPlanner.allowedPins(config, fieldPath, driveType)

    /** 某引脚被谁占用；同侧轮子共享不算冲突（委托 [InfantryPinPlanner.occupiedBy]）。 */
    fun pinOccupantLabel(config: InfantryConfig, fieldPath: String, pin: String?): String? {
        if (pin == null) return null
        val occupant = InfantryPinPlanner.occupiedBy(config, pin, fieldPath) ?: return null
        return occupant.ownerLabel
    }

    /**
     * 选中某引脚后的重分配计划；引脚与设备不兼容时返回 `null`（不抛异常）。
     *
     * 页面先用 [pinChoices] 过滤不可选引脚，这里兜底防止旧存档里的非法引脚把 UI 打崩。
     */
    fun planPin(
        config: InfantryConfig,
        fieldPath: String,
        pin: String?,
    ): InfantryPinReassignmentPlan? =
        runCatching { InfantryPinPlanner.planReassignment(config, fieldPath, pin) }.getOrNull()

    /** 应用重分配策略；策略不受支持或引脚非法时返回 `null`。 */
    fun applyPin(
        config: InfantryConfig,
        fieldPath: String,
        pin: String?,
        strategy: InfantryPinReassignmentStrategy,
    ): InfantryConfig? =
        runCatching { InfantryPinPlanner.applyReassignment(config, fieldPath, pin, strategy) }.getOrNull()

    /** 某个重分配计划里指定策略的结果配置。 */
    fun optionResult(
        plan: InfantryPinReassignmentPlan,
        strategy: InfantryPinReassignmentStrategy,
    ): InfantryConfig? = plan.options.firstOrNull { it.strategy == strategy }?.result

    /**
     * 选择引脚：无冲突时直接返回 [PinOutcome.Apply]；有冲突时把计划交给页面弹窗确认。
     */
    sealed interface PinOutcome {
        /** 无需确认，直接应用。 */
        data class Apply(val config: InfantryConfig) : PinOutcome

        /** 目标引脚被占用，需要用户选择重分配策略。 */
        data class Confirm(val plan: InfantryPinReassignmentPlan) : PinOutcome

        /** 引脚不兼容（旧存档/非法值），忽略本次操作。 */
        data object Ignore : PinOutcome
    }

    /** 引脚选择流程：无冲突直通，有冲突返回确认计划。 */
    fun selectPin(
        config: InfantryConfig,
        fieldPath: String,
        pin: String?,
    ): PinOutcome {
        val plan = planPin(config, fieldPath, pin) ?: return PinOutcome.Ignore
        if (!plan.hasConflict) {
            val direct = optionResult(plan, InfantryPinReassignmentStrategy.Direct) ?: return PinOutcome.Ignore
            return PinOutcome.Apply(direct)
        }
        return PinOutcome.Confirm(plan)
    }

    /**
     * 选择摩擦轮类型：启用无刷电调时若 P64/P66 被占用，需要接管确认。
     */
    sealed interface FrictionOutcome {
        /** 直接应用（含「不使用」与无冲突的启用）。 */
        data class Apply(val config: InfantryConfig) : FrictionOutcome

        /** P64/P66 被占用，需要确认后接管。 */
        data class Confirm(val plan: InfantryPinReassignmentPlan) : FrictionOutcome

        /** 不改变配置（例如传入 `null` 未选择）。 */
        data object Ignore : FrictionOutcome
    }

    /** 摩擦轮类型选择流程（对齐 Flutter `_resolveFrictionModeSelection`）。 */
    fun selectFrictionMode(config: InfantryConfig, mode: FrictionMode?): FrictionOutcome {
        if (mode == null) return FrictionOutcome.Ignore
        if (mode != FrictionMode.BrushlessEsc) {
            return FrictionOutcome.Apply(config.copy(frictionMode = mode))
        }
        val plan = runCatching { InfantryPinPlanner.planFrictionEnablement(config) }.getOrNull()
            ?: return FrictionOutcome.Ignore
        if (!plan.hasConflict) {
            val direct = optionResult(plan, InfantryPinReassignmentStrategy.Direct)
                ?: return FrictionOutcome.Ignore
            return FrictionOutcome.Apply(direct)
        }
        return FrictionOutcome.Confirm(plan)
    }

    // ------------------------------------------------------------- 摘要小工具

    /** 云台某轴当前执行器数量与已配置 IO 数量（检查页摘要用）。 */
    fun actuatorSummary(config: InfantryConfig, yaw: Boolean): String {
        val actuators = config.actuators(yaw)
        val configured = actuators.count { it.drive != null && it.pin != null }
        return if (actuators.isEmpty()) "未配置" else "$configured / ${actuators.size} 个执行器已配置"
    }

    /** 摩擦轮摘要文案（检查页摘要用）。 */
    fun frictionSummary(config: InfantryConfig): String = when (config.frictionMode) {
        FrictionMode.BrushlessEsc ->
            "无刷电调 · 固定占用 P64/P66 · 上限 ${config.frictionP64MaxDuty?.toString() ?: "未填写"} / " +
                (config.frictionP66MaxDuty?.toString() ?: "未填写")
        FrictionMode.Disabled -> "不使用 · P64/P66 已释放"
        null -> "未选择"
    }

    /** 拨弹摘要文案（检查页摘要用）。 */
    fun feedSummary(config: InfantryConfig): String {
        val key = config.triggerKey ?: "未选择扳机键"
        val speed = config.triggerSpeed?.toString() ?: "未填写"
        val mode = when (config.feedMode) {
            FeedMode.BlockingOpenLoop -> "阻塞开环 · ${config.triggerTimeMs?.toString() ?: "未填写"} ms"
            FeedMode.VisualClosedLoop -> "目视闭环连续拨弹"
            null -> "模式未选择"
        }
        return "$mode · 扳机 $key · 速度 $speed"
    }
}

/** 取某只轮子的配置（[WheelPosition] → 具体字段）。 */
private fun ChassisConfig.wheelOf(position: WheelPosition): WheelConfig = when (position) {
    WheelPosition.LeftFront -> leftFront
    WheelPosition.LeftRear -> leftRear
    WheelPosition.RightFront -> rightFront
    WheelPosition.RightRear -> rightRear
}

/** 替换某只轮子的配置（[WheelPosition] → 具体字段）。 */
private fun ChassisConfig.copyWheel(position: WheelPosition, wheel: WheelConfig): ChassisConfig =
    when (position) {
        WheelPosition.LeftFront -> copy(leftFront = wheel)
        WheelPosition.LeftRear -> copy(leftRear = wheel)
        WheelPosition.RightFront -> copy(rightFront = wheel)
        WheelPosition.RightRear -> copy(rightRear = wheel)
    }

/** 重分配计划里的全部可选策略（页面按顺序展示按钮）。 */
val InfantryPinReassignmentPlan.strategies: List<InfantryPinReassignmentStrategy>
    get() = options.map(InfantryPinReassignmentOption::strategy)
