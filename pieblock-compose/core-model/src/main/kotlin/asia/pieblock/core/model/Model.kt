package asia.pieblock.core.model

// ---------------------------------------------------------------------------
// 枚举（存档值即 Dart `enum.name`）
// ---------------------------------------------------------------------------

enum class Direction(override val wireName: String) : WireEnum {
    Forward("forward"),
    Reverse("reverse"),
}

enum class DriveType(override val wireName: String) : WireEnum {
    Servo("servo"),
    Motor("motor"),
}

enum class DebugDriveType(override val wireName: String) : WireEnum {
    Motor("motor"),
    Servo("servo"),
    Friction("friction"),
}

enum class ArrowBehavior(override val wireName: String) : WireEnum {
    Move("move"),
    Sprint("sprint"),
    Other("other"),
}

enum class FeedMode(override val wireName: String) : WireEnum {
    BlockingOpenLoop("blockingOpenLoop"),
    VisualClosedLoop("visualClosedLoop"),
}

enum class FrictionMode(override val wireName: String) : WireEnum {
    BrushlessEsc("brushlessEsc"),
    Disabled("disabled"),
}

enum class PinRole(override val wireName: String) : WireEnum {
    Motor("motor"),
    Servo("servo"),
    Friction("friction"),
    JitterMotor("jitterMotor"),
    Unused("unused"),
}

enum class PwmFrequency(override val wireName: String) : WireEnum {
    Hz50("hz50"),
    Hz10000("hz10000"),
}

enum class SwitchStrategy(override val wireName: String) : WireEnum {
    Cycle("cycle"),
    Direct("direct"),
}

enum class ControlMode(override val wireName: String) : WireEnum {
    Direct("direct"),
    Incremental("incremental"),
    Speed("speed"),
    Accelerate("accelerate"),
    Single("single"),
    Continuous("continuous"),
    FrictionToggle("frictionToggle"),
    FrictionStep("frictionStep"),
    FrictionContinuous("frictionContinuous"),
    FrictionAxis("frictionAxis"),
}

enum class ActionInputKind(override val wireName: String) : WireEnum {
    Remote("remote"),
    Unspecified("unspecified"),
}

enum class ActionOutputKind(override val wireName: String) : WireEnum {
    Pin("pin"),
    Integer("integer"),
    Rational("rational"),
}

// ---------------------------------------------------------------------------
// 常量（对齐 Dart models.dart 顶层常量）
// ---------------------------------------------------------------------------

/** 扩展板输出引脚。 */
val EXPANSION_PINS: List<String> = listOf("P60", "P62", "P64", "P66", "P74", "P75", "P76", "P77")

/** 主控板舵机引脚。 */
val MAIN_SERVO_PINS: List<String> = listOf("MP03", "MP74")

/** 工程全部输出引脚：扩展板 8 个 + 主控板 2 个。 */
val ALL_OUTPUT_PINS: List<String> = EXPANSION_PINS + MAIN_SERVO_PINS

/** PWM 引脚（与 [ALL_OUTPUT_PINS] 相同，语义上用于 PWM 配置）。 */
val PWM_PINS: List<String> = ALL_OUTPUT_PINS

/** 调试工程测试项引脚。 */
val DEBUG_PINS: List<String> = listOf("P60", "P62", "P64", "P66", "P74", "P75", "P76", "P77", "MP03", "MP74")

/** 旧工程 / 步兵 / 调试工程沿用的默认摩擦轮引脚。 */
val LEGACY_FRICTION_PINS: List<String> = listOf("P64", "P66")

/** 预制四轮底盘可选引脚对（轮子两路 PWM）。 */
val CHASSIS_PINS: List<String> = listOf("P60 P61", "P62 P63", "P74 P24", "P75 P25", "P76 P26", "P77 P27")

