package asia.pieblock.core.codegen

import asia.pieblock.core.expression.ExpressionCompiler
import asia.pieblock.core.expression.ExpressionEmitter
import asia.pieblock.core.expression.ExpressionParser
import asia.pieblock.core.expression.ExpressionRuntime
import asia.pieblock.core.expression.ExpressionType
import asia.pieblock.core.expression.expressionInputAliases
import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ActionTable
import asia.pieblock.core.model.AXIS_REMOTE_INPUTS
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.EXPANSION_PINS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerPinCapabilities
import asia.pieblock.core.model.FeedMode
import asia.pieblock.core.model.Friction
import asia.pieblock.core.model.FrictionMode
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.core.model.MAIN_SERVO_PINS
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.PwmGroupConfig
import asia.pieblock.core.model.RobotConfig
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.core.model.ArrowBehavior

/**
 * 生成结果：源码 + 表达式行在源码中的行号→字段路径映射（对齐 Dart `GeneratedProgram`）。
 *
 * 映射用于桌面端表达式编译门禁把编译器错误回填到具体配置行；没有表达式时
 * 映射为空，旧配置的源码文本保持逐字节不变。
 */
data class GeneratedProgram(
    /** 生成的 C 源码（UTF-8 文本，含末尾换行；与 Dart `CodeGenerator.generate` 逐字节一致）。 */
    val source: String,
    /** 表达式所在行号（1 起）→ 该表达式的字段路径。 */
    val expressionLineFields: Map<Int, String>,
) {
    /** [source] 的别名；便于按 ARCHITECTURE 约定以 `result.code` 读取。 */
    val code: String get() = source

    /** [expressionLineFields] 的别名；便于按 ARCHITECTURE 约定以 `result.lineMap` 读取。 */
    val lineMap: Map<Int, String> get() = expressionLineFields
}

/** 兼容 `ARCHITECTURE.md` 里的命名 `GenerateResult(code, lineMap)`。 */
typealias GenerateResult = GeneratedProgram

/** 生成器在配置尚未通过校验时抛出的异常；文案与 Dart `StateError` 完全一致。 */
class CodegenException(message: String) : IllegalStateException(message)

/**
 * C 代码生成器（对齐 Dart `packages/pieblock_core/lib/src/code_generator.dart`）。
 *
 * [generate] 按工程类型生成 main.c 全文；[generateProgram] 额外扫描
 * 表达式行标记（形如 `@expr:路径` 的行内注释）生成行号映射。
 *
 * 生成前会先用 [CodegenPreflight] 做最小阻断校验：行为与 Dart
 * `ProjectValidator.validate` 的 error 严重度一致（第一条 error 决定异常文案）；
 * 完整校验器由 `core-validation` 提供，本模块只复刻会阻断生成的关键规则。
 */
object CodeGenerator {
    private val EXPRESSION_MARKER = Regex("/\\*@expr:([^*]+)\\*/")

    /** 生成 main.c 全文（对齐 `ARCHITECTURE.md` 的 `generate(document)` 契约）。 */
    @JvmStatic
    fun generate(document: ProjectDocument): String = generate(document.config)

    /** 生成 main.c 全文；配置未通过阻断校验时抛出 [CodegenException]。 */
    @JvmStatic
    fun generate(config: ProjectConfig): String {
        val error = CodegenPreflight.firstError(config)
        if (error != null) throw CodegenException("配置尚未完成，不能生成代码：$error")
        return when (config) {
            is InfantryConfig -> infantry(config)
            is EngineerConfig -> EngineerCodegen.generate(config)
            is DebugConfig -> DebugCodegen.generate(config)
            is MusicConfig -> MusicCodegen.generate(config)
        }
    }

    /** 生成源码与行号映射（对齐 `ARCHITECTURE.md` 的 `generateProgram(document)`）。 */
    @JvmStatic
    fun generateProgram(document: ProjectDocument): GeneratedProgram = generateProgram(document.config)

    /** 生成源码并收集表达式行号映射（扫描形如 `@expr:路径` 的行内注释标记）。 */
    @JvmStatic
    fun generateProgram(config: ProjectConfig): GeneratedProgram {
        val source = generate(config)
        val lineFields = LinkedHashMap<Int, String>()
        // Dart `source.split('\n')` 再按 1 起行号记录；末尾换行会多出一个空行，不影响匹配。
        val lines = source.split("\n")
        for (index in lines.indices) {
            val match = EXPRESSION_MARKER.find(lines[index]) ?: continue
            lineFields[index + 1] = match.groupValues[1]
        }
        return GeneratedProgram(source, lineFields)
    }

    // ------------------------------------------------------------------ 通用小工具

    /** 方向：正向为 1、反向为 0。 */
    internal fun dir(value: Direction?): Int = if (value == Direction.Forward) 1 else 0

    internal fun isFrictionMode(mode: ControlMode?): Boolean = when (mode) {
        ControlMode.FrictionToggle,
        ControlMode.FrictionStep,
        ControlMode.FrictionContinuous,
        ControlMode.FrictionAxis,
        -> true

        else -> false
    }

    internal fun frequency(value: PwmFrequency?): Int = if (value == PwmFrequency.Hz50) 50 else 10000

    /** 舵机角度 → duty：中位 750 对应 0°，±90° 对应 ±500，截到电气安全范围 250~1250。 */
    internal fun servoDuty(degrees: Int?): Int =
        dartRound(750 + (degrees ?: 0) * 1000.0 / 180.0).coerceIn(250, 1250)

    /** 十路 IO 状态回传里的舵机值：duty 折算回角度（中位 750 → 0°，±500 → ±90°）。 */
    internal fun statusAngle(duty: String): String =
        "(int)(((int32_t)($duty) - 750L) * 180L / 1000L)"

    /** 角度对应的 duty 跨度，与 [servoDuty] 同一换算（±90° = ±500 duty）。 */
    internal fun dutySpan(degrees: Int): Int = dartRound(degrees * 1000.0 / 180.0)

    /** 舵机引脚的运行钳位界。 */
    internal data class ServoBounds(val low: Int, val high: Int)

