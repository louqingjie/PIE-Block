package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 模型常量、默认值、引脚能力与数值类型的单元测试。 */
class ModelTest {
    // ------------------------------------------------------------------ 常量与能力

    @Test
    fun frictionDutyMappingMatchesDart() {
        // Dart: startDuty + (level.clamp(0, 100) * (maxDuty - startDuty)) ~/ 100
        assertEquals(500, Friction.dutyOfLevel(0, 800))
        assertEquals(530, Friction.dutyOfLevel(10, 800))
        assertEquals(650, Friction.dutyOfLevel(50, 800))
        assertEquals(800, Friction.dutyOfLevel(100, 800))
        assertEquals(500, Friction.dutyOfLevel(-5, 800), "下限截断到 0")
        assertEquals(800, Friction.dutyOfLevel(200, 800), "上限截断到 100")
        assertEquals(700, Friction.dutyOfLevel(100, 700))
        assertTrue(Friction.dutyOfLevel(40, 700).let { it > 500 && it < 700 })
    }

    @Test
    fun pinCapabilitiesMatchDart() {
        assertEquals(
            listOf(PinRole.Motor, PinRole.Servo, PinRole.Friction, PinRole.JitterMotor, PinRole.Unused),
            EngineerPinCapabilities.allowedRoles("P60"),
        )
        // P64/P66 不能当电机或抖动电机，但可以是舵机/摩擦轮/未使用。
        assertEquals(
            listOf(PinRole.Servo, PinRole.Friction, PinRole.Unused),
            EngineerPinCapabilities.allowedRoles("P64"),
        )
        // 主控板引脚 MP03/MP74 同理。
        assertEquals(
            listOf(PinRole.Servo, PinRole.Friction, PinRole.Unused),
            EngineerPinCapabilities.allowedRoles("MP03"),
        )
        assertFalse(EngineerPinCapabilities.allowsRole("P64", PinRole.Motor))
        assertFalse(EngineerPinCapabilities.allowsRole("X99", PinRole.Servo))
        assertTrue(EngineerPinCapabilities.allowsRole("P74", PinRole.JitterMotor))
    }

    @Test
    fun pwmRoleDefaultsMainServoPinsToServo() {
        val empty = PwmGroupConfig()
        assertEquals(PinRole.Servo, empty.roleOf("MP03"))
        assertEquals(PinRole.Servo, empty.roleOf("MP74"))
        assertNull(empty.roleOf("P60"))
        assertTrue(empty.isServoPin("MP03"))

        val configured = PwmGroupConfig(pinRoles = mapOf("MP03" to PinRole.Unused, "P60" to PinRole.Servo))
        assertEquals(PinRole.Unused, configured.roleOf("MP03"), "显式配置优先于主控板默认")
        assertEquals(PinRole.Servo, configured.roleOf("P60"))
        assertFalse(configured.isServoPin("MP03"))
    }

    @Test
    fun pwmJsonOrderAndPinNotesAreStable() {
        val pwm = PwmGroupConfig(
            pwma = PwmFrequency.Hz50,
            pinRoles = mapOf("P60" to PinRole.Servo),
            servoMids = mapOf("P60" to 0),
            frictionMaxDuties = mapOf("P64" to 700),
            pinNotes = mapOf("MP03" to "  一级舵机 ", "P60" to " "),
        )
        val pinRoles = pwm.toJson()["pin_roles"].asObjectOrNull()!!
        assertEquals(PWM_PINS, pinRoles.keys(), "pin_roles 键顺序为固定引脚顺序")
        assertNull(pinRoles["P62"].asStringOrNull())
        val notes = pwm.toJson()["pin_notes"].asObjectOrNull()!!
        assertEquals("一级舵机", notes["MP03"].asStringOrNull())
        assertNull(notes["P60"], "空备注被丢弃")
        val duties = pwm.toJson()["friction_max_duties"].asObjectOrNull()!!
        assertEquals(listOf("P64", "P66"), duties.keys(), "只有旧摩擦轮脚与已配置脚写出")
    }

    @Test
    fun enumWireNamesMatchArchiveValues() {
        assertEquals("forward", Direction.Forward.wireName)
        assertEquals("reverse", Direction.Reverse.wireName)
        assertEquals("blockingOpenLoop", FeedMode.BlockingOpenLoop.wireName)
        assertEquals("visualClosedLoop", FeedMode.VisualClosedLoop.wireName)
        assertEquals("brushlessEsc", FrictionMode.BrushlessEsc.wireName)
        assertEquals("jitterMotor", PinRole.JitterMotor.wireName)
        assertEquals("frictionContinuous", ControlMode.FrictionContinuous.wireName)
        assertEquals("rational", ActionOutputKind.Rational.wireName)
        assertEquals("取最近音阶", MusicOverlapMode.Nearest.label)
        assertEquals("error", IssueSeverity.Error.wireName)
        assertEquals("required", ValidationIssueKind.Required.wireName)
    }

