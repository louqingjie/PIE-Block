package asia.pieblock.app.wizard.infantry

import asia.pieblock.core.model.AxisActuator
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinReassignmentStrategy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 步兵字段绑定的纯逻辑测试：core-model 默认值、编辑函数只改目标字段、
 * 摩擦轮/引脚选择的配置转换（不启动 Compose、不碰文件）。
 */
class InfantryEditorTest {
    private val defaultConfig = InfantryConfig()

    // ------------------------------------------------------------- 默认值

    @Test
    fun `default config matches core-model constructor defaults`() {
        assertEquals(null, defaultConfig.remote.channel)
        assertEquals(null, defaultConfig.remote.deadzone)
        assertTrue(defaultConfig.chassis.enabled)
        assertEquals(null, defaultConfig.chassis.normalSpeed)
        assertEquals(null, defaultConfig.chassis.sprintSpeed)
        assertEquals(false, defaultConfig.chassis.sprintEnabled)
        assertEquals(false, defaultConfig.chassis.turnReversed)
        assertEquals(100, defaultConfig.chassis.turnSensitivity)
        assertEquals(null, defaultConfig.feederPin)
        assertEquals(null, defaultConfig.feederDirection)
        assertEquals(1, defaultConfig.yawActuators.size)
        assertEquals(1, defaultConfig.pitchActuators.size)
        assertNull(defaultConfig.yawActuators.single().drive)
        assertEquals(100, defaultConfig.yawSensitivity)
        assertEquals(100, defaultConfig.pitchSensitivity)
        assertEquals(null, defaultConfig.arrowBehavior)
        assertEquals(null, defaultConfig.feedMode)
        assertEquals(null, defaultConfig.triggerKey)
        assertEquals(null, defaultConfig.reverseFeedKey)
        assertEquals(null, defaultConfig.triggerSpeed)
        assertEquals(null, defaultConfig.triggerTimeMs)
        assertEquals(null, defaultConfig.frictionMode)
        assertEquals(false, defaultConfig.zeroEnabled)
        assertEquals(false, defaultConfig.buzzerDisabled)
    }

    @Test
    fun `chassis defaults keep wheels unassigned`() {
        val chassis = ChassisConfig()
        assertNull(chassis.leftFront.pin)
        assertNull(chassis.leftRear.pin)
        assertNull(chassis.rightFront.pin)
        assertNull(chassis.rightRear.pin)
        assertNull(chassis.leftFront.direction)
    }

    // ------------------------------------------------------------- 遥控器与底盘

    @Test
    fun `remote edits only touch the requested field and keep immutability`() {
        val channel = InfantryEditor.withChannel(defaultConfig, 42)
        assertEquals(42, channel.remote.channel)
        assertNull(channel.remote.deadzone)
        assertNotSame(defaultConfig, channel)

        val deadzone = InfantryEditor.withDeadzone(channel, 300)
        assertEquals(42, deadzone.remote.channel)
        assertEquals(300, deadzone.remote.deadzone)

        val cleared = InfantryEditor.withDeadzone(deadzone, null)
        assertNull(cleared.remote.deadzone)
        assertEquals(42, cleared.remote.channel)
    }

    @Test
    fun `chassis speed and steering edits map to the expected fields`() {
        val edited = InfantryEditor.withSprintEnabled(
            InfantryEditor.withNormalSpeed(
                InfantryEditor.withSprintSpeed(defaultConfig, 9500),
                4000,
            ),
            true,
        )
        assertEquals(4000, edited.chassis.normalSpeed)
        assertEquals(9500, edited.chassis.sprintSpeed)
        assertEquals(true, edited.chassis.sprintEnabled)
        assertEquals(100, edited.chassis.turnSensitivity)
        assertEquals(false, edited.chassis.turnReversed)

        assertEquals(150, InfantryEditor.withTurnSensitivity(edited, 150).chassis.turnSensitivity)
        assertEquals(true, InfantryEditor.withTurnReversed(edited, true).chassis.turnReversed)
        assertEquals(false, InfantryEditor.withChassisEnabled(edited, false).chassis.enabled)
    }