    /**
     * 舵机引脚的运行钳位界：限位相对中位换算成 duty，再截到电气安全范围；
     * 未填的一侧维持满电气行程。
     */
    internal fun servoBounds(pwm: PwmGroupConfig, pin: String): ServoBounds {
        val home = servoDuty(pwm.servoMids[pin])
        val min = pwm.servoMinLimits[pin]
        val max = pwm.servoMaxLimits[pin]
        return ServoBounds(
            low = if (min == null) 250 else (home + dutySpan(min)).coerceIn(250, 1250),
            high = if (max == null) 1250 else (home + dutySpan(max)).coerceIn(250, 1250),
        )
    }

    /** 遥控器按键 → 固件按键偏移量常量名。 */
    internal fun key(key: String): String = when (key) {
        "E" -> "KEY_OFFSET_1"
        "LC" -> "KEY_OFFSET_Rocker11"
        "RC" -> "KEY_OFFSET_Rocker21"
        "↑" -> "KEY_OFFSET_UP"
        "↓" -> "KEY_OFFSET_DOWN"
        "←" -> "KEY_OFFSET_LEFT"
        "→" -> "KEY_OFFSET_RIGHT"
        else -> "KEY_OFFSET_$key"
    }

    /** 引脚（可能是「P60 P61」形式的底盘引脚对）→ 扩展板输出槽位；不是扩展脚返回 -1。 */
    internal fun slot(pin: String?): Int = EXPANSION_PINS.indexOf(InfantryPinPlanner.normalizePin(pin))

    internal fun variableCName(name: String): String = "pbv_${name.trim()}"

    /**
     * 变量名统一去首尾空格后再当键用：校验器已拒绝带空格的名字，
     * 这里兜底保证旧项目/手工编辑的 JSON 不会拼出非法 C 标识符或重复声明。
     */
    internal fun variableKey(action: ActionMapping): String = (action.variableName ?: "").trim()

    /** 遥控器输入（轴线名或按键名）→ C 读取表达式。 */
    internal fun readOfKey(key: String): String {
        val isAxis = key.endsWith("X") || key.endsWith("Y")
        return if (isAxis) {
            "valueOfRoker[${if (key.startsWith("L")) 0 else 1}][" +
                "${if (key.endsWith("X")) 0 else 1}]"
        } else {
            "RcKeyValueRead(${key(key)})"
        }
    }

    /** 表达式输入名（`LX`/`UP`…）→ C 读取表达式。 */
    internal fun expressionInputCode(name: String): String {
        if (name in AXIS_REMOTE_INPUTS) return readOfKey(name)
        val key = expressionInputAliases[name] ?: name
        return "RcKeyValueRead(${key(key)})"
    }

    internal const val UART1_TX_QUERY: String = """static void Uart1TxQuery(uint8_t dat)
{
    uint8_t uart1InterruptEnabled = ES;

    ES = 0;
    TI = 0;
    SBUF = dat;
    while (!TI) ;
    TI = 0;
    ES = uart1InterruptEnabled;
}
"""

    internal fun runtimeSafety(buzzerEnabled: Boolean, blockingDelay: Boolean = false): String =
        """static uint8_t remoteControlInitWithTimeout(void)
{
    uint8_t retry;
    for (retry = 0; retry < 20; retry++) {
        if (NRF24L01_Init()) { Ms_Delay(200); return 1; }
        Ms_Delay(10);
    }
    return 0;
}
${if (blockingDelay) """/* 阻塞动作（单发）期间继续收包与链路计时：最多 10 ms 一段，
   避免 RX FIFO 溢出，也让断链超时不被整段动作拖后。 */
static void BlockingDelayWithRadio(uint16_t ms)
{
    uint16_t step;
    while (ms > 0) {
        step = (ms > 10) ? 10 : ms;
        Ms_Delay(step);
        ms -= step;
        nrf_handler();
    }
}
""" else ""}
${UART1_TX_QUERY}
#define LED_PORT GPIO_P3
#define LED1_PIN GPIO_Pin_5
#define LED2_PIN GPIO_Pin_6
#define LED3_PIN GPIO_Pin_7
${if (buzzerEnabled) "#define BUZZER_CH PWMA_CH4N_P33" else ""}
static void LedShow(uint8_t show)
{
    GPIO_Write_Bit(LED_PORT, LED1_PIN, (show & 0x01) ? 0 : 1);
    GPIO_Write_Bit(LED_PORT, LED2_PIN, (show & 0x02) ? 0 : 1);
    GPIO_Write_Bit(LED_PORT, LED3_PIN, (show & 0x04) ? 0 : 1);
}
static void StepBegin(uint8_t step) { LedShow(step & 0x07); }
${if (buzzerEnabled) """static void Beep(uint16_t freq, uint16_t ms)
{
    PWM_SET_Frequency(BUZZER_CH, freq, 5000);
    Ms_Delay(ms);
    PWM_SET_Frequency(BUZZER_CH, freq, 0);
}
static void StepDone(uint8_t step) { Beep(500 + (uint16_t)(step % 8) * 60, 60); }
""" else "static void StepDone(uint8_t step) { (void)step; }"}
"""

