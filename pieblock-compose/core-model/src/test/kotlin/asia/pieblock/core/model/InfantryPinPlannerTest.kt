package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 步兵引脚规划器：字段路径、可选引脚、占用检测与重分配方案。 */
class InfantryPinPlannerTest {
    private fun templateInfantry(): InfantryConfig =
        ProjectDocument.fromJson(ProjectTemplates().loadText(ProjectKind.Infantry)).infantryConfig!!

    @Test
    fun pinPathsAndLabelsMatchDart() {
        assertEquals("P74", InfantryPinPlanner.normalizePin("P74 P24"))
        assertEquals("P60", InfantryPinPlanner.normalizePin("P60"))
        assertEquals("", InfantryPinPlanner.normalizePin(null))
        assertEquals("", InfantryPinPlanner.normalizePin(""))
        assertEquals("gimbal.yaw.0.pin", InfantryPinPlanner.axisPath(yaw = true, 0, "pin"))
        assertEquals("gimbal.pitch.2.max_limit", InfantryPinPlanner.axisPath(yaw = false, 2, "max_limit"))
        assertEquals(InfantryAxisPath(yaw = true, index = 0, field = "pin"), InfantryPinPlanner.parseAxisPath("gimbal.yaw.0.pin"))
        assertEquals(InfantryAxisPath(yaw = false, index = 1, field = "mid_offset"), InfantryPinPlanner.parseAxisPath("gimbal.pitch.1.mid_offset"))
        assertNull(InfantryPinPlanner.parseAxisPath("chassis.left_front.pin"))
        assertNull(InfantryPinPlanner.parseAxisPath("gimbal.roll.0.pin"))
        assertNull(InfantryPinPlanner.parseAxisPath("gimbal.yaw.x.pin"))
        assertNull(InfantryPinPlanner.parseAxisPath("gimbal.yaw.-1.pin"))
        assertEquals("Yaw 轴", InfantryPinPlanner.axisLabel(yaw = true, 0))
        assertEquals("Yaw 轴 2", InfantryPinPlanner.axisLabel(yaw = true, 1))
        assertEquals("Pitch 轴", InfantryPinPlanner.axisLabel(yaw = false, 0))
    }

    @Test
    fun constantsMatchGeneratedCodeAssumptions() {
        assertEquals(PwmFrequency.Hz50, InfantryPinPlanner.PWMA_FREQUENCY)
        assertEquals(PwmFrequency.Hz10000, InfantryPinPlanner.PWMB_FREQUENCY)
        assertEquals(listOf("P64", "P66"), InfantryPinPlanner.FRICTION_PINS)
        assertEquals(EXPANSION_PINS, InfantryPinPlanner.MOTOR_PINS)
        assertEquals(listOf("P60", "P62", "P64", "P66", "MP03", "MP74"), InfantryPinPlanner.SERVO_PINS)
    }

    @Test
    fun deriveCollectsTemplatePinOwners() {
        val owners = InfantryPinPlanner.derive(templateInfantry())
        // 底盘 4 路 + 拨弹 P60 + 云台 MP74/MP03 + 固定摩擦轮 P64/P66。
        assertEquals(
            setOf("P74", "P75", "P76", "P77", "P60", "MP74", "MP03", "P64", "P66"),
            owners.keys,
        )
        assertEquals(PinRole.Motor, owners.getValue("P74").role)
        assertEquals("左前轮", owners.getValue("P74").ownerLabel)
        assertEquals("mechanism.feeder_pin", owners.getValue("P60").ownerFieldPath)
        assertEquals(PinRole.Servo, owners.getValue("MP74").role)
        assertEquals(PinRole.Friction, owners.getValue("P64").role)
        assertEquals("摩擦轮（固定）", owners.getValue("P64").ownerLabel)
    }

