package asia.pieblock.core.model

/**
 * 动作行：一个按键输入到引脚/变量的映射（对齐 Dart `ActionMapping`）。
 *
 * 18 → 19 迁移：旧档用独立的 `direction` 字段表示朝向，19 起方向并入
 * [parameter] 正负；只有方向真正参与生成的控制方式才折算（见 [fromJson]）。
 */
data class ActionMapping(
    val id: String = newId(),
    val inputKind: ActionInputKind = ActionInputKind.Remote,
    val key: String? = null,
    val outputKind: ActionOutputKind = ActionOutputKind.Pin,
    val pin: String? = null,
    val variableName: String? = null,
    val expression: String? = null,
    val mode: ControlMode? = null,
    /** 带符号参数：正负表示原来「方向」字段的朝向。 */
    val parameter: NumberValue? = null,
) {
    /** 复制动作配置，保留字段并生成新的 id。 */
    fun duplicate(): ActionMapping = copy(id = newId())

    fun toJson(): JsonObject = jsonObject {
        put("id", id)
        put("input_kind", inputKind)
        put("key", key)
        put("output_kind", outputKind)
        put("pin", pin)
        put("variable", variableName)
        put("expression", expression)
        put("mode", mode)
        putNullable("parameter", parameter?.toJson())
    }

    companion object {
        fun fromJson(json: JsonObject): ActionMapping {
            val mode = wireEnumOrNull(json["mode"], ControlMode.entries)
            val parameter = NumberValue.fromJson(json["parameter"])
            // 17/18 存档用独立的 direction 字段表示方向，19 起方向并入参数正负。
            // 速度/增速/启停/摇杆油门原本忽略方向，不折算。
            val legacyDirection = wireEnumOrNull(json["direction"], Direction.entries)
            val signedByDirection = legacyDirection == Direction.Reverse &&
                mode in SIGNED_BY_DIRECTION_MODES
            val signedParameter = if (signedByDirection && parameter != null) {
                parameter.negated()
            } else {
                parameter
            }
            return ActionMapping(
                id = json.dartStringOrNull("id") ?: newId(),
                inputKind = wireEnumOr(json["input_kind"], ActionInputKind.entries, ActionInputKind.Remote),
                key = json.dartStringOrNull("key"),
                outputKind = wireEnumOr(json["output_kind"], ActionOutputKind.entries, ActionOutputKind.Pin),
                pin = json.dartStringOrNull("pin"),
                variableName = json.dartStringOrNull("variable"),
                expression = json.dartStringOrNull("expression"),
                mode = mode,
                parameter = signedParameter,
            )
        }

        private val SIGNED_BY_DIRECTION_MODES: Set<ControlMode> = setOf(
            ControlMode.Direct,
            ControlMode.Incremental,
            ControlMode.Single,
            ControlMode.Continuous,
            ControlMode.FrictionStep,
            ControlMode.FrictionContinuous,
        )
    }
}

/** 动作表的一行：一个输出引脚在各档位的目标值。 */
data class ActionTableRow(
    val pin: String? = null,
    val values: List<Int?> = emptyList(),
) {
    fun toJson(): JsonObject = jsonObject {
        put("pin", pin)
        putArray("values", values.map { it?.let { value -> JsonInteger(value.toLong()) } ?: JsonNull })
    }

    companion object {
        fun fromJson(json: JsonObject): ActionTableRow = ActionTableRow(
            pin = json.dartStringOrNull("pin"),
            values = json.arrayOrEmpty("values").map { it.asIntOrNull() },
        )
    }
}

/**
 * 动作表：一个按键循环切换的一组档位（对齐 Dart `ActionTable`）。
 *
 * 格式 18 新增；格式 22 新增 [wrap]（越界重复，缺省开启）。
 */
