package asia.pieblock.core.model

/**
 * 调试工程的一个测试项（对齐 Dart `DebugTestItem`）。
 *
 * 电机项 = 带符号速度（−10000~10000），舵机项 = 带符号角度（−90~90），
 * 摩擦轮项 = 目标占空比（[Friction.MIN_MAX_DUTY]–[Friction.MAX_MAX_DUTY]）。
 * 18 → 19 迁移：旧档用独立 `direction` 字段表示方向，19 起由 [value] 正负表示。
 */
data class DebugTestItem(
    val id: String? = null,
    val pin: String,
    val enabled: Boolean = false,
    val driveType: DebugDriveType? = null,
    val value: Int? = null,
    val durationMs: Int = 3000,
) {
    /** 复制测试项，保留启用状态与全部参数，并生成新的稳定 id。 */
    fun duplicate(): DebugTestItem = copy(id = newCopyId(pin))

    fun toJson(): JsonObject = jsonObject {
        if (id != null) put("id", id)
        put("pin", pin)
        put("enabled", enabled)
        put("drive_type", driveType)
        put("value", value)
        // 摩擦轮项没有时长概念，省略字段（与 Dart 一致）。
        if (driveType != DebugDriveType.Friction) put("duration_ms", durationMs)
    }

    companion object {
        /** 某引脚的默认测试项（未启用、参数留空）。 */
        fun defaultsFor(pin: String): DebugTestItem = DebugTestItem(pin = pin)

        fun fromJson(json: JsonObject): DebugTestItem {
            val driveType = wireEnumOrNull(json["drive_type"], DebugDriveType.entries)
            val rawValue = json.intOrNull("value")
            // 17/18 存档用独立的 direction 字段表示方向，19 起方向并入数值正负。
            val legacyDirection = wireEnumOrNull(json["direction"], Direction.entries)
            val signedValue = if (
                driveType != DebugDriveType.Friction &&
                legacyDirection == Direction.Reverse &&
                rawValue != null
            ) {
                -rawValue
            } else {
                rawValue
            }
            return DebugTestItem(
                id = json.dartStringOrNull("id"),
                pin = json.dartStringOr("pin", ""),
                enabled = json.boolOrNull("enabled") ?: false,
                driveType = driveType,
                value = signedValue,
                durationMs = json.intOrNull("duration_ms") ?: 3000,
            )
        }
    }
}

/** 调试工程配置（对齐 Dart `DebugConfig`）。 */
data class DebugConfig(
    val tests: List<DebugTestItem> = defaultDebugTests(),
) : ProjectConfig {
    override val kind: ProjectKind get() = ProjectKind.Debug

    override fun toJson(): JsonObject = jsonObject {
        putArray("tests", tests.map { it.toJson() })
    }

    companion object {
        fun fromJson(json: JsonObject): DebugConfig {
            val tests = ArrayList<DebugTestItem>()
            val seen = HashSet<String>()
            for (raw in json.arrayOrEmpty("tests")) {
                val item = raw.asObjectOrNull() ?: continue
                val test = DebugTestItem.fromJson(item)
                if (test.pin in DEBUG_PINS) {
                    tests.add(test)
                    seen.add(test.pin)
                }
            }
            // 缺失引脚补默认测试项（保证十路输出都有可编辑的一行）。
            for (pin in DEBUG_PINS) {
                if (seen.add(pin)) tests.add(DebugTestItem.defaultsFor(pin))
            }
            return DebugConfig(tests)
        }
    }
}

private fun defaultDebugTests(): List<DebugTestItem> = DEBUG_PINS.map(DebugTestItem::defaultsFor)