/** 遥控器数字按键（含方向键与摇杆按下）。 */
val DIGITAL_REMOTE_KEYS: List<String> = listOf("E", "↑", "↓", "←", "→", "A", "B", "C", "D", "LC", "RC")

/** 遥控器摇杆轴输入。 */
val AXIS_REMOTE_INPUTS: List<String> = listOf("LX", "LY", "RX", "RY")

/** 遥控器全部可用输入（数字按键 + 摇杆轴）。 */
val REMOTE_KEYS: List<String> = DIGITAL_REMOTE_KEYS + AXIS_REMOTE_INPUTS

/** 摩擦轮控制参数与映射律（对齐 Dart `Friction`）。 */
object Friction {
    /** 电调启动占空比，同时也是比例映射的下界。 */
    const val START_DUTY: Int = 500

    /** 油门的量程上限（百分比）。 */
    const val LEVEL_MAX: Int = 100

    const val MIN_MAX_DUTY: Int = 500
    const val MAX_MAX_DUTY: Int = 800

    /** 摩擦轮目标占空比低于这个值时给提醒（调试项目用它做测试项下限提醒）。 */
    const val LOW_DUTY_WARNING: Int = 650

    /** 旧工程、步兵与调试工程沿用的默认摩擦轮引脚。 */
    val PINS: List<String> = LEGACY_FRICTION_PINS

    /**
     * 把 [level] 百分比油门按 [maxDuty] 映射为占空比。
     *
     * Dart：`startDuty + (level.clamp(0, 100) * span) ~/ 100`（向零截断整除）。
     */
    fun dutyOfLevel(level: Int, maxDuty: Int): Int {
        val span = maxDuty - START_DUTY
        return START_DUTY + level.coerceIn(0, LEVEL_MAX) * span / LEVEL_MAX
    }
}

/** 工程输出引脚的硬件能力（对齐 Dart `EngineerPinCapabilities`）。 */
object EngineerPinCapabilities {
    val MOTOR_PINS: List<String> = listOf("P60", "P62", "P74", "P75", "P76", "P77")

    /** 工程全部输出脚：8 个扩展板脚 + 主控板 MP03/MP74。 */
    val ALL_OUTPUT_PINS: List<String> = EXPANSION_PINS + MAIN_SERVO_PINS

    /** 旧工程、步兵和调试工程沿用的默认摩擦轮脚。 */
    val LEGACY_FRICTION_PINS: List<String> = listOf("P64", "P66")

    val SERVO_PINS: List<String> = ALL_OUTPUT_PINS

    /** Dart `EngineerPinCapabilities.supportsRole(pin, role)`。 */
    fun supportsRole(pin: String, role: PinRole): Boolean = when (role) {
        PinRole.Motor, PinRole.JitterMotor -> pin in MOTOR_PINS
        PinRole.Friction, PinRole.Servo, PinRole.Unused -> pin in ALL_OUTPUT_PINS
    }

    /** `allowsRole` 是 [supportsRole] 的旧别名，保留便于迁移期阅读。 */
    fun allowsRole(pin: String, role: PinRole): Boolean = supportsRole(pin, role)

    fun allowedRoles(pin: String): List<PinRole> = PinRole.entries.filter { supportsRole(pin, it) }
}

// ---------------------------------------------------------------------------
// 数值：Dart `num`（整数与小数在存档里的形态不同，必须保留）
// ---------------------------------------------------------------------------

/**
 * 动作参数：Dart 里是 `num?`，可能写成整数或带小数（最多两位）。
 *
 * 为了 `toJson` 逐字节还原（`5` 与 `5.0` 形态不同），不能用 Kotlin `Double` 一把梭。
 * 下游（codegen/validation）用 [asInt] / [asDouble] 取值，用 [isZero] / [signum]
 * 做判断，[Dart] 的 `.toInt()` / `.toDouble()` / `== 0` / `.abs()` 都能找到对应写法。
 */
