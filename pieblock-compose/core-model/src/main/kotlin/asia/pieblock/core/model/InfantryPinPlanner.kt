package asia.pieblock.core.model

/** 引脚占用：某字段当前占用的引脚、角色与占用者（对齐 Dart `PinAssignment`）。 */
data class PinAssignment(
    val pin: String,
    val role: PinRole,
    val ownerFieldPaths: List<String>,
    val ownerLabels: List<String>,
) {
    constructor(pin: String, role: PinRole, ownerFieldPath: String, ownerLabel: String) : this(
        pin = pin,
        role = role,
        ownerFieldPaths = listOf(ownerFieldPath),
        ownerLabels = listOf(ownerLabel),
    )

    val ownerFieldPath: String get() = ownerFieldPaths.first()

    val ownerLabel: String get() = ownerLabels.joinToString("、")

    companion object {
        /** 多个字段共用同一引脚（同侧轮子可共享引脚对）。 */
        fun shared(
            pin: String,
            role: PinRole,
            ownerFieldPaths: List<String>,
            ownerLabels: List<String>,
        ): PinAssignment = PinAssignment(pin, role, ownerFieldPaths.toList(), ownerLabels.toList())
    }
}

/** 引脚重分配策略（对齐 Dart `InfantryPinReassignmentStrategy`）。 */
enum class InfantryPinReassignmentStrategy(override val wireName: String) : WireEnum {
    Direct("direct"),
    Swap("swap"),
    TakeOver("takeOver"),
    DisableFrictionAndTakeOver("disableFrictionAndTakeOver"),
    EnableFrictionAndTakeOver("enableFrictionAndTakeOver"),
}

/** 一种可用的重分配结果。 */
data class InfantryPinReassignmentOption(
    val strategy: InfantryPinReassignmentStrategy,
    val result: InfantryConfig,
)

/** 引脚重分配计划：目标引脚被谁占用、有哪些可选策略。 */
data class InfantryPinReassignmentPlan(
    val fieldPath: String,
    val targetPin: String?,
    val occupants: List<PinAssignment>,
    val options: List<InfantryPinReassignmentOption>,
) {
    val hasConflict: Boolean get() = occupants.isNotEmpty()

    fun supports(strategy: InfantryPinReassignmentStrategy): Boolean =
        options.any { it.strategy == strategy }
}

/** 云台执行器在字段路径中的定位（`gimbal.<yaw|pitch>.<index>.<field>`）。 */
data class InfantryAxisPath(val yaw: Boolean, val index: Int, val field: String)

/**
 * 步兵工程的引脚规划器（对齐 Dart `InfantryPinPlanner`）。
 *
 * 负责生成代码/校验用的引脚集合，以及向导里「改一个字段的引脚」时的占用检测与
 * 重分配方案（同侧轮子可共享、摩擦轮引脚可被接管、可交换等）。
 */
object InfantryPinPlanner {
    val PWMA_FREQUENCY: PwmFrequency = PwmFrequency.Hz50
    val PWMB_FREQUENCY: PwmFrequency = PwmFrequency.Hz10000

    /** 旧工程、步兵与调试工程沿用的摩擦轮引脚。 */
    val FRICTION_PINS: List<String> = listOf("P64", "P66")

    /** 电机可选引脚（扩展板 8 路）。 */
    val MOTOR_PINS: List<String> = EXPANSION_PINS

    // 步兵生成代码把两组频率写死（PWMA=50Hz、PWMB=10000Hz），舵机只能落在
    // PWMA 或主控板舵机口；P74~P77 固定 10000Hz，仅供电机。
    val SERVO_PINS: List<String> = listOf("P60", "P62", "P64", "P66") + MAIN_SERVO_PINS

    /** 「P74 P24」形式的引脚对只取第一个（PWM 通道）。 */
    fun normalizePin(value: String?): String = value?.substringBefore(' ') ?: ""

    /** 云台执行器在引脚字段路径里的定位。 */
    fun axisPath(yaw: Boolean, index: Int, field: String): String =
        "gimbal.${if (yaw) "yaw" else "pitch"}.$index.$field"

    /** 解析 `gimbal.<yaw|pitch>.<index>.<field>` 形式的路径，非云台路径返回 `null`。 */
    fun parseAxisPath(fieldPath: String): InfantryAxisPath? {
        val parts = fieldPath.split('.')
        if (parts.size != 4 || parts.first() != "gimbal") return null
        val yaw = when (parts[1]) {
            "yaw" -> true
            "pitch" -> false
            else -> return null
        }
        val index = parts[2].toIntOrNull() ?: return null
        if (index < 0) return null
        return InfantryAxisPath(yaw, index, parts[3])
    }

