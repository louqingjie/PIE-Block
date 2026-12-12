package asia.pieblock.app.wizard.engineer

import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ActionTable
import asia.pieblock.core.model.ActionTableRow
import asia.pieblock.core.model.AXIS_REMOTE_INPUTS
import asia.pieblock.core.model.CHASSIS_PINS
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.EngineerPinCapabilities
import asia.pieblock.core.model.EXPANSION_PINS
import asia.pieblock.core.model.Friction
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.core.model.MAIN_SERVO_PINS
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.PwmGroupConfig
import asia.pieblock.core.model.REMOTE_KEYS
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.core.model.WheelConfig

/**
 * 底盘上的一个轮子（工程配置与步兵共用同一套 `chassis.*` 字段路径）。
 *
 * 字段路径与 core-validation 一致（`chassis.left_front.pin`、`chassis.left_front.direction`），
 * 页面按 [EngineerChassisWheel] 寻址，不再手写四份几乎相同的 copy 代码。
 */
enum class EngineerChassisWheel(val label: String, val fieldBase: String) {
    LeftFront("左前轮", "chassis.left_front"),
    LeftRear("左后轮", "chassis.left_rear"),
    RightFront("右前轮", "chassis.right_front"),
    RightRear("右后轮", "chassis.right_rear"),
    ;

    /** IO 字段路径（`chassis.left_front.pin`）。 */
    val pinField: String get() = "$fieldBase.pin"

    /** 方向字段路径（`chassis.left_front.direction`）。 */
    val directionField: String get() = "$fieldBase.direction"

    companion object {
        /** 按界面顺序排列的四只轮子。 */
        val ALL: List<EngineerChassisWheel> = listOf(LeftFront, LeftRear, RightFront, RightRear)
    }
}

/**
 * PWM 分组：同一组共享初始化频率。
 *
 * 扩展板 8 个引脚分两组；主控板 MP03/MP74 是固定 50 Hz 舵机口，不属于任何一组，
 * 因此 [EngineerPwmGroup.pins] 只包含扩展板引脚。
 */
enum class EngineerPwmGroup(
    val label: String,
    val fieldPath: String,
    val pins: List<String>,
) {
    A("PWMA · P60/P62/P64/P66", "pwm.pwma", listOf("P60", "P62", "P64", "P66")),
    B("PWMB · P74/P75/P76/P77", "pwm.pwmb", listOf("P74", "P75", "P76", "P77")),
}

/**
 * 动作输入选择（对齐 Flutter 动作行「输入」下拉的两种语义）。
 *
 * - [Unspecified]：不绑定遥控器输入，此时可填写表达式（输出仍可是引脚或变量）；
 * - [RemoteKey]：绑定遥控器数字键/摇杆轴，动作参数与控制方式据此联动。
 */
sealed interface EngineerInputChoice {
    /** 未指定输入（表达式行）。 */
    data object Unspecified : EngineerInputChoice

    /** 遥控器输入（数字键或摇杆轴）。 */
    data class RemoteKey(val key: String) : EngineerInputChoice
}

/** 动作输出选择（对齐 Flutter 动作行「输出」下拉：引脚 / 整数变量 / 有理数变量）。 */
sealed interface EngineerOutputChoice {
    /** 输出到某个引脚。 */
    data class Pin(val pin: String) : EngineerOutputChoice

    /** 输出到整数变量。 */
    data object IntegerVariable : EngineerOutputChoice

    /** 输出到有理数变量。 */
    data object RationalVariable : EngineerOutputChoice
}

/** 输入/输出下拉里「未指定」「整数」「有理数」三个特殊项的稳定标记（UI 用）。 */
object EngineerChoiceTokens {
    const val UnspecifiedInput: String = "__unspecified__"
    const val IntegerOutput: String = "__output_integer__"
    const val RationalOutput: String = "__output_rational__"
}

/** 引脚占用摘要的一行（检查页/引脚概览用）。 */
data class EngineerPinUsage(
    val pin: String,
    val roleLabel: String,
    val note: String?,
    val chassisOwner: String?,
    val actionOwners: List<String>,
    val tableOwners: List<String>,
) {
    /** 该引脚是否被任何配置引用（底盘、动作行或动作表）。 */
    val used: Boolean get() = chassisOwner != null || actionOwners.isNotEmpty() || tableOwners.isNotEmpty()

    /** 占用说明：底盘/动作行/动作表里的引用列表（未占用时为空串）。 */
    fun usageSummary(): String = buildList {
        chassisOwner?.let { add("底盘：$it") }
        if (actionOwners.isNotEmpty()) add("动作：${actionOwners.joinToString("、")}")
        if (tableOwners.isNotEmpty()) add("动作表：${tableOwners.joinToString("、")}")
    }.joinToString(" · ")
}

/**
 * 工程配置的纯编辑函数（无 Compose、无文件 IO）：返回新的不可变 [EngineerConfig]。
 *
 * 页面只负责「读字段 → 调这里 → `controller.updateConfig`」；字段绑定、下拉候选、
 * 表达式/变量语义与配置转换全部集中在本对象，便于 kotlin.test 直接断言。
 *
 * 语义对齐 Flutter：
 * - `EngineerConfig.copyWith` 的每个分支；
 * - `wizard_pages_pwm.dart` 的引脚角色/舵机中位/限幅（顺时针限幅在存档里存负值）；
 * - `wizard_pages_engineer.dart` 的模式数量、切换策略、动作行/动作表编辑；
 * - `wizard_pages_debug.dart` 不在本对象里（见 `wizard/debug/DebugEditor`）。
 */
object EngineerEditor {
    // ------------------------------------------------------------- 遥控器与底盘

    /** 改遥控器配置。 */
    fun withRemote(config: EngineerConfig, transform: (RemoteConfig) -> RemoteConfig): EngineerConfig =
        config.copy(remote = transform(config.remote))

    /** 遥控器通道号（0–125）。 */
    fun withChannel(config: EngineerConfig, channel: Int?): EngineerConfig =
        withRemote(config) { it.copy(channel = channel) }

    /** 摇杆死区（0–2047）。 */
    fun withDeadzone(config: EngineerConfig, deadzone: Int?): EngineerConfig =
        withRemote(config) { it.copy(deadzone = deadzone) }

    /** 改四轮底盘配置。 */
    fun withChassis(config: EngineerConfig, transform: (ChassisConfig) -> ChassisConfig): EngineerConfig =
        config.copy(chassis = transform(config.chassis))