    @Test
    fun `wheel edits address all four positions correctly`() {
        val base = InfantryEditor.withWheelPin(defaultConfig, WheelPosition.LeftFront, "P60 P61")
        val next = InfantryEditor.withWheelPin(base, WheelPosition.RightRear, "P77 P27")
        assertEquals("P60 P61", next.chassis.leftFront.pin)
        assertNull(next.chassis.leftRear.pin)
        assertNull(next.chassis.rightFront.pin)
        assertEquals("P77 P27", next.chassis.rightRear.pin)

        val direction = InfantryEditor.withWheelDirection(
            next,
            WheelPosition.LeftRear,
            Direction.Reverse,
        )
        assertEquals(Direction.Reverse, direction.chassis.leftRear.direction)

        WheelPosition.ALL.forEach { position ->
            val fieldLabel = position.pinField
            assertTrue(fieldLabel.startsWith("chassis."))
            assertTrue(fieldLabel.endsWith(".pin"))
            assertEquals(fieldLabel.replace(".pin", ".direction"), position.directionField)
        }
    }

    // ------------------------------------------------------------- 云台与拨弹

    @Test
    fun `actuator edits keep the axis list indexes stable`() {
        val yaw = InfantryEditor.withActuator(defaultConfig, yaw = true, index = 0) {
            it.copy(drive = DriveType.Servo, pin = "P60", direction = Direction.Forward, midOffset = 10)
        }
        assertEquals(DriveType.Servo, yaw.yawActuators.single().drive)
        assertEquals("P60", yaw.yawActuators.single().pin)
        assertNull(yaw.pitchActuators.single().drive)

        val added = InfantryEditor.addActuator(yaw, yaw = false)
        assertEquals(2, added.pitchActuators.size)
        assertEquals(DriveType.Servo, added.pitchActuators.last().drive)

        val removed = InfantryEditor.removeActuator(added, yaw = false, index = 0)
        assertEquals(1, removed.pitchActuators.size)
        assertEquals(DriveType.Servo, removed.pitchActuators.single().drive)

        val outOfRange = InfantryEditor.removeActuator(removed, yaw = false, index = 5)
        assertSame(removed, outOfRange)
    }

    @Test
    fun `sensitivity and feeder edits map to the right fields`() {
        assertEquals(120, InfantryEditor.withAxisSensitivity(defaultConfig, true, 120).yawSensitivity)
        assertEquals(80, InfantryEditor.withAxisSensitivity(defaultConfig, false, 80).pitchSensitivity)

        val feeder = InfantryEditor.withFeederPin(defaultConfig, "P74")
        assertEquals("P74", feeder.feederPin)
        assertNull(feeder.feederDirection)
        assertEquals(
            Direction.Forward,
            InfantryEditor.withFeederDirection(feeder, Direction.Forward).feederDirection,
        )
    }

    // ------------------------------------------------------------- 控制与摩擦轮

    @Test
    fun `control edits only change their own field`() {
        var config = InfantryEditor.withArrowBehavior(defaultConfig, asia.pieblock.core.model.ArrowBehavior.Move)
        config = InfantryEditor.withFeedMode(config, FeedMode.BlockingOpenLoop)
        config = InfantryEditor.withTriggerKey(config, "E")
        config = InfantryEditor.withTriggerSpeed(config, 8000)
        config = InfantryEditor.withTriggerTimeMs(config, 500)
        assertEquals(asia.pieblock.core.model.ArrowBehavior.Move, config.arrowBehavior)
        assertEquals(FeedMode.BlockingOpenLoop, config.feedMode)
        assertEquals("E", config.triggerKey)
        assertEquals(8000, config.triggerSpeed)
        assertEquals(500, config.triggerTimeMs)

        val reverse = InfantryEditor.withReverseFeedKey(config, "B")
        assertEquals("B", reverse.reverseFeedKey)
        val cleared = InfantryEditor.withReverseFeedKey(reverse, null)
        assertNull(cleared.reverseFeedKey)
    }

