package asia.pieblock.core.codegen

import asia.pieblock.core.codegen.CodeGenerator.servoDuty
import asia.pieblock.core.codegen.CodeGenerator.UART1_TX_QUERY
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.EXPANSION_PINS

/**
 * 调试工程代码生成（对齐 Dart `CodeGenerator._debug`）。
 *
 * 生成的 main.c 把启用中的测试项串成固定序列，在 `while (1)` 里循环执行；
 * 步序用上行音型的前 N 个音表示第 N 项，测试项之间插分区停顿与项间静默。
 */
internal object DebugCodegen {
    fun generate(config: DebugConfig): String {
        fun values(s: Int, value: Int): String =
            (0 until 8).joinToString(", ") { index -> if (index == s) value.toString() else "0" }

        fun initValues(s: Int, frequency: Int): String {
            val result = MutableList(8) { 50 }
            val start = if (s < 4) 0 else 4
            for (index in start until start + 4) {
                result[index] = frequency
            }
            return result.joinToString(", ")
        }

        val commands = ArrayList<String>()
        val active = config.tests.filter { it.enabled }
        // 提示音时值统一从 DebugCues 取，避免固件与 UI 试听两处定义漂移。
        val unitMs = DebugCues.unitMs
        val gapMs = DebugCues.gapMs
        val sectionGapMs = DebugCues.sectionGapMs
        // 拓展板 Init 只用来设定 PWM 组频率（PWMA：P60/P62/P64/P66，PWMB：P74~P77）：
        // 电机 10000Hz，舵机与摩擦轮 50Hz。main() 起始已把两组初始化为 50Hz，
        // 之后只有测试项所需的组频率与当前不同时才重发 Init，不再逐个测试项重复初始化。
        val groupFrequencies = intArrayOf(50, 50)
        for (index in active.indices) {
            val item = active[index]
            val s = EXPANSION_PINS.indexOf(item.pin)
            val friction = item.driveType == DebugDriveType.Friction
            val frequency = if (friction || item.driveType == DebugDriveType.Servo) 50 else 10000
            var needInit = false
            if (s >= 0) {
                val desired = if (s < 4) intArrayOf(frequency, 50) else intArrayOf(50, frequency)
                needInit = groupFrequencies[0] != desired[0] || groupFrequencies[1] != desired[1]
                if (needInit) {
                    groupFrequencies[0] = desired[0]
                    groupFrequencies[1] = desired[1]
                }
            }
            val lines = ArrayList<String>()
            lines.add("    /* ${index + 1}. ${item.pin} ${item.driveType!!.wireName} */")
            // 直接播「上行前 N 个音」——个数即序号，不需要先播完整音型做前奏。
            lines.add("    StepCue(${index + 1});")
            // 步序区和测试动作之间要有停顿：否则第一声会被动作噪音盖掉，
            // 也让「上行 N 音」和随后的回落分开成两句。
            lines.add("    Ms_Delay(CUE_SECTION_GAP_MS);")
            if (needInit) {
                lines.add("    ExpansionBoradControl(Init_Order, ${initValues(s, frequency)});")
            }
            if (s < 0) {
                val channel = if (item.pin == "MP74") "PWMB_CH1_P74" else "PWMB_CH4_P03"
                val angle = item.value!!
                lines.add("    PWM_Init($channel, 50, ${servoDuty(angle)});")
                lines.add("    Ms_Delay(${item.durationMs});")
                lines.add("    PWM_SET_Frequency($channel, 50, 0);")
            } else if (friction) {
                // 摩擦轮方向固定，测试期间不发送方向帧；只设一个目标：
                // 测试项里配的就是目标占空比本身（500~800），不再经过油门换算，
                // 斜坡逐周期逼近到目标即“斜坡结束”；停留观察后再设目标 0 停机。
                val targetDuty = item.value!!
                lines.add("    Ms_Delay(1000);")
                lines.add("    FrictionActivate($s);")
                lines.add("    FrictionRampTo($s, $targetDuty);")
                lines.add("    Ms_Delay(FRICTION_STEP_MS);")
                lines.add("    FrictionRampTo($s, 0);")
            } else {
                val servo = item.driveType == DebugDriveType.Servo
                val value = item.value!!
                val duty = if (servo) servoDuty(value) else if (value < 0) -value else value
                if (needInit) lines.add("    Ms_Delay(20);")
                if (!servo) {
                    lines.add(
                        "    ExpansionBoradControl(Dir_Change_Order, ${values(s, if (value >= 0) 1 else 0)});",
                    )
                    lines.add("    Ms_Delay(EXPANSION_FRAME_GAP_MS);")
                }
                lines.add("    ExpansionBoradControl(Duty_Change_Order, ${values(s, duty)});")
                lines.add("    Ms_Delay(${item.durationMs});")
                lines.add("    ExpansionBoradControl(Duty_Change_Order, ${values(s, 0)});")
            }
            // 每个测试项之后都留同样的间隔（含最后一项）：最后一项之后的这一秒
            // 就是循环边界，让「回到第 1 项」和普通的项间切换听感一致。
            lines.add("    Ms_Delay(TEST_GAP_MS);")
            commands.add(lines.joinToString("\n"))
        }

        // 测试项整体缩进一层：它们已经是 while (1) 循环体的一部分。
        val loopBody = commands
            .map { command -> command.split("\n").joinToString("\n") { "    $it" } }
            .joinToString("\n\n")

        return """// 调试测试代码（由 PIE-Block Flutter 配置器自动生成）
#include "main.h"

/* 提示音方案（详见 docs/design/调试模式提示音方案.md）：
   步序用一条上行音型 C6-E6-G6-C7-E7 的前 N 个音表示第 N 项
   （个数即序号，不单独播一遍完整音型做前奏，也没有结束区的回落乐句）。
   音区（八度）负责进位：项 1~5 低八度，项 6 起高八度。
   整段测试序列放在 while (1) 里循环执行：跑完最后一项自动回到第 1 项，
   没有「全部完成」的收尾旋律。 */
uint8_t Channal = 36;
#define BUZZER_CH PWMA_CH4N_P33
#define BUZZER_DUTY_ON 5000
/* 静音占位频率：占空比为 0，频率取值不影响是否有声 */
#define BUZZER_IDLE_FREQ 500
/* 音高：十二平均律，A4 = 440Hz */
#define CUE_C5 ${DebugCues.noteC5}
#define CUE_E5 ${DebugCues.noteE5}
#define CUE_G5 ${DebugCues.noteG5}
#define CUE_C6 ${DebugCues.noteC6}
#define CUE_E6 ${DebugCues.noteE6}
#define CUE_G6 ${DebugCues.noteG6}
#define CUE_C7 ${DebugCues.noteC7}
#define CUE_E7 ${DebugCues.noteE7}
/* 上行音型：C6-E6-G6-C7-E7。步序用它的前 N 个音表示第 N 项（个数即序号），
   音型本身不单独播放。 */
#define CUE_MOTIF_LEN ${DebugCues.zoneSpan}
/* 步序码：八度音区进位（项 1~5 低八度，项 6 起高八度） */
#define CUE_ZONE_SPAN ${DebugCues.zoneSpan}
#define CUE_UNIT_MS $unitMs
#define CUE_GAP_MS $gapMs
/* 分区停顿：步序音与随后的测试动作之间的静默，
   必须明显长于 CUE_GAP_MS，否则动作噪音会盖掉步序音。 */
#define CUE_SECTION_GAP_MS $sectionGapMs
/* 项间与循环边界的静默：跑完最后一项后同样等这么久再回到第 1 项。 */
#define TEST_GAP_MS 1000
#define FRICTION_STEP_MS 1500
#define FRICTION_START_DUTY 500
#define FRICTION_STEP_DUTY 1
#define FRICTION_RAMP_CYCLE_MS 20
#define FRICTION_ACTIVATE_MS 1000
#define EXPANSION_FRAME_GAP_MS 5
#define COMM_HEADER_1 0xAB
#define COMM_HEADER_2 0xBC
#define COMM_END_1 0xCD
#define COMM_END_2 0xDE
#define Init_Order 0xAA
#define Duty_Change_Order 0xBB
#define Dir_Change_Order 0xDD

static uint8_t control_frame_pack[21];

${UART1_TX_QUERY}
static void Beep(uint16_t frequency, uint16_t duration)
{
    PWM_SET_Frequency(BUZZER_CH, frequency, BUZZER_DUTY_ON);
    Ms_Delay(duration);
    PWM_SET_Frequency(BUZZER_CH, frequency, 0);
}

/* 上行音型第 index 个音（index 从 0 开始），high 为真时整体升八度。
   用 switch 而不是数组变址：SDCC 对 "数组 + 变址" 的写法有已知取错字节的
   问题（见 ExpansionBoradControl 里的注释），能避开就避开。 */
static uint16_t MotifNote(uint8_t index, uint8_t high)
{
    uint16_t octave = high ? 2 : 1;

    switch (index)
    {
    case 0: return (uint16_t)(CUE_C6 * octave);
    case 1: return (uint16_t)(CUE_E6 * octave);
    case 2: return (uint16_t)(CUE_G6 * octave);
    case 3: return (uint16_t)(CUE_C7 * octave);
    default: return (uint16_t)(CUE_E7 * octave);
    }
}

/* 步序提示：用上行音型的前 count 个音表示第 count 项——**个数即序号**，
   所以不需要先播一遍完整音型做前奏，也没有结束区的回落乐句。
   音区（八度）负责进位：项 1~5 用低八度那组，项 6 起换高八度那组。 */
static void StepCue(uint8_t step)
{
    uint8_t zone;
    uint8_t count;
    uint8_t i;

    zone = (uint8_t)((step - 1) / CUE_ZONE_SPAN);
    count = (uint8_t)((step - 1) % CUE_ZONE_SPAN + 1);
    for (i = 0; i < count; i++)
    {
        Beep(MotifNote(i, zone), CUE_UNIT_MS);
        if (i + 1 < count)
            Ms_Delay(CUE_GAP_MS);
    }
}

static void ExpansionBoradControl(uint8_t command,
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

static uint16_t frictionDuty = 0;

/* 只改当前测试那个脚的占空比，其余脚维持 0。按脚展开写，避免 SDCC 在
   "values[] + 变址" 上取错字节。 */
static void FrictionSendDuty(uint8_t slot, uint16_t duty)
{
    switch (slot) {
    case 0: ExpansionBoradControl(Duty_Change_Order, duty, 0, 0, 0, 0, 0, 0, 0); break;
    case 1: ExpansionBoradControl(Duty_Change_Order, 0, duty, 0, 0, 0, 0, 0, 0); break;
    case 2: ExpansionBoradControl(Duty_Change_Order, 0, 0, duty, 0, 0, 0, 0, 0); break;
    case 3: ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, duty, 0, 0, 0, 0); break;
    case 4: ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, 0, duty, 0, 0, 0); break;
    case 5: ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, 0, 0, duty, 0, 0); break;
    case 6: ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, 0, 0, 0, duty, 0); break;
    default: ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, 0, 0, 0, 0, duty); break;
    }
}

/* 摩擦轮激活：给 500 启动占空比并保持 FRICTION_ACTIVATE_MS 让电调完成激活；
   这段激活时间不发蜂鸣。 */
static void FrictionActivate(uint8_t slot)
{
    frictionDuty = FRICTION_START_DUTY;
    FrictionSendDuty(slot, frictionDuty);
    PWM_SET_Frequency(BUZZER_CH, BUZZER_IDLE_FREQ, 0);
    Ms_Delay(FRICTION_ACTIVATE_MS);
}

/* 摩擦轮斜坡控制与步兵项目同律：静止先跳到启动占空比，其余每周期
   ±FRICTION_STEP_DUTY 渐变；目标为 0 且已降到启动占空比及以下直接停机。
   渐变期间蜂鸣频率等于当前占空比，启动爬升即为上行扫频。 */
static void FrictionRampTo(uint8_t slot, uint16_t target)
{
    while (frictionDuty != target) {
        if (target >= FRICTION_START_DUTY && frictionDuty < FRICTION_START_DUTY)
            frictionDuty = FRICTION_START_DUTY;
        else if (frictionDuty < target)
            frictionDuty += FRICTION_STEP_DUTY;
        else if (target == 0 && frictionDuty <= FRICTION_START_DUTY)
            frictionDuty = 0;
        else
            frictionDuty -= FRICTION_STEP_DUTY;
        FrictionSendDuty(slot, frictionDuty);
        if (frictionDuty)
            PWM_SET_Frequency(BUZZER_CH, frictionDuty, 5000);
        else
            PWM_SET_Frequency(BUZZER_CH, BUZZER_IDLE_FREQ, 0);
        Ms_Delay(FRICTION_RAMP_CYCLE_MS);
    }
}

void main(void)
{
    Board_Init();
    UART_Init(UART_1, UART1_RX_P30, UART1_TX_P31, 230400, TIM1);
    PWM_Init(BUZZER_CH, BUZZER_IDLE_FREQ, 0);

    /* 整段测试序列循环执行：跑完最后一项自动回到第 1 项。 */
    while (1)
    {
        /* 每轮开头先把两组 PWM 复位到 main 起始的 50Hz。逐项那条 Init 是
           生成期按「上一项之后」的静态状态决定要不要发的，只有每轮都从
           同一个状态起步，这条静态判断在第二轮及以后才继续成立。 */
        ExpansionBoradControl(Init_Order, 50, 50, 50, 50, 50, 50, 50, 50);
        Ms_Delay(20);

$loopBody

        /* 一轮结束：八路输出全部归零，随后回到第 1 项。 */
        ExpansionBoradControl(Duty_Change_Order, 0, 0, 0, 0, 0, 0, 0, 0);
    }
}
"""
    }
}