    // ------------------------------------------------------------------ 数值类型

    @Test
    fun numberValuePreservesIntegerAndDecimalShape() {
        assertEquals(5L, (NumberValue.of(5) as NumberValue.Integer).value)
        assertEquals(5.0, (NumberValue.of(5.0) as NumberValue.Decimal).value)
        assertEquals("5", JsonWriter.write(NumberValue.of(5).toJson()))
        assertEquals("5.0", JsonWriter.write(NumberValue.of(5.0).toJson()))
    }

    @Test
    fun numberValueArithmeticAndConversion() {
        assertEquals(-5, NumberValue.of(5).negated().asInt)
        assertEquals(2, NumberValue.of(-2.5).negated().asInt)
        assertEquals(3, NumberValue.of(-3).abs().asInt)
        assertEquals(3.5, NumberValue.of(-3.5).abs().asDouble)
        assertEquals(2, NumberValue.of(2.7).asInt, "toInt 向零截断")
        assertEquals(-2, NumberValue.of(-2.7).asInt)
        assertEquals(-2, NumberValue.of(2.5).negated().asInt)
        assertTrue(NumberValue.of(0).isZero())
        assertTrue(NumberValue.of(0.0).isZero())
        assertFalse(NumberValue.of(1).isZero())
        assertEquals(-1, NumberValue.of(-2.5).signum)
        assertEquals(0, NumberValue.of(0).signum)
        assertEquals(1, NumberValue.of(0.5).signum)
        assertTrue(NumberValue.of(2) < NumberValue.of(2.5))
        assertEquals(0, NumberValue.of(2.0).compareTo(NumberValue.of(2)))
    }

    @Test
    fun numberValueFromJsonKeepsShape() {
        val parsed = JsonParser.parseObject("""{"int":5,"decimal":5.0,"text":"5","null":null}""")
        assertEquals(NumberValue.Integer(5), NumberValue.fromJson(parsed["int"]))
        assertEquals(NumberValue.Decimal(5.0), NumberValue.fromJson(parsed["decimal"]))
        assertNull(NumberValue.fromJson(parsed["text"]))
        assertNull(NumberValue.fromJson(parsed["null"]))
        assertNull(NumberValue.fromJson(parsed["missing"]))
    }

    // ------------------------------------------------------------------ 默认值

    @Test
    fun debugConfigDefaultsCoverAllDebugPins() {
        val config = DebugConfig()
        assertEquals(DEBUG_PINS, config.tests.map { it.pin })
        assertEquals(10, config.tests.size)
        assertTrue(config.tests.all { it.id == null && !it.enabled && it.durationMs == 3000 })
        assertEquals(ProjectKind.Debug, config.kind)
    }

    @Test
    fun debugConfigReadAddsMissingPinsAndDropsUnknownPins() {
        val config = DebugConfig.fromJson(
            JsonParser.parseObject(
                """
                {"tests": [
                  {"pin": "P66", "enabled": true, "drive_type": "friction", "value": 700, "duration_ms": 9000},
                  {"pin": "P66", "enabled": false},
                  {"pin": "X99", "enabled": true}
                ]}
                """.trimIndent(),
            ),
        )
        // Dart 的 DebugConfig.fromJson 对文件里重复的合法引脚会原样保留（只去重「补默认项」）。
        assertEquals(DEBUG_PINS.size + 1, config.tests.size, "重复的合法引脚保留，缺失引脚补齐")
        assertEquals("P66", config.tests.first().pin, "已有测试项保持原顺序")
        assertTrue(config.tests.first().enabled)
        assertFalse(config.tests[1].enabled, "文件里的重复项保持原顺序")
        assertEquals(DebugDriveType.Friction, config.tests.first().driveType)
        assertEquals(700, config.tests.first().value)
        assertTrue(config.tests.none { it.pin == "X99" })
        // 摩擦轮项写回时省略 duration_ms。
        val frictionJson = config.tests.first().toJson()
        assertNull(frictionJson["duration_ms"])
    }

    @Test
    fun debugTestItemDuplicateUsesNewStableId() {
        val item = DebugTestItem(id = "old", pin = "P60", enabled = true, value = 5000)
        val copy = item.duplicate()
        assertEquals("P60", copy.pin)
        assertTrue(copy.enabled)
        assertEquals(5000, copy.value)
        val copyId = copy.id
        assertTrue(copyId != null && copyId.startsWith("P60-copy-"), copyId)
        assertTrue(copyId != item.id)
    }

    @Test
    fun engineerConfigDefaults() {
        val config = EngineerConfig()
        assertEquals(ProjectKind.Engineer, config.kind)
        assertEquals(listOf(null, null, null, null), config.modeKeys)
        assertEquals(1, config.modes.size)
        assertTrue(config.modes.single().preserveChassis)
        assertTrue(config.modes.single().actions.isEmpty())
        assertTrue(config.modes.single().actionTables.isEmpty())
        assertTrue(config.pwm.pinRoles.isEmpty())
    }