    /**
     * 启用/关闭预制四轮底盘。
     *
     * 对齐 Flutter：关闭底盘时把所有模式的「保留左摇杆底盘控制」一并关掉，
     * 否则校验器会报 `modes.N.preserve_chassis` 错误；重新启用不会自动打开。
     */
    fun withChassisEnabled(config: EngineerConfig, enabled: Boolean): EngineerConfig {
        val modes = if (enabled) {
            config.modes
        } else {
            config.modes.map { it.copy(preserveChassis = false) }
        }
        return config.copy(chassis = config.chassis.copy(enabled = enabled), modes = modes)
    }

    /** 取某只轮子的配置。 */
    fun wheel(config: EngineerConfig, position: EngineerChassisWheel): WheelConfig =
        config.chassis.wheelOf(position)

    /** 改某只轮子的配置。 */
    fun withWheel(
        config: EngineerConfig,
        position: EngineerChassisWheel,
        transform: (WheelConfig) -> WheelConfig,
    ): EngineerConfig = withChassis(config) { chassis ->
        chassis.copyWheel(position, transform(chassis.wheelOf(position)))
    }

    /** 改某只轮子的 IO（工程底盘 IO 是「P74 P24」形式的引脚对）。 */
    fun withWheelPin(config: EngineerConfig, position: EngineerChassisWheel, pin: String?): EngineerConfig =
        withWheel(config, position) { it.copy(pin = pin) }

    /** 改某只轮子的方向。 */
    fun withWheelDirection(
        config: EngineerConfig,
        position: EngineerChassisWheel,
        direction: asia.pieblock.core.model.Direction?,
    ): EngineerConfig = withWheel(config, position) { it.copy(direction = direction) }

    /** 普通速度（duty，0–10000）。 */
    fun withNormalSpeed(config: EngineerConfig, speed: Int?): EngineerConfig =
        withChassis(config) { it.copy(normalSpeed = speed) }

    /** 冲刺速度（duty，0–10000）。 */
    fun withSprintSpeed(config: EngineerConfig, speed: Int?): EngineerConfig =
        withChassis(config) { it.copy(sprintSpeed = speed) }

    /** 按下左摇杆启用冲刺。 */
    fun withSprintEnabled(config: EngineerConfig, enabled: Boolean): EngineerConfig =
        withChassis(config) { it.copy(sprintEnabled = enabled) }

    /** 反转左右转向。 */
    fun withTurnReversed(config: EngineerConfig, reversed: Boolean): EngineerConfig =
        withChassis(config) { it.copy(turnReversed = reversed) }

    /** 转向灵敏度（10–200%）。 */
    fun withTurnSensitivity(config: EngineerConfig, sensitivity: Int): EngineerConfig =
        withChassis(config) { it.copy(turnSensitivity = sensitivity) }

    // ------------------------------------------------------------- PWM 与引脚

    /** 改 PWM 配置。 */
    fun withPwm(config: EngineerConfig, transform: (PwmGroupConfig) -> PwmGroupConfig): EngineerConfig =
        config.copy(pwm = transform(config.pwm))

    /** 分组初始化频率（PWMA/PWMB）。 */
    fun withPwmFrequency(config: EngineerConfig, group: EngineerPwmGroup, frequency: PwmFrequency?): EngineerConfig =
        withPwm(config) { pwm ->
            when (group) {
                EngineerPwmGroup.A -> pwm.copy(pwma = frequency)
                EngineerPwmGroup.B -> pwm.copy(pwmb = frequency)
            }
        }

    /** 禁用蜂鸣器反馈。 */
    fun withBuzzerDisabled(config: EngineerConfig, disabled: Boolean): EngineerConfig =
        withPwm(config) { it.copy(buzzerDisabled = disabled) }

    /** 设置某引脚的输出角色（`null` 表示清除显式角色；MP03/MP74 随后按缺省舵机）。 */
    fun withPinRole(config: EngineerConfig, pin: String, role: PinRole?): EngineerConfig =
        withPwm(config) {
            it.copy(pinRoles = it.pinRoles.withOrRemoved(pin, role))
        }

    /** 舵机中位偏移（−90–90）。 */
    fun withServoMid(config: EngineerConfig, pin: String, mid: Int?): EngineerConfig =
        withPwm(config) { it.copy(servoMids = it.servoMids.withOrRemoved(pin, mid)) }

    /** 舵机逆时针限幅（界面上填 0–90 的正数，存档存同值）。 */
    fun withServoMaxLimit(config: EngineerConfig, pin: String, ccw: Int?): EngineerConfig =
        withPwm(config) { it.copy(servoMaxLimits = it.servoMaxLimits.withOrRemoved(pin, ccw)) }

    /**
     * 舵机顺时针限幅（界面上填 0–90 的正数，存档按 Dart 惯例存负值）。
     */
    fun withServoMinLimit(config: EngineerConfig, pin: String, cw: Int?): EngineerConfig =
        withPwm(config) {
            it.copy(servoMinLimits = it.servoMinLimits.withOrRemoved(pin, cw?.let { value -> -value }))
        }

    /** 摩擦轮满油占空比（500–800）。 */
    fun withFrictionMaxDuty(config: EngineerConfig, pin: String, duty: Int?): EngineerConfig =
        withPwm(config) { it.copy(frictionMaxDuties = it.frictionMaxDuties.withOrRemoved(pin, duty)) }

    /** 引脚备注（选填；空白备注从存档里移除）。 */
    fun withPinNote(config: EngineerConfig, pin: String, note: String?): EngineerConfig =
        withPwm(config) {
            val normalized = note?.trim().takeUnless { it.isNullOrEmpty() }
            it.copy(pinNotes = it.pinNotes.withOrRemoved(pin, normalized))
        }

    /** 引脚最终输出角色（主控板缺省舵机，对齐 [PwmGroupConfig.roleOf]）。 */
    fun roleOf(config: EngineerConfig, pin: String): PinRole? = config.pwm.roleOf(pin)

    /** 引脚是否已使能（角色存在且不是「未使用」；备注框是否显示用它判断）。 */
    fun isPinEnabled(config: EngineerConfig, pin: String): Boolean {
        val role = roleOf(config, pin)
        return role != null && role != PinRole.Unused
    }

