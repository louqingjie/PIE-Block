package asia.pieblock.app.wizard.engineer

import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.SwitchStrategy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 工程字段绑定的纯逻辑测试：默认值、遥控器/底盘/PWM/模式切换的编辑函数只改目标字段，
 * 引脚角色能力与切换键候选与 Flutter 语义一致（不启动 Compose、不碰文件）。
 */
class EngineerEditorTest {
    private val defaultConfig = EngineerConfig()

    // ------------------------------------------------------------- 默认值

    @Test
    fun `default config matches core-model constructor defaults`() {
        assertNull(defaultConfig.remote.channel)
        assertNull(defaultConfig.remote.deadzone)
        assertTrue(defaultConfig.chassis.enabled)
        assertNull(defaultConfig.chassis.normalSpeed)
        assertEquals(100, defaultConfig.chassis.turnSensitivity)
        assertNull(defaultConfig.pwm.pwma)
        assertNull(defaultConfig.pwm.pwmb)
        assertFalse(defaultConfig.pwm.buzzerDisabled)
        assertNull(defaultConfig.modeCount)
        assertNull(defaultConfig.switchStrategy)
        assertNull(defaultConfig.modeSwitchKey)
        assertEquals(4, defaultConfig.modeKeys.size)
        assertEquals(listOf(null, null, null, null), defaultConfig.modeKeys)
        assertEquals(1, defaultConfig.modes.size)
        assertTrue(defaultConfig.modes.single().preserveChassis)
    }

    @Test
    fun `default config has no editable modes until mode count is set`() {
        assertEquals(0, EngineerEditor.availableModeCount(defaultConfig))
        assertNull(EngineerEditor.mode(defaultConfig, 0))
        assertTrue(EngineerEditor.modes(defaultConfig).isEmpty())
    }

    // ------------------------------------------------------------- 遥控器与底盘

    @Test
    fun `remote edits only change the target field`() {
        val config = defaultConfig.copy(
            remote = asia.pieblock.core.model.RemoteConfig(channel = 10, deadzone = 50),
        )
        val channel = EngineerEditor.withChannel(config, 36)
        assertEquals(36, channel.remote.channel)
        assertEquals(50, channel.remote.deadzone)
        assertEquals(config.chassis, channel.chassis)

        val deadzone = EngineerEditor.withDeadzone(config, 100)
        assertEquals(10, deadzone.remote.channel)
        assertEquals(100, deadzone.remote.deadzone)
    }

    @Test
    fun `wheel pin and direction edits address the requested wheel only`() {
        val config = defaultConfig
        val leftFront = EngineerEditor.withWheelPin(config, EngineerChassisWheel.LeftFront, "P74 P24")
        assertEquals("P74 P24", EngineerEditor.wheel(leftFront, EngineerChassisWheel.LeftFront).pin)
        assertNull(EngineerEditor.wheel(leftFront, EngineerChassisWheel.LeftRear).pin)

        val direction = EngineerEditor.withWheelDirection(
            leftFront,
            EngineerChassisWheel.LeftFront,
            Direction.Reverse,
        )
        assertEquals(Direction.Reverse, EngineerEditor.wheel(direction, EngineerChassisWheel.LeftFront).direction)
    }

    @Test
    fun `chassis speed and turn fields are stored on the chassis`() {
        val config = defaultConfig
        val speed = EngineerEditor.withNormalSpeed(config, 5000)
        assertEquals(5000, speed.chassis.normalSpeed)
        val sprint = EngineerEditor.withSprintSpeed(speed, 9000)
        assertEquals(9000, sprint.chassis.sprintSpeed)
        assertEquals(speed.chassis.normalSpeed, sprint.chassis.normalSpeed)
        assertTrue(EngineerEditor.withSprintEnabled(sprint, true).chassis.sprintEnabled)
        assertTrue(EngineerEditor.withTurnReversed(sprint, true).chassis.turnReversed)
        assertEquals(
            150,
            EngineerEditor.withTurnSensitivity(sprint, 150).chassis.turnSensitivity,
        )
    }

    @Test
    fun `disabling chassis clears preserveChassis on every mode`() {
        val config = defaultConfig.copy(
            modes = listOf(
                EngineerModeConfig(preserveChassis = true),
                EngineerModeConfig(preserveChassis = true),
                EngineerModeConfig(preserveChassis = false),
            ),
            modeCount = 3,
        )
        val disabled = EngineerEditor.withChassisEnabled(config, false)
        assertFalse(disabled.chassis.enabled)
        assertTrue(disabled.modes.all { !it.preserveChassis })
        // 重新启用不会自动恢复「保留底盘控制」。
        assertFalse(EngineerEditor.withChassisEnabled(disabled, true).modes.any { it.preserveChassis })
    }

