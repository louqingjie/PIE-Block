package asia.pieblock.app.wizard.debug

import asia.pieblock.core.model.DEBUG_PINS
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.core.model.MAIN_SERVO_PINS
import asia.pieblock.core.model.Friction

/**
 * 调试提示音的纯逻辑描述（对齐 Dart `DebugCues` / core-codegen 内部的 `DebugCues`）。
 *
 * core-codegen 的 `DebugCues` 是 `internal`（模块内部可见），UI 不能直接引用；
 * 这里只复制「说明文案需要的常量」，不复制波形合成：
 * - 一条上行音型贯穿全局，步序 = 上行音型的前 N 个音（个数即序号）；
 * - 一个音区覆盖 5 项：第 1–5 项低音区、第 6–10 项起高音区；
 * - 每个音 220ms，音之间 140ms 静默。
 *
 * 与固件一致性的权威实现仍是 core-codegen 的 `DebugCues`；本对象只用于页面说明，
 * 修改音型时需同步两处（测试 `DebugCueGuideTest` 覆盖这里的描述公式）。
 */
object DebugCueGuide {
    /** 单个音区覆盖的项数（上行音型的音数）。 */
    const val zoneSpan: Int = 5

    /** 步序码单元（一个音的发声时长，毫秒）。 */
    const val unitMs: Int = 220

    /** 步序码内部各音之间的间隔（毫秒）。 */
    const val gapMs: Int = 140

    /** 音区：前 5 项低音区，第 6 项起高音区。 */
    fun isHighZone(index: Int): Boolean = (normalizedIndex(index) - 1) / zoneSpan != 0

    /** 该项上行音的个数（即音区内序号）。 */
    fun ascentCount(index: Int): Int = (normalizedIndex(index) - 1) % zoneSpan + 1

    /** 该项提示音的总时长（含音间静默，毫秒）。 */
    fun durationMs(index: Int): Int {
        val count = ascentCount(index)
        return count * unitMs + (count - 1) * gapMs
    }

    /** 简短说明：`低音区 · 上行 3 声 · 约 0.94 秒`。 */
    fun describe(index: Int): String {
        val zone = if (isHighZone(index)) "高音区" else "低音区"
        val seconds = String.format("%.2f", durationMs(index) / 1000.0)
        return "$zone · 上行 ${ascentCount(index)} 声 · 约 $seconds 秒"
    }

    /** 第 [index] 项的完整说明（试听占位按钮/检查页用）。 */
    fun auditionLabel(index: Int): String = "第 $index 项 · ${describe(index)}"

    /** 越界索引按 1..10 夹取（第 11 项起提示音与第 6–10 项重复，界面按序号展示）。 */
    private fun normalizedIndex(index: Int): Int = when {
        index < 1 -> 1
        index > 2 * zoneSpan -> 2 * zoneSpan
        else -> index
    }
}

/** 一个调试测试项的展开字段（页面/测试共用的纯函数）。 */
object DebugEditor {
    // ------------------------------------------------------------- 字段语义

    /** 某引脚允许的驱动类型：主控板只有舵机；P64/P66 额外支持摩擦轮。 */
    fun driveChoices(pin: String): List<DebugDriveType> = when {
        pin in MAIN_SERVO_PINS -> listOf(DebugDriveType.Servo)
        pin == "P64" || pin == "P66" -> listOf(
            DebugDriveType.Motor,
            DebugDriveType.Servo,
            DebugDriveType.Friction,
        )
        else -> listOf(DebugDriveType.Motor, DebugDriveType.Servo)
    }

    /** 驱动类型 → 界面文案。 */
    fun driveLabel(drive: DebugDriveType): String = when (drive) {
        DebugDriveType.Motor -> "电机"
        DebugDriveType.Servo -> "舵机"
        DebugDriveType.Friction -> "摩擦轮"
    }

    /**
     * 数值字段标签（对齐 Flutter `_DebugTestsPage`）：
     * 电机「速度（带符号）」、舵机「角度（带符号）」、摩擦轮「最大转速」。
     */
    fun valueLabel(drive: DebugDriveType?): String = when (drive) {
        DebugDriveType.Servo -> "角度（带符号）"
        DebugDriveType.Friction -> "最大转速"
        else -> "速度（带符号）"
    }

    /** 数值单位后缀；摩擦轮直接是目标占空比。 */
    fun valueSuffix(drive: DebugDriveType?): String? =
        if (drive == DebugDriveType.Friction) "duty" else null

    /** 数值是否允许负号（摩擦轮只接受正的目标转速）。 */
    fun valueSigned(drive: DebugDriveType?): Boolean = drive != DebugDriveType.Friction

    /** 是否需要「测试时长」字段（摩擦轮项由固件斜坡计时，没有时长概念）。 */
    fun usesDuration(drive: DebugDriveType?): Boolean = drive != DebugDriveType.Friction

    /** 数值取值范围说明（与 core-validation 的调试规则一致）。 */
    fun valueRangeHint(drive: DebugDriveType?): String? = when (drive) {
        DebugDriveType.Motor -> "−10000–10000"
        DebugDriveType.Servo -> "−90–90°"
        DebugDriveType.Friction -> "${Friction.MIN_MAX_DUTY}–${Friction.MAX_MAX_DUTY}；" +
            "低于 ${Friction.LOW_DUTY_WARNING} 通常带不动摩擦轮"
        null -> null
    }

    /** 测试时长范围说明（1000–30000ms）。 */
    fun durationRangeHint(): String = "1000–30000 ms"