sealed interface NumberValue : Comparable<NumberValue> {
    data class Integer(val value: Long) : NumberValue {
        override val asDouble: Double get() = value.toDouble()
        override val asInt: Int get() = value.toInt()
        override val asLong: Long get() = value
        override fun abs(): NumberValue = Integer(kotlin.math.abs(value))
        override fun negated(): NumberValue = Integer(-value)
        override val signum: Int get() = when {
            value > 0L -> 1
            value < 0L -> -1
            else -> 0
        }
        override fun isZero(): Boolean = value == 0L
        override fun toJson(): JsonValue = JsonInteger(value)
    }

    data class Decimal(val value: Double) : NumberValue {
        override val asDouble: Double get() = value
        override val asInt: Int get() = value.toInt()
        override val asLong: Long get() = value.toLong()
        override fun abs(): NumberValue = Decimal(kotlin.math.abs(value))
        override fun negated(): NumberValue = Decimal(-value)
        override val signum: Int get() = when {
            value > 0.0 -> 1
            value < 0.0 -> -1
            else -> 0
        }

        override fun isZero(): Boolean = value == 0.0
        override fun toJson(): JsonValue = JsonDecimal(value)
    }

    /** Dart `num.toDouble()`。 */
    val asDouble: Double

    /** Dart `num.toInt()`（向零截断后转 `Int`）。 */
    val asInt: Int

    /** Dart `num.toInt()`（保留 `Long` 范围）。 */
    val asLong: Long

    /** Dart `num.abs()`。 */
    fun abs(): NumberValue

    /** Dart 一元负号。 */
    fun negated(): NumberValue

    /** Dart `num.sign`：-1 / 0 / 1。 */
    val signum: Int

    /** 是否等于 Dart 的 `0`。 */
    fun isZero(): Boolean

    fun toJson(): JsonValue

    override fun compareTo(other: NumberValue): Int = asDouble.compareTo(other.asDouble)

    companion object {
        fun of(value: Int): NumberValue = Integer(value.toLong())

        fun of(value: Long): NumberValue = Integer(value)

        fun of(value: Double): NumberValue = Decimal(value)

        /** 从 Dart `Number`（JSON 解析结果）构造，保留整型/浮点形态。 */
        fun fromDartNumber(value: Number): NumberValue = when (value) {
            is Int -> Integer(value.toLong())
            is Long -> Integer(value)
            is Short -> Integer(value.toLong())
            is Byte -> Integer(value.toLong())
            else -> Decimal(value.toDouble())
        }

        /** 按 `j['parameter'] as num?` 语义读取；非数值返回 `null`。 */
        fun fromJson(value: JsonValue?): NumberValue? = when (value) {
            is JsonInteger -> Integer(value.value)
            is JsonDecimal -> Decimal(value.value)
            else -> null
        }
    }
}

// ---------------------------------------------------------------------------
// 四轮底盘 / 遥控器 / PWM
// ---------------------------------------------------------------------------

/** 遥控器配置。 */
data class RemoteConfig(
    val channel: Int? = null,
    val deadzone: Int? = null,
) {
    fun toJson(): JsonObject = jsonObject {
        put("channel", channel)
        put("deadzone", deadzone)
    }

    companion object {
        fun fromJson(json: JsonObject): RemoteConfig = RemoteConfig(
            channel = json.intOrNull("channel"),
            deadzone = json.intOrNull("deadzone"),
        )
    }
}

/** 一个轮子的配置；存档里 `pin` 是「两路 PWM」的引脚对字符串。 */
data class WheelConfig(
    val pin: String? = null,
    val direction: Direction? = null,
) {
    fun toJson(): JsonObject = jsonObject {
        put("pin", pin)
        put("direction", direction)
    }

    companion object {
        fun fromJson(json: JsonObject): WheelConfig = WheelConfig(
            pin = json.dartStringOrNull("pin"),
            direction = wireEnumOrNull(json["direction"], Direction.entries),
        )
    }
}