    /** 文件头：标题注释 + include + 断链保护版本门禁 + 全局量 + 通信帧。 */
    internal fun header(
        c: RobotConfig,
        title: String,
        buzzerDisabled: Boolean,
        blockingDelay: Boolean = false,
    ): String {
        val chassisEnabled = !(c is EngineerConfig && !c.chassis.enabled)
        val chassisConstants = if (chassisEnabled) {
            """uint16_t maxSpeed = ${c.chassis.normalSpeed!!};
uint16_t ultraSpeed = ${c.chassis.sprintSpeed ?: c.chassis.normalSpeed!!};
"""
        } else {
            ""
        }
        return """// $title（由 PIE-Block Flutter 配置器自动生成）
#include "main.h"
#include <stdlib.h>

#if !defined(PIEBLOCK_RADIO_API) || (PIEBLOCK_RADIO_API < 2)
#error "板级运行时过旧：缺少车体断链保护（PIEBLOCK_RADIO_API >= 2）。请更新 PIE-Block 内置运行时，或把 PIEBLOCK_RUNTIME_ROOT 指向当前仓库运行时后重编。"
#endif

uint8_t Channal = ${c.remote.channel!!};
${chassisConstants}uint16_t deadBandOfLeft = ${c.remote.deadzone!!};
uint16_t deadBandOfRight = ${c.remote.deadzone!!};

#define COMM_HEADER_1 0xAB
#define COMM_HEADER_2 0xBC
#define COMM_END_1 0xCD
#define COMM_END_2 0xDE
#define Init_Order 0xAA
#define Duty_Change_Order 0xBB
#define Freq_Change_Order 0xCC
#define Dir_Change_Order 0xDD
#define EXPANSION_FRAME_GAP_MS 5

uint8_t valueOfKey[3][4];
int valueOfRoker[2][2];
int dutyOfMotor[8];
uint8_t control_frame_pack[21];

${runtimeSafety(!buzzerDisabled, blockingDelay = blockingDelay)}

void ExpansionBoradControl(uint8_t command,
    uint16_t p60, uint16_t p62, uint16_t p64, uint16_t p66,
    uint16_t p74, uint16_t p75, uint16_t p76, uint16_t p77)
{
    uint8_t i;
    control_frame_pack[0] = COMM_HEADER_1;
    control_frame_pack[1] = COMM_HEADER_2;
    control_frame_pack[2] = command;
    /* 逐字展开落帧，与《RM电控指南》的参考实现一致：SDCC 对
       "values[] 数组 + 3+i*2 变址" 的写法会取错字节（低字节位置被写成高字节，
       即 10000 发成 0x2727、500 发成 0x0101），这里直接从形参取高/低字节。 */
    control_frame_pack[3] = (uint8_t)((p60 >> 8) & 0xFF);
    control_frame_pack[4] = (uint8_t)(p60 & 0xFF);
    control_frame_pack[5] = (uint8_t)((p62 >> 8) & 0xFF);
    control_frame_pack[6] = (uint8_t)(p62 & 0xFF);
    control_frame_pack[7] = (uint8_t)((p64 >> 8) & 0xFF);
    control_frame_pack[8] = (uint8_t)(p64 & 0xFF);
    control_frame_pack[9] = (uint8_t)((p66 >> 8) & 0xFF);
    control_frame_pack[10] = (uint8_t)(p66 & 0xFF);
    control_frame_pack[11] = (uint8_t)((p74 >> 8) & 0xFF);
    control_frame_pack[12] = (uint8_t)(p74 & 0xFF);
    control_frame_pack[13] = (uint8_t)((p75 >> 8) & 0xFF);
    control_frame_pack[14] = (uint8_t)(p75 & 0xFF);
    control_frame_pack[15] = (uint8_t)((p76 >> 8) & 0xFF);
    control_frame_pack[16] = (uint8_t)(p76 & 0xFF);
    control_frame_pack[17] = (uint8_t)((p77 >> 8) & 0xFF);
    control_frame_pack[18] = (uint8_t)(p77 & 0xFF);
    control_frame_pack[19] = COMM_END_1;
    control_frame_pack[20] = COMM_END_2;
    for (i = 0; i < 21; i++) {
        Uart1TxQuery(control_frame_pack[i]);
    }
}

void ReadControllerInputs(void)
{
    valueOfRoker[0][0] = RcRockerValueRead(ROCKER_LEFT_HORIZONTAL);
    valueOfRoker[0][1] = RcRockerValueRead(ROCKER_LEFT_VERTICAL);
    valueOfRoker[1][0] = RcRockerValueRead(ROCKER_RIGHT_HORIZONTAL);
    valueOfRoker[1][1] = RcRockerValueRead(ROCKER_RIGHT_VERTICAL);
    if (abs(valueOfRoker[0][0]) <= deadBandOfLeft) valueOfRoker[0][0] = 0;
    if (abs(valueOfRoker[0][1]) <= deadBandOfLeft) valueOfRoker[0][1] = 0;
    if (abs(valueOfRoker[1][0]) <= deadBandOfRight) valueOfRoker[1][0] = 0;
    if (abs(valueOfRoker[1][1]) <= deadBandOfRight) valueOfRoker[1][1] = 0;
}
"""
    }

    /** 四轮底盘解算。 */
    internal fun chassis(c: ChassisConfig): String {
        val sprint = if (c.sprintEnabled) {
            """    if (RcKeyValueRead(KEY_OFFSET_Rocker11)) speed = ultraSpeed;
"""
        } else {
            ""
        }
        // 灵敏度只缩放转向量：100% 不生成额外语句，保持旧档生成的代码不变。
        val turnScale = if (c.turnSensitivity == 100) {
            ""
        } else {
            "    turnSpeed = (int)(((int32_t)turnSpeed * ${c.turnSensitivity}L) / 100L);\n"
        }
        val turnReverse = if (c.turnReversed) "    turnSpeed = -turnSpeed;\n" else ""
        return """void CalculateChassis(void)
{
    int speed = maxSpeed;
    int baseSpeed;
    int turnSpeed;$sprint
    baseSpeed = (int)(((int32_t)-valueOfRoker[0][1] * (int32_t)speed) / 2047L);
    turnSpeed = (int)(((int32_t)-valueOfRoker[0][0] * (int32_t)speed) / 2047L);
$turnScale$turnReverse    dutyOfMotor[${slot(c.leftFront.pin)}] = ${if (dir(c.leftFront.direction) == 1) "" else "-"}baseSpeed ${if (dir(c.leftFront.direction) == 1) "-" else "+"} turnSpeed;
    dutyOfMotor[${slot(c.leftRear.pin)}] = ${if (dir(c.leftRear.direction) == 1) "" else "-"}baseSpeed ${if (dir(c.leftRear.direction) == 1) "-" else "+"} turnSpeed;
    dutyOfMotor[${slot(c.rightFront.pin)}] = ${if (dir(c.rightFront.direction) == 1) "-" else ""}baseSpeed ${if (dir(c.rightFront.direction) == 1) "-" else "+"} turnSpeed;
    dutyOfMotor[${slot(c.rightRear.pin)}] = ${if (dir(c.rightRear.direction) == 1) "-" else ""}baseSpeed ${if (dir(c.rightRear.direction) == 1) "-" else "+"} turnSpeed;
}
"""
    }

