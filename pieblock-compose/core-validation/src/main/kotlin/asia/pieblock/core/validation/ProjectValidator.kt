package asia.pieblock.core.validation

import asia.pieblock.core.expression.ExpressionParser
import asia.pieblock.core.expression.ExpressionType
import asia.pieblock.core.expression.isValidVariableName
import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.AXIS_REMOTE_INPUTS
import asia.pieblock.core.model.ArrowBehavior
import asia.pieblock.core.model.CHASSIS_PINS
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DEBUG_PINS
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.EXPANSION_PINS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.EngineerPinCapabilities
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.Friction
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.MAIN_SERVO_PINS
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.REMOTE_KEYS
import asia.pieblock.core.model.RobotConfig
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.ValidationIssueKind
import asia.pieblock.core.model.WheelConfig
import kotlin.math.abs

/** 五线谱调号的升降号个数范围（Dart `staffKeyFifthsMin/Max`）。 */
private const val STAFF_KEY_FIFTHS_MIN = -7
private const val STAFF_KEY_FIFTHS_MAX = 7

/**
 * 工程校验器（对齐 Dart `ProjectValidator`，`packages/pieblock_core/lib/src/validator.dart`）。
 *
 * 规则顺序、`fieldPath`、文案、`stepId` 与 `kind` 均与 Dart 逐字一致：先跑机器人工程
 * 公共规则（遥控器/底盘），再按工程类型追加专属规则（步兵/工程/调试/音乐）。
 * 结果除全量 [ValidationResult.issues] 外，还给出「遥控器与底盘」页的子集
 * [ValidationResult.remoteIssues]（`stepId == "remote"`）。
 *
 * 已知未移植：Dart `_music` 末尾的五线谱固件预算提醒依赖 `staff_notation.buildStaffSong`
 * （`core-music` 尚未落地）。该提醒只影响长曲目的 warning，不影响注释中的 golden 用例。
 */
object ProjectValidator {
    /** 校验工程文档（自动按 `project_kind` 选择规则）。 */
    fun validate(document: ProjectDocument): ValidationResult = validate(document.config)

    /** 校验某类工程配置。 */
    fun validate(config: ProjectConfig): ValidationResult {
        val sink = IssueSink()
        if (config is RobotConfig) robot(config, sink)
        when (config) {
            is InfantryConfig -> infantry(config, sink)
            is EngineerConfig -> engineer(config, sink)
            is DebugConfig -> debug(config, sink)
            is MusicConfig -> music(config, sink)
        }
        val issues = sink.issues.toList()
        return ValidationResult(issues, issues.filter { it.stepId == "remote" })
    }

    /** 校验结果 JSON（`{issues, remoteIssues}`，供 CLI/golden 使用）。 */
    fun validateToJson(document: ProjectDocument): JsonObject = validate(document).toJson()
}

// ---------------------------------------------------------------------------
// 问题收集
// ---------------------------------------------------------------------------

/** 校验器内部的问题收集器（对齐 Dart `validate` 里的 `issue(...)` 闭包）。 */
private class IssueSink {
    val issues: MutableList<ValidationIssue> = mutableListOf()

    fun add(
        severity: IssueSeverity,
        path: String,
        message: String,
        step: String,
        kind: ValidationIssueKind = ValidationIssueKind.Invalid,
    ) {
        issues.add(
            ValidationIssue(
                severity = severity,
                fieldPath = path,
                message = message,
                stepId = step,
                kind = kind,
            ),
        )
    }

    fun invalid(severity: IssueSeverity, path: String, message: String, step: String) =
        add(severity, path, message, step)

    fun required(path: String, message: String, step: String) =
        add(IssueSeverity.Error, path, message, step, ValidationIssueKind.Required)

    fun error(path: String, message: String, step: String) =
        add(IssueSeverity.Error, path, message, step)

    fun warning(path: String, message: String, step: String) =
        add(IssueSeverity.Warning, path, message, step)
}

// ---------------------------------------------------------------------------
// 公共规则：遥控器与底盘（步兵/工程共用）
// ---------------------------------------------------------------------------

private fun robot(config: RobotConfig, sink: IssueSink) {
    addRange(config.remote.channel, 0, 125, "remote.channel", "遥控器通道号", "remote", sink)
    addRange(config.remote.deadzone, 0, 2047, "remote.deadzone", "摇杆死区", "remote", sink)
    val deadzone = config.remote.deadzone
    if (deadzone != null && deadzone > 500 && deadzone <= 2047) {
        sink.warning("remote.deadzone", "摇杆死区大于 500，可能影响操控灵敏度", "remote")
    }
    val engineerChassisDisabled = config is EngineerConfig && !config.chassis.enabled
    if (config is InfantryConfig && !config.chassis.enabled) {
        sink.error("chassis.enabled", "步兵项目必须启用底盘控制", "remote")
    }
    if (!engineerChassisDisabled) {
        addRange(config.chassis.normalSpeed, 0, 10000, "chassis.normal_speed", "普通速度", "remote", sink)
        addRange(
            config.chassis.sprintSpeed,
            0,
            10000,
            "chassis.sprint_speed",
            "冲刺速度",
            "remote",
            sink,
        required = config.chassis.sprintEnabled,
        )
        val normalSpeed = config.chassis.normalSpeed
        if (normalSpeed != null && normalSpeed >= 0 && normalSpeed < 4000) {
            sink.warning("chassis.normal_speed", "普通速度低于 4000，底盘移动速度可能变慢", "remote")
        }
        val sprintSpeed = config.chassis.sprintSpeed
        if (sprintSpeed != null && sprintSpeed >= 0 && sprintSpeed < 9000) {
            sink.warning("chassis.sprint_speed", "冲刺速度低于 9000，底盘移动速度可能变慢", "remote")
        }
        if (normalSpeed != null && sprintSpeed != null && sprintSpeed < normalSpeed) {
            sink.warning("chassis.sprint_speed", "冲刺速度低于普通速度，冲刺将无法生效", "remote")
        }
        addRange(
            config.chassis.turnSensitivity,
            10,
            200,
            "chassis.turn_sensitivity",
            "转向灵敏度",
            "remote",
            sink,
        )
        val turnSensitivity = config.chassis.turnSensitivity
        if (turnSensitivity > 150 && turnSensitivity <= 200) {
            sink.warning(
                "chassis.turn_sensitivity",
                "转向灵敏度高于 150%，与前后移动叠加后轮速可能超出 duty 上限",
                "remote",
            )
        }
        chassis(config.chassis, sink)
    }
}