    /** 执行器在界面与报错里的显示名，单执行器时与旧文案一致。 */
    fun axisLabel(yaw: Boolean, index: Int): String =
        "${if (yaw) "Yaw" else "Pitch"} 轴${if (index == 0) "" else " ${index + 1}"}"

    /** 当前配置里每个被占用引脚的归属（同侧轮子共享引脚时合并占用者）。 */
    fun derive(config: InfantryConfig): Map<String, PinAssignment> {
        val result = LinkedHashMap<String, PinAssignment>()
        for (assignment in references(config)) {
            val previous = result[assignment.pin]
            if (previous != null && canShare(previous.ownerFieldPath, assignment.ownerFieldPath)) {
                result[assignment.pin] = PinAssignment.shared(
                    pin = assignment.pin,
                    role = assignment.role,
                    ownerFieldPaths = previous.ownerFieldPaths + assignment.ownerFieldPaths,
                    ownerLabels = previous.ownerLabels + assignment.ownerLabels,
                )
            } else {
                result[assignment.pin] = assignment
            }
        }
        return result
    }

    /** 某字段可选的引脚（按驱动类型：舵机 / 电机）。 */
    fun allowedPins(
        config: InfantryConfig,
        fieldPath: String,
        driveType: DriveType? = null,
    ): List<String> {
        parseAxisPath(fieldPath)?.let { axis ->
            val selectedDrive = driveType ?: actuatorAt(config, axis)?.drive
            return when (selectedDrive) {
                null -> emptyList()
                DriveType.Servo -> SERVO_PINS
                DriveType.Motor -> MOTOR_PINS
            }
        }
        return when (fieldPath) {
            "chassis.left_front.pin",
            "chassis.left_rear.pin",
            "chassis.right_front.pin",
            "chassis.right_rear.pin",
            -> CHASSIS_PINS

            "mechanism.feeder_pin" -> MOTOR_PINS
            else -> emptyList()
        }
    }

    /** 某引脚除 [excludingFieldPath] 之外的占用者（同侧轮子共享不算冲突）。 */
    fun occupantsOf(config: InfantryConfig, pin: String, excludingFieldPath: String): List<PinAssignment> {
        val normalized = normalizePin(pin)
        return references(config).filter { assignment ->
            assignment.ownerFieldPath != excludingFieldPath &&
                !canShare(excludingFieldPath, assignment.ownerFieldPath) &&
                assignment.pin == normalized
        }
    }

    /** 某引脚被谁占用（合并多个占用者）；无占用返回 `null`。 */
    fun occupiedBy(config: InfantryConfig, pin: String, excludingFieldPath: String): PinAssignment? {
        val occupants = occupantsOf(config, pin, excludingFieldPath)
        if (occupants.isEmpty()) return null
        return PinAssignment.shared(
            pin = normalizePin(pin),
            role = occupants.first().role,
            ownerFieldPaths = occupants.flatMap { it.ownerFieldPaths },
            ownerLabels = occupants.flatMap { it.ownerLabels },
        )
    }

    fun planReassignment(
        config: InfantryConfig,
        fieldPath: String,
        targetPin: String?,
    ): InfantryPinReassignmentPlan {
        val normalizedTarget = normalizePin(targetPin)
        if (targetPin != null &&
            allowedPins(config, fieldPath).none { normalizePin(it) == normalizedTarget }
        ) {
            throw IllegalArgumentException("目标引脚与设备不兼容：$targetPin")
        }
        val occupants = if (targetPin == null) {
            emptyList()
        } else {
            occupantsOf(config, normalizedTarget, fieldPath)
        }
        if (occupants.isEmpty()) {
            return InfantryPinReassignmentPlan(
                fieldPath = fieldPath,
                targetPin = targetPin,
                occupants = occupants,
                options = listOf(
                    InfantryPinReassignmentOption(
                        InfantryPinReassignmentStrategy.Direct,
                        setPin(config, fieldPath, targetPin),
                    ),
                ),
            )
        }

        val hasFriction = occupants.any { it.role == PinRole.Friction }
        if (hasFriction) {
            var result = config.copy(frictionMode = FrictionMode.Disabled)
            for (occupant in occupants.filter { it.role != PinRole.Friction }) {
                result = setPin(result, occupant.ownerFieldPath, null)
            }
            result = setPin(result, fieldPath, targetPin)
            return InfantryPinReassignmentPlan(
                fieldPath = fieldPath,
                targetPin = targetPin,
                occupants = occupants,
                options = listOf(
                    InfantryPinReassignmentOption(
                        InfantryPinReassignmentStrategy.DisableFrictionAndTakeOver,
                        result,
                    ),
                ),
            )
        }

        var takeOverResult = config
        for (occupant in occupants) {
            takeOverResult = setPin(takeOverResult, occupant.ownerFieldPath, null)
        }
        takeOverResult = setPin(takeOverResult, fieldPath, targetPin)
        val options = mutableListOf(
            InfantryPinReassignmentOption(InfantryPinReassignmentStrategy.TakeOver, takeOverResult),
        )

        val currentPin = fieldPin(config, fieldPath)
        val normalizedCurrent = normalizePin(currentPin)
        val canMoveOccupants = normalizedCurrent.isNotEmpty() &&
            occupants.all { supportsPin(config, it.ownerFieldPath, normalizedCurrent) }
        if (canMoveOccupants) {
            var swapResult = config
            for (occupant in occupants) {
                swapResult = setPin(swapResult, occupant.ownerFieldPath, null)
            }
            swapResult = setPin(swapResult, fieldPath, targetPin)
            for (occupant in occupants) {
                swapResult = setPin(swapResult, occupant.ownerFieldPath, normalizedCurrent)
            }
            if (!pinHasConflict(swapResult, normalizedCurrent) && !pinHasConflict(swapResult, normalizedTarget)) {
                options.add(
                    0,
                    InfantryPinReassignmentOption(InfantryPinReassignmentStrategy.Swap, swapResult),
                )
            }
        }
        return InfantryPinReassignmentPlan(
            fieldPath = fieldPath,
            targetPin = targetPin,
            occupants = occupants,
            options = options,
        )
    }