    // ------------------------------------------------------------- PWM 与引脚

    @Test
    fun `pwm frequency edits address PWMA and PWMB separately`() {
        val config = defaultConfig
        val a = EngineerEditor.withPwmFrequency(config, EngineerPwmGroup.A, PwmFrequency.Hz50)
        assertEquals(PwmFrequency.Hz50, a.pwm.pwma)
        assertNull(a.pwm.pwmb)
        val b = EngineerEditor.withPwmFrequency(a, EngineerPwmGroup.B, PwmFrequency.Hz10000)
        assertEquals(PwmFrequency.Hz50, b.pwm.pwma)
        assertEquals(PwmFrequency.Hz10000, b.pwm.pwmb)
    }

    @Test
    fun `pin role capabilities follow hardware and pin group`() {
        assertEquals(
            listOf(PinRole.Motor, PinRole.Servo, PinRole.Friction, PinRole.JitterMotor, PinRole.Unused),
            asia.pieblock.core.model.EngineerPinCapabilities.allowedRoles("P60"),
        )
        assertEquals(
            listOf(PinRole.Servo, PinRole.Friction, PinRole.Unused),
            asia.pieblock.core.model.EngineerPinCapabilities.allowedRoles("P64"),
        )
        assertEquals(
            listOf(PinRole.Servo, PinRole.Friction, PinRole.Unused),
            asia.pieblock.core.model.EngineerPinCapabilities.allowedRoles("MP03"),
        )
        assertEquals(EngineerPwmGroup.A, EngineerEditor.pwmGroupOf("P64"))
        assertEquals(EngineerPwmGroup.B, EngineerEditor.pwmGroupOf("P77"))
        assertNull(EngineerEditor.pwmGroupOf("MP03"))
    }

    @Test
    fun `role options keep unsupported current role visible and disabled`() {
        val config = defaultConfig.copy(
            pwm = defaultConfig.pwm.copy(pinRoles = mapOf("P64" to PinRole.Motor)),
        )
        val options = EngineerEditor.roleOptions(config, "P64")
        assertEquals(PinRole.Motor, options.first().role)
        assertEquals("平滑电机（当前配置，不支持）", options.first().label)
        assertFalse(options.first().enabled)
        assertTrue(options.drop(1).all { it.enabled })
        assertEquals(listOf(PinRole.Servo, PinRole.Friction, PinRole.Unused), options.drop(1).map { it.role })
    }

    @Test
    fun `main board servo pins default to servo and can be marked unused`() {
        val config = defaultConfig
        assertEquals(PinRole.Servo, EngineerEditor.roleOf(config, "MP03"))
        assertEquals(PinRole.Servo, EngineerEditor.roleOf(config, "MP74"))
        assertNull(EngineerEditor.roleOf(config, "P60"))
        assertTrue(EngineerEditor.isPinEnabled(config, "MP03"))
        val unused = EngineerEditor.withPinRole(config, "MP03", PinRole.Unused)
        assertEquals(PinRole.Unused, EngineerEditor.roleOf(unused, "MP03"))
        assertFalse(EngineerEditor.isPinEnabled(unused, "MP03"))
    }

    @Test
    fun `servo limits store clockwise limit as negative`() {
        val config = defaultConfig
        val mid = EngineerEditor.withServoMid(config, "P60", -15)
        assertEquals(-15, mid.pwm.servoMids["P60"])
        val ccw = EngineerEditor.withServoMaxLimit(mid, "P60", 45)
        assertEquals(45, ccw.pwm.servoMaxLimits["P60"])
        val cw = EngineerEditor.withServoMinLimit(ccw, "P60", 30)
        assertEquals(-30, cw.pwm.servoMinLimits["P60"])
        // 清空输入会删掉存档里的键，而不是留下 null。
        assertFalse(EngineerEditor.withServoMinLimit(cw, "P60", null).pwm.servoMinLimits.containsKey("P60"))
        assertFalse(EngineerEditor.withServoMid(cw, "P60", null).pwm.servoMids.containsKey("P60"))
    }

    @Test
    fun `friction duty and pin notes are trimmed or removed`() {
        val config = defaultConfig
        val duty = EngineerEditor.withFrictionMaxDuty(config, "P64", 700)
        assertEquals(700, duty.pwm.frictionMaxDuties["P64"])
        assertFalse(EngineerEditor.withFrictionMaxDuty(duty, "P64", null).pwm.frictionMaxDuties.containsKey("P64"))

        val noted = EngineerEditor.withPinNote(config, "P60", "  抬升舵机  ")
        assertEquals("抬升舵机", noted.pwm.pinNotes["P60"])
        assertFalse(EngineerEditor.withPinNote(noted, "P60", "   ").pwm.pinNotes.containsKey("P60"))
        assertEquals("P60（抬升舵机）", EngineerEditor.pinLabel(noted, "P60"))
        assertEquals("P60", EngineerEditor.pinLabel(config, "P60"))
    }

