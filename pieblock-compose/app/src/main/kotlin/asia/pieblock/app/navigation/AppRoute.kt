package asia.pieblock.app.navigation

/**
 * 应用级路由：外壳只负责「当前在哪一页」，页面本身的步骤状态由各自任务持有。
 *
 * 迁移期只接通 Home（首页）与 Settings（设置）；Wizard/Music/Code/Deploy/Proposal
 * 是给后续任务（向导、音乐编辑器、代码、烧录、AI 提案）预留的接线点，
 * 现在由 [PlaceholderScreen] 占位，保证编译与导航可用。
 *
 * @property label 顶部导航/占位页展示的中文名。
 * @property requiresProject 该路由是否必须先打开工程；[AppController.navigate] 会据此拦截。
 * @property description 占位页的一句说明（真实页面接入后不再使用）。
 */
enum class AppRoute(
    val label: String,
    val requiresProject: Boolean = false,
    val description: String = "",
) {
    /** 工作台首页：品牌、新建/打开工程、最近工程、设置入口。 */
    Home("工作台"),

    /** 分步向导（后续 wizard 任务接入）。 */
    Wizard(
        label = "分步向导",
        requiresProject = true,
        description = "四类工程的分步配置：遥控器/底盘、机制、检查、代码与烧录。",
    ),

    /** 音乐编辑器（钢琴卷帘，后续 music 任务接入）。 */
    Music(
        label = "钢琴卷帘",
        requiresProject = true,
        description = "音乐工程的音符编辑与 OLED 谱面预览。",
    ),

    /** 生成代码页（后续 code 任务接入）。 */
    Code(
        label = "生成代码",
        requiresProject = true,
        description = "只读展示 core-codegen 生成的 main.c 与行号映射。",
    ),

    /** 编译与烧录页（后续 deploy 任务接入）。 */
    Deploy(
        label = "编译与烧录",
        requiresProject = true,
        description = "SDCC 构建、产物校验与 HID 烧录。",
    ),

    /** AI 提案确认页（后续 proposal 任务接入）。 */
    Proposal(
        label = "AI 提案",
        requiresProject = true,
        description = "外部 AI/CLI 生成的 .proposed 提案：差异确认、应用与撤销。",
    ),

    /** 设置：主题、动效、工具链路径、关于/许可证。 */
    Settings("设置"),
}