    /** 拓展板 PWM 初始化：先发 Init 帧（两组频率），再按「有角色且被使用」初始化主控舵机脚。 */
    internal fun pwmInit(pwm: PwmGroupConfig, usedPins: Set<String>): String {
        val lines = ArrayList<String>()
        lines.add(
            "    ExpansionBoradControl(Init_Order, " +
                List(4) { frequency(pwm.pwma!!) }.joinToString(", ") +
                ", " +
                List(4) { frequency(pwm.pwmb!!) }.joinToString(", ") +
                ");",
        )
        for (pin in MAIN_SERVO_PINS) {
            // 主控板 MP03/MP74 是固定 50Hz 舵机口。舵机角色沿用「被动作使用才
            // 初始化」；摩擦轮角色由共享油门驱动，无论是否被动作引用都要初始化。
            val role = pwm.roleOf(pin)
            val servo = role == PinRole.Servo && usedPins.contains(pin)
            val friction = role == PinRole.Friction
            if (!servo && !friction) continue
            lines.add(
                "    PWM_Init(PWMB_CH${if (pin == "MP74") "1_P74" else "4_P03"}, 50, " +
                    "${if (servo) servoDuty(pwm.servoMids[pin]) else 0});",
            )
        }
        return lines.joinToString("\n")
    }

    /**
     * 生成工程「按键动作表」状态机。
     *
     * 每张表一个档位计数：下一档键上升沿前进一档，越界重复开启时到最后一档
     * 后回到第一档，关闭时停在最后一档；上一档键同理。切换后把该档整列值
     * 写入输出并保持，蜂鸣器可用时按档位音高提示。表只在所属模式内响应
     * （`UpdateActionTables` 按 `currentMode` 分发），切模式时计数清零。
     */
    internal fun actionTableCode(c: EngineerConfig): String {
        data class TableEntry(val mode: Int, val table: ActionTable)

        val tables = ArrayList<TableEntry>()
        for (mi in 0 until c.modeCount!!) {
            for (table in c.modes[mi].actionTables) {
                tables.add(TableEntry(mi, table))
            }
        }
        if (tables.isEmpty()) return ""
        val buzzer = !c.pwm.buzzerDisabled
        val buffer = StringBuilder(
            "/* 按键动作表：按一次前进一档，越界重复开启时循环，关闭时在两端停住 */\n",
        )
        if (buzzer) {
            buffer.append(
                "#define ACTION_TABLE_TONE_MS 80\n" +
                    "static const uint16_t actionTableTones[8] = " +
                    "{880, 1047, 1319, 1568, 1975, 2349, 2637, 2794};\n",
            )
        }
        buffer.append(
            "static uint8_t tableStep[${tables.size}] = " +
                "{${List(tables.size) { "0" }.joinToString(", ")}};\n" +
                "static uint8_t tableNextLast[${tables.size}] = " +
                "{${List(tables.size) { "0" }.joinToString(", ")}};\n" +
                "static uint8_t tablePrevLast[${tables.size}] = " +
                "{${List(tables.size) { "0" }.joinToString(", ")}};\n",
        )
        if (buzzer) {
            buffer.append(
                "\nstatic void TableTone(uint8_t step)\n" +
                    "{\n" +
                    "    if (step >= 1 && step <= 8) " +
                    "Beep(actionTableTones[step - 1], ACTION_TABLE_TONE_MS);\n" +
                    "}\n",
            )
        }
        for (k in tables.indices) {
            val table = tables[k].table
            val steps = table.steps!!
            buffer.append("\nstatic void ApplyTable$k(uint8_t step)\n{\n")
            buffer.append("    switch (step) {\n")
            for (step in 1..steps) {
                buffer.append("        case $step:\n")
                for (row in table.rows) {
                    val pin = row.pin!!
                    val value = row.values[step - 1]!!
                    if (c.pwm.roleOf(pin) == PinRole.Servo) {
                        val bounds = servoBounds(c.pwm, pin)
                        val duty = servoDuty((c.pwm.servoMids[pin] ?: 0) + value)
                            .coerceIn(bounds.low, bounds.high)
                        val slot = EXPANSION_PINS.indexOf(pin)
                        if (slot >= 0) {
                            buffer.append("            dutyOfMotor[$slot] = $duty;\n")
                        } else {
                            buffer.append(
                                "            mainServoDuty[${if (pin == "MP74") 1 else 0}] = $duty;\n",
                            )
                        }
                    } else {
                        buffer.append(
                            "            dutyOfMotor[${EXPANSION_PINS.indexOf(pin)}] = $value;\n",
                        )
                    }
                }
                buffer.append("            break;\n")
            }
            buffer.append("    }\n}\n")
        }
        for (k in tables.indices) {
            val table = tables[k].table
            val steps = table.steps!!
            val nextKey = key(table.key!!)
            val tone = if (buzzer) "        TableTone(tableStep[$k]);\n" else ""
            val nextStep = if (table.wrap) {
                "(tableStep[$k] >= $steps ? 1 : tableStep[$k] + 1)"
            } else {
                "(tableStep[$k] < $steps ? tableStep[$k] + 1 : $steps)"
            }
            buffer.append("\nstatic void UpdateTable$k(void)\n{\n")
            buffer.append(
                "    if (RcKeyValueRead($nextKey) && !tableNextLast[$k]) {\n" +
                    "        tableStep[$k] = (uint8_t)$nextStep;\n" +
                    "        ApplyTable$k(tableStep[$k]);\n" +
                    "$tone" +
                    "    }\n" +
                    "    tableNextLast[$k] = RcKeyValueRead($nextKey);\n",
            )
            if (table.previousKey != null) {
                val prevKey = key(table.previousKey!!)
                val prevStep = if (table.wrap) {
                    "(tableStep[$k] <= 1 ? $steps : tableStep[$k] - 1)"
                } else {
                    "(tableStep[$k] <= 1 ? (tableStep[$k] == 0 ? $steps : 1) : " +
                        "tableStep[$k] - 1)"
                }
                buffer.append(
                    "    if (RcKeyValueRead($prevKey) && !tablePrevLast[$k]) {\n" +
                        "        tableStep[$k] = (uint8_t)$prevStep;\n" +
                        "        ApplyTable$k(tableStep[$k]);\n" +
                        "$tone" +
                        "    }\n" +
                        "    tablePrevLast[$k] = RcKeyValueRead($prevKey);\n",
                )
            }
            buffer.append("}\n")
        }
        buffer.append(
            "\nstatic void UpdateActionTables(void)\n{\n" +
                "    switch (currentMode) {\n",
        )
        val modesWithTables = LinkedHashMap<Int, MutableList<Int>>()
        for (k in tables.indices) {
            modesWithTables.getOrPut(tables[k].mode) { ArrayList() }.add(k)
        }
        for (entry in modesWithTables.entries) {
            buffer.append("    case ${entry.key + 1}:\n")
            for (k in entry.value) {
                buffer.append("        UpdateTable$k();\n")
            }
            buffer.append("        break;\n")
        }
        buffer.append("    }\n}\n")
        buffer.append("\nstatic void ResetActionTables(void)\n{\n")
        for (k in tables.indices) {
            buffer.append("    tableStep[$k] = 0;\n")
        }
        buffer.append("}\n")
        return buffer.toString()
    }