    /** 引脚角色 → 界面文案（对齐 Flutter `_PwmPage._roleLabel` 的「平滑电机」）。 */
    fun roleLabel(role: PinRole): String = when (role) {
        PinRole.Motor -> "平滑电机"
        PinRole.Servo -> "舵机"
        PinRole.Friction -> "摩擦轮"
        PinRole.JitterMotor -> "抖动电机"
        PinRole.Unused -> "未使用"
    }

    /** 引脚角色候选：只列硬件能力允许的角色；当前非法角色置顶且禁用（便于修正旧存档）。 */
    fun roleOptions(config: EngineerConfig, pin: String): List<EngineerRoleOption> {
        val current = roleOf(config, pin)
        val allowed = EngineerPinCapabilities.allowedRoles(pin)
        return buildList {
            if (current != null && current !in allowed) {
                add(EngineerRoleOption(current, "${roleLabel(current)}（当前配置，不支持）", enabled = false))
            }
            for (role in allowed) add(EngineerRoleOption(role, roleLabel(role)))
        }
    }

    /** 引脚所属的扩展板 PWM 组；主控板舵机口返回 `null`。 */
    fun pwmGroupOf(pin: String): EngineerPwmGroup? =
        EngineerPwmGroup.entries.firstOrNull { pin in it.pins }

    /** 引脚当前所在组的频率。 */
    fun frequencyOf(config: EngineerConfig, pin: String): PwmFrequency? = when (pwmGroupOf(pin)) {
        EngineerPwmGroup.A -> config.pwm.pwma
        EngineerPwmGroup.B -> config.pwm.pwmb
        null -> PwmFrequency.Hz50
    }

    /** 角色与所在 PWM 组频率是否不匹配（对齐校验器 warning，页面提前提示）。 */
    fun frequencyMismatch(config: EngineerConfig, pin: String): Boolean {
        val role = roleOf(config, pin) ?: return false
        if (role == PinRole.Unused) return false
        val group = pwmGroupOf(pin) ?: return false
        val frequency = frequencyOf(config, pin) ?: return false
        val expected = if (role == PinRole.Motor) PwmFrequency.Hz10000 else PwmFrequency.Hz50
        return frequency != expected
    }

    /** 已使能、需要显示备注框的引脚（扩展板按显式角色，主控板按缺省舵机）。 */
    fun enabledPins(config: EngineerConfig): List<String> =
        (EXPANSION_PINS + MAIN_SERVO_PINS).filter { isPinEnabled(config, it) }

    /** 引脚控制器完整标签：有备注时写成 `P60（备注）`。 */
    fun pinLabel(config: EngineerConfig, pin: String): String {
        val note = config.pwm.pinNotes[pin]?.takeIf { it.isNotBlank() }
        return if (note == null) pin else "$pin（$note）"
    }

    /** 工程全部输出引脚（扩展板 8 个 + 主控板 2 个）。 */
    fun allOutputPins(): List<String> = EXPANSION_PINS + MAIN_SERVO_PINS

    /** PWM 摘要（检查页用）。 */
    fun pwmSummary(config: EngineerConfig): String =
        "PWMA ${frequencyLabel(config.pwm.pwma)} · PWMB ${frequencyLabel(config.pwm.pwmb)}"

    /** PWM 频率 → 界面文案。 */
    fun frequencyLabel(frequency: PwmFrequency?): String = when (frequency) {
        PwmFrequency.Hz50 -> "50 Hz · 舵机/摩擦轮"
        PwmFrequency.Hz10000 -> "10000 Hz · 电机"
        null -> "未选择"
    }

    // ------------------------------------------------------------- 模式切换

    /**
     * 设置模式数量（1–4）。
     *
     * 对齐 Flutter：只补齐模式，不裁剪多余模式（`availableModeCount` 控制实际可编辑范围），
     * 这样把数量从 4 调回 2 再调回 4 时，原模式 3/4 的配置还在。
     */
    fun withModeCount(config: EngineerConfig, count: Int?): EngineerConfig {
        if (count == null) return config.copy(modeCount = null)
        val modes = config.modes.toMutableList()
        while (modes.size < count) modes.add(EngineerModeConfig())
        return config.copy(modeCount = count, modes = modes)
    }

    /** 模式切换策略（单击轮换 / 一一对应）。 */
    fun withSwitchStrategy(config: EngineerConfig, strategy: SwitchStrategy?): EngineerConfig =
        config.copy(switchStrategy = strategy)

    /** 单击轮换时的切换键。 */
    fun withModeSwitchKey(config: EngineerConfig, key: String?): EngineerConfig =
        config.copy(modeSwitchKey = key)

    /** 一一对应时第 [index] 个模式的按键；越界或负数原样返回。 */
    fun withModeKey(config: EngineerConfig, index: Int, key: String?): EngineerConfig {
        if (index < 0) return config
        val keys = config.modeKeys.toMutableList()
        while (keys.size <= index) keys.add(null)
        while (keys.size < 4) keys.add(null)
        keys[index] = key
        return config.copy(modeKeys = keys)
    }

    /** 实际可编辑的模式数：`min(modeCount, modes.size)`（未设置数量时为 0）。 */
    fun availableModeCount(config: EngineerConfig): Int =
        minOf((config.modeCount ?: 0).coerceAtLeast(0), config.modes.size)

    /** 模式列表（只取实际可编辑的那些）。 */
    fun modes(config: EngineerConfig): List<EngineerModeConfig> =
        config.modes.take(availableModeCount(config))

    /** 取某个模式的配置；越界返回 `null`。 */
    fun mode(config: EngineerConfig, index: Int): EngineerModeConfig? =
        config.modes.getOrNull(index)?.takeIf { index >= 0 && index < availableModeCount(config) }

    /** 替换某个模式的配置；越界原样返回。 */
    fun withMode(
        config: EngineerConfig,
        index: Int,
        transform: (EngineerModeConfig) -> EngineerModeConfig,
    ): EngineerConfig {
        if (index !in config.modes.indices) return config
        val modes = config.modes.toMutableList()
        modes[index] = transform(modes[index])
        return config.copy(modes = modes)
    }