/** 预制四轮底盘配置。 */
data class ChassisConfig(
    val enabled: Boolean = true,
    val leftFront: WheelConfig = WheelConfig(),
    val leftRear: WheelConfig = WheelConfig(),
    val rightFront: WheelConfig = WheelConfig(),
    val rightRear: WheelConfig = WheelConfig(),
    val normalSpeed: Int? = null,
    val sprintSpeed: Int? = null,
    val sprintEnabled: Boolean = false,
    val turnReversed: Boolean = false,
    val turnSensitivity: Int = 100,
) {
    fun toJson(): JsonObject = jsonObject {
        put("enabled", enabled)
        put("left_front", leftFront.toJson())
        put("left_rear", leftRear.toJson())
        put("right_front", rightFront.toJson())
        put("right_rear", rightRear.toJson())
        put("normal_speed", normalSpeed)
        put("sprint_speed", sprintSpeed)
        put("sprint_enabled", sprintEnabled)
        put("turn_reversed", turnReversed)
        put("turn_sensitivity", turnSensitivity)
    }

    companion object {
        /** 构造函数的默认值（`enabled = true`、灵敏度 100）。 */
        fun defaults(): ChassisConfig = ChassisConfig()

        fun fromJson(json: JsonObject): ChassisConfig = ChassisConfig(
            enabled = json.boolOrNull("enabled") ?: true,
            leftFront = WheelConfig.fromJson(json.objectOrEmpty("left_front")),
            leftRear = WheelConfig.fromJson(json.objectOrEmpty("left_rear")),
            rightFront = WheelConfig.fromJson(json.objectOrEmpty("right_front")),
            rightRear = WheelConfig.fromJson(json.objectOrEmpty("right_rear")),
            normalSpeed = json.intOrNull("normal_speed"),
            sprintSpeed = json.intOrNull("sprint_speed"),
            sprintEnabled = json.boolOrNull("sprint_enabled") ?: false,
            turnReversed = json.boolOrNull("turn_reversed") ?: false,
            turnSensitivity = json.intOrNull("turn_sensitivity") ?: 100,
        )
    }
}

/** 清理引脚备注：去掉首尾空白，丢弃空备注，避免把空串写进存档。 */
internal fun normalizePinNotes(notes: Map<String, String>): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    for ((pin, note) in notes) {
        val trimmed = note.trim()
        if (trimmed.isNotEmpty()) result[pin] = trimmed
    }
    return result
}