private fun chassis(chassis: ChassisConfig, sink: IssueSink) {
    val wheels = listOf(
        ChassisWheel("chassis.left_front", "左前轮", chassis.leftFront, "left"),
        ChassisWheel("chassis.left_rear", "左后轮", chassis.leftRear, "left"),
        ChassisWheel("chassis.right_front", "右前轮", chassis.rightFront, "right"),
        ChassisWheel("chassis.right_rear", "右后轮", chassis.rightRear, "right"),
    )
    val byPin = LinkedHashMap<String, MutableList<ChassisWheelEntry>>()
    for (wheel in wheels) {
        addChoice(wheel.value.pin, "${wheel.path}.pin", "${wheel.label} IO", "remote", sink)
        addChoice(wheel.value.direction, "${wheel.path}.direction", "${wheel.label}方向", "remote", sink)
        val pin = wheel.value.pin
        if (pin != null && pin !in CHASSIS_PINS) {
            sink.error("${wheel.path}.pin", "${wheel.label}使用了非法 IO", "remote")
        }
        val normalized = InfantryPinPlanner.normalizePin(pin)
        if (normalized.isNotEmpty()) {
            byPin.getOrPut(normalized) { mutableListOf() }.add(
                ChassisWheelEntry(wheel.path, wheel.label, wheel.side, wheel.value.direction),
            )
        }
    }
    for (entries in byPin.values) {
        if (entries.size <= 1) continue
        val sides = entries.map { it.side }.toSet()
        if (sides.size == 1) {
            val dirs = entries.mapNotNull { it.direction }.toSet()
            if (dirs.size > 1) {
                val side = if (sides.single() == "left") "左" else "右"
                for (entry in entries) {
                    sink.warning(
                        "${entry.path}.direction",
                        "${side}侧两轮共用 IO 但方向不同，实际只有最后写入的方向生效",
                        "remote",
                    )
                }
            }
        } else {
            val labels = entries.map { it.label }.joinToString("、")
            for (entry in entries) {
                sink.error("${entry.path}.pin", "$labels 不能跨侧共用同一 IO", "remote")
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 调试工程
// ---------------------------------------------------------------------------

private fun debug(config: DebugConfig, sink: IssueSink) {
    if (config.tests.isEmpty() || config.tests.none { it.enabled }) {
        sink.required("tests", "至少启用一个调试项目", "tests")
    }
    val seen = mutableSetOf<String>()
    for (index in config.tests.indices) {
        val item = config.tests[index]
        val base = "tests.$index"
        if (item.pin !in DEBUG_PINS) {
            sink.error("$base.pin", "调试引脚无效", "tests")
        }
        seen.add(item.pin)
        if (!item.enabled) continue
        addChoice(item.driveType, "$base.drive_type", "${item.pin} 驱动类型", "tests", sink)
        val drive = item.driveType
        if (item.pin in MAIN_SERVO_PINS && drive != null && drive != DebugDriveType.Servo) {
            sink.error("$base.drive_type", "${item.pin} 仅支持舵机", "tests")
        }
        if (drive == DebugDriveType.Friction && item.pin !in LEGACY_FRICTION_PIN_SET) {
            sink.error("$base.drive_type", "只有 P64/P66 支持摩擦轮", "tests")
        }
        when (drive) {
            DebugDriveType.Motor -> {
                addRange(item.value, -10000, 10000, "$base.value", "${item.pin} 电机速度", "tests", sink)
                addRange(item.durationMs, 1000, 30000, "$base.duration_ms", "${item.pin} 测试时长", "tests", sink)
            }
            DebugDriveType.Servo -> {
                addRange(item.value, -90, 90, "$base.value", "${item.pin} 舵机角度", "tests", sink)
                addRange(item.durationMs, 1000, 30000, "$base.duration_ms", "${item.pin} 测试时长", "tests", sink)
            }
            DebugDriveType.Friction -> {
                // 调试项的摩擦轮直接给目标转速，不再走「油门 → 满油上限」换算。
                addRange(
                    item.value,
                    Friction.MIN_MAX_DUTY,
                    Friction.MAX_MAX_DUTY,
                    "$base.value",
                    "${item.pin} 摩擦轮目标转速",
                    "tests",
                    sink,
                )
                val value = item.value
                if (value != null && value < Friction.LOW_DUTY_WARNING) {
                    sink.warning(
                        "$base.value",
                        "${item.pin} 摩擦轮目标转速低于 ${Friction.LOW_DUTY_WARNING}，" +
                            "可能带不动摩擦轮，观察不到有效结论",
                        "tests",
                    )
                }
            }
            null -> Unit
        }
    }
    if (!seen.containsAll(DEBUG_PINS)) {
        sink.error("tests", "调试序列必须包含全部十个固定引脚", "tests")
    }
}

/** 调试工程里支持摩擦轮的引脚（Dart 里是内联常量集合 `{'P64', 'P66'}`）。 */
private val LEGACY_FRICTION_PIN_SET: Set<String> = setOf("P64", "P66")

// ---------------------------------------------------------------------------
// 音乐工程
// ---------------------------------------------------------------------------

private fun music(config: MusicConfig, sink: IssueSink) {
    if (config.keySignatureFifths < STAFF_KEY_FIFTHS_MIN || config.keySignatureFifths > STAFF_KEY_FIFTHS_MAX) {
        sink.error("music.key_signature_fifths", "调号升降号个数必须在 -7–7 之间", "music")
    }
    if (config.ticksPerQuarter < 1 || config.ticksPerQuarter > 0x7fff) {
        sink.error("music.ticks_per_quarter", "MIDI PPQ 必须在 1–32767 之间", "music")
    }
    if (config.notes.isEmpty()) {
        sink.required("music.notes", "至少添加一个音符", "music")
    }
    if (config.notes.size > 32768) {
        sink.error("music.notes", "MIDI 音符总数不能超过 32768", "music")
    }
    val ids = mutableSetOf<String>()
    for (index in config.notes.indices) {
        val note = config.notes[index]
        val path = "music.notes.$index"
        if (note.id.isEmpty() || !ids.add(note.id)) {
            sink.error("$path.id", "音符 ID 不能为空或重复", "music")
        }
        if (note.pitch < 1 || note.pitch > 127) {
            sink.error("$path.pitch", "MIDI 音高必须在 1–127 之间", "music")
        }
        if (note.startTick < 0) {
            sink.error("$path.start_tick", "音符起始 tick 不能为负数", "music")
        }
        if (note.durationTicks <= 0) {
            sink.error("$path.duration_ticks", "音符时值必须大于 0", "music")
        }
    }
    // 重叠是允许的：只提醒会按当前策略裁决成单音，不阻止生成/烧录。
    val overlaps = ValidationMusicTimeline.overlapCount(config)
    if (overlaps > 0) {
        sink.warning(
            "music.notes",
            "检测到 $overlaps 处音符重叠，将按「${config.overlapMode.label}」只发声一个；" +
                "可在钢琴卷帘工具栏调整重叠处理",
            "music",
        )
    }
    orderedEvents(config.tempoEvents.map { it.tick }, "music.tempo_events", "速度", sink)
    for (index in config.tempoEvents.indices) {
        val event = config.tempoEvents[index]
        if (event.microsecondsPerQuarter < 1 || event.microsecondsPerQuarter > 0xffffff) {
            sink.error("music.tempo_events.$index", "速度事件超出标准 MIDI 范围", "music")
        }
    }
    orderedEvents(config.timeSignatureEvents.map { it.tick }, "music.time_signature_events", "拍号", sink)
    for (index in config.timeSignatureEvents.indices) {
        val event = config.timeSignatureEvents[index]
        val denominator = event.denominator
        if (event.numerator < 1 ||
            denominator < 1 ||
            denominator > 64 ||
            (denominator and (denominator - 1)) != 0
        ) {
            sink.error(
                "music.time_signature_events.$index",
                "拍号必须使用正分子和 1–64 的二次幂分母",
                "music",
            )
        }
    }
    val segments = ValidationMusicTimeline.segments(config)
    if (segments.size > 8192) {
        sink.error("music.notes", "生成片段不能超过 8192 个", "music")
    }
    val duration = segments.sumOf { it.durationMs }
    if (duration > 20L * 60 * 1000) {
        sink.error("music.notes", "音乐总时长不能超过 20 分钟", "music")
    }
    // TODO(staff_notation)：Dart 末尾还有五线谱固件预算提醒
    // （estimatedBytes = 50KB + buildStaffSong(config).events.length * 11 > 61KB 时 warning）。
    // 依赖尚未移植的 core-music/staff_notation，故暂缺；不影响 golden 用例。
}

private fun orderedEvents(ticks: List<Int>, path: String, label: String, sink: IssueSink) {
    if (ticks.isEmpty() || ticks.first() != 0) {
        sink.error(path, "${label}事件必须从 tick 0 开始", "music")
        return
    }
    for (index in ticks.indices) {
        if (ticks[index] < 0 || (index > 0 && ticks[index] <= ticks[index - 1])) {
            sink.error(path, "${label}事件必须按 tick 严格递增且不能重复", "music")
            return
        }
    }
}

// ---------------------------------------------------------------------------
// 步兵工程
// ---------------------------------------------------------------------------

private fun infantry(config: InfantryConfig, sink: IssueSink) {
    addChoice(config.feederPin, "mechanism.feeder_pin", "拨弹电机 IO", "mechanism", sink)
    addChoice(config.feederDirection, "mechanism.feeder_direction", "拨弹电机方向", "mechanism", sink)
    axis(config, yaw = true, sink = sink)
    axis(config, yaw = false, sink = sink)
    addChoice(config.arrowBehavior, "controls.arrow_behavior", "方向键用途", "controls", sink)
    addChoice(config.feedMode, "controls.feed_mode", "拨弹模式", "controls", sink)
    addChoice(config.triggerKey, "controls.trigger_key", "扳机键", "controls", sink)
    addRange(config.triggerSpeed, 0, 10000, "controls.trigger_speed", "拨弹速度", "controls", sink)
    digitalCheck(config.triggerKey, "controls.trigger_key", "扳机键", sink)
    if (config.reverseFeedKey != null) {
        digitalCheck(config.reverseFeedKey, "controls.reverse_feed_key", "反向拨弹键", sink)
    }
    if (config.feedMode == FeedMode.BlockingOpenLoop) {
        addRange(config.triggerTimeMs, 0, 65535, "controls.trigger_time_ms", "拨弹时长", "controls", sink)
        if ((config.triggerTimeMs ?: 0) > 1000) {
            sink.warning("controls.trigger_time_ms", "拨弹时间过长，单发期间底盘和云台会失去响应", "controls")
        }
    }
    addChoice(config.frictionMode, "controls.friction_mode", "摩擦轮类型", "controls", sink)
    val frictionEnabled = config.frictionMode == FrictionMode.BrushlessEsc
    if (frictionEnabled) {
        val frictionKeyEntries = listOf(
            Triple("controls.friction_key", "摩擦轮开关键", config.frictionKey),
            Triple("controls.friction_up_key", "摩擦轮增速键", config.frictionUpKey),
            Triple("controls.friction_down_key", "摩擦轮减速键", config.frictionDownKey),
        )
        for ((path, label, key) in frictionKeyEntries) {
            addChoice(key, path, label, "controls", sink)
            digitalCheck(key, path, label, sink)
        }
        val maxDuties = listOf(
            Triple("controls.friction_p64_max_duty", "P64 摩擦轮最大转速", config.frictionP64MaxDuty),
            Triple("controls.friction_p66_max_duty", "P66 摩擦轮最大转速", config.frictionP66MaxDuty),
        )
        for ((path, label, value) in maxDuties) {
            addRange(value, Friction.MIN_MAX_DUTY, Friction.MAX_MAX_DUTY, path, label, "controls", sink)
        }
        addRange(
            config.frictionLevelStep,
            1,
            Friction.LEVEL_MAX,
            "controls.friction_level_step",
            "摩擦轮油门步长",
            "controls",
            sink,
        )
    }
    val keyEntries = mutableListOf<KeyEntry>()
    keyEntries.add(KeyEntry("controls.trigger_key", "扳机键", config.triggerKey))
    if (config.reverseFeedKey != null) {
        keyEntries.add(KeyEntry("controls.reverse_feed_key", "反向拨弹键", config.reverseFeedKey))
    }
    if (frictionEnabled) {
        keyEntries.add(KeyEntry("controls.friction_key", "摩擦轮开关键", config.frictionKey))
        keyEntries.add(KeyEntry("controls.friction_up_key", "摩擦轮增速键", config.frictionUpKey))
        keyEntries.add(KeyEntry("controls.friction_down_key", "摩擦轮减速键", config.frictionDownKey))
    }
    val byKey = LinkedHashMap<String, MutableList<Pair<String, String>>>()
    for (entry in keyEntries) {
        val key = entry.key
        if (key != null) {
            byKey.getOrPut(key) { mutableListOf() }.add(entry.path to entry.label)
        }
    }
    for (entries in byKey.values) {
        if (entries.size <= 1) continue
        val labels = entries.map { it.second }.joinToString("、")
        for ((path, _) in entries) {
            sink.error(path, "$labels 不能使用同一按键", "controls")
        }
    }
    if (config.arrowBehavior == ArrowBehavior.Move || config.arrowBehavior == ArrowBehavior.Sprint) {
        val arrows = setOf("↑", "↓", "←", "→")
        for (entry in keyEntries) {
            val key = entry.key
            if (key != null && key in arrows) {
                sink.error(entry.path, "方向键已用于底盘，不能同时作为${entry.label}", "controls")
            }
        }
    }
    // LC/RC 被生成代码固定占用（冲刺=LC、云台归零=RC）：动作键撞上时一次按键
    // 会同时触发两件事，必须在配置期拦下。
    if (config.chassis.sprintEnabled) {
        for (entry in keyEntries) {
            if (entry.key == "LC") {
                sink.error(entry.path, "LC 已用于底盘冲刺，不能同时作为${entry.label}", "controls")
            }
        }
    }
    if (config.zeroEnabled) {
        for (entry in keyEntries) {
            if (entry.key == "RC") {
                sink.error(entry.path, "RC 已用于云台归中，不能同时作为${entry.label}", "controls")
            }
        }
    }
    // 冲刺方向键直接用冲刺速度：未填时按普通速度移动，「冲刺」静默失效。
    if (config.arrowBehavior == ArrowBehavior.Sprint && config.chassis.sprintSpeed == null) {
        sink.required("chassis.sprint_speed", "方向键用作冲刺时必须填写冲刺速度", "remote")
    }
    infantryPins(config, sink)
}

private data class KeyEntry(val path: String, val label: String, val key: String?)

private data class ChassisWheel(
    val path: String,
    val label: String,
    val value: WheelConfig,
    val side: String,
)

private data class ChassisWheelEntry(
    val path: String,
    val label: String,
    val side: String,
    val direction: Direction?,
)

private data class InfantryPinEntry(
    val path: String,
    val label: String,
    val pin: String?,
    val group: String,
    val role: PinRole,
)

private data class InfantryPinRef(val path: String, val label: String, val group: String)

private data class EngineerSwitchEntry(val path: String, val key: String?)

private fun digitalCheck(key: String?, path: String, label: String, sink: IssueSink) {
    if (key != null && key !in DIGITAL_REMOTE_KEYS) {
        sink.error(path, "${label}必须使用数字按键，不能使用摇杆轴", "controls")
    }
}

private fun axis(config: InfantryConfig, yaw: Boolean, sink: IssueSink) {
    val name = if (yaw) "Yaw" else "Pitch"
    val axisKey = if (yaw) "yaw" else "pitch"
    val sensitivity = if (yaw) config.yawSensitivity else config.pitchSensitivity
    addRange(sensitivity, 10, 200, "gimbal.$axisKey.sensitivity", "$name 灵敏度", "mechanism", sink)
    if (sensitivity > 150 && sensitivity <= 200) {
        sink.warning("gimbal.$axisKey.sensitivity", "$name 灵敏度高于 150%，满杆时角度变化可能过快", "mechanism")
    }
    val actuators = config.actuators(yaw)
    for (index in actuators.indices) {
        val actuator = actuators[index]
        // 单执行器时沿用一直以来的文案，多执行器时补上序号。
        val label = if (actuators.size == 1) name else "$name 执行器 ${index + 1}"
        fun path(field: String): String = InfantryPinPlanner.axisPath(yaw, index, field)
        addChoice(actuator.drive, path("drive"), "$label 驱动类型", "mechanism", sink)
        addChoice(actuator.pin, path("pin"), "$label IO", "mechanism", sink)
        addChoice(actuator.direction, path("direction"), "$label 方向", "mechanism", sink)
        if (actuator.drive == DriveType.Servo) {
            addRange(actuator.midOffset, -90, 90, path("mid_offset"), "$label 归中偏移", "mechanism", sink)
            // 限幅是相对归中位置的两侧行程：逆时针存 maxLimit（非负），
            // 顺时针存 -minLimit（非负），两侧都不得超过该侧的电气余量。
            val mid = actuator.midOffset
            if (mid != null && mid >= -90 && mid <= 90) {
                servoTravelLimits(
                    mid = mid,
                    minLimit = actuator.minLimit,
                    maxLimit = actuator.maxLimit,
                    minPath = path("min_limit"),
                    maxPath = path("max_limit"),
                    ccwLabel = "$label 逆时针限幅",
                    cwLabel = "$label 顺时针限幅",
                    step = "mechanism",
                    sink = sink,
                )
            }
        }
        val pin = actuator.pin
        val drive = actuator.drive
        if (pin != null && drive != null) {
            val valid = if (drive == DriveType.Servo) {
                InfantryPinPlanner.SERVO_PINS
            } else {
                InfantryPinPlanner.MOTOR_PINS
            }
            if (pin !in valid) {
                val servoHint = if (drive == DriveType.Servo) {
                    "：P74~P77 固定 10000Hz 仅供电机，" +
                        "舵机请选 ${InfantryPinPlanner.SERVO_PINS.joinToString("/")}"
                } else {
                    ""
                }
                sink.error(path("pin"), "$label 不能使用 $pin$servoHint", "mechanism")
            }
            if (drive == DriveType.Motor && pin in MAIN_SERVO_PINS) {
                sink.error(path("pin"), "$pin 是主控板舵机口，不能驱动电机", "mechanism")
            }
        }
    }
}

private fun infantryPins(config: InfantryConfig, sink: IssueSink) {
    val entries = mutableListOf(
        InfantryPinEntry("chassis.left_front.pin", "左前轮", config.chassis.leftFront.pin, "left", PinRole.Motor),
        InfantryPinEntry("chassis.left_rear.pin", "左后轮", config.chassis.leftRear.pin, "left", PinRole.Motor),
        InfantryPinEntry("chassis.right_front.pin", "右前轮", config.chassis.rightFront.pin, "right", PinRole.Motor),
        InfantryPinEntry("chassis.right_rear.pin", "右后轮", config.chassis.rightRear.pin, "right", PinRole.Motor),
        InfantryPinEntry("mechanism.feeder_pin", "拨弹电机", config.feederPin, "feeder", PinRole.Motor),
    )
    for (index in config.yawActuators.indices) {
        val actuator = config.yawActuators[index]
        entries.add(
            InfantryPinEntry(
                InfantryPinPlanner.axisPath(true, index, "pin"),
                InfantryPinPlanner.axisLabel(true, index),
                actuator.pin,
                "yaw",
                if (actuator.drive == DriveType.Servo) PinRole.Servo else PinRole.Motor,
            ),
        )
    }
    for (index in config.pitchActuators.indices) {
        val actuator = config.pitchActuators[index]
        entries.add(
            InfantryPinEntry(
                InfantryPinPlanner.axisPath(false, index, "pin"),
                InfantryPinPlanner.axisLabel(false, index),
                actuator.pin,
                "pitch",
                if (actuator.drive == DriveType.Servo) PinRole.Servo else PinRole.Motor,
            ),
        )
    }
    if (config.frictionMode == FrictionMode.BrushlessEsc) {
        for (pin in InfantryPinPlanner.FRICTION_PINS) {
            entries.add(InfantryPinEntry("controls.friction_mode", "摩擦轮", pin, "friction", PinRole.Friction))
        }
    }
    val byPin = LinkedHashMap<String, MutableList<InfantryPinRef>>()
    for (entry in entries) {
        val pin = InfantryPinPlanner.normalizePin(entry.pin)
        if (pin.isEmpty()) continue
        byPin.getOrPut(pin) { mutableListOf() }.add(InfantryPinRef(entry.path, entry.label, entry.group))
        if (entry.role == PinRole.Motor && pin in setOf("P60", "P62", "P64", "P66")) {
            val step = when {
                entry.path.startsWith("chassis.") -> "remote"
                entry.path.startsWith("controls.") -> "controls"
                else -> "mechanism"
            }
            sink.warning(entry.path, "${entry.label}位于固定 50Hz 的 PWMA，电机可能一卡一卡", step)
        }
    }
    for ((pin, refs) in byPin) {
        if (refs.size < 2) continue
        val groups = refs.map { it.group }.toSet()
        if (groups.size == 1 && (groups.single() == "left" || groups.single() == "right")) {
            continue
        }
        if (refs.all { it.path.startsWith("chassis.") }) continue
        val labels = refs.map { it.label }.toSet().joinToString("、")
        for (ref in refs) {
            if (ref.group == "friction") continue
            val step = when {
                ref.path.startsWith("chassis.") -> "remote"
                ref.path.startsWith("controls.") -> "controls"
                else -> "mechanism"
            }
            sink.error(ref.path, "$pin 同时被 $labels 占用", step)
        }
    }
}

// ---------------------------------------------------------------------------
// 工程项目
// ---------------------------------------------------------------------------

private fun engineer(config: EngineerConfig, sink: IssueSink) {
    addChoice(config.pwm.pwma, "pwm.pwma", "PWMA 初始化频率", "pwm", sink)
    addChoice(config.pwm.pwmb, "pwm.pwmb", "PWMB 初始化频率", "pwm", sink)
    val chassisEnabled = config.chassis.enabled
    val chassisUsed: Set<String> = if (chassisEnabled) {
        listOf(
            config.chassis.leftFront.pin,
            config.chassis.leftRear.pin,
            config.chassis.rightFront.pin,
            config.chassis.rightRear.pin,
        ).map { InfantryPinPlanner.normalizePin(it) }.filter { it.isNotEmpty() }.toSet()
    } else {
        emptySet()
    }
    for (index in EXPANSION_PINS.indices) {
        val pin = EXPANSION_PINS[index]
        val role = config.pwm.pinRoles[pin]
        addChoice(role, "pwm.pin_roles.$pin", "$pin 输出角色", "pwm", sink)
        val roleSupported = role != null && EngineerPinCapabilities.supportsRole(pin, role)
        if (role != null && !roleSupported) {
            sink.error("pwm.pin_roles.$pin", "$pin 不支持${engineerRoleLabel(role)}", "pwm")
        }
        if (pin in chassisUsed && role != null && !motorRole(role)) {
            sink.error("pwm.pin_roles.$pin", "$pin 已用于底盘，输出角色必须是电机", "pwm")
        }
        val frequency = if (index < 4) config.pwm.pwma else config.pwm.pwmb
        if (roleSupported && frequency != null) {
            val expected = if (role == PinRole.Motor) PwmFrequency.Hz10000 else PwmFrequency.Hz50
            if (role != PinRole.Unused && frequency != expected) {
                sink.warning("pwm.pin_roles.$pin", "$pin 的输出角色与所在 PWM 组频率不匹配", "pwm")
            }
        }
        if (role == PinRole.Servo) {
            addRange(config.pwm.servoMids[pin], -90, 90, "pwm.servo_mids.$pin", "$pin 舵机中位偏移", "pwm", sink)
            val mid = config.pwm.servoMids[pin]
            if (mid != null && mid >= -90 && mid <= 90) {
                servoTravelLimits(
                    mid = mid,
                    minLimit = config.pwm.servoMinLimits[pin],
                    maxLimit = config.pwm.servoMaxLimits[pin],
                    minPath = "pwm.servo_min_limits.$pin",
                    maxPath = "pwm.servo_max_limits.$pin",
                    ccwLabel = "$pin 舵机逆时针限幅",
                    cwLabel = "$pin 舵机顺时针限幅",
                    step = "pwm",
                    sink = sink,
                )
            }
        }
    }
    for (pin in MAIN_SERVO_PINS) {
        // 主控板 MP03/MP74 缺省按舵机处理（旧工程文件没有显式角色）；显式选
        // 「未使用」时不再校验舵机行程参数。
        val role = config.pwm.roleOf(pin)
        if (role != null && !EngineerPinCapabilities.supportsRole(pin, role)) {
            sink.error("pwm.pin_roles.$pin", "$pin 不支持${engineerRoleLabel(role)}", "pwm")
        }
        if (role != PinRole.Servo) continue
        addRange(config.pwm.servoMids[pin], -90, 90, "pwm.servo_mids.$pin", "$pin 舵机中位偏移", "pwm", sink)
        val mid = config.pwm.servoMids[pin]
        if (mid != null && mid >= -90 && mid <= 90) {
            servoTravelLimits(
                mid = mid,
                minLimit = config.pwm.servoMinLimits[pin],
                maxLimit = config.pwm.servoMaxLimits[pin],
                minPath = "pwm.servo_min_limits.$pin",
                maxPath = "pwm.servo_max_limits.$pin",
                ccwLabel = "$pin 舵机逆时针限幅",
                cwLabel = "$pin 舵机顺时针限幅",
                step = "pwm",
                sink = sink,
            )
        }
    }

    val frictionControl = hasFrictionControl(config)
    for (pin in EngineerPinCapabilities.ALL_OUTPUT_PINS) {
        addRange(
            config.pwm.frictionMaxDuties[pin],
            Friction.MIN_MAX_DUTY,
            Friction.MAX_MAX_DUTY,
            "pwm.friction_max_duties.$pin",
            "$pin 摩擦轮满油转速",
            "pwm",
            sink,
            required = false,
        )
    }
    if (frictionControl) {
        val frictionPins = EngineerPinCapabilities.ALL_OUTPUT_PINS.filter {
            config.pwm.roleOf(it) == PinRole.Friction
        }
        for (pin in frictionPins) {
            if (config.pwm.frictionMaxDuties[pin] == null) {
                sink.error("pwm.friction_max_duties.$pin", "$pin 摩擦轮满油转速尚未填写", "pwm")
            }
        }
        // 扩展脚按所在组校验频率：PWMA=P60/P62/P64/P66，PWMB=P74/P75/P76/P77。
        // MP03/MP74 是主控板固定 50Hz 舵机口，不受两组频率影响。
        val expansionFrictionPins = frictionPins.filter { it in EXPANSION_PINS }
        if (expansionFrictionPins.any { EXPANSION_PINS.indexOf(it) < 4 } && config.pwm.pwma != PwmFrequency.Hz50) {
            sink.error("pwm.pwma", "使用摩擦轮控制时 PWMA 必须为 50Hz", "pwm")
        }
        if (expansionFrictionPins.any { EXPANSION_PINS.indexOf(it) >= 4 } && config.pwm.pwmb != PwmFrequency.Hz50) {
            sink.error("pwm.pwmb", "使用摩擦轮控制时 PWMB 必须为 50Hz", "pwm")
        }
    }

    addRange(config.modeCount, 1, 4, "modes.count", "模式数量", "strategy", sink)
    val count = config.modeCount
    if (count == null || count < 1 || count > 4) return
    if (config.modes.size < count) {
        sink.error("modes", "模式配置数量不足", "mappings")
        return
    }
    if (!chassisEnabled) {
        for (index in 0 until count) {
            if (config.modes[index].preserveChassis) {
                sink.error(
                    "modes.$index.preserve_chassis",
                    "未启用底盘控制时不能保留底盘控制",
                    "mappings",
                )
            }
        }
    }
    val switchEntries = mutableListOf<EngineerSwitchEntry>()
    if (count > 1) {
        addChoice(config.switchStrategy, "modes.switch_strategy", "模式切换策略", "strategy", sink)
        if (config.switchStrategy == SwitchStrategy.Cycle) {
            switchEntries.add(EngineerSwitchEntry("modes.switch_key", config.modeSwitchKey))
        } else if (config.switchStrategy == SwitchStrategy.Direct) {
            for (index in 0 until count) {
                switchEntries.add(EngineerSwitchEntry("modes.keys.$index", config.modeKeys.getOrNull(index)))
            }
        }
    }
    val switchKeys = mutableSetOf<String>()
    for (entry in switchEntries) {
        addChoice(entry.key, entry.path, "模式切换按键", "strategy", sink)
        val key = entry.key
        if (key != null && key !in DIGITAL_REMOTE_KEYS) {
            sink.error(entry.path, "模式切换只能使用数字按键", "strategy")
        }
        if (key != null && !switchKeys.add(key)) {
            sink.error(entry.path, "模式切换按键不能重复", "strategy")
        }
    }
    // 启用底盘冲刺时 LC 被生成代码固定占用：切换键/动作键撞上会一次按键
    // 同时切模式（或触发动作）并让底盘冲刺。
    val sprintReserved = chassisEnabled && config.chassis.sprintEnabled
    if (sprintReserved) {
        for (entry in switchEntries) {
            if (entry.key == "LC") {
                sink.error(entry.path, "LC 已用于底盘冲刺，不能同时作为模式切换按键", "strategy")
            }
        }
    }
    val variableTypes = mutableMapOf<String, ExpressionType>()
    val variableModes = mutableMapOf<String, MutableSet<Int>>()
    for (modeIndex in 0 until count) {
        val mode = config.modes[modeIndex]
        val seenNames = mutableSetOf<String>()
        for (actionIndex in mode.actions.indices) {
            val action = mode.actions[actionIndex]
            if (action.outputKind == ActionOutputKind.Pin) continue
            val name = action.variableName?.trim() ?: ""
            if (name.isEmpty() || !isValidVariableName(name) || !seenNames.add(name)) {
                continue
            }
            val type = if (action.outputKind == ActionOutputKind.Integer) {
                ExpressionType.Integer
            } else {
                ExpressionType.Rational
            }
            val existing = variableTypes[name]
            if (existing != null && existing != type) {
                sink.error(
                    "modes.$modeIndex.actions.$actionIndex.variable",
                    "同名变量在不同模式中的类型必须一致",
                    "mappings",
                )
            } else {
                variableTypes[name] = type
            }
            variableModes.getOrPut(name) { mutableSetOf() }.add(modeIndex)
        }
    }
    val globalVariables = mutableMapOf<String, ExpressionType>()
    for ((name, type) in variableTypes) {
        if ((variableModes[name]?.size ?: 0) >= 2) globalVariables[name] = type
    }
    for (modeIndex in 0 until count) {
        val mode = config.modes[modeIndex]
        val seen = mutableMapOf<String, Int>()
        val seenVariables = mutableSetOf<String>()
        val modeVariables = LinkedHashMap<String, ExpressionType>()
        modeVariables.putAll(globalVariables)
        // 同一输出引脚被多行写入时，只有「直接」行会被生成器合并成
        // if/else 链；其余组合（直接 + 速度/增速、两条表达式行等）按行序
        // 覆盖，后行会把前行的输出清掉，必须提示。舵机行是条件写/累加，
        // 不在此列。
        val dutyPinRows = mutableMapOf<String, MutableList<Int>>()
        for (actionIndex in mode.actions.indices) {
            val action = mode.actions[actionIndex]
            val path = "modes.$modeIndex.actions.$actionIndex"
            if (action.outputKind != ActionOutputKind.Pin) {
                val name = action.variableName?.trim() ?: ""
                if (name.isNotEmpty() && !seenVariables.add(name)) {
                    sink.error("$path.variable", "本模式内变量名不能重复", "mappings")
                }
            }
            checkAction(config, mode, action, path, switchKeys, modeVariables, sink)
            if (sprintReserved && action.key == "LC") {
                sink.error("$path.key", "LC 已用于底盘冲刺，不能同时作为动作输入", "mappings")
            }
            if (action.outputKind != ActionOutputKind.Pin) {
                val name = action.variableName?.trim() ?: ""
                if (isValidVariableName(name)) {
                    modeVariables[name] = if (action.outputKind == ActionOutputKind.Integer) {
                        ExpressionType.Integer
                    } else {
                        ExpressionType.Rational
                    }
                }
            }
            val key = action.key
            if (key != null) {
                val previous = seen[key]
                if (previous != null) {
                    sink.warning(
                        "$path.key",
                        "该按键已被本模式第 ${previous + 1} 行使用，两行动作会同时生效",
                        "mappings",
                    )
                } else {
                    seen[key] = actionIndex
                }
            }
            val pin = action.pin
            if (action.outputKind == ActionOutputKind.Pin &&
                pin != null &&
                (pin in EXPANSION_PINS || pin in MAIN_SERVO_PINS)
            ) {
                dutyPinRows.getOrPut(pin) { mutableListOf() }.add(actionIndex)
            }
        }
        for ((pin, rows) in dutyPinRows) {
            if (rows.size < 2) continue
            val actions = rows.map { mode.actions[it] }
            val servo = config.pwm.isServoPin(pin)
            val clobbers: Boolean
            val message: String
            if (servo) {
                // 舵机行里只有摇杆行与表达式行是每周期无条件写，按键行是
                // 上升沿或按住累加，可以共存。
                clobbers = actions.any {
                    it.inputKind == ActionInputKind.Unspecified ||
                        (it.key != null && it.key in AXIS_REMOTE_INPUTS)
                }
                message = "$pin 在本模式被多行输出，摇杆行/表达式行每周期都会覆盖其他行的结果"
            } else {
                // 同一引脚的多条「直接」行会被生成器合并成 if/else 链，
                // 其余组合（直接与速度/增速混用、表达式行等）按行序覆盖。
                val allDirect = actions.all {
                    it.mode == ControlMode.Direct && it.inputKind == ActionInputKind.Remote
                }
                if (allDirect) continue
                clobbers = actions.any {
                    it.inputKind == ActionInputKind.Unspecified ||
                        it.mode == ControlMode.Direct ||
                        it.mode == ControlMode.Speed
                }
                message = "$pin 在本模式被多行输出，行序在后的赋值会覆盖前面的结果"
            }
            if (!clobbers) continue
            sink.warning("modes.$modeIndex.actions.${rows.last()}.pin", message, "mappings")
        }
        actionTables(config, mode, modeIndex, switchKeys, sink)
    }
}

/** 校验按键动作表：键/上一档键、档位数、每行引脚与逐档数值。 */
private fun actionTables(
    config: EngineerConfig,
    mode: EngineerModeConfig,
    modeIndex: Int,
    switchKeys: Set<String>,
    sink: IssueSink,
) {
    val tables = mode.actionTables
    if (tables.isEmpty()) return
    // 本模式里已经被动作行占用的按键与引脚。
    val actionKeys = mode.actions.mapNotNull { it.key }.toSet()
    val actionPins = mode.actions.mapNotNull { it.pin }.toSet()
    val usedKeys = mutableSetOf<String>()
    val usedPins = mutableSetOf<String>()
    for (tableIndex in tables.indices) {
        val table = tables[tableIndex]
        val base = "modes.$modeIndex.action_tables.$tableIndex"
        val steps = table.steps
        addRange(steps, 2, 8, "$base.steps", "档位数", "mappings", sink)

        fun checkKey(key: String?, path: String, label: String) {
            if (key == null) return
            if (key !in DIGITAL_REMOTE_KEYS) {
                sink.error(path, "${label}必须是数字按键", "mappings")
                return
            }
            if (key in switchKeys) {
                sink.error(path, "${label}与模式切换按键冲突", "mappings")
            }
            if (key in actionKeys) {
                sink.error(path, "按键 $key 已被本模式动作行使用，不能同时作为$label", "mappings")
            }
            if (!usedKeys.add(key)) {
                sink.error(path, "按键 $key 已被本模式其他动作表使用", "mappings")
            }
        }

        checkKey(table.key, "$base.key", "下一档键")
        if (table.key == null) {
            sink.required("$base.key", "下一档键尚未选择", "mappings")
        }
        val previousKey = table.previousKey
        if (previousKey != null) {
            if (previousKey == table.key) {
                sink.error("$base.prev_key", "上一档键不能与下一档键相同", "mappings")
            } else {
                checkKey(previousKey, "$base.prev_key", "上一档键")
            }
        }
        if (!table.wrap && previousKey == null) {
            sink.error("$base.wrap", "只有下一档键时必须开启越界重复", "mappings")
        }
        if (table.rows.isEmpty()) {
            sink.required("$base.rows", "动作表至少需要一行输出", "mappings")
        }
        for (rowIndex in table.rows.indices) {
            val row = table.rows[rowIndex]
            val rowPath = "$base.rows.$rowIndex"
            addChoice(row.pin, "$rowPath.pin", "引脚", "mappings", sink)
            val pin = row.pin
            var role = PinRole.Motor
            if (pin != null) {
                val resolved = config.pwm.roleOf(pin)
                if (resolved == null) {
                    sink.error("$rowPath.pin", "未知引脚 $pin", "mappings")
                } else if (resolved == PinRole.Unused) {
                    sink.error("$rowPath.pin", "$pin 未启用，不能用于动作表", "mappings")
                } else if (resolved == PinRole.Friction) {
                    sink.error(
                        "$rowPath.pin",
                        "$pin 是摩擦轮引脚，必须用摩擦轮控制方式，不能放进动作表",
                        "mappings",
                    )
                } else {
                    role = resolved
                }
                if (pin in actionPins) {
                    sink.error("$rowPath.pin", "引脚 $pin 已被本模式动作行使用，不能再放进动作表", "mappings")
                }
                if (!usedPins.add(pin)) {
                    sink.error("$rowPath.pin", "引脚 $pin 在本模式动作表里重复出现", "mappings")
                }
            }
            if (steps == null) continue
            if (row.values.size != steps) {
                sink.error(
                    "$rowPath.values",
                    "每个引脚的档位值数量必须等于档位数（$steps）",
                    "mappings",
                )
            }
            for (column in 0 until minOf(steps, row.values.size)) {
                val value = row.values[column]
                val valuePath = "$rowPath.values.$column"
                val label = "第 ${column + 1} 档"
                if (value == null) {
                    sink.required(valuePath, "${label}尚未填写", "mappings")
                    continue
                }
                if (role == PinRole.Servo && pin != null) {
                    // 动作表的舵机档位值同样相对中位，按该脚两侧行程校验。
                    val range = servoAngleRange(config, pin)
                    addRange(value, range.first, range.second, valuePath, "${label}角度", "mappings", sink)
                } else {
                    addRange(value, -10000, 10000, valuePath, "$label duty", "mappings", sink)
                }
            }
        }
    }
}

private fun expressionOrVariableRow(
    config: EngineerConfig,
    parent: EngineerModeConfig,
    action: ActionMapping,
    path: String,
    switchKeys: Set<String>,
    variables: Map<String, ExpressionType>,
    sink: IssueSink,
) {
    val inputUnspecified = action.inputKind == ActionInputKind.Unspecified
    val pinOutput = action.outputKind == ActionOutputKind.Pin

    if (inputUnspecified) {
        if (action.key != null) {
            sink.error("$path.key", "输入为未指定时不能再选择按键", "mappings")
        }
    } else {
        addChoice(action.key, "$path.key", "动作输入", "mappings", sink)
        val key = action.key
        if (key != null && key !in REMOTE_KEYS) {
            sink.error("$path.key", "未知遥控器输入", "mappings")
        }
        if (key != null && key in switchKeys) {
            sink.error("$path.key", "动作输入与模式切换按键冲突", "mappings")
        }
        if (parent.preserveChassis && (key == "LX" || key == "LY")) {
            sink.error("$path.key", "当前模式保留底盘控制，LX/LY 不能用于动作", "mappings")
        }
    }

    if (pinOutput) {
        addChoice(action.pin, "$path.pin", "动作输出", "mappings", sink)
        val pin = action.pin
        if (pin != null && pin !in ALL_OUTPUT_PINS) {
            sink.error("$path.pin", "动作输出无效", "mappings")
        }
        if (action.variableName != null) {
            sink.error("$path.variable", "引脚输出不能填写变量名", "mappings")
        }
    } else {
        if (action.pin != null) {
            sink.error("$path.pin", "变量输出不能同时选择引脚", "mappings")
        }
        addChoice(action.variableName, "$path.variable", "变量名", "mappings", sink)
        val name = action.variableName?.trim() ?: ""
        if (action.variableName != null && name != action.variableName) {
            // 变量名原样进入生成的 C 标识符：首尾空格会拼出 pbv_ foo 这类
            // 非法标识符，或与去空格后的同名变量重复声明。
            sink.error("$path.variable", "变量名首尾不能有空格", "mappings")
        }
        if (name.isNotEmpty() && !isValidVariableName(name)) {
            sink.error(
                "$path.variable",
                "变量名必须是合法 C 标识符，且不能使用内置输入/常量/函数/关键字",
                "mappings",
            )
        }
    }

    if (!inputUnspecified && action.expression != null) {
        sink.error("$path.expression", "只有输入为未指定时才能填写表达式", "mappings")
    }
    if (inputUnspecified) {
        addChoice(action.expression, "$path.expression", "表达式", "mappings", sink)
        if (action.mode != null) {
            sink.error("$path.mode", "表达式行不使用控制方式", "mappings")
        }
        if (action.parameter != null) {
            sink.error("$path.parameter", "表达式行不使用参数", "mappings")
        }
        val source = action.expression
        if (source != null && source.trim().isNotEmpty()) {
            val parsed = ExpressionParser.parse(source, variables = variables)
            for (diagnostic in parsed.diagnostics) {
                sink.error("$path.expression", diagnostic.message, "mappings")
            }
        }
    } else {
        if (action.mode != null) {
            sink.error("$path.mode", "变量赋值行不使用控制方式", "mappings")
        }
        if (action.parameter != null) {
            sink.error("$path.parameter", "变量赋值行不使用参数", "mappings")
        }
    }

    if (pinOutput && inputUnspecified && action.pin != null) {
        val pin = action.pin!!
        val role = config.pwm.roleOf(pin)
        if (role == PinRole.Friction) {
            sink.error("$path.pin", "摩擦轮脚不能使用表达式，请使用摩擦轮专用控制方式", "mappings")
        }
        if (role == PinRole.Unused) {
            sink.error("$path.pin", "$pin 已标记为未使用，不能作为动作输出", "mappings")
        }
        val chassisUsed = chassisUsedPins(config)
        if (pin in chassisUsed) {
            sink.error("$path.pin", "$pin 已被底盘电机占用", "mappings")
        }
    }
}

private fun checkAction(
    config: EngineerConfig,
    parent: EngineerModeConfig,
    action: ActionMapping,
    path: String,
    switchKeys: Set<String>,
    variables: Map<String, ExpressionType>,
    sink: IssueSink,
) {
    if (action.outputKind != ActionOutputKind.Pin || action.inputKind == ActionInputKind.Unspecified) {
        expressionOrVariableRow(config, parent, action, path, switchKeys, variables, sink)
        return
    }
    if (action.expression != null) {
        sink.error("$path.expression", "只有输入为未指定时才能填写表达式", "mappings")
    }
    if (action.variableName != null) {
        sink.error("$path.variable", "引脚输出不能填写变量名", "mappings")
    }
    addChoice(action.key, "$path.key", "动作输入", "mappings", sink)
    val frictionMode = isFrictionMode(action.mode)
    addChoice(action.mode, "$path.mode", "控制方式", "mappings", sink)
    addChoice(action.pin, "$path.pin", "动作 IO", "mappings", sink)
    val key = action.key
    if (key != null && key !in REMOTE_KEYS) {
        sink.error("$path.key", "未知遥控器输入", "mappings")
    }
    if (key != null && key in switchKeys) {
        sink.error("$path.key", "动作输入与模式切换按键冲突", "mappings")
    }
    val isAxis = key != null && key in AXIS_REMOTE_INPUTS
    val isButton = key != null && key in DIGITAL_REMOTE_KEYS
    if (parent.preserveChassis && (key == "LX" || key == "LY")) {
        sink.error("$path.key", "当前模式保留底盘控制，LX/LY 不能用于动作", "mappings")
    }
    val pin = action.pin
    if (pin != null && pin !in ALL_OUTPUT_PINS) {
        sink.error("$path.pin", "动作 IO 无效", "mappings")
    }
    val chassisUsed = chassisUsedPins(config)
    if (pin != null && pin in chassisUsed) {
        sink.error("$path.pin", "$pin 已被底盘电机占用", "mappings")
    }
    val role = pin?.let { config.pwm.roleOf(it) }
    val motor = role != null && motorRole(role)
    val friction = role == PinRole.Friction
    // 主控板 MP03/MP74 是新增的摩擦轮能力，只允许走安全栈专用控制方式；
    // 扩展脚上的旧 raw 控制方式仍需兼容旧工程。
    val mainFriction = pin != null && pin in MAIN_SERVO_PINS && role == PinRole.Friction
    val hasFrictionControl = hasFrictionControl(config)
    if (role == PinRole.Unused) {
        sink.error("$path.pin", "$pin 已标记为未使用，不能作为动作输出", "mappings")
    }
    val mode = action.mode
    if (frictionMode) {
        if (role != PinRole.Friction) {
            sink.error("$path.pin", "摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚", "mappings")
        }
        if (action.outputKind != ActionOutputKind.Pin ||
            action.variableName != null ||
            action.expression != null
        ) {
            sink.error("$path.pin", "摩擦轮专用控制方式必须输出到引脚", "mappings")
        }
        // 注意：这条在 Dart 里实际不可达——`_action` 只在「输出为引脚 + 输入为遥控器」
        // 时才会走到这里，保留是为了与 Dart 源码逐行对齐（便于后续 diff 审计）。
        if (action.inputKind != ActionInputKind.Remote) {
            sink.error("$path.key", "摩擦轮专用控制方式需要遥控器输入", "mappings")
        }
        if (mode == ControlMode.FrictionAxis) {
            if (!isAxis) {
                sink.error("$path.key", "摇杆油门只能使用摇杆轴输入", "mappings")
            }
        } else if (!isButton) {
            sink.error("$path.key", "启停/单次/持续只能使用数字按键输入", "mappings")
        }
    } else if (friction) {
        if (hasFrictionControl) {
            sink.error("$path.mode", "同一配置中摩擦轮脚不能混用旧控制方式", "mappings")
        } else {
            sink.warning("$path.mode", "摩擦轮脚上的旧控制方式直接写转速，不受安全斜坡保护", "mappings")
        }
    }
    val allowed: List<ControlMode> = when {
        role == null -> emptyList()
        role == PinRole.Friction -> when {
            mainFriction -> when {
                isAxis -> listOf(ControlMode.FrictionAxis)
                isButton -> listOf(
                    ControlMode.FrictionToggle,
                    ControlMode.FrictionStep,
                    ControlMode.FrictionContinuous,
                )
                else -> emptyList()
            }
            else -> when {
                isAxis -> listOf(ControlMode.FrictionAxis, ControlMode.Speed, ControlMode.Accelerate)
                isButton -> listOf(
                    ControlMode.FrictionToggle,
                    ControlMode.FrictionStep,
                    ControlMode.FrictionContinuous,
                    ControlMode.Direct,
                )
                else -> emptyList()
            }
        }
        motor -> when {
            isAxis -> listOf(ControlMode.Speed, ControlMode.Accelerate)
            isButton -> listOf(ControlMode.Direct)
            else -> emptyList()
        }
        else -> when {
            isAxis -> listOf(ControlMode.Incremental, ControlMode.Direct)
            isButton -> listOf(ControlMode.Direct, ControlMode.Single, ControlMode.Continuous)
            else -> emptyList()
        }
    }
    if (mode != null && mode !in allowed) {
        sink.error("$path.mode", "控制方式与输入类型或 IO 输出角色不匹配", "mappings")
    }
    if (mode != null && mode !in allowed) return
    when (mode) {
        ControlMode.Incremental -> {
            actionIntegerRange(action.parameter, -90, 90, "$path.parameter", "舵机增量", "mappings", sink)
            val parameter = action.parameter
            if (parameter != null && parameter.isZero()) {
                sink.warning("$path.parameter", "舵机增量为 0，该动作不会产生变化", "mappings")
            }
            if (parameter != null && abs(parameter.asDouble) > 30.0) {
                sink.warning("$path.parameter", "单次增量偏大，建议使用 −30–30°", "mappings")
            }
        }
        ControlMode.Direct -> {
            if (motor) {
                actionIntegerRange(action.parameter, -10000, 10000, "$path.parameter", "电机速度", "mappings", sink)
            } else if (isAxis || pin == null || !config.pwm.isServoPin(pin)) {
                // 摇杆跟随只有一个幅值、两侧共用，仍按 ±90° 校验；引脚缺失或角色
                // 不是舵机时也走这里，具体问题由引脚本身报错。
                actionIntegerRange(action.parameter, -90, 90, "$path.parameter", "舵机角度", "mappings", sink)
            } else {
                // 舵机角度相对中位，两侧行程由中位偏移决定：中位 60° 时顺时针
                // 可以填到 −120°，不再被 ±90° 截住；超出行程或限幅仍按端点截断。
                val range = servoAngleRange(config, pin)
                actionIntegerRange(
                    action.parameter,
                    range.first,
                    range.second,
                    "$path.parameter",
                    "舵机角度",
                    "mappings",
                    sink,
                )
            }
        }
        ControlMode.Speed, ControlMode.Accelerate ->
            actionIntegerRange(action.parameter, 0, 10000, "$path.parameter", "电机控制参数", "mappings", sink)
        ControlMode.Single, ControlMode.Continuous ->
            servoButtonSensitivity(action.parameter, "$path.parameter", sink)
        ControlMode.FrictionToggle ->
            actionIntegerRange(action.parameter, 1, 100, "$path.parameter", "目标油门 %", "mappings", sink)
        ControlMode.FrictionStep -> {
            actionIntegerRange(action.parameter, -100, 100, "$path.parameter", "单次油门 %", "mappings", sink)
            val parameter = action.parameter
            if (parameter != null && parameter.isZero()) {
                sink.error("$path.parameter", "单次油门不能为 0，用正负表示加/减", "mappings")
            }
        }
        ControlMode.FrictionContinuous -> {
            actionIntegerRange(action.parameter, -100, 100, "$path.parameter", "持续油门 %/秒", "mappings", sink)
            val parameter = action.parameter
            if (parameter != null && parameter.isZero()) {
                sink.error("$path.parameter", "持续油门不能为 0，用正负表示加/减", "mappings")
            }
        }
        ControlMode.FrictionAxis ->
            actionIntegerRange(action.parameter, 1, 100, "$path.parameter", "摇杆油门 %/秒", "mappings", sink)
        null -> addChoice(action.parameter, "$path.parameter", "动作参数", "mappings", sink)
    }
}

private fun actionIntegerRange(
    value: NumberValue?,
    min: Int,
    max: Int,
    path: String,
    label: String,
    step: String,
    sink: IssueSink,
) {
    if (value != null) {
        val numeric = value.asDouble
        val truncated = value.asLong
        if (!numeric.isFinite() || numeric != truncated.toDouble()) {
            sink.error(path, "${label}必须为整数", step)
            return
        }
    }
    addRange(value?.asInt, min, max, path, label, step, sink)
}

private fun servoButtonSensitivity(value: NumberValue?, path: String, sink: IssueSink) {
    if (value == null) {
        sink.required(path, "舵机灵敏度尚未填写", "mappings")
        return
    }
    val numeric = value.asDouble
    if (!numeric.isFinite() || numeric == 0.0 || abs(numeric) > 20.0) {
        sink.error(
            path,
            "舵机灵敏度绝对值必须大于 0 且不超过 20，正负表示方向",
            "mappings",
        )
        return
    }
    val hundredths = numeric * 100.0
    if (abs(hundredths - dartRound(hundredths).toDouble()) > 1e-9) {
        sink.error(path, "舵机灵敏度最多保留两位小数", "mappings")
        return
    }
    if (abs(numeric) > 10.0) {
        sink.warning(path, "舵机角度变化速度可能过快", "mappings")
    }
}

// ---------------------------------------------------------------------------
// 公共小工具
// ---------------------------------------------------------------------------

private fun addRange(
    value: Int?,
    min: Int,
    max: Int,
    path: String,
    label: String,
    step: String,
    sink: IssueSink,
    required: Boolean = true,
) {
    if (value == null) {
        if (required) {
            sink.required(path, "${label}尚未填写", step)
        }
    } else if (value < min || value > max) {
        sink.error(path, "${label}必须在 $min–$max 之间", step)
    }
}

private fun addChoice(value: Any?, path: String, label: String, step: String, sink: IssueSink) {
    // Dart `_choice`：null 或空字符串都算「尚未选择」，其余非空值视为已选择。
    if (value == null || (value is String && value.isEmpty())) {
        sink.required(path, "${label}尚未选择", step)
    }
}

/** Dart `_servoTravelLimits`：舵机两侧限幅都不得超过该侧的电气余量。 */
private fun servoTravelLimits(
    mid: Int,
    minLimit: Int?,
    maxLimit: Int?,
    minPath: String,
    maxPath: String,
    ccwLabel: String,
    cwLabel: String,
    step: String,
    sink: IssueSink,
) {
    addRange(maxLimit, 0, 90 - mid, maxPath, ccwLabel, step, sink, required = false)
    addRange(minLimit?.let { -it }, 0, 90 + mid, minPath, cwLabel, step, sink, required = false)
}

/** 舵机动作可以直接下达的「相对中位」角度区间。 */
private fun servoAngleRange(config: EngineerConfig, pin: String): Pair<Int, Int> {
    val mid = (config.pwm.servoMids[pin] ?: 0).coerceIn(-90, 90)
    val cw = -(90 + mid)
    val ccw = 90 - mid
    return (if (cw < -90) cw else -90) to (if (ccw > 90) ccw else 90)
}

private val ALL_OUTPUT_PINS: List<String> = EXPANSION_PINS + MAIN_SERVO_PINS

private fun chassisUsedPins(config: EngineerConfig): Set<String> {
    if (!config.chassis.enabled) return emptySet()
    return listOf(
        config.chassis.leftFront.pin,
        config.chassis.leftRear.pin,
        config.chassis.rightFront.pin,
        config.chassis.rightRear.pin,
    ).map { InfantryPinPlanner.normalizePin(it) }.toSet()
}

private fun motorRole(role: PinRole): Boolean =
    role == PinRole.Motor || role == PinRole.Friction || role == PinRole.JitterMotor

private val FRICTION_MODES: Set<ControlMode> = setOf(
    ControlMode.FrictionToggle,
    ControlMode.FrictionStep,
    ControlMode.FrictionContinuous,
    ControlMode.FrictionAxis,
)

private fun isFrictionMode(mode: ControlMode?): Boolean = mode != null && mode in FRICTION_MODES

private fun hasFrictionControl(config: EngineerConfig): Boolean =
    config.modes.take(config.modeCount ?: 0).any { mode ->
        mode.actions.any { action -> isFrictionMode(action.mode) }
    }

private fun engineerRoleLabel(role: PinRole): String = when (role) {
    PinRole.Motor -> "平滑电机"
    PinRole.Servo -> "舵机"
    PinRole.Friction -> "摩擦轮"
    PinRole.JitterMotor -> "抖动电机"
    PinRole.Unused -> "未使用"
}