    @Test
    fun `friction edits map max duties to P64 and P66`() {
        var config = InfantryEditor.withFrictionMode(defaultConfig, FrictionMode.BrushlessEsc)
        config = InfantryEditor.withFrictionKey(config, "A")
        config = InfantryEditor.withFrictionUpKey(config, "B")
        config = InfantryEditor.withFrictionDownKey(config, "C")
        config = InfantryEditor.withFrictionMaxDuty(config, "P64", 700)
        config = InfantryEditor.withFrictionMaxDuty(config, "P66", 650)
        config = InfantryEditor.withFrictionLevelStep(config, 20)
        assertEquals(FrictionMode.BrushlessEsc, config.frictionMode)
        assertEquals("A", config.frictionKey)
        assertEquals("B", config.frictionUpKey)
        assertEquals("C", config.frictionDownKey)
        assertEquals(700, config.frictionP64MaxDuty)
        assertEquals(650, config.frictionP66MaxDuty)
        assertEquals(20, config.frictionLevelStep)

        val unknownPin = InfantryEditor.withFrictionMaxDuty(config, "P60", 800)
        assertSame(config, unknownPin)

        assertEquals(true, InfantryEditor.withZeroEnabled(config, true).zeroEnabled)
        assertEquals(true, InfantryEditor.withBuzzerDisabled(config, true).buzzerDisabled)
    }

    // ------------------------------------------------------------- 摩擦轮启用流程

    @Test
    fun `selecting friction disabled applies directly`() {
        val outcome = assertIs<InfantryEditor.FrictionOutcome.Apply>(
            InfantryEditor.selectFrictionMode(defaultConfig, FrictionMode.Disabled),
        )
        assertEquals(FrictionMode.Disabled, outcome.config.frictionMode)
    }

    @Test
    fun `selecting null friction mode is ignored`() {
        assertEquals(
            InfantryEditor.FrictionOutcome.Ignore,
            InfantryEditor.selectFrictionMode(defaultConfig, null),
        )
    }

    @Test
    fun `enabling friction without occupants applies brushless mode directly`() {
        val outcome = assertIs<InfantryEditor.FrictionOutcome.Apply>(
            InfantryEditor.selectFrictionMode(defaultConfig, FrictionMode.BrushlessEsc),
        )
        assertEquals(FrictionMode.BrushlessEsc, outcome.config.frictionMode)
    }

    @Test
    fun `enabling friction with occupied P64 asks for confirmation then takes over`() {
        val occupied = InfantryEditor.withActuator(defaultConfig, yaw = true, index = 0) {
            AxisActuator(drive = DriveType.Servo, pin = "P64")
        }
        val outcome = assertIs<InfantryEditor.FrictionOutcome.Confirm>(
            InfantryEditor.selectFrictionMode(occupied, FrictionMode.BrushlessEsc),
        )
        val plan = outcome.plan
        assertEquals(1, plan.occupants.size)
        assertTrue(plan.supports(InfantryPinReassignmentStrategy.EnableFrictionAndTakeOver))

        val applied = assertNotNull(
            InfantryEditor.optionResult(
                plan,
                InfantryPinReassignmentStrategy.EnableFrictionAndTakeOver,
            ),
        )
        assertEquals(FrictionMode.BrushlessEsc, applied.frictionMode)
        assertNull(applied.yawActuators.single().pin)
    }

    // ------------------------------------------------------------- 引脚选择流程

    @Test
    fun `unassigned pins can be selected directly`() {
        val outcome = assertIs<InfantryEditor.PinOutcome.Apply>(
            InfantryEditor.selectPin(defaultConfig, "chassis.left_front.pin", "P60 P61"),
        )
        assertEquals("P60 P61", outcome.config.chassis.leftFront.pin)
    }

    @Test
    fun `same side wheels can share one pin pair without a conflict dialog`() {
        val leftFront = InfantryEditor.withWheelPin(defaultConfig, WheelPosition.LeftFront, "P60 P61")
        val outcome = assertIs<InfantryEditor.PinOutcome.Apply>(
            InfantryEditor.selectPin(leftFront, "chassis.left_rear.pin", "P60 P61"),
        )
        val config = outcome.config
        assertEquals("P60 P61", config.chassis.leftRear.pin)
        assertEquals("P60 P61", config.chassis.leftFront.pin)
    }