    // ------------------------------------------------------------------ 步兵

    /** 云台执行器在生成期的一个定位（yaw/pitch 轴 + 轴内序号）。 */
    private data class ActuatorRef(val yaw: Boolean, val index: Int)

    /** 一个舵机 duty 变量（名字 + 归中值）。 */
    private data class DutyVariable(val name: String, val home: Int)

    private fun infantry(c: InfantryConfig): String {
        val frictionEnabled = c.frictionMode == FrictionMode.BrushlessEsc
        val feederSlot = slot(c.feederPin)
        // 云台按「先 Yaw 后 Pitch、轴内按配置顺序」生成。
        // 每轴首个执行器沿用 yawDuty / pitchDuty，其余执行器依次为 yawDuty2、pitchDuty2……
        fun dutyName(yaw: Boolean, index: Int): String =
            "${if (yaw) "yaw" else "pitch"}Duty${if (index == 0) "" else index + 1}"
        val servoActuators = ArrayList<ActuatorRef>()
        for (yaw in listOf(true, false)) {
            for (index in c.actuators(yaw).indices) {
                if (c.actuators(yaw)[index].drive == DriveType.Servo) {
                    servoActuators.add(ActuatorRef(yaw, index))
                }
            }
        }
        fun actuatorOf(ref: ActuatorRef) = c.actuators(ref.yaw)[ref.index]
        val servoSlots = HashSet<Int>()
        for (item in servoActuators) {
            val s = slot(actuatorOf(item).pin)
            if (s >= 0) servoSlots.add(s)
        }
        val dutyVariables = ArrayList<DutyVariable>()
        for (yaw in listOf(true, false)) {
            if (c.actuators(yaw).isNotEmpty()) {
                dutyVariables.add(DutyVariable(dutyName(yaw, 0), servoDuty(actuatorOf(ActuatorRef(yaw, 0)).midOffset)))
                for (item in servoActuators) {
                    if (item.yaw == yaw && item.index > 0) {
                        dutyVariables.add(
                            DutyVariable(dutyName(item.yaw, item.index), servoDuty(actuatorOf(item).midOffset)),
                        )
                    }
                }
            }
        }

        // 同轴舵机限位按交集生效：任一执行器到限位即全轴视为到限位。
        // 未填限位的一侧按该执行器自己的满电气行程参与交集。
        fun axisLimits(yaw: Boolean): ServoBounds {
            var min = -180
            var max = 180
            for (actuator in c.actuators(yaw)) {
                if (actuator.drive != DriveType.Servo) continue
                val mid = actuator.midOffset ?: 0
                val lo = actuator.minLimit ?: -(90 + mid)
                val hi = actuator.maxLimit ?: (90 - mid)
                if (lo > min) min = lo
                if (hi < max) max = hi
            }
            return ServoBounds(min, max)
        }

        fun actuatorUpdate(yaw: Boolean, index: Int): String {
            val actuator = actuatorOf(ActuatorRef(yaw, index))
            val rocker = if (yaw) "valueOfRoker[1][0]" else "valueOfRoker[1][1]"
            // 灵敏度按轴生效：100% 时沿用原来的系数，旧档生成结果逐字节不变。
            val sensitivity = if (yaw) c.yawSensitivity else c.pitchSensitivity
            if (actuator.drive == DriveType.Servo) {
                val variable = dutyName(yaw, index)
                val home = servoDuty(actuator.midOffset)
                val limits = axisLimits(yaw)
                // 限位相对各自归中位置换算成 duty 并截到电气安全范围；
                // 未配置时限位即 ±90°，等价于过去的满电气行程 250~1250。
                val low = (home + dutySpan(limits.low)).coerceIn(250, 1250)
                val high = (home + dutySpan(limits.high)).coerceIn(250, 1250)
                val sign = if (actuator.direction == Direction.Forward) "" else "-"
                // 满杆每主循环的角度 = 2° × 灵敏度；整数百分比换算后最多两位小数。
                val span = if (sensitivity == 100) {
                    "2.0f"
                } else {
                    "${dartToStringAsFixed(2.0 * sensitivity / 100, 2)}f"
                }
                return """    $variable += (int)((float)$sign$rocker * $span / 2047.0f * 5.555556f);
    if ($variable < $low) $variable = $low; if ($variable > $high) $variable = $high;"""
            }
            val sign = if (actuator.direction == Direction.Forward) "" else "-"
            val duty = if (sensitivity == 100) 10000 else 100 * sensitivity
            return "    dutyOfMotor[${slot(actuator.pin)}] = $sign(int)(((int32_t)$rocker * ${duty}L) / 2047L);"
        }

        val gimbalBlocks = ArrayList<String>()
        for (yaw in listOf(true, false)) {
            for (index in c.actuators(yaw).indices) {
                gimbalBlocks.add(actuatorUpdate(yaw, index))
            }
        }
        val dutyDeclarations = dutyVariables.joinToString("\n") { "uint16_t ${it.name} = ${it.home};" }
        val dutyResets = dutyVariables.joinToString(" ") { "${it.name} = ${it.home};" }

        fun dutyValue(index: Int): String {
            if (frictionEnabled) {
                if (index == slot("P64")) return "frictionDutyP64"
                if (index == slot("P66")) return "frictionDutyP66"
            }
            for (item in servoActuators) {
                if (slot(actuatorOf(item).pin) == index) {
                    return dutyName(item.yaw, item.index)
                }
            }
            return "abs(dutyOfMotor[$index])"
        }

        fun directionValue(index: Int): String {
            if (frictionEnabled && (index == slot("P64") || index == slot("P66"))) return "1"
            for (item in servoActuators) {
                if (slot(actuatorOf(item).pin) == index) return "1"
            }
            return "dutyOfMotor[$index]>=0"
        }

        val dutyArgs = (0 until 8).joinToString(",") { dutyValue(it) }
        val directionArgs = (0 until 8).joinToString(",") { directionValue(it) }
        val mainServoInit = ArrayList<String>()
        val mainServoUpdates = ArrayList<String>()
        for (item in servoActuators) {
            val actuator = actuatorOf(item)
            if (actuator.pin !in MAIN_SERVO_PINS) continue
            val channel = if (actuator.pin == "MP74") "1_P74" else "4_P03"
            val duty = dutyName(item.yaw, item.index)
            mainServoInit.add(
                "    PWM_Init(PWMB_CH$channel, 50, ${servoDuty(actuator.midOffset)});",
            )
            mainServoUpdates.add("        PWM_SET_Frequency(PWMB_CH$channel, 50, $duty);")
        }
        val frictionDefines = if (frictionEnabled) {
            """#define FRICTION_START_DUTY ${Friction.START_DUTY}
#define FRICTION_STEP_DUTY 1
#define FRICTION_LEVEL_MAX ${Friction.LEVEL_MAX}
#define FRICTION_MAX_DUTY_P64 ${c.frictionP64MaxDuty!!}
#define FRICTION_MAX_DUTY_P66 ${c.frictionP66MaxDuty!!}
#define FRICTION_LEVEL_STEP ${c.frictionLevelStep!!}
/* 主循环一圈约 FRICTION_LOOP_MS 毫秒（Ms_Delay(10) 加两次 5ms 帧间隔），
   电调激活按整圈数折算，实际保持时间不会短于 FRICTION_ACTIVATE_MS。 */
#define FRICTION_LOOP_MS 20
#define FRICTION_ACTIVATE_MS 1000
#define FRICTION_ACTIVATE_LOOPS ((FRICTION_ACTIVATE_MS + FRICTION_LOOP_MS - 1) / FRICTION_LOOP_MS)
"""
        } else {
            ""
        }
        val frictionGlobals = if (frictionEnabled) {
            """uint8_t frictionLevel = 0;
uint16_t frictionDutyP64 = 0;
uint16_t frictionDutyP66 = 0;
uint16_t frictionTargetDutyP64 = 0;
uint16_t frictionTargetDutyP66 = 0;
uint8_t frictionEnabled = 0;
uint8_t frictionActivateLoops = 0;
"""
        } else {
            ""
        }
        // 比例值是唯一控制量：油门 duty = 500 + 油门/100 * (该侧上限 - 500)。
        // P64/P66 各自用自己的上限做线性映射，补偿两侧机械差异带来的转速差。
        val frictionHelpers = if (frictionEnabled) {
            """static uint16_t FrictionDutyOfLevel(uint8_t level, uint16_t maxDuty) {
    return (uint16_t)(FRICTION_START_DUTY
        + ((uint16_t)level * (uint16_t)(maxDuty - FRICTION_START_DUTY)) / FRICTION_LEVEL_MAX);
}
"""
        } else {
            ""
        }
        fun frictionRamp(pin: String): String = listOf(
            "    if (frictionTargetDuty$pin >= FRICTION_START_DUTY && frictionDuty$pin < FRICTION_START_DUTY)",
            "        frictionDuty$pin = FRICTION_START_DUTY;",
            "    else if (frictionDuty$pin < frictionTargetDuty$pin)",
            "        frictionDuty$pin += FRICTION_STEP_DUTY;",
            "    else if (frictionDuty$pin > frictionTargetDuty$pin) {",
            "        if (frictionTargetDuty$pin == 0 && frictionDuty$pin <= FRICTION_START_DUTY)",
            "            frictionDuty$pin = 0;",
            "        else",
            "            frictionDuty$pin -= FRICTION_STEP_DUTY;",
            "    }",
        ).joinToString("\n")
        val frictionUpdate = if (frictionEnabled) {
            """    static uint8_t lastFriction = 0;
    static uint8_t lastFrictionUp = 0;
    static uint8_t lastFrictionDown = 0;
    uint8_t friction = RcKeyValueRead(${key(c.frictionKey!!)});
    uint8_t frictionUp = RcKeyValueRead(${key(c.frictionUpKey!!)});
    uint8_t frictionDown = RcKeyValueRead(${key(c.frictionDownKey!!)});
    if (friction && !lastFriction) {
        frictionEnabled = !frictionEnabled;
        frictionLevel = frictionEnabled ? FRICTION_LEVEL_MAX : 0;
        /* 关闭时立刻取消激活残留，马上走停机斜坡，不停在启动占空比上。 */
        if (!frictionEnabled) frictionActivateLoops = 0;
    }
    if (frictionEnabled && frictionUp && !lastFrictionUp && !frictionDown) {
        if (frictionLevel < FRICTION_LEVEL_MAX - FRICTION_LEVEL_STEP)
            frictionLevel += FRICTION_LEVEL_STEP;
        else frictionLevel = FRICTION_LEVEL_MAX;
    }
    if (frictionEnabled && frictionDown && !lastFrictionDown && !frictionUp) {
        if (frictionLevel > FRICTION_LEVEL_STEP)
            frictionLevel -= FRICTION_LEVEL_STEP;
        else frictionLevel = 0;
    }
    /* 目标占空比每周期由油门重新映射，避免按键跳档后残留旧目标。 */
    frictionTargetDutyP64 = frictionEnabled
        ? FrictionDutyOfLevel(frictionLevel, FRICTION_MAX_DUTY_P64) : 0;
    frictionTargetDutyP66 = frictionEnabled
        ? FrictionDutyOfLevel(frictionLevel, FRICTION_MAX_DUTY_P66) : 0;
    /* 电调激活：摩擦轮从静止（占空比 0）启动时，先保持 FRICTION_START_DUTY
       启动占空比 FRICTION_ACTIVATE_MS，让电调完成激活后再爬坡，
       与调试工程的摩擦轮测试同一套激活流程。 */
    if (frictionEnabled && frictionDutyP64 == 0
        && frictionTargetDutyP64 >= FRICTION_START_DUTY)
        frictionActivateLoops = FRICTION_ACTIVATE_LOOPS;
    if (frictionActivateLoops > 0) {
        frictionActivateLoops--;
        frictionDutyP64 = FRICTION_START_DUTY;
        frictionDutyP66 = FRICTION_START_DUTY;
    } else {
        /* 指南：启停时 0~5% 区间可以跳过（电机 5% 才起转），
           因此输出只取 0 或 500~各自上限，中间的 0~500 一律跳变。
           斜坡跑在占空比上（两侧各自 ±1 duty/周期）， duty 变化率不超过 50/s。 */
${frictionRamp("P64")}
${frictionRamp("P66")}
    }
    lastFriction = friction;
    lastFrictionUp = frictionUp;
    lastFrictionDown = frictionDown;
"""
        } else {
            ""
        }
        // 方向寄存器只在主循环的 Dir 帧里更新（占空比帧只发 abs()，符号不落地）：
        // 阻塞单发脉冲期间主循环停摆，必须先补发 Dir 帧再发 Duty 帧，否则反向
        // 配置下扳机单发会沿用遗留的正转方向，与反向拨弹键同向。
        val feedSign = if (dir(c.feederDirection) == 1) "" else "-"
        val reverseFeedSign = if (dir(c.feederDirection) == 1) "-" else ""
        val forwardFeedUpdate = if (c.feedMode == FeedMode.VisualClosedLoop) {
            "    dutyOfMotor[$feederSlot] = trigger ? $feedSign${c.triggerSpeed!!} : 0;\n"
        } else {
            """    if (trigger && !lastTrigger) {
        dutyOfMotor[$feederSlot] = $feedSign${c.triggerSpeed!!};
        ExpansionBoradControl(Dir_Change_Order, $directionArgs);
        Ms_Delay(EXPANSION_FRAME_GAP_MS);
        ExpansionBoradControl(Duty_Change_Order, $dutyArgs);
        BlockingDelayWithRadio(${c.triggerTimeMs!!});
        dutyOfMotor[$feederSlot] = 0;
    }
"""
        }
        // 反向拨弹键优先于扳机：按住期间持续反转，松开立即归零。
        // 归零不能只写在扳机分支里，否则松开反向键后占空比会一直保持反转值。
        val reverseFeedUpdate = if (c.feedMode == FeedMode.VisualClosedLoop) {
            """    if (reverseFeed) {
        dutyOfMotor[$feederSlot] = $reverseFeedSign${c.triggerSpeed!!};
    } else {
        dutyOfMotor[$feederSlot] = trigger ? $feedSign${c.triggerSpeed!!} : 0;
    }
"""
        } else {
            """    if (reverseFeed) {
        dutyOfMotor[$feederSlot] = $reverseFeedSign${c.triggerSpeed!!};
    } else {
        if (trigger && !lastTrigger) {
            dutyOfMotor[$feederSlot] = $feedSign${c.triggerSpeed!!};
            ExpansionBoradControl(Dir_Change_Order, $directionArgs);
            Ms_Delay(EXPANSION_FRAME_GAP_MS);
            ExpansionBoradControl(Duty_Change_Order, $dutyArgs);
            BlockingDelayWithRadio(${c.triggerTimeMs!!});
        }
        dutyOfMotor[$feederSlot] = 0;
    }
"""
        }
        val feedUpdate = if (c.reverseFeedKey == null) forwardFeedUpdate else reverseFeedUpdate
        val reverseFeedDeclaration = if (c.reverseFeedKey == null) {
            ""
        } else {
            "    uint8_t reverseFeed = RcKeyValueRead(${key(c.reverseFeedKey!!)});\n"
        }
        val arrowUpdate = when (c.arrowBehavior) {
            ArrowBehavior.Move ->
                """        if (RcKeyValueRead(KEY_OFFSET_UP)) valueOfRoker[0][1] = -2047;
        if (RcKeyValueRead(KEY_OFFSET_DOWN)) valueOfRoker[0][1] = 2047;
        if (RcKeyValueRead(KEY_OFFSET_LEFT)) valueOfRoker[0][0] = 2047;
        if (RcKeyValueRead(KEY_OFFSET_RIGHT)) valueOfRoker[0][0] = -2047;
"""

            ArrowBehavior.Sprint ->
                """        maxSpeed = ${c.chassis.normalSpeed!!};
        if (RcKeyValueRead(KEY_OFFSET_UP)) { valueOfRoker[0][1] = -2047; maxSpeed = ultraSpeed; }
        if (RcKeyValueRead(KEY_OFFSET_DOWN)) { valueOfRoker[0][1] = 2047; maxSpeed = ultraSpeed; }
        if (RcKeyValueRead(KEY_OFFSET_LEFT)) { valueOfRoker[0][0] = 2047; maxSpeed = ultraSpeed; }
        if (RcKeyValueRead(KEY_OFFSET_RIGHT)) { valueOfRoker[0][0] = -2047; maxSpeed = ultraSpeed; }
"""

            ArrowBehavior.Other -> ""
            null -> ""
        }
        val servoDuties = servoActuators.map { dutyName(it.yaw, it.index) }
        val feedbackChecks = ArrayList<String>()
        for (index in servoDuties.indices) {
            val duty = servoDuties[index]
            feedbackChecks.add(
                "    if (feedbackInitialized && $duty != lastFeedbackDuty[$index]) { changed = 1; feedbackDuty = $duty; }\n" +
                    "    lastFeedbackDuty[$index] = $duty;",
            )
        }
        val buzzerFeedback = if (c.buzzerDisabled || (servoDuties.isEmpty() && !frictionEnabled)) {
            ""
        } else {
            """static uint8_t feedbackInitialized = 0;
static uint16_t lastFeedbackDuty[${if (servoDuties.isEmpty()) 1 else servoDuties.size}] = {0};
static void UpdateBuzzerFeedback(void)
{
    uint8_t changed = 0;
    uint16_t feedbackDuty = 0;
${feedbackChecks.joinToString("\n")}
    if (!feedbackInitialized) { feedbackInitialized = 1; changed = 0; }
    if (changed) PWM_SET_Frequency(BUZZER_CH, feedbackDuty, 5000);
${if (frictionEnabled) "    else if (frictionActivateLoops == 0 && (frictionDutyP64 != frictionTargetDutyP64 || frictionDutyP66 != frictionTargetDutyP66)) PWM_SET_Frequency(BUZZER_CH, frictionDutyP64, 5000);" else ""}
    else PWM_SET_Frequency(BUZZER_CH, 500, 0);
}
"""
        }
        // 十路 IO 状态回传：顺序固定为 P60/P62/P64/P66/P74/P75/P76/P77/MP03/MP74。
        // 舵机回传角度，摩擦轮回传占空比，其余扩展脚回传有符号 duty；主控脚只有
        // 作云台舵机时才回传角度，否则回传 0。
        fun servoDutyAtPin(pin: String): String? {
            for (item in servoActuators) {
                if (actuatorOf(item).pin == pin) {
                    return dutyName(item.yaw, item.index)
                }
            }
            return null
        }

        fun expansionStatusArg(slot: Int): String {
            val pin = EXPANSION_PINS[slot]
            val servoDuty = servoDutyAtPin(pin)
            if (servoDuty != null) return statusAngle(servoDuty)
            if (frictionEnabled && pin == "P64") return "(int)(frictionDutyP64)"
            if (frictionEnabled && pin == "P66") return "(int)(frictionDutyP66)"
            return "(int)(dutyOfMotor[$slot])"
        }

        val remoteStatusArgs = ArrayList<String>()
        for (s in EXPANSION_PINS.indices) remoteStatusArgs.add(expansionStatusArg(s))
        for (pin in MAIN_SERVO_PINS) {
            val servoDuty = servoDutyAtPin(pin)
            remoteStatusArgs.add(if (servoDuty != null) statusAngle(servoDuty) else "0")
        }
        val infantrySafeZeroSlots = ArrayList<Int>()
        for (s in EXPANSION_PINS.indices) {
            if (!servoSlots.contains(s)) infantrySafeZeroSlots.add(s)
        }
        val safeState = """/* 断链安全状态：清零所有电机/摩擦轮输出，舵机保持最后位置。 */
static void RemoteSafeState(void)
{
${infantrySafeZeroSlots.joinToString("\n") { "    dutyOfMotor[$it] = 0;" }}
${if (frictionEnabled) """    frictionEnabled = 0;
    frictionLevel = 0;
    frictionDutyP64 = 0;
    frictionDutyP66 = 0;
    frictionTargetDutyP64 = 0;
    frictionTargetDutyP66 = 0;
    frictionActivateLoops = 0;""" else ""}
${if (c.buzzerDisabled) "" else "    PWM_SET_Frequency(BUZZER_CH, 500, 0);"}
}
"""

        return """${header(c, "步兵机器人控制代码", c.buzzerDisabled, blockingDelay = c.feedMode == FeedMode.BlockingOpenLoop)}
$frictionDefines
$dutyDeclarations
$frictionGlobals
$frictionHelpers
$buzzerFeedback
$safeState

${chassis(c.chassis)}
void All_Init(void)
{
    uint8_t radioOk;
    StepBegin(0);
    Board_Init();
    StepDone(0);
    StepBegin(1);
    UART_Init(UART_1, UART1_RX_P30, UART1_TX_P31, 230400, TIM1);
    StepDone(1);
    GPIO_Init(LED_PORT, (GPIO_Pin_enum)(LED1_PIN | LED2_PIN | LED3_PIN), GPIO_OUT_PP);
${if (c.buzzerDisabled) "" else "    PWM_Init(BUZZER_CH, 500, 0);"}
    StepBegin(3);
    EA = 0;
    radioOk = remoteControlInitWithTimeout();
    P2INTE &= ~GPIO_Pin_6;
    EA = 1;
    StepDone(3);
    ExpansionBoradControl(Init_Order, 50, 50, 50, 50, 10000, 10000, 10000, 10000);
${mainServoInit.joinToString("\n")}
    Ms_Delay(1000);
    if (!radioOk) {
        LedShow(0x07);
${if (c.buzzerDisabled) "" else """        Beep(220, 300);
        Ms_Delay(80);
        Beep(220, 300);"""}
    } else {
${if (c.buzzerDisabled) "" else """        Beep(523, 120);
        Beep(659, 120);
        Beep(784, 120);
        Beep(1047, 240);"""}
    }
}

void UpdateGimbal(void)
{
${gimbalBlocks.joinToString("\n")}
    ${if (c.zeroEnabled) "if (RcKeyValueRead(KEY_OFFSET_Rocker21)) { $dutyResets }" else ""}
}

void UpdateWeapons(void)
{
    static uint8_t lastTrigger = 0;
    uint8_t trigger = RcKeyValueRead(${key(c.triggerKey!!)});
$reverseFeedDeclaration$frictionUpdate$feedUpdate
    lastTrigger = trigger;
}

void main(void)
{
    All_Init();
    while (1) {
        nrf_handler(); // 轮询 NRF 接收（P2.6 中断已关）
        if (RcKeyValueRead(KEY_RCDISCONNECTED)) {
            LedShow(0x07); /* 断链/射频故障：三灯常亮 */
            RemoteSafeState();
        } else {
            LedShow(0x00);
            ReadControllerInputs();
$arrowUpdate
        CalculateChassis();
        UpdateGimbal();
            UpdateWeapons();
${if (buzzerFeedback.isEmpty()) "" else "            UpdateBuzzerFeedback();"}
        }
        ExpansionBoradControl(Dir_Change_Order, $directionArgs);
        Ms_Delay(EXPANSION_FRAME_GAP_MS);
        ExpansionBoradControl(Duty_Change_Order, $dutyArgs);
        Ms_Delay(EXPANSION_FRAME_GAP_MS);
${mainServoUpdates.joinToString("\n")}
        RemoteStatusSend(${remoteStatusArgs.joinToString(", ")});
        Ms_Delay(10);
    }
}
"""
    }
}

/**
 * Dart `num.toStringAsFixed(digits)`（固定小数位、四舍五入）的等价实现。
 *
 * 生成器只对「2.0 × 灵敏度 / 100」这类最多两位小数的正数调用它，因此这里用
 * `BigDecimal` 保证输出与 Dart 一致（不会出现 `0.020` 之类的多余 0）。
 */
internal fun dartToStringAsFixed(value: Double, fractionDigits: Int): String {
    val rounded = java.math.BigDecimal(value).setScale(fractionDigits, java.math.RoundingMode.HALF_UP)
    // Dart 侧 s=100 等场景走整数分支；这里只负责非整数分支的两位小数形态。
    return rounded.toPlainString()
}