    /** 模式切换按键的字段路径与当前值（校验器/页面共用）。 */
    fun switchEntries(config: EngineerConfig): List<EngineerSwitchKeyEntry> {
        val count = availableModeCount(config)
        if (count <= 1) return emptyList()
        return when (config.switchStrategy) {
            SwitchStrategy.Cycle -> listOf(
                EngineerSwitchKeyEntry("modes.switch_key", config.modeSwitchKey, "切换按键"),
            )
            SwitchStrategy.Direct -> (0 until count).map { index ->
                EngineerSwitchKeyEntry(
                    "modes.keys.$index",
                    config.modeKeys.getOrNull(index),
                    "模式 ${index + 1} 按键",
                )
            }
            null -> emptyList()
        }
    }

    /** 模式切换摘要（检查页用）。 */
    fun switchSummary(config: EngineerConfig): String {
        val count = availableModeCount(config)
        if (count <= 1) return "${count.coerceAtLeast(0)} 个模式 · 单模式无需切换"
        return when (config.switchStrategy) {
            SwitchStrategy.Cycle -> "$count 个模式 · 单击轮换"
            SwitchStrategy.Direct -> "$count 个模式 · 一一对应"
            null -> "$count 个模式 · 未选择切换策略"
        }
    }

    /** 模式命名（core-model 没有独立的模式名字段，界面统一用序号命名）。 */
    fun modeName(index: Int): String = "模式 ${index + 1}"

    /** 模式摘要：是否保留底盘、动作行数量、动作表数量。 */
    fun modeSummary(config: EngineerConfig, index: Int): String {
        val mode = config.modes.getOrNull(index) ?: return "未配置"
        val preserve = if (mode.preserveChassis) "保留底盘控制" else "不保留底盘控制"
        return "$preserve · ${mode.actions.size} 个动作 · ${mode.actionTables.size} 张动作表"
    }

    /** 模式是否保留左摇杆底盘控制（关闭底盘后所有模式都必须为 false）。 */
    fun effectivePreserveChassis(config: EngineerConfig, index: Int): Boolean =
        config.chassis.enabled && (config.modes.getOrNull(index)?.preserveChassis ?: false)

    /** 设置某个模式的「保留左摇杆底盘控制」。 */
    fun withPreserveChassis(config: EngineerConfig, index: Int, preserve: Boolean): EngineerConfig =
        withMode(config, index) { it.copy(preserveChassis = preserve) }

    // ------------------------------------------------------------- 动作映射