    @Test
    fun sameSideWheelsMaySharePins() {
        val config = InfantryConfig(
            chassis = ChassisConfig(
                leftFront = WheelConfig("P60 P61", Direction.Forward),
                leftRear = WheelConfig("P60 P61", Direction.Forward),
            ),
        )
        val owners = InfantryPinPlanner.derive(config)
        assertEquals(1, owners.size, "同侧两轮共享引脚只算一条占用")
        val shared = owners.getValue("P60")
        assertEquals(listOf("chassis.left_front.pin", "chassis.left_rear.pin"), shared.ownerFieldPaths)
        assertEquals("左前轮、左后轮", shared.ownerLabel)
        assertTrue(InfantryPinPlanner.occupantsOf(config, "P60 P61", "chassis.right_front.pin").size >= 2)
        // 左右两侧不能共享。
        val crossSide = InfantryConfig(
            chassis = ChassisConfig(
                leftFront = WheelConfig("P60 P61"),
                rightFront = WheelConfig("P60 P61"),
            ),
        )
        // 跨侧冲突时 derive 不会合并：后写入的占用者覆盖前者（与 Dart 行为一致）。
        assertEquals(1, InfantryPinPlanner.derive(crossSide).getValue("P60").ownerFieldPaths.size)
    }

    @Test
    fun allowedPinsDependOnFieldAndDriveType() {
        val config = InfantryConfig()
        assertEquals(emptyList(), InfantryPinPlanner.allowedPins(config, "gimbal.yaw.0.pin"))
        assertEquals(
            InfantryPinPlanner.SERVO_PINS,
            InfantryPinPlanner.allowedPins(config, "gimbal.yaw.0.pin", DriveType.Servo),
        )
        assertEquals(
            InfantryPinPlanner.MOTOR_PINS,
            InfantryPinPlanner.allowedPins(config, "gimbal.pitch.0.pin", DriveType.Motor),
        )
        assertEquals(CHASSIS_PINS, InfantryPinPlanner.allowedPins(config, "chassis.left_front.pin"))
        assertEquals(InfantryPinPlanner.MOTOR_PINS, InfantryPinPlanner.allowedPins(config, "mechanism.feeder_pin"))
        assertEquals(emptyList(), InfantryPinPlanner.allowedPins(config, "unknown.field"))
        // 已有驱动的执行器按驱动类型选引脚。
        val servoAxis = InfantryConfig(yawActuators = listOf(AxisActuator(drive = DriveType.Servo)))
        assertEquals(InfantryPinPlanner.SERVO_PINS, InfantryPinPlanner.allowedPins(servoAxis, "gimbal.yaw.0.pin"))
    }

    @Test
    fun occupiedByReportsConflictWithOccupantLabels() {
        val config = InfantryConfig(
            chassis = ChassisConfig(leftFront = WheelConfig("P60 P61")),
            feederPin = "P60",
        )
        val occupied = InfantryPinPlanner.occupiedBy(config, "P60 P61", "mechanism.feeder_pin")
        assertEquals("左前轮", occupied!!.ownerLabel)
        assertNull(InfantryPinPlanner.occupiedBy(config, "P62 P63", "mechanism.feeder_pin"))
    }

    @Test
    fun directReassignmentWhenPinIsFree() {
        val config = templateInfantry()
        val plan = InfantryPinPlanner.planReassignment(config, "chassis.left_front.pin", "P62 P63")
        assertTrue(plan.occupants.isEmpty())
        assertEquals(InfantryPinReassignmentStrategy.Direct, plan.options.single().strategy)
        val applied = InfantryPinPlanner.applyReassignment(
            config,
            "chassis.left_front.pin",
            "P62 P63",
            InfantryPinReassignmentStrategy.Direct,
        )
        assertEquals("P62 P63", applied.chassis.leftFront.pin)
        assertEquals(config.chassis.leftRear.pin, applied.chassis.leftRear.pin)
        assertTrue(plan.supports(InfantryPinReassignmentStrategy.Direct))
    }