    @Test
    fun `frequency mismatch warns for motor on 50hz and servo on 10000hz`() {
        val config = defaultConfig.copy(
            pwm = defaultConfig.pwm.copy(
                pwma = PwmFrequency.Hz50,
                pwmb = PwmFrequency.Hz10000,
                pinRoles = mapOf("P60" to PinRole.Motor, "P74" to PinRole.Servo),
            ),
        )
        assertTrue(EngineerEditor.frequencyMismatch(config, "P60"))
        assertTrue(EngineerEditor.frequencyMismatch(config, "P74"))
        val fixed = config.copy(
            pwm = config.pwm.copy(
                pwma = PwmFrequency.Hz10000,
                pwmb = PwmFrequency.Hz50,
            ),
        )
        assertFalse(EngineerEditor.frequencyMismatch(fixed, "P60"))
        assertFalse(EngineerEditor.frequencyMismatch(fixed, "P74"))
        assertFalse(EngineerEditor.frequencyMismatch(fixed, "MP03"))
        assertFalse(EngineerEditor.frequencyMismatch(config.copy(
            pwm = config.pwm.copy(pinRoles = mapOf("P60" to PinRole.Unused)),
        ), "P60"))
    }

    // ------------------------------------------------------------- 模式切换

    @Test
    fun `increasing mode count pads empty modes and keeps existing ones`() {
        val config = defaultConfig
        val two = EngineerEditor.withModeCount(config, 2)
        assertEquals(2, two.modeCount)
        assertEquals(2, two.modes.size)
        assertTrue(two.modes[0].preserveChassis)
        assertFalse(two.modes[1].preserveChassis)

        val four = EngineerEditor.withModeCount(two, 4)
        assertEquals(4, four.modes.size)
        // 减少数量不裁剪多余模式：再调回 4 时模式 3/4 的配置还在。
        val reduced = EngineerEditor.withModeCount(four, 2)
        assertEquals(4, reduced.modes.size)
        assertEquals(2, reduced.modeCount)
        assertEquals(2, EngineerEditor.availableModeCount(reduced))
        assertEquals(4, EngineerEditor.availableModeCount(reduced.copy(modeCount = 4)))
    }

    @Test
    fun `mode count null clears the count without dropping modes`() {
        val config = EngineerEditor.withModeCount(defaultConfig, 3)
        val cleared = EngineerEditor.withModeCount(config, null)
        assertNull(cleared.modeCount)
        assertEquals(3, cleared.modes.size)
        assertEquals(0, EngineerEditor.availableModeCount(cleared))
    }

    @Test
    fun `switch strategy and cycle key are stored verbatim`() {
        val config = EngineerEditor.withModeCount(defaultConfig, 3)
        val strategy = EngineerEditor.withSwitchStrategy(config, SwitchStrategy.Cycle)
        assertEquals(SwitchStrategy.Cycle, strategy.switchStrategy)
        val key = EngineerEditor.withModeSwitchKey(strategy, "E")
        assertEquals("E", key.modeSwitchKey)
    }

    @Test
    fun `direct mode keys fill the requested index and keep four entries`() {
        val config = EngineerEditor.withModeCount(defaultConfig, 3)
            .copy(switchStrategy = SwitchStrategy.Direct)
        val changed = EngineerEditor.withModeKey(config, 2, "B")
        assertEquals(4, changed.modeKeys.size)
        assertEquals(listOf(null, null, "B", null), changed.modeKeys)
        // 负数下标忽略，不抛异常。
        assertSame(config, EngineerEditor.withModeKey(config, -1, "A"))
    }

    @Test
    fun `switch entries follow strategy and ignore single mode`() {
        val single = EngineerEditor.withModeCount(defaultConfig, 1)
        assertTrue(EngineerEditor.switchEntries(single).isEmpty())

        val cycle = EngineerEditor.withModeCount(defaultConfig, 3)
            .copy(switchStrategy = SwitchStrategy.Cycle, modeSwitchKey = "E")
        assertEquals(
            listOf(EngineerSwitchKeyEntry("modes.switch_key", "E", "切换按键")),
            EngineerEditor.switchEntries(cycle),
        )

        val direct = EngineerEditor.withModeCount(defaultConfig, 3)
            .copy(
                switchStrategy = SwitchStrategy.Direct,
                modeKeys = listOf("A", "B", "C", null),
            )
        assertEquals(
            listOf(
                EngineerSwitchKeyEntry("modes.keys.0", "A", "模式 1 按键"),
                EngineerSwitchKeyEntry("modes.keys.1", "B", "模式 2 按键"),
                EngineerSwitchKeyEntry("modes.keys.2", "C", "模式 3 按键"),
            ),
            EngineerEditor.switchEntries(direct),
        )
        assertTrue(EngineerEditor.switchEntries(EngineerEditor.withModeCount(defaultConfig, 3)).isEmpty())
    }