    /** 追加一个空动作行（默认遥控器输入 + 引脚输出）。 */
    fun addAction(config: EngineerConfig, modeIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { it.copy(actions = it.actions + ActionMapping()) }

    /** 删除动作行；越界原样返回。 */
    fun removeAction(config: EngineerConfig, modeIndex: Int, actionIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            if (actionIndex !in mode.actions.indices) return@withMode mode
            mode.copy(actions = mode.actions.filterIndexed { index, _ -> index != actionIndex })
        }

    /** 复制动作到源动作正下方（新 id，避免两行共用同一个稳定 ID）。 */
    fun duplicateAction(config: EngineerConfig, modeIndex: Int, actionIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            val source = mode.actions.getOrNull(actionIndex) ?: return@withMode mode
            val actions = mode.actions.toMutableList()
            actions.add(actionIndex + 1, source.duplicate())
            mode.copy(actions = actions)
        }

    /** 动作顺序调整；下标非法或原地不动时原样返回。 */
    fun moveAction(config: EngineerConfig, modeIndex: Int, from: Int, to: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            if (from !in mode.actions.indices || to !in mode.actions.indices || from == to) {
                return@withMode mode
            }
            val actions = mode.actions.toMutableList()
            actions.add(to, actions.removeAt(from))
            mode.copy(actions = actions)
        }

    /** 替换整个动作行列表（页面批量编辑用）。 */
    fun withActions(config: EngineerConfig, modeIndex: Int, actions: List<ActionMapping>): EngineerConfig =
        withMode(config, modeIndex) { it.copy(actions = actions) }

    /** 替换某一行动作。 */
    fun withAction(
        config: EngineerConfig,
        modeIndex: Int,
        actionIndex: Int,
        action: ActionMapping,
    ): EngineerConfig = withMode(config, modeIndex) { mode ->
        if (actionIndex !in mode.actions.indices) return@withMode mode
        val actions = mode.actions.toMutableList()
        actions[actionIndex] = action
        mode.copy(actions = actions)
    }

    // ------------------------------------------------------------- 动作表

    /** 追加一张动作表（默认 2 档、无行）。 */
    fun addActionTable(config: EngineerConfig, modeIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { it.copy(actionTables = it.actionTables + ActionTable(steps = 2)) }

    /** 删除动作表；越界原样返回。 */
    fun removeActionTable(config: EngineerConfig, modeIndex: Int, tableIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            if (tableIndex !in mode.actionTables.indices) return@withMode mode
            mode.copy(actionTables = mode.actionTables.filterIndexed { index, _ -> index != tableIndex })
        }

    /** 复制动作表到源表正下方（新 id）。 */
    fun duplicateActionTable(config: EngineerConfig, modeIndex: Int, tableIndex: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            val source = mode.actionTables.getOrNull(tableIndex) ?: return@withMode mode
            val tables = mode.actionTables.toMutableList()
            tables.add(tableIndex + 1, source.duplicate())
            mode.copy(actionTables = tables)
        }

    /**
     * 调整动作表顺序（页面「上移/下移」用）；下标非法或原地不动时原样返回。
     */
    fun swapActionTable(config: EngineerConfig, modeIndex: Int, from: Int, to: Int): EngineerConfig =
        withMode(config, modeIndex) { mode ->
            if (from !in mode.actionTables.indices || to !in mode.actionTables.indices || from == to) {
                return@withMode mode
            }
            val tables = mode.actionTables.toMutableList()
            tables.add(to, tables.removeAt(from))
            mode.copy(actionTables = tables)
        }

    /** 替换某张动作表。 */
    fun withActionTable(
        config: EngineerConfig,
        modeIndex: Int,
        tableIndex: Int,
        transform: (ActionTable) -> ActionTable,
    ): EngineerConfig = withMode(config, modeIndex) { mode ->
        if (tableIndex !in mode.actionTables.indices) return@withMode mode
        val tables = mode.actionTables.toMutableList()
        tables[tableIndex] = transform(tables[tableIndex])
        mode.copy(actionTables = tables)
    }

    /**
     * 设置档位数并同步每行的档位值（对齐 Flutter `_withSteps`）。
     *
     * - 原始值原样存进 `steps`（越界由校验器点名）；
     * - 行内数值按 `steps.coerceIn(2, 8)` 补齐/截断，`null`（清空输入）时保持行不变。
     */
    fun withTableSteps(table: ActionTable, steps: Int?): ActionTable {
        val clamped = steps?.coerceIn(2, 8)
        val rows = if (clamped == null) {
            table.rows
        } else {
            table.rows.map { row ->
                row.copy(values = List(clamped) { index -> row.values.getOrNull(index) })
            }
        }
        return table.copy(steps = steps, rows = rows)
    }

    /** 追加一行输出引脚；档位值数量按当前档位数（未填时 2）预置空值。 */
    fun addTableRow(table: ActionTable): ActionTable {
        val steps = table.steps ?: 2
        return table.copy(rows = table.rows + ActionTableRow(values = List(steps) { null }))
    }

    /** 删除一行输出引脚；越界原样返回。 */
    fun removeTableRow(table: ActionTable, rowIndex: Int): ActionTable =
        if (rowIndex !in table.rows.indices) {
            table
        } else {
            table.copy(rows = table.rows.filterIndexed { index, _ -> index != rowIndex })
        }

    /** 改某行的输出引脚。 */
    fun withTableRowPin(table: ActionTable, rowIndex: Int, pin: String?): ActionTable =
        if (rowIndex !in table.rows.indices) {
            table
        } else {
            val rows = table.rows.toMutableList()
            rows[rowIndex] = rows[rowIndex].copy(pin = pin)
            table.copy(rows = rows)
        }

    /**
     * 写某行第 [step] 档的数值；列数不够时补空值（对齐 Flutter `_updateCell`）。
     */
    fun withTableCell(table: ActionTable, rowIndex: Int, step: Int, value: Int?): ActionTable {
        if (rowIndex !in table.rows.indices || step < 0) return table
        val rows = table.rows.toMutableList()
        val values = rows[rowIndex].values.toMutableList()
        while (values.size <= step) values.add(null)
        values[step] = value
        rows[rowIndex] = rows[rowIndex].copy(values = values)
        return table.copy(rows = rows)
    }

    /** 「下一档键」（必须为数字按键）。 */
    fun withTableNextKey(table: ActionTable, key: String?): ActionTable = table.copy(key = key)

    /**
     * 「上一档键」；设为 `null`（不使用）时强制开启越界重复，
     * 对齐 Flutter：只有下一档键时固定循环，不允许关掉。
     */
    fun withTablePreviousKey(table: ActionTable, key: String?): ActionTable =
        table.copy(previousKey = key, wrap = if (key == null) true else table.wrap)

    /** 「越界重复」开关；没有上一档键时强制为 true。 */
    fun withTableWrap(table: ActionTable, wrap: Boolean): ActionTable =
        table.copy(wrap = if (table.previousKey == null) true else wrap)

    /** 开关的最终展示值（没有上一档键时固定为开）。 */
    fun effectiveWrap(table: ActionTable): Boolean = table.previousKey == null || table.wrap

    /** 动作表引脚是否可配置：舵机/电机/抖动电机；摩擦轮与未使用口排除。 */
    fun isTablePinAllowed(config: EngineerConfig, pin: String): Boolean {
        val role = roleOf(config, pin)
        return role != null && role != PinRole.Unused && role != PinRole.Friction
    }

    /** 动作表可选引脚（按工程输出顺序）。 */
    fun tablePinChoices(config: EngineerConfig): List<String> =
        allOutputPins().filter { isTablePinAllowed(config, it) }

    /** 动作表某个单元格的标签（舵机填相对中位角度，其余填转速）。 */
    fun tableCellLabel(config: EngineerConfig, pin: String?): String = when {
        pin == null -> "数值"
        config.pwm.isServoPin(pin) -> "角度"
        else -> "转速"
    }

    /** 动作表摘要：`键 A · 3 档 · 上一档 D`。 */
    fun tableSummary(table: ActionTable): String = buildList {
        table.key?.let { add("键 $it") }
        add(if (table.steps == null) "档数未填" else "${table.steps} 档")
        table.previousKey?.let { add("上一档 $it") }
        add("${table.rows.size} 行引脚")
    }.joinToString(" · ")

    // ------------------------------------------------------------- 动作行语义

    /** 动作输入是否「未指定」（表达式行）。 */
    fun isInputUnspecified(action: ActionMapping): Boolean =
        action.inputKind == ActionInputKind.Unspecified

    /** 动作输出是否为引脚。 */
    fun isPinOutput(action: ActionMapping): Boolean = action.outputKind == ActionOutputKind.Pin

    /** 当前动作的输入选择。 */
    fun inputChoice(action: ActionMapping): EngineerInputChoice =
        if (isInputUnspecified(action)) {
            EngineerInputChoice.Unspecified
        } else {
            action.key?.let(EngineerInputChoice::RemoteKey) ?: EngineerInputChoice.Unspecified
        }

    /** 当前动作的输出选择；引脚为空（新建行）时返回 `null`。 */
    fun outputChoice(action: ActionMapping): EngineerOutputChoice? = when (action.outputKind) {
        ActionOutputKind.Pin -> action.pin?.let(EngineerOutputChoice::Pin)
        ActionOutputKind.Integer -> EngineerOutputChoice.IntegerVariable
        ActionOutputKind.Rational -> EngineerOutputChoice.RationalVariable
    }

    /**
     * 切换输入选择（对齐 Flutter 输入下拉）：
     * - 未指定 → `inputKind=unspecified`、清空 `key`/`mode`/`parameter`（表达式行不使用控制方式与参数）；
     * - 遥控器输入 → `inputKind=remote`、清空 `expression`。
     */
    fun withInputChoice(action: ActionMapping, choice: EngineerInputChoice): ActionMapping = when (choice) {
        EngineerInputChoice.Unspecified -> action.copy(
            inputKind = ActionInputKind.Unspecified,
            key = null,
            mode = null,
            parameter = null,
        )
        is EngineerInputChoice.RemoteKey -> action.copy(
            inputKind = ActionInputKind.Remote,
            key = choice.key,
            expression = null,
        )
    }

    /**
     * 切换输出选择（对齐 Flutter 输出下拉）：
     * - 引脚 → 清空变量名；变量输出 → 清空引脚/控制方式/参数（变量赋值行不使用它们）。
     */
    fun withOutputChoice(action: ActionMapping, choice: EngineerOutputChoice): ActionMapping = when (choice) {
        is EngineerOutputChoice.Pin -> action.copy(
            outputKind = ActionOutputKind.Pin,
            pin = choice.pin,
            variableName = null,
        )
        EngineerOutputChoice.IntegerVariable -> action.copy(
            outputKind = ActionOutputKind.Integer,
            pin = null,
            mode = null,
            parameter = null,
        )
        EngineerOutputChoice.RationalVariable -> action.copy(
            outputKind = ActionOutputKind.Rational,
            pin = null,
            mode = null,
            parameter = null,
        )
    }

    /**
     * 切换控制方式（对齐 Flutter）：
     * 摇杆/启停类模式的方向由输入符号决定，参数只保留幅值，因此这类模式会把负数取绝对值。
     */
    fun withControlMode(action: ActionMapping, mode: ControlMode?): ActionMapping {
        val unsigned = mode in UNSIGNED_PARAMETER_MODES
        val parameter = if (unsigned && action.parameter != null) action.parameter?.abs() else action.parameter
        return action.copy(mode = mode, parameter = parameter)
    }

    /** 写动作参数（带符号参数保留正负；NaN/无穷不在 UI 输入范围内）。 */
    fun withParameter(action: ActionMapping, parameter: NumberValue?): ActionMapping =
        action.copy(parameter = parameter)

    /**
     * 写表达式：空串按「未填写」存 `null`（对齐 Flutter `v.isEmpty ? null : v`）。
     * 注意首尾空格原样保留，由校验器点名 `mappings` 步骤的错误。
     */
    fun withExpression(action: ActionMapping, expression: String?): ActionMapping =
        action.copy(expression = expression?.takeUnless { it.isEmpty() })

    /**
     * 改变量名：纯空白按「未填写」存 `null`，其余原样保留（首尾空格由校验器报错）。
     */
    fun withVariableName(action: ActionMapping, variableName: String?): ActionMapping =
        action.copy(variableName = variableName?.takeUnless { it.trim().isEmpty() })

    /** 本模式里可用的遥控器输入；保留底盘时 LX/LY 已被底盘占用。 */
    fun availableInputs(preserveChassis: Boolean): List<String> =
        if (preserveChassis) REMOTE_KEYS.filter { it != "LX" && it != "LY" } else REMOTE_KEYS

    /** 输入候选（把旧存档里的非法当前值也列出来，避免下拉显示空白）。 */
    fun visibleInputs(current: String?, preserveChassis: Boolean): List<String> =
        includeCurrent(availableInputs(preserveChassis), current)

    /** 输入是否为摇杆轴。 */
    fun isAxisInput(key: String?): Boolean = key != null && key in AXIS_REMOTE_INPUTS

    /** 输入是否为数字按键。 */
    fun isButtonInput(key: String?): Boolean = key != null && key in DIGITAL_REMOTE_KEYS

    /** 动作输出引脚候选（对齐 Flutter：扩展脚必须显式配置角色；主控板缺省舵机可用）。 */
    fun actionPinChoices(config: EngineerConfig): List<String> = buildList {
        for (pin in EXPANSION_PINS) {
            val role = config.pwm.pinRoles[pin]
            if (role != null && role != PinRole.Unused) add(pin)
        }
        for (pin in MAIN_SERVO_PINS) {
            if (config.pwm.isServoPin(pin) || config.pwm.roleOf(pin) == PinRole.Friction) add(pin)
        }
    }

    /** 输出引脚候选（含当前非法值，便于修正旧存档）。 */
    fun visibleActionPins(config: EngineerConfig, current: String?): List<String> =
        includeCurrent(actionPinChoices(config), current)

    /** 控制方式与输入/角色不匹配时的禁用候选（当前值保留在列表首位）。 */
    fun controlModes(role: PinRole?, key: String?): List<ControlMode> {
        val axis = isAxisInput(key)
        val button = isButtonInput(key)
        return when {
            role == null -> emptyList()
            role == PinRole.Friction -> when {
                axis -> listOf(ControlMode.FrictionAxis)
                button -> listOf(
                    ControlMode.FrictionToggle,
                    ControlMode.FrictionStep,
                    ControlMode.FrictionContinuous,
                )
                else -> emptyList()
            }
            role == PinRole.Servo -> when {
                axis -> listOf(ControlMode.Direct, ControlMode.Incremental)
                button -> listOf(ControlMode.Direct, ControlMode.Single, ControlMode.Continuous)
                else -> emptyList()
            }
            isMotorLikeRole(role) -> when {
                axis -> listOf(ControlMode.Speed, ControlMode.Accelerate)
                button -> listOf(ControlMode.Direct)
                else -> emptyList()
            }
            else -> emptyList()
        }
    }

    /** 控制方式候选（当前不支持的值置顶，由页面渲染成「当前配置，不支持」）。 */
    fun visibleControlModes(action: ActionMapping, role: PinRole?): List<ControlMode> {
        val allowed = controlModes(role, action.key)
        val current = action.mode
        return buildList {
            if (current != null && current !in allowed) add(current)
            addAll(allowed)
        }
    }

    /** 控制方式是否在给定候选里（页面用来禁用不支持项）。 */
    fun isControlModeSupported(mode: ControlMode, role: PinRole?, key: String?): Boolean =
        mode in controlModes(role, key)

    /** 是否为「电机类」角色（平滑电机/抖动电机/摩擦轮）。 */
    fun isMotorLikeRole(role: PinRole?): Boolean =
        role != null && role != PinRole.Servo && role != PinRole.Unused

    /** 控制方式的服务端/界面文案（带触发语义后缀，对齐 Flutter `modeLabel`）。 */
    fun controlModeLabel(mode: ControlMode, role: PinRole?, key: String?): String {
        val base = when (mode) {
            ControlMode.Direct -> "直接"
            ControlMode.Incremental -> "增量"
            ControlMode.Speed -> "速度"
            ControlMode.Accelerate -> "增速"
            ControlMode.Single -> "单次"
            ControlMode.Continuous -> "持续"
            ControlMode.FrictionToggle -> "启停"
            ControlMode.FrictionStep -> "油门单次"
            ControlMode.FrictionContinuous -> "油门持续"
            ControlMode.FrictionAxis -> "摇杆油门"
        }
        val axis = isAxisInput(key)
        val suffix = when (mode) {
            ControlMode.Direct -> when {
                role == PinRole.Servo -> if (axis) "（跟随）" else "（按下）"
                else -> if (axis) "（跟随）" else "（按住）"
            }
            ControlMode.Incremental -> if (axis) "（累加）" else ""
            ControlMode.Speed -> "（跟随）"
            ControlMode.Accelerate -> "（累加）"
            ControlMode.Single -> "（按下）"
            ControlMode.Continuous -> if (axis) "（累加）" else "（按住）"
            ControlMode.FrictionToggle, ControlMode.FrictionStep -> "（按下）"
            ControlMode.FrictionContinuous -> "（按住）"
            ControlMode.FrictionAxis -> "（跟随）"
        }
        return base + suffix
    }

    /** 控制方式说明（负号即反向等，对齐 Flutter `modeHint`）。 */
    fun controlModeHint(mode: ControlMode?, role: PinRole?, key: String?): String? {
        if (mode == null) return null
        val axis = isAxisInput(key)
        return when (role) {
            PinRole.Servo -> when (mode) {
                ControlMode.Direct -> if (axis) {
                    "随摇杆实时跟随目标角度"
                } else {
                    "按一下到达目标角度，松开保持；角度填负数即反向"
                }
                ControlMode.Incremental -> "每周期按摇杆量累加角度；步进角度填负数即反向"
                ControlMode.Single -> "每按一次增加一档角度，松开保持；灵敏度填负数即反向"
                ControlMode.Continuous -> "按住期间持续增加角度，松开保持；灵敏度填负数即反向"
                else -> null
            }
            PinRole.Friction -> when (mode) {
                ControlMode.FrictionToggle -> "按一下在 0 与目标油门之间切换"
                ControlMode.FrictionStep -> "每按一次加/减一档油门"
                ControlMode.FrictionContinuous -> "按住期间持续加/减油门"
                ControlMode.FrictionAxis -> "满杆时按每秒速率加/减油门"
                else -> null
            }
            else -> when (mode) {
                ControlMode.Direct -> if (axis) "摇杆离开死区即满值输出" else "按住才输出，松开归零"
                ControlMode.Speed -> "摇杆幅度按比例输出，回中归零"
                ControlMode.Accelerate -> "每周期按摇杆量累加，回中保持"
                else -> null
            }
        }
    }

    /** 参数输入是否允许负号（对齐 Flutter `signedParameter`）。 */
    fun signedParameter(mode: ControlMode?): Boolean =
        mode != null && mode in SIGNED_PARAMETER_MODES

    /** 参数是否按小数编辑（只有舵机灵敏度使用两位小数，其余是整数）。 */
    fun isDecimalParameter(mode: ControlMode?): Boolean =
        mode == ControlMode.Single || mode == ControlMode.Continuous

    /** 参数标签（对齐 Flutter `parameterLabel`）。 */
    fun parameterLabel(mode: ControlMode?, role: PinRole?): String = when {
        isDecimalParameter(mode) -> "灵敏度 °/周期（带符号）"
        else -> when (mode) {
            ControlMode.Incremental -> "步进角度 °（带符号）"
            ControlMode.Speed -> "最大速度 duty"
            ControlMode.Accelerate -> "加速度 duty/周期"
            ControlMode.Direct -> if (role == PinRole.Servo) {
                "目标角度 °（带符号）"
            } else {
                "转速 duty（带符号）"
            }
            ControlMode.FrictionToggle -> "目标油门 %"
            ControlMode.FrictionStep -> "每次油门 %（正加负减）"
            ControlMode.FrictionContinuous -> "每秒油门 %（正加负减）"
            ControlMode.FrictionAxis -> "满杆每秒 %"
            ControlMode.Single, ControlMode.Continuous, null -> "参数"
        }
    }

    /**
     * 输入文本 → 动作参数。
     *
     * 规则与 Flutter `_NumberField` 一致：
     * - 整数模式只接受整数；小数模式最多两位小数（`1.` 视作 `1.0`）；
     * - 空串与单独负号返回 `null`（未填写）；
     * - 不合法（如 `30-`、`1.234`、无符号模式下的负号）返回 `null`，
     *   调用方同时用 [isParameterTextValid] 判断是否要把文本写回输入框。
     */
    fun parseParameterText(raw: String, signed: Boolean, decimal: Boolean): NumberValue? {
        if (!isParameterTextValid(raw, signed, decimal)) return null
        val text = raw.trim()
        if (text.isEmpty() || text == "-") return null
        if (!decimal) {
            val value = text.toLongOrNull() ?: return null
            return NumberValue.Integer(value)
        }
        if (text == "." || text == "-.") return null
        val normalized = if (text.endsWith('.')) text + "0" else text
        val value = normalized.toDoubleOrNull() ?: return null
        return NumberValue.Decimal(value)
    }

    /** 输入文本是否符合数值输入白名单（对齐 Flutter 的整串正则以保留旧值）。 */
    fun isParameterTextValid(raw: String, signed: Boolean, decimal: Boolean): Boolean {
        val pattern = when {
            decimal && signed -> Regex("""^-?\d*(?:\.\d{0,2})?$""")
            decimal -> Regex("""^\d*(?:\.\d{0,2})?$""")
            signed -> Regex("""^-?\d*$""")
            else -> Regex("""^\d*$""")
        }
        return pattern.matches(raw)
    }

    /** 参数值 → 输入框文本（整数不带小数点；小数为整数时也省略 `.0`）。 */
    fun formatParameter(value: NumberValue?): String = when (value) {
        null -> ""
        is NumberValue.Integer -> value.value.toString()
        is NumberValue.Decimal -> {
            val decimal = value.value
            if (decimal == decimal.toLong().toDouble()) {
                decimal.toLong().toString()
            } else {
                decimal.toString()
            }
        }
    }

    // ------------------------------------------------------------- 检查页摘要

    /** 本模式里使用摩擦轮专用控制方式的动作行数量（摩擦轮安全栈提示用）。 */
    fun frictionActionCount(mode: EngineerModeConfig): Int = mode.actions.count { action ->
        action.mode != null && action.mode in FRICTION_CONTROL_MODES
    }

    /** 动作行总数（只统计实际可编辑的模式）。 */
    fun actionCount(config: EngineerConfig): Int = modes(config).sumOf { it.actions.size }

    /** 动作表总数（只统计实际可编辑的模式）。 */
    fun tableCount(config: EngineerConfig): Int = modes(config).sumOf { it.actionTables.size }

    /** 表达式/变量输出行数量（检查页是否显示表达式摘要用）。 */
    fun expressionRowCount(config: EngineerConfig): Int = modes(config).sumOf { mode ->
        mode.actions.count { action ->
            isInputUnspecified(action) || action.outputKind != ActionOutputKind.Pin
        }
    }

    /** 表达式行清单：`模式 N · 第 M 行 · 字段路径`。 */
    fun expressionRows(config: EngineerConfig): List<EngineerExpressionRow> = buildList {
        modes(config).forEachIndexed { modeIndex, mode ->
            mode.actions.forEachIndexed { actionIndex, action ->
                if (isInputUnspecified(action) || action.outputKind != ActionOutputKind.Pin) {
                    add(
                        EngineerExpressionRow(
                            modeIndex = modeIndex,
                            actionIndex = actionIndex,
                            expression = action.expression,
                            variableName = action.variableName,
                            outputKind = action.outputKind,
                        ),
                    )
                }
            }
        }
    }

    /** 逐引脚占用概览（检查页用）。 */
    fun pinUsage(config: EngineerConfig): List<EngineerPinUsage> {
        val chassisPins: Map<String, String> = if (config.chassis.enabled) {
            EngineerChassisWheel.ALL.mapNotNull { position ->
                val raw = wheel(config, position).pin ?: return@mapNotNull null
                val normalized = InfantryPinPlanner.normalizePin(raw)
                if (normalized.isEmpty()) null else normalized to position.label
            }.toMap()
        } else {
            emptyMap()
        }
        val actionOwners = mutableMapOf<String, MutableList<String>>()
        val tableOwners = mutableMapOf<String, MutableList<String>>()
        modes(config).forEachIndexed { modeIndex, mode ->
            mode.actions.forEachIndexed actionLoop@ { actionIndex, action ->
                val pin = action.pin ?: return@actionLoop
                actionOwners.getOrPut(pin) { mutableListOf() }
                    .add("${modeName(modeIndex)} · 动作 ${actionIndex + 1}")
            }
            mode.actionTables.forEachIndexed { tableIndex, table ->
                table.rows.forEachIndexed rowLoop@ { rowIndex, row ->
                    val pin = row.pin ?: return@rowLoop
                    tableOwners.getOrPut(pin) { mutableListOf() }
                        .add("${modeName(modeIndex)} · 动作表 ${tableIndex + 1} 行 ${rowIndex + 1}")
                }
            }
        }
        return allOutputPins().map { pin ->
            val role = roleOf(config, pin)
            EngineerPinUsage(
                pin = pin,
                roleLabel = role?.let(::roleLabel) ?: "未选择",
                note = config.pwm.pinNotes[pin]?.takeIf { it.isNotBlank() },
                chassisOwner = chassisPins[pin],
                actionOwners = actionOwners[pin].orEmpty(),
                tableOwners = tableOwners[pin].orEmpty(),
            )
        }
    }

    /** 摩擦轮脚清单与满油转速摘要（检查页用）。 */
    fun frictionSummary(config: EngineerConfig): String {
        val pins = allOutputPins().filter { roleOf(config, it) == PinRole.Friction }
        if (pins.isEmpty()) return "未启用摩擦轮输出"
        return pins.joinToString("、") { pin ->
            val duty = config.pwm.frictionMaxDuties[pin]?.toString() ?: "未填写"
            "$pin 满油 $duty"
        }
    }

    // ------------------------------------------------------------- 内部

    private val SIGNED_PARAMETER_MODES: Set<ControlMode> = setOf(
        ControlMode.Direct,
        ControlMode.Incremental,
        ControlMode.Single,
        ControlMode.Continuous,
        ControlMode.FrictionStep,
        ControlMode.FrictionContinuous,
    )

    private val FRICTION_CONTROL_MODES: Set<ControlMode> = setOf(
        ControlMode.FrictionToggle,
        ControlMode.FrictionStep,
        ControlMode.FrictionContinuous,
        ControlMode.FrictionAxis,
    )

    private val UNSIGNED_PARAMETER_MODES: Set<ControlMode> = setOf(
        ControlMode.Speed,
        ControlMode.Accelerate,
        ControlMode.FrictionToggle,
        ControlMode.FrictionAxis,
    )

    private fun includeCurrent(choices: List<String>, current: String?): List<String> =
        if (current != null && current !in choices) listOf(current) + choices else choices
}

/** 引脚角色下拉的一项。 */
data class EngineerRoleOption(
    val role: PinRole,
    val label: String,
    val enabled: Boolean = true,
)

/** 模式切换按键的字段路径与当前值。 */
data class EngineerSwitchKeyEntry(
    val fieldPath: String,
    val key: String?,
    val label: String,
)

/** 检查页表达式行摘要。 */
data class EngineerExpressionRow(
    val modeIndex: Int,
    val actionIndex: Int,
    val expression: String?,
    val variableName: String?,
    val outputKind: ActionOutputKind,
) {
    /** 字段路径（表达式或变量名），用于检查页跳转高亮。 */
    val fieldPath: String
        get() = "modes.$modeIndex.actions.$actionIndex." +
            if (outputKind == ActionOutputKind.Pin) "expression" else "variable"
}

/** 底盘配置里「轮子 → 具体字段」的读写适配（只在本对象内部使用）。 */
private fun ChassisConfig.wheelOf(position: EngineerChassisWheel): WheelConfig = when (position) {
    EngineerChassisWheel.LeftFront -> leftFront
    EngineerChassisWheel.LeftRear -> leftRear
    EngineerChassisWheel.RightFront -> rightFront
    EngineerChassisWheel.RightRear -> rightRear
}

/** 替换底盘里某只轮子的配置。 */
private fun ChassisConfig.copyWheel(position: EngineerChassisWheel, wheel: WheelConfig): ChassisConfig =
    when (position) {
        EngineerChassisWheel.LeftFront -> copy(leftFront = wheel)
        EngineerChassisWheel.LeftRear -> copy(leftRear = wheel)
        EngineerChassisWheel.RightFront -> copy(rightFront = wheel)
        EngineerChassisWheel.RightRear -> copy(rightRear = wheel)
    }

/** 写入映射值；值为 `null` 时删除旧键（存档里不保留空值）。 */
private fun <V> Map<String, V>.withOrRemoved(key: String, value: V?): Map<String, V> {
    val result = LinkedHashMap(this)
    if (value == null) result.remove(key) else result[key] = value
    return result
}