/** PWM 组配置（工程项目的引脚角色、舵机中位/限幅、摩擦轮满油占空比等）。 */
data class PwmGroupConfig(
    val pwma: PwmFrequency? = null,
    val pwmb: PwmFrequency? = null,
    val buzzerDisabled: Boolean = false,
    val pinRoles: Map<String, PinRole> = emptyMap(),
    val servoMids: Map<String, Int> = emptyMap(),
    val servoMinLimits: Map<String, Int> = emptyMap(),
    val servoMaxLimits: Map<String, Int> = emptyMap(),
    val frictionMaxDuties: Map<String, Int> = emptyMap(),
    val pinNotes: Map<String, String> = emptyMap(),
) {
    /**
     * 引脚的最终输出角色。
     *
     * 扩展板引脚必须显式配置；主控板 MP03/MP74 旧工程文件里没有记录角色，
     * 按历史行为默认当作舵机。
     */
    fun roleOf(pin: String): PinRole? = pinRoles[pin] ?: if (pin in MAIN_SERVO_PINS) PinRole.Servo else null

    /** 该引脚是否作为舵机输出（主控板引脚缺省按舵机处理）。 */
    fun isServoPin(pin: String): Boolean = roleOf(pin) == PinRole.Servo

    fun toJson(): JsonObject = jsonObject {
        put("pwma", pwma)
        put("pwmb", pwmb)
        put("buzzer_disabled", buzzerDisabled)
        putObject("pin_roles") {
            for (pin in PWM_PINS) put(pin, pinRoles[pin])
        }
        val notes = LinkedHashMap<String, String>()
        for (pin in PWM_PINS) {
            // Dart 的 PwmGroupConfig 构造时就清理备注（去首尾空白、丢弃空串），
            // 这里在写出时同口径处理，保证存档里不会出现空备注。
            val note = pinNotes[pin]?.trim() ?: continue
            if (note.isEmpty()) continue
            notes[pin] = note
        }
        if (notes.isNotEmpty()) {
            putObject("pin_notes") {
                for ((pin, note) in notes) put(pin, note)
            }
        }
        putObject("servo_mids") {
            for (pin in PWM_PINS) put(pin, servoMids[pin])
        }
        putObject("servo_min_limits") {
            for (pin in PWM_PINS) put(pin, servoMinLimits[pin])
        }
        putObject("servo_max_limits") {
            for (pin in PWM_PINS) put(pin, servoMaxLimits[pin])
        }
        putObject("friction_max_duties") {
            for (pin in PWM_PINS) {
                if (pin in LEGACY_FRICTION_PINS || frictionMaxDuties.containsKey(pin)) {
                    put(pin, frictionMaxDuties[pin])
                }
            }
        }
    }

    companion object {
        fun fromJson(json: JsonObject): PwmGroupConfig {
            val roles = LinkedHashMap<String, PinRole>()
            for ((pin, raw) in json.objectOrEmpty("pin_roles").entries()) {
                val role = wireEnumOrNull(raw, PinRole.entries) ?: continue
                roles[pin] = role
            }
            fun intMap(key: String): Map<String, Int> {
                val result = LinkedHashMap<String, Int>()
                for ((pin, raw) in json.objectOrEmpty(key).entries()) {
                    val value = raw.asIntOrNull() ?: continue
                    result[pin] = value
                }
                return result
            }
            val notes = LinkedHashMap<String, String>()
            for ((pin, raw) in json.objectOrEmpty("pin_notes").entries()) {
                val note = raw.asStringOrNull() ?: continue
                notes[pin] = note
            }
            return PwmGroupConfig(
                pwma = wireEnumOrNull(json["pwma"], PwmFrequency.entries),
                pwmb = wireEnumOrNull(json["pwmb"], PwmFrequency.entries),
                buzzerDisabled = json.boolOrNull("buzzer_disabled") ?: false,
                pinRoles = roles,
                servoMids = intMap("servo_mids"),
                servoMinLimits = intMap("servo_min_limits"),
                servoMaxLimits = intMap("servo_max_limits"),
                frictionMaxDuties = intMap("friction_max_duties"),
                pinNotes = normalizePinNotes(notes),
            )
        }
    }
}

/** 云台单个轴上的一个执行器：一个驱动类型、一个 IO、一个方向。 */
data class AxisActuator(
    val drive: DriveType? = null,
    val pin: String? = null,
    val direction: Direction? = null,
    val midOffset: Int? = null,
    val minLimit: Int? = null,
    val maxLimit: Int? = null,
) {
    fun toJson(): JsonObject = jsonObject {
        put("drive", drive)
        put("pin", pin)
        put("direction", direction)
        put("mid_offset", midOffset)
        put("min_limit", minLimit)
        put("max_limit", maxLimit)
    }

    companion object {
        fun fromJson(json: JsonObject): AxisActuator = AxisActuator(
            drive = wireEnumOrNull(json["drive"], DriveType.entries),
            pin = json.dartStringOrNull("pin"),
            direction = wireEnumOrNull(json["direction"], Direction.entries),
            midOffset = json.intOrNull("mid_offset"),
            minLimit = json.intOrNull("min_limit"),
            maxLimit = json.intOrNull("max_limit"),
        )
    }
}
