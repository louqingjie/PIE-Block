package asia.pieblock.demo.data

import androidx.compose.ui.graphics.Color
import asia.pieblock.demo.theme.Branch

enum class ProjectKind(val label: String, val short: String) {
    Infantry("步兵机器人", "步兵"),
    Engineer("工程机器人", "工程"),
    Debug("调试工程", "调试"),
    Music("音乐工程", "音乐"),
}

data class DemoProject(
    val id: String,
    val name: String,
    val kind: ProjectKind,
    val format: Int,
    val lastEdited: String,
    val progress: String,
    val accent: Color,
)

val demoProjects = listOf(
    DemoProject(
        id = "infantry",
        name = "演示步兵",
        kind = ProjectKind.Infantry,
        format = 23,
        lastEdited = "刚刚",
        progress = "第 1 / 6 步 · 遥控器与底盘",
        accent = Branch.CyanBright,
    ),
    DemoProject(
        id = "engineer",
        name = "工程搬运车",
        kind = ProjectKind.Engineer,
        format = 23,
        lastEdited = "昨天 21:04",
        progress = "已生成代码 · 等待烧录",
        accent = Branch.Coral,
    ),
    DemoProject(
        id = "music",
        name = "晴天",
        kind = ProjectKind.Music,
        format = 23,
        lastEdited = "12 月 8 日",
        progress = "钢琴卷帘 · 34 个音符",
        accent = Color(0xFFD7DC6A),
    ),
)

val infantrySteps = listOf(
    "遥控器与底盘",
    "云台与拨弹",
    "控制与摩擦轮",
    "检查与摘要",
    "生成代码",
    "烧录",
)

data class WheelRow(
    val position: String,
    val pin: String,
    val direction: Boolean, // true = 正向
)

val demoWheels = listOf(
    WheelRow("左前轮", "P74 P24", true),
    WheelRow("左后轮", "P75 P25", true),
    WheelRow("右前轮", "P76 P26", false),
    WheelRow("右后轮", "P77 P27", false),
)

enum class Severity { Error, Warning, Info, Ok }

data class CheckItem(
    val severity: Severity,
    val title: String,
    val field: String,
)

val demoChecks = listOf(
    CheckItem(Severity.Warning, "摇杆死区大于 500，可能影响操控灵敏度", "remote.deadzone"),
    CheckItem(Severity.Warning, "冲刺速度低于 9000，底盘移动速度可能变慢", "chassis.sprint_speed"),
    CheckItem(Severity.Error, "右前轮使用了非法 IO", "chassis.right_front.pin"),
    CheckItem(Severity.Warning, "拨弹时间过长，单发期间底盘和云台会失去响应", "controls.trigger_time_ms"),
    CheckItem(Severity.Error, "P64 摩擦轮最大转速必须在 500-800 之间", "controls.friction.p64_max_duty"),
    CheckItem(Severity.Info, "右前轮位于固定 50Hz 的 PWMA，电机可能一卡一卡", "chassis.right_front.pin"),
)

/** 生成代码页演示用的 main.c 片段（取自真实生成器的结构，但做了裁剪）。 */
val demoCode: List<String> = """
// 步兵机器人控制代码（由 PIE-Block 配置器自动生成）
#include "main.h"
#include <stdint.h>

#if !defined(PIEBLOCK_RADIO_API) || (PIEBLOCK_RADIO_API < 2)
#error "板级运行库过时：缺少车体断链保护（PIEBLOCK_RADIO_API >= 2）。"
#endif

uint8_t  g_channel   = 36;
uint16_t g_maxSpeed  = 4000;
uint16_t g_ultraSpeed = 8000;
uint16_t g_deadBand  = 100;

#define COMM_HEADER_1 0xAB
#define COMM_HEADER_2 0xBC
#define COMM_END_1    0xCD
#define COMM_END_2    0xDE
#define INIT_ORDER    0xAA
#define DUTY_CHANGE   0xBB
#define DIR_CHANGE    0xDD

static volatile uint8_t valueOfKey[3][4];
static volatile uint16_t g_leftDuty, g_rightDuty;

void PIE_Chassis_Update(void)
{
    uint16_t forward = Rc_Channel(1) - 128;
    uint16_t turn    = Rc_Channel(2) - 128;

    int32_t left  = (int32_t)forward + turn;
    int32_t right = (int32_t)forward - turn;

    if (left  >  128) left  =  128;
    if (left  < -128) left  = -128;
    if (right >  128) right =  128;
    if (right < -128) right = -128;

    g_leftDuty  = (uint16_t)((left  + 128) * g_maxSpeed / 128);
    g_rightDuty = (uint16_t)((right + 128) * g_maxSpeed / 128);

    Pwm_Write(PWM_LF, g_leftDuty);   // P74 P24
    Pwm_Write(PWM_LR, g_leftDuty);   // P75 P25
    Pwm_Write(PWM_RF, g_rightDuty);  // P76 P26
    Pwm_Write(PWM_RR, g_rightDuty);  // P77 P27
}

void PIE_Feeder_Tick(void)
{
    if (Rc_KeyPressed(KEY_R1)) {
        Pwm_Write(PWM_FEEDER, 600);  // P60
        PIE_DelayMs(12);
        Pwm_Write(PWM_FEEDER, 0);
    }
}
""".trim('\n').lines()

val demoBuildLog = listOf(
    "sdcc --model-large --stack-auto main.c -o main.hex",
    "compile: main.c -> main.rel",
    "link: main.rel + pieblock_runtime.rel",
    "check: HEX address/checksum ok",
)

/** 主角页面用的大标题文案。 */
const val HERO_TITLE = "把机器人配置，做成一件让人想反复点击的事。"
const val HERO_SUBTITLE = "PIE-Block · Material 3 Expressive 设计验证 · 桌面端概念稿"