    fun applyReassignment(
        config: InfantryConfig,
        fieldPath: String,
        targetPin: String?,
        strategy: InfantryPinReassignmentStrategy,
    ): InfantryConfig {
        val plan = planReassignment(config, fieldPath, targetPin)
        for (option in plan.options) {
            if (option.strategy == strategy) return option.result
        }
        throw IllegalStateException("当前引脚分配不支持 ${strategy.wireName}")
    }

    /** 开启摩擦轮模式时若 P64/P66 被其它设备占用，给出接管方案。 */
    fun planFrictionEnablement(config: InfantryConfig): InfantryPinReassignmentPlan {
        val occupants = FRICTION_PINS.flatMap { pin ->
            references(config).filter { it.pin == pin && it.role != PinRole.Friction }
        }
        if (occupants.isEmpty()) {
            return InfantryPinReassignmentPlan(
                fieldPath = "controls.friction_mode",
                targetPin = null,
                occupants = occupants,
                options = listOf(
                    InfantryPinReassignmentOption(
                        InfantryPinReassignmentStrategy.Direct,
                        config.copy(frictionMode = FrictionMode.BrushlessEsc),
                    ),
                ),
            )
        }
        var result = config
        for (occupant in occupants) {
            result = setPin(result, occupant.ownerFieldPath, null)
        }
        result = result.copy(frictionMode = FrictionMode.BrushlessEsc)
        return InfantryPinReassignmentPlan(
            fieldPath = "controls.friction_mode",
            targetPin = null,
            occupants = occupants,
            options = listOf(
                InfantryPinReassignmentOption(
                    InfantryPinReassignmentStrategy.EnableFrictionAndTakeOver,
                    result,
                ),
            ),
        )
    }

    fun applyFrictionEnablement(
        config: InfantryConfig,
        strategy: InfantryPinReassignmentStrategy,
    ): InfantryConfig {
        val plan = planFrictionEnablement(config)
        for (option in plan.options) {
            if (option.strategy == strategy) return option.result
        }
        throw IllegalStateException("当前配置不支持 ${strategy.wireName}")
    }

    // --------------------------------------------------------------- 内部实现

    private fun actuatorAt(config: InfantryConfig, axis: InfantryAxisPath): AxisActuator? {
        val actuators = config.actuators(axis.yaw)
        return actuators.getOrNull(axis.index)
    }

    private fun chassisSide(fieldPath: String): String? = when (fieldPath) {
        "chassis.left_front.pin", "chassis.left_rear.pin" -> "left"
        "chassis.right_front.pin", "chassis.right_rear.pin" -> "right"
        else -> null
    }

    private fun canShare(firstFieldPath: String, secondFieldPath: String): Boolean {
        val firstSide = chassisSide(firstFieldPath) ?: return false
        return firstSide == chassisSide(secondFieldPath)
    }

    private fun fieldPin(config: InfantryConfig, fieldPath: String): String? {
        parseAxisPath(fieldPath)?.let { axis -> return actuatorAt(config, axis)?.pin }
        return when (fieldPath) {
            "chassis.left_front.pin" -> config.chassis.leftFront.pin
            "chassis.left_rear.pin" -> config.chassis.leftRear.pin
            "chassis.right_front.pin" -> config.chassis.rightFront.pin
            "chassis.right_rear.pin" -> config.chassis.rightRear.pin
            "mechanism.feeder_pin" -> config.feederPin
            else -> throw IllegalArgumentException("未知引脚字段：$fieldPath")
        }
    }

