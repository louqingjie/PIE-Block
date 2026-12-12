package asia.pieblock.core.model

/**
 * 步兵工程配置（对齐 Dart `InfantryConfig`）。
 *
 * 构造函数的默认值用于新建工程；[fromJson] 的宽松解析用于读入旧档，两者刻意分开：
 * 例如旧档缺失 `yaw` 时解析结果是空执行器列表，而构造函数默认给 1 个空执行器。
 */
data class InfantryConfig(
    override val remote: RemoteConfig = RemoteConfig(),
    override val chassis: ChassisConfig = ChassisConfig(),
    val feederPin: String? = null,
    val feederDirection: Direction? = null,
    val yawActuators: List<AxisActuator> = listOf(AxisActuator()),
    val pitchActuators: List<AxisActuator> = listOf(AxisActuator()),
    /** 云台轴灵敏度百分比：同轴多个执行器共用，100 为旧版行为（格式 23 新增）。 */
    val yawSensitivity: Int = 100,
    val pitchSensitivity: Int = 100,
    val arrowBehavior: ArrowBehavior? = null,
    val feedMode: FeedMode? = null,
    val triggerKey: String? = null,
    val reverseFeedKey: String? = null,
    val triggerSpeed: Int? = null,
    val triggerTimeMs: Int? = null,
    val frictionMode: FrictionMode? = null,
    val frictionKey: String? = null,
    val frictionUpKey: String? = null,
    val frictionDownKey: String? = null,
    val frictionP64MaxDuty: Int? = null,
    val frictionP66MaxDuty: Int? = null,
    val frictionLevelStep: Int? = null,
    val zeroEnabled: Boolean = false,
    val buzzerDisabled: Boolean = false,
) : RobotConfig {
    override val kind: ProjectKind get() = ProjectKind.Infantry

    /** [yaw] 为 true 时返回 Yaw 轴的执行器，否则返回 Pitch 轴的执行器。 */
    fun actuators(yaw: Boolean): List<AxisActuator> = if (yaw) yawActuators else pitchActuators

    override fun toJson(): JsonObject = jsonObject {
        put("remote", remote.toJson())
        put("chassis", chassis.toJson())
        put("feeder_pin", feederPin)
        put("feeder_direction", feederDirection)
        putArray("yaw", yawActuators.map { it.toJson() })
        putArray("pitch", pitchActuators.map { it.toJson() })
        put("yaw_sensitivity", yawSensitivity)
        put("pitch_sensitivity", pitchSensitivity)
        put("arrow_behavior", arrowBehavior)
        put("feed_mode", feedMode)
        put("trigger_key", triggerKey)
        put("reverse_feed_key", reverseFeedKey)
        put("trigger_speed", triggerSpeed)
        put("trigger_time_ms", triggerTimeMs)
        put("friction_mode", frictionMode)
        put("friction_key", frictionKey)
        put("friction_up_key", frictionUpKey)
        put("friction_down_key", frictionDownKey)
        put("friction_p64_max_duty", frictionP64MaxDuty)
        put("friction_p66_max_duty", frictionP66MaxDuty)
        put("friction_level_step", frictionLevelStep)
        put("zero_enabled", zeroEnabled)
        put("buzzer_disabled", buzzerDisabled)
    }

    companion object {
        fun fromJson(json: JsonObject): InfantryConfig {
            fun actuators(key: String): List<AxisActuator> =
                json.arrayOrEmpty(key).objects().map(AxisActuator::fromJson)
            return InfantryConfig(
                remote = RemoteConfig.fromJson(json.objectOrEmpty("remote")),
                chassis = ChassisConfig.fromJson(json.objectOrEmpty("chassis")),
                feederPin = json.dartStringOrNull("feeder_pin"),
                feederDirection = wireEnumOrNull(json["feeder_direction"], Direction.entries),
                yawActuators = actuators("yaw"),
                pitchActuators = actuators("pitch"),
                yawSensitivity = json.intOrNull("yaw_sensitivity") ?: 100,
                pitchSensitivity = json.intOrNull("pitch_sensitivity") ?: 100,
                arrowBehavior = wireEnumOrNull(json["arrow_behavior"], ArrowBehavior.entries),
                feedMode = wireEnumOrNull(json["feed_mode"], FeedMode.entries),
                triggerKey = json.dartStringOrNull("trigger_key"),
                reverseFeedKey = json.dartStringOrNull("reverse_feed_key"),
                triggerSpeed = json.intOrNull("trigger_speed"),
                triggerTimeMs = json.intOrNull("trigger_time_ms"),
                frictionMode = wireEnumOrNull(json["friction_mode"], FrictionMode.entries),
                frictionKey = json.dartStringOrNull("friction_key"),
                frictionUpKey = json.dartStringOrNull("friction_up_key"),
                frictionDownKey = json.dartStringOrNull("friction_down_key"),
                frictionP64MaxDuty = json.intOrNull("friction_p64_max_duty"),
                frictionP66MaxDuty = json.intOrNull("friction_p66_max_duty"),
                frictionLevelStep = json.intOrNull("friction_level_step"),
                zeroEnabled = json.boolOrNull("zero_enabled") ?: false,
                buzzerDisabled = json.boolOrNull("buzzer_disabled") ?: false,
            )
        }
    }
}