data class ActionTable(
    val id: String = newId(),
    val key: String? = null,
    val previousKey: String? = null,
    val steps: Int? = null,
    val rows: List<ActionTableRow> = emptyList(),
    val wrap: Boolean = true,
) {
    /** 复制动作表，保留字段并生成新的 id。 */
    fun duplicate(): ActionTable = copy(id = newCopyId(id))

    fun toJson(): JsonObject = jsonObject {
        put("id", id)
        put("key", key)
        put("prev_key", previousKey)
        put("steps", steps)
        putArray("rows", rows.map { it.toJson() })
        put("wrap", wrap)
    }

    companion object {
        fun fromJson(json: JsonObject): ActionTable = ActionTable(
            id = json.dartStringOrNull("id") ?: newId(),
            key = json.dartStringOrNull("key"),
            previousKey = json.dartStringOrNull("prev_key"),
            steps = json.intOrNull("steps"),
            rows = json.arrayOrEmpty("rows").objects().map(ActionTableRow::fromJson),
            wrap = json.boolOrNull("wrap") ?: true,
        )
    }
}

/** 工程项目的模式配置（对齐 Dart `EngineerModeConfig`）。 */
data class EngineerModeConfig(
    val id: String = newId(),
    val preserveChassis: Boolean = false,
    val actions: List<ActionMapping> = emptyList(),
    /** 按键动作表：格式 18 新增，旧存档读入为空。 */
    val actionTables: List<ActionTable> = emptyList(),
) {
    fun toJson(): JsonObject = jsonObject {
        put("id", id)
        put("preserve_chassis", preserveChassis)
        putArray("actions", actions.map { it.toJson() })
        // 为空时省略：格式 17 存档读入再保存不会凭空多出字段。
        if (actionTables.isNotEmpty()) {
            putArray("action_tables", actionTables.map { it.toJson() })
        }
    }

    companion object {
        fun fromJson(json: JsonObject): EngineerModeConfig = EngineerModeConfig(
            id = json.dartStringOrNull("id") ?: newId(),
            preserveChassis = json.boolOrNull("preserve_chassis") ?: false,
            actions = json.arrayOrEmpty("actions").objects().map(ActionMapping::fromJson),
            actionTables = json.arrayOrEmpty("action_tables").objects().map(ActionTable::fromJson),
        )
    }
}

/** 工程项目配置（对齐 Dart `EngineerConfig`）。 */
data class EngineerConfig(
    override val remote: RemoteConfig = RemoteConfig(),
    override val chassis: ChassisConfig = ChassisConfig(),
    val pwm: PwmGroupConfig = PwmGroupConfig(),
    val modeCount: Int? = null,
    val switchStrategy: SwitchStrategy? = null,
    val modeSwitchKey: String? = null,
    val modeKeys: List<String?> = defaultEngineerModeKeys(),
    val modes: List<EngineerModeConfig> = defaultEngineerModes(),
) : RobotConfig {
    override val kind: ProjectKind get() = ProjectKind.Engineer

    override fun toJson(): JsonObject = jsonObject {
        put("remote", remote.toJson())
        put("chassis", chassis.toJson())
        put("pwm", pwm.toJson())
        put("mode_count", modeCount)
        put("switch_strategy", switchStrategy)
        put("mode_switch_key", modeSwitchKey)
        putArray("mode_keys", modeKeys.map { it?.let(::JsonString) ?: JsonNull })
        putArray("modes", modes.map { it.toJson() })
    }

    companion object {
        fun fromJson(json: JsonObject): EngineerConfig {
            val rawKeys = json.arrayOrEmpty("mode_keys")
            val modeKeys = rawKeys.map { it.dartStringOrNull() }
                .let { keys -> keys + List((4 - keys.size).coerceAtLeast(0)) { null } }
                .take(4)
            return EngineerConfig(
                remote = RemoteConfig.fromJson(json.objectOrEmpty("remote")),
                chassis = ChassisConfig.fromJson(json.objectOrEmpty("chassis")),
                pwm = PwmGroupConfig.fromJson(json.objectOrEmpty("pwm")),
                modeCount = json.intOrNull("mode_count"),
                switchStrategy = wireEnumOrNull(json["switch_strategy"], SwitchStrategy.entries),
                modeSwitchKey = json.dartStringOrNull("mode_switch_key"),
                modeKeys = modeKeys,
                modes = json.arrayOrEmpty("modes").objects().map(EngineerModeConfig::fromJson),
            )
        }
    }
}

private fun defaultEngineerModeKeys(): List<String?> = listOf(null, null, null, null)

private fun defaultEngineerModes(): List<EngineerModeConfig> =
    listOf(EngineerModeConfig(preserveChassis = true))