    @Test
    fun engineerConfigReadNormalizesModeKeys() {
        val short = EngineerConfig.fromJson(JsonParser.parseObject("""{"mode_keys":["A"]}"""))
        assertEquals(listOf<String?>("A", null, null, null), short.modeKeys)
        val long = EngineerConfig.fromJson(JsonParser.parseObject("""{"mode_keys":["A","B","C","D","E"]}"""))
        assertEquals(listOf<String?>("A", "B", "C", "D"), long.modeKeys, "mode_keys 只保留前 4 个")
        assertEquals(emptyList(), EngineerConfig.fromJson(JsonParser.parseObject("{}")).modes)
    }

    @Test
    fun infantryAndChassisDefaults() {
        val infantry = InfantryConfig()
        assertEquals(ProjectKind.Infantry, infantry.kind)
        assertEquals(1, infantry.yawActuators.size, "新建步兵工程默认 1 个空执行器")
        assertEquals(1, infantry.pitchActuators.size)
        assertEquals(100, infantry.yawSensitivity)
        assertTrue(infantry.chassis.enabled)
        assertEquals(100, infantry.chassis.turnSensitivity)
        assertNull(infantry.feederPin)

        val chassis = ChassisConfig()
        assertEquals(WheelConfig(), chassis.leftFront)
        assertNull(chassis.normalSpeed)
        val json = chassis.toJson()
        assertEquals(
            listOf(
                "enabled",
                "left_front",
                "left_rear",
                "right_front",
                "right_rear",
                "normal_speed",
                "sprint_speed",
                "sprint_enabled",
                "turn_reversed",
                "turn_sensitivity",
            ),
            json.keys(),
        )
        assertEquals(true, json["enabled"].asBooleanOrNull())
        assertNull(json["normal_speed"].asIntOrNull())
    }

    @Test
    fun remoteConfigAlwaysWritesBothKeys() {
        val json = RemoteConfig().toJson()
        assertEquals(listOf("channel", "deadzone"), json.keys())
        assertNull(json["channel"].asIntOrNull())
    }

    @Test
    fun musicConfigDefaults() {
        val music = MusicConfig()
        assertEquals(ProjectKind.Music, music.kind)
        assertEquals(480, music.ticksPerQuarter)
        assertEquals(MusicOverlapMode.Nearest, music.overlapMode)
        assertTrue(music.newNoteInterrupts)
        assertEquals(0, music.keySignatureFifths)
        assertEquals(1, music.tempoEvents.size)
        assertEquals(1, music.timeSignatureEvents.size)
        assertNull(music.sourceName)
    }

    @Test
    fun guideProgressInitialPerKind() {
        for (kind in ProjectKind.entries) {
            val progress = GuideProgress.initial(kind)
            assertEquals(kind.firstStepId, progress.currentStepId)
            assertEquals(listOf(kind.firstStepId), progress.visitedStepIds)
        }
        assertEquals("tests", GuideProgress.initial(ProjectKind.Debug).currentStepId)
        assertEquals("music", GuideProgress.initial(ProjectKind.Music).currentStepId)
    }

    @Test
    fun projectKindStepsMatchFlutterController() {
        assertEquals(listOf(6, 7, 4, 4), ProjectKind.entries.map { it.steps.size })
        assertEquals(ProjectKind.entries.toList(), ProjectKind.ALL)
        assertEquals(listOf("infantry", "engineer", "debug", "music"), ProjectKind.entries.map { it.wireName })
        assertEquals(listOf("步兵项目", "工程项目", "调试项目", "音乐项目"), ProjectKind.entries.map { it.label })
        for (kind in ProjectKind.entries) {
            val stepIds = kind.steps.map { it.id }
            assertEquals(stepIds.size, stepIds.toSet().size, "步骤 ID 应唯一：$kind")
            assertEquals("deploy", kind.steps.last().id)
            assertEquals(kind.firstStepId, kind.steps.first().id)
        }
    }

    @Test
    fun enumParsingFallsBack() {
        val fallback = wireEnumOr(null, ControlMode.entries, ControlMode.Direct)
        assertEquals(ControlMode.Direct, fallback)
        assertEquals(ControlMode.Speed, wireEnumOr(JsonString("speed"), ControlMode.entries, ControlMode.Direct))
        assertNull(wireEnumOrNull(JsonString("nope"), ControlMode.entries))
        assertNull(wireEnumOrNull(JsonInteger(5), ControlMode.entries))
        assertEquals(ProjectKind.Debug, ProjectKind.fromWireOr("debug"))
        assertEquals(ProjectKind.Infantry, ProjectKind.fromWireOr(null))
    }
}