    @Test
    fun `cross side pin conflicts require a confirmation and takeover works`() {
        val leftFront = InfantryEditor.withWheelPin(defaultConfig, WheelPosition.LeftFront, "P60 P61")
        val outcome = assertIs<InfantryEditor.PinOutcome.Confirm>(
            InfantryEditor.selectPin(leftFront, "chassis.right_front.pin", "P60 P61"),
        )
        val plan = outcome.plan
        assertEquals(1, plan.occupants.size)
        assertTrue(plan.supports(InfantryPinReassignmentStrategy.TakeOver))

        val takenOver = assertNotNull(
            InfantryEditor.optionResult(plan, InfantryPinReassignmentStrategy.TakeOver),
        )
        assertNull(takenOver.chassis.leftFront.pin)
        assertEquals("P60 P61", takenOver.chassis.rightFront.pin)
    }

    @Test
    fun `incompatible pins are ignored rather than crashing`() {
        val outcome = InfantryEditor.selectPin(defaultConfig, "chassis.left_front.pin", "P99")
        assertEquals(InfantryEditor.PinOutcome.Ignore, outcome)
        assertNull(InfantryEditor.planPin(defaultConfig, "chassis.left_front.pin", "P99"))
        assertNull(
            InfantryEditor.applyPin(
                defaultConfig,
                "chassis.left_front.pin",
                "P99",
                InfantryPinReassignmentStrategy.Direct,
            ),
        )
    }

    @Test
    fun `gimbal pins can be swapped when the current pin is compatible`() {
        val config = InfantryEditor
            .withActuator(defaultConfig, yaw = true, index = 0) {
                it.copy(drive = DriveType.Servo, pin = "MP03", direction = Direction.Forward)
            }
            .let { base ->
                InfantryEditor.withActuator(base, yaw = false, index = 0) {
                    it.copy(drive = DriveType.Servo, pin = "P60", direction = Direction.Forward)
                }
            }
        val outcome = assertIs<InfantryEditor.PinOutcome.Confirm>(
            InfantryEditor.selectPin(config, "gimbal.yaw.0.pin", "P60"),
        )
        val plan = outcome.plan
        assertTrue(plan.supports(InfantryPinReassignmentStrategy.Swap))

        val swapped = assertNotNull(
            InfantryEditor.optionResult(plan, InfantryPinReassignmentStrategy.Swap),
        )
        assertEquals("P60", swapped.yawActuators.single().pin)
        assertEquals("MP03", swapped.pitchActuators.single().pin)
    }

    @Test
    fun `pin occupant labels only report real conflicts`() {
        val config = InfantryEditor.withWheelPin(defaultConfig, WheelPosition.LeftFront, "P60 P61")
        // 同侧前后轮共用一个引脚对不算冲突，不给占用提示。
        assertNull(InfantryEditor.pinOccupantLabel(config, "chassis.left_rear.pin", "P60 P61"))
        // 跨侧共用才是冲突，提示占用者标签。
        assertEquals(
            "左前轮",
            InfantryEditor.pinOccupantLabel(config, "chassis.right_front.pin", "P60 P61"),
        )
        assertNull(InfantryEditor.pinOccupantLabel(config, "chassis.left_rear.pin", null))
    }

    // ------------------------------------------------------------- 摘要

    @Test
    fun `summary helpers describe empty and configured state`() {
        assertEquals("0 / 1 个执行器已配置", InfantryEditor.actuatorSummary(defaultConfig, yaw = true))
        val empty = InfantryEditor.removeActuator(defaultConfig, yaw = true, index = 0)
        assertEquals("未配置", InfantryEditor.actuatorSummary(empty, yaw = true))
        assertEquals(
            "0 / 1 个执行器已配置",
            InfantryEditor.actuatorSummary(
                InfantryEditor.withActuator(defaultConfig, yaw = true, index = 0) {
                    it.copy(drive = DriveType.Servo)
                },
                yaw = true,
            ),
        )
        assertEquals("未选择", InfantryEditor.frictionSummary(defaultConfig))
        assertEquals(
            "不使用 · P64/P66 已释放",
            InfantryEditor.frictionSummary(InfantryEditor.withFrictionMode(defaultConfig, FrictionMode.Disabled)),
        )
        assertTrue(InfantryEditor.feedSummary(defaultConfig).contains("模式未选择"))
    }
}