    /** 启用中的测试项数量。 */
    fun enabledCount(config: DebugConfig): Int = config.tests.count { it.enabled }

    /** 启用中的测试项（固件实际执行的顺序）。 */
    fun enabledTests(config: DebugConfig): List<DebugTestItem> = config.tests.filter { it.enabled }

    /** 缺失的固定引脚（正常从核心模型读入时为空，用于检查页摘要）。 */
    fun missingPins(config: DebugConfig): List<String> {
        val present = config.tests.map { it.pin }.toSet()
        return DEBUG_PINS.filter { it !in present }
    }

    /** 单个启用项的摘要（对齐 Flutter `_debugDriveSummary`）。 */
    fun itemSummary(item: DebugTestItem): String = when (item.driveType) {
        DebugDriveType.Motor -> "电机 ${item.value ?: "未填写"}"
        DebugDriveType.Servo -> "舵机 ${item.value ?: "未填写"}°"
        DebugDriveType.Friction -> "摩擦轮目标转速 ${item.value ?: "未填写"}"
        null -> "未选择驱动"
    }

    /** 启用序列摘要：`1. P60 · 电机 5000`。 */
    fun enabledSummaries(config: DebugConfig): List<String> =
        enabledTests(config).mapIndexed { index, item ->
            "${index + 1}. ${item.pin} · ${itemSummary(item)}"
        }

    /** 调试序列说明（检查页/页面提示共用的固定文案）。 */
    fun loopDescription(): String =
        "固件按此顺序逐项执行；每项开始前先播步序提示音，跑完最后一项自动回到第 1 项循环执行，没有结束旋律。"

    /**
     * 摩擦轮渐变说明：固件先把摩擦轮斜坡升到目标转速、停留观察、再回落到 0，
     * 不需要用户配置「测试时长」。
     */
    fun frictionRampDescription(): String =
        "摩擦轮项直接填目标转速（duty）。固件先激活摩擦轮，再用斜坡逐周期逼近目标，" +
            "停留观察后回落到 0 停机；斜坡时长由固件常量控制，因此本项不需要测试时长。" +
            "目标转速低于 ${Friction.LOW_DUTY_WARNING} 时检查页会提醒可能带不动。"

    // ------------------------------------------------------------- 编辑函数

    /** 启用/停用某一项（顺序不变）。 */
    fun withEnabled(config: DebugConfig, index: Int, enabled: Boolean): DebugConfig =
        replace(config, index) { it.copy(enabled = enabled) }

    /** 驱动类型（保留已填数值；非法组合由检查页点名）。 */
    fun withDriveType(config: DebugConfig, index: Int, drive: DebugDriveType?): DebugConfig =
        replace(config, index) { it.copy(driveType = drive) }

    /** 测试值（电机速度/舵机角度/摩擦轮目标转速）。 */
    fun withValue(config: DebugConfig, index: Int, value: Int?): DebugConfig =
        replace(config, index) { it.copy(value = value) }

    /** 测试时长（仅电机/舵机项有效）。 */
    fun withDurationMs(config: DebugConfig, index: Int, durationMs: Int): DebugConfig =
        replace(config, index) { it.copy(durationMs = durationMs) }

    /** 复制测试项到源项正下方（保留启用状态与全部参数，并生成新 id）。 */
    fun duplicate(config: DebugConfig, index: Int): DebugConfig {
        val source = config.tests.getOrNull(index) ?: return config
        val tests = config.tests.toMutableList()
        tests.add(index + 1, source.duplicate())
        return config.copy(tests = tests)
    }

    /** 上移一位；越界或已到顶时原样返回。 */
    fun moveUp(config: DebugConfig, index: Int): DebugConfig =
        move(config, index, index - 1)

    /** 下移一位；越界或已到底时原样返回。 */
    fun moveDown(config: DebugConfig, index: Int): DebugConfig =
        move(config, index, index + 1)

    /** 顺序调整；下标非法或原地不动时原样返回。 */
    fun move(config: DebugConfig, from: Int, to: Int): DebugConfig {
        if (from !in config.tests.indices || to !in config.tests.indices || from == to) return config
        val tests = config.tests.toMutableList()
        tests.add(to, tests.removeAt(from))
        return config.copy(tests = tests)
    }

    /**
     * 从核心模型读入时每个固定引脚各有一项；这里把缺失引脚按 [DEBUG_PINS] 顺序补到末尾，
     * 用于兼容外部导入/手工构造的配置（不改变已有项的顺序）。
     */
    fun withMissingPinsAppended(config: DebugConfig): DebugConfig {
        val missing = missingPins(config)
        if (missing.isEmpty()) return config
        return config.copy(tests = config.tests + missing.map(DebugTestItem::defaultsFor))
    }

    /** 检测配置里是否重复出现同一引脚（复制/导入可能产生重复项）。 */
    fun duplicatedPins(config: DebugConfig): List<String> {
        val seen = mutableSetOf<String>()
        val duplicates = mutableSetOf<String>()
        for (item in config.tests) {
            if (!seen.add(item.pin)) duplicates.add(item.pin)
        }
        return duplicates.toList()
    }

    // ------------------------------------------------------------- 内部

    private fun replace(
        config: DebugConfig,
        index: Int,
        transform: (DebugTestItem) -> DebugTestItem,
    ): DebugConfig {
        if (index !in config.tests.indices) return config
        val tests = config.tests.toMutableList()
        tests[index] = transform(tests[index])
        return config.copy(tests = tests)
    }
}