    @Test
    fun takeOverAndSwapOptionsWhenPinOccupied() {
        // 拨弹电机与左前轮抢同一个扩展板引脚：只能接管（同侧共享不适用于拨弹）。
        val config = InfantryConfig(
            chassis = ChassisConfig(leftFront = WheelConfig("P74 P24")),
            feederPin = "P74",
        )
        val plan = InfantryPinPlanner.planReassignment(config, "chassis.left_front.pin", "P74 P24")
        assertEquals(1, plan.occupants.size)
        assertEquals("拨弹电机", plan.occupants.single().ownerLabel)
        assertTrue(plan.supports(InfantryPinReassignmentStrategy.TakeOver))
        assertFalse(plan.supports(InfantryPinReassignmentStrategy.Swap), "接管后拨弹引脚与左前轮冲突，不能交换")

        val takeOver = InfantryPinPlanner.applyReassignment(
            config,
            "chassis.left_front.pin",
            "P74 P24",
            InfantryPinReassignmentStrategy.TakeOver,
        )
        assertEquals("P74 P24", takeOver.chassis.leftFront.pin)
        assertNull(takeOver.feederPin)

        // 底盘目标引脚是「P60 P61」（拨弹占用 P60），当前左前轮引脚 P74 拨弹可接受：
        // 此时可以交换，选项顺序把 Swap 放在 TakeOver 前面。
        val swapConfig = InfantryConfig(
            chassis = ChassisConfig(leftFront = WheelConfig("P74 P24")),
            feederPin = "P60",
        )
        val swapPlan = InfantryPinPlanner.planReassignment(swapConfig, "chassis.left_front.pin", "P60 P61")
        assertEquals(InfantryPinReassignmentStrategy.Swap, swapPlan.options.first().strategy)
        val swapped = InfantryPinPlanner.applyReassignment(
            swapConfig,
            "chassis.left_front.pin",
            "P60 P61",
            InfantryPinReassignmentStrategy.Swap,
        )
        assertEquals("P60 P61", swapped.chassis.leftFront.pin)
        assertEquals("P74", swapped.feederPin)
    }

    @Test
    fun applyReassignmentRejectsUnsupportedStrategy() {
        val config = InfantryConfig()
        assertFailsWith<IllegalStateException> {
            InfantryPinPlanner.applyReassignment(
                config,
                "chassis.left_front.pin",
                "P74 P24",
                InfantryPinReassignmentStrategy.Swap,
            )
        }
    }

    @Test
    fun incompatibleTargetPinIsRejected() {
        val config = InfantryConfig()
        assertFailsWith<IllegalArgumentException> {
            InfantryPinPlanner.planReassignment(config, "mechanism.feeder_pin", "MP03")
        }
    }

    @Test
    fun frictionEnablementTakesOverOccupiedPins() {
        val free = InfantryConfig(frictionMode = FrictionMode.Disabled)
        val freePlan = InfantryPinPlanner.planFrictionEnablement(free)
        assertTrue(freePlan.occupants.isEmpty())
        assertEquals(InfantryPinReassignmentStrategy.Direct, freePlan.options.single().strategy)
        assertEquals(FrictionMode.BrushlessEsc, freePlan.options.single().result.frictionMode)

        // P64 被底盘当电机用时，开启摩擦轮需要接管该引脚。
        val blocked = InfantryConfig(
            chassis = ChassisConfig(leftFront = WheelConfig("P64 P65")),
            frictionMode = FrictionMode.Disabled,
        )
        val plan = InfantryPinPlanner.planFrictionEnablement(blocked)
        assertEquals(listOf("左前轮"), plan.occupants.map { it.ownerLabel })
        val applied = InfantryPinPlanner.applyFrictionEnablement(
            blocked,
            InfantryPinReassignmentStrategy.EnableFrictionAndTakeOver,
        )
        assertNull(applied.chassis.leftFront.pin)
        assertEquals(FrictionMode.BrushlessEsc, applied.frictionMode)
        assertFailsWith<IllegalStateException> {
            InfantryPinPlanner.applyFrictionEnablement(blocked, InfantryPinReassignmentStrategy.Direct)
        }
    }

    @Test
    fun axisFieldPathReassignment() {
        val config = InfantryConfig(yawActuators = listOf(AxisActuator(drive = DriveType.Servo, pin = "MP74")))
        val plan = InfantryPinPlanner.planReassignment(config, "gimbal.yaw.0.pin", "MP03")
        assertEquals(InfantryPinReassignmentStrategy.Direct, plan.options.single().strategy)
        val applied = InfantryPinPlanner.applyReassignment(
            config,
            "gimbal.yaw.0.pin",
            "MP03",
            InfantryPinReassignmentStrategy.Direct,
        )
        assertEquals("MP03", applied.yawActuators.single().pin)
    }
}
