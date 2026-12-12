package asia.pieblock.core.codegen

import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.RobotConfig

/**
 * 生成前的最小阻断校验（对齐 Dart `ProjectValidator.validate` 的 error 严重度）。
 *
 * Dart 的 `CodeGenerator.generate` 先跑完整 `ProjectValidator.validate`，只要存在
 * error 就用第一条消息抛出 `StateError('配置尚未完成，不能生成代码：...')`。
 * 完整的 `ProjectValidator` 由 `core-validation` 模块移植；本模块只复刻「会阻断
 * 代码生成且 golden 覆盖到」的关键规则，并按 Dart 的规则顺序返回第一条错误，
 * 保证错误文案与 Dart 逐字一致。其余规则（引脚冲突、动作参数范围等）由调用方
 * 在生成前用完整校验器拦截。
 */
internal object CodegenPreflight {
    /** 返回第一条 error 的文案；没有阻断错误时返回 null（与 Dart 行为一致）。 */
    fun firstError(config: ProjectConfig): String? {
        if (config is RobotConfig) {
            robot(config)?.let { return it }
        }
        return when (config) {
            is InfantryConfig -> infantry(config)
            is DebugConfig -> debug(config)
            is MusicConfig -> music(config)
            else -> null
        }
    }

    /** 机器人工程共用的遥控器与底盘检查（Dart `_robot` 的顺序）。 */
    private fun robot(config: RobotConfig): String? {
        range(config.remote.channel, 0, 125, "遥控器通道号")?.let { return it }
        range(config.remote.deadzone, 0, 2047, "摇杆死区")?.let { return it }
        val engineerChassisDisabled = config is asia.pieblock.core.model.EngineerConfig && !config.chassis.enabled
        if (config is InfantryConfig && !config.chassis.enabled) {
            return "步兵项目必须启用底盘控制"
        }
        if (!engineerChassisDisabled) {
            range(config.chassis.normalSpeed, 0, 10000, "普通速度")?.let { return it }
            range(
                config.chassis.sprintSpeed,
                0,
                10000,
                "冲刺速度",
                required = config.chassis.sprintEnabled,
            )?.let { return it }
            range(config.chassis.turnSensitivity, 10, 200, "转向灵敏度")?.let { return it }
        }
        return null
    }

    private fun infantry(config: InfantryConfig): String? = null

    /** 调试工程：至少启用一个测试项（Dart `_debug` 的第一条 error）。 */
    private fun debug(config: DebugConfig): String? {
        if (config.tests.isEmpty() || config.tests.none { it.enabled }) {
            return "至少启用一个调试项目"
        }
        return null
    }

    /** 音乐工程：调号范围、PPQ 范围、至少一个音符（Dart `_music` 的前三条 error）。 */
    private fun music(config: MusicConfig): String? {
        if (config.keySignatureFifths < staffKeyFifthsMin ||
            config.keySignatureFifths > staffKeyFifthsMax
        ) {
            return "调号升降号个数必须在 -7–7 之间"
        }
        if (config.ticksPerQuarter < 1 || config.ticksPerQuarter > 0x7fff) {
            return "MIDI PPQ 必须在 1–32767 之间"
        }
        if (config.notes.isEmpty()) {
            return "至少添加一个音符"
        }
        return null
    }

    /**
     * Dart `_range`：空值按 [required] 决定是否报「尚未填写」，越界报「必须在 x–y 之间」。
     */
    private fun range(value: Int?, min: Int, max: Int, label: String, required: Boolean = true): String? {
        if (value == null) {
            return if (required) "${label}尚未填写" else null
        }
        return if (value < min || value > max) "${label}必须在 $min–$max 之间" else null
    }
}