    @Test
    fun `mode summaries describe preserve chassis actions and tables`() {
        val config = EngineerEditor.withModeCount(defaultConfig, 2)
        assertEquals("保留底盘控制 · 0 个动作 · 0 张动作表", EngineerEditor.modeSummary(config, 0))
        assertEquals("不保留底盘控制 · 0 个动作 · 0 张动作表", EngineerEditor.modeSummary(config, 1))
        assertEquals("未配置", EngineerEditor.modeSummary(config, 5))
        assertEquals("模式 2", EngineerEditor.modeName(1))
        assertFalse(EngineerEditor.effectivePreserveChassis(config.copy(chassis = ChassisConfig(enabled = false)), 0))
    }

    @Test
    fun `mode edits refuse out-of-range indexes`() {
        val config = EngineerEditor.withModeCount(defaultConfig, 2)
        assertSame(config, EngineerEditor.withMode(config, -1) { it })
        assertSame(config, EngineerEditor.withMode(config, 5) { it })
        val edited = EngineerEditor.withMode(config, 1) { it.copy(preserveChassis = true) }
        assertTrue(edited.modes[1].preserveChassis)
    }

    @Test
    fun `switch summary labels each strategy`() {
        assertEquals("1 个模式 · 单模式无需切换", EngineerEditor.switchSummary(EngineerEditor.withModeCount(defaultConfig, 1)))
        val two = EngineerEditor.withModeCount(defaultConfig, 2)
        assertEquals("2 个模式 · 未选择切换策略", EngineerEditor.switchSummary(two))
        assertEquals(
            "2 个模式 · 单击轮换",
            EngineerEditor.switchSummary(two.copy(switchStrategy = SwitchStrategy.Cycle)),
        )
        assertEquals(
            "2 个模式 · 一一对应",
            EngineerEditor.switchSummary(two.copy(switchStrategy = SwitchStrategy.Direct)),
        )
    }

    // ------------------------------------------------------------- 摘要

    @Test
    fun `pwm summary labels both groups`() {
        val config = defaultConfig
        assertEquals("PWMA 未选择 · PWMB 未选择", EngineerEditor.pwmSummary(config))
        assertEquals(
            "PWMA 50 Hz · 舵机/摩擦轮 · PWMB 10000 Hz · 电机",
            EngineerEditor.pwmSummary(config.copy(
                pwm = config.pwm.copy(pwma = PwmFrequency.Hz50, pwmb = PwmFrequency.Hz10000),
            )),
        )
        assertEquals("50 Hz · 舵机/摩擦轮", EngineerEditor.frequencyLabel(PwmFrequency.Hz50))
        assertEquals("10000 Hz · 电机", EngineerEditor.frequencyLabel(PwmFrequency.Hz10000))
        assertEquals("未选择", EngineerEditor.frequencyLabel(null))
    }

    @Test
    fun `friction summary lists pins with missing duty`() {
        assertEquals("未启用摩擦轮输出", EngineerEditor.frictionSummary(defaultConfig))
        val config = defaultConfig.copy(
            pwm = defaultConfig.pwm.copy(
                pinRoles = mapOf("P64" to PinRole.Friction, "P66" to PinRole.Friction),
                frictionMaxDuties = mapOf("P64" to 700),
            ),
        )
        assertEquals("P64 满油 700、P66 满油 未填写", EngineerEditor.frictionSummary(config))
    }

    @Test
    fun `enabled pins include main board defaults and exclude unused`() {
        val config = defaultConfig
        assertEquals(
            listOf("MP03", "MP74"),
            EngineerEditor.enabledPins(config),
        )
        val roles = config.copy(
            pwm = config.pwm.copy(
                pinRoles = mapOf(
                    "P60" to PinRole.Servo,
                    "P62" to PinRole.Unused,
                ),
            ),
        )
        assertEquals(listOf("P60", "MP03", "MP74"), EngineerEditor.enabledPins(roles))
        assertEquals(10, EngineerEditor.allOutputPins().size)
    }
}