    private fun references(config: InfantryConfig): List<PinAssignment> {
        val result = mutableListOf<PinAssignment>()
        fun add(pin: String?, role: PinRole, ownerFieldPath: String, ownerLabel: String) {
            if (pin == null) return
            result.add(PinAssignment(normalizePin(pin), role, listOf(ownerFieldPath), listOf(ownerLabel)))
        }
        add(config.chassis.leftFront.pin, PinRole.Motor, "chassis.left_front.pin", "左前轮")
        add(config.chassis.leftRear.pin, PinRole.Motor, "chassis.left_rear.pin", "左后轮")
        add(config.chassis.rightFront.pin, PinRole.Motor, "chassis.right_front.pin", "右前轮")
        add(config.chassis.rightRear.pin, PinRole.Motor, "chassis.right_rear.pin", "右后轮")
        if (config.feederPin != null) {
            result.add(PinAssignment(config.feederPin, PinRole.Motor, "mechanism.feeder_pin", "拨弹电机"))
        }
        for ((index, actuator) in config.yawActuators.withIndex()) {
            if (actuator.pin != null && actuator.drive != null) {
                result.add(
                    PinAssignment(
                        actuator.pin,
                        if (actuator.drive == DriveType.Servo) PinRole.Servo else PinRole.Motor,
                        axisPath(yaw = true, index, "pin"),
                        axisLabel(yaw = true, index),
                    ),
                )
            }
        }
        for ((index, actuator) in config.pitchActuators.withIndex()) {
            if (actuator.pin != null && actuator.drive != null) {
                result.add(
                    PinAssignment(
                        actuator.pin,
                        if (actuator.drive == DriveType.Servo) PinRole.Servo else PinRole.Motor,
                        axisPath(yaw = false, index, "pin"),
                        axisLabel(yaw = false, index),
                    ),
                )
            }
        }
        if (config.frictionMode == FrictionMode.BrushlessEsc) {
            for (pin in FRICTION_PINS) {
                result.add(PinAssignment(pin, PinRole.Friction, "friction.$pin", "摩擦轮（固定）"))
            }
        }
        return result
    }

    private fun supportsPin(config: InfantryConfig, fieldPath: String, normalizedPin: String): Boolean =
        allowedPins(config, fieldPath).any { normalizePin(it) == normalizedPin }

    private fun canonicalPin(config: InfantryConfig, fieldPath: String, pin: String?): String? {
        if (pin == null) return null
        val normalized = normalizePin(pin)
        for (candidate in allowedPins(config, fieldPath)) {
            if (normalizePin(candidate) == normalized) return candidate
        }
        throw IllegalArgumentException("引脚与设备不兼容：$pin")
    }

    private fun setPin(config: InfantryConfig, fieldPath: String, pin: String?): InfantryConfig {
        val value = canonicalPin(config, fieldPath, pin)
        parseAxisPath(fieldPath)?.let { axis -> return setActuatorPin(config, axis, value) }
        return when (fieldPath) {
            "chassis.left_front.pin" -> config.copy(chassis = config.chassis.copy(leftFront = config.chassis.leftFront.copy(pin = value)))
            "chassis.left_rear.pin" -> config.copy(chassis = config.chassis.copy(leftRear = config.chassis.leftRear.copy(pin = value)))
            "chassis.right_front.pin" -> config.copy(chassis = config.chassis.copy(rightFront = config.chassis.rightFront.copy(pin = value)))
            "chassis.right_rear.pin" -> config.copy(chassis = config.chassis.copy(rightRear = config.chassis.rightRear.copy(pin = value)))
            "mechanism.feeder_pin" -> config.copy(feederPin = value)
            else -> throw IllegalArgumentException("未知引脚字段：$fieldPath")
        }
    }

    private fun setActuatorPin(
        config: InfantryConfig,
        axis: InfantryAxisPath,
        pin: String?,
    ): InfantryConfig {
        val actuators = config.actuators(axis.yaw).toMutableList()
        if (axis.index >= actuators.size) {
            throw IllegalArgumentException("执行器不存在：${axis.index}")
        }
        actuators[axis.index] = actuators[axis.index].copy(pin = pin)
        return if (axis.yaw) config.copy(yawActuators = actuators) else config.copy(pitchActuators = actuators)
    }

    private fun pinHasConflict(config: InfantryConfig, pin: String): Boolean {
        val references = references(config).filter { it.pin == pin }
        for (first in references.indices) {
            for (second in first + 1 until references.size) {
                if (!canShare(references[first].ownerFieldPath, references[second].ownerFieldPath)) {
                    return true
                }
            }
        }
        return false
    }
}
