package asia.pieblock.core.model

/** 当前 `.pieproj` 格式版本（对齐 Dart `ProjectDocument.formatVersion`）。 */
const val CURRENT_FORMAT_VERSION: Int = 23

/** 仍可读入的最旧格式版本（1.7.0 正式发布时的格式 17）。 */
const val OLDEST_SUPPORTED_FORMAT_VERSION: Int = 17

/** 向导步骤：稳定 ID + 界面标题。 */
data class GuideStep(val id: String, val label: String)

/**
 * 工程类型；存档里使用稳定英文小写值（[wireName]）。
 *
 * 迁移期保持 Dart 的命名语义（`infantry` / `engineer` / `debug` / `music`），
 * Kotlin 枚举项首字母大写，供 UI/CLI 迭代 `ProjectKind.entries`。
 */
enum class ProjectKind(
    override val wireName: String,
    val label: String,
) : WireEnum {
    Infantry("infantry", "步兵项目"),
    Engineer("engineer", "工程项目"),
    Debug("debug", "调试项目"),
    Music("music", "音乐项目"),
    ;

    /**
     * 该类型工程的向导第一步 ID。
     *
     * Dart `GuideProgress.initial`：调试工程从 `tests` 开始，音乐工程从 `music`
     * 开始，机器人工程从 `remote` 开始。
     */
    val firstStepId: String
        get() = when (this) {
            Debug -> "tests"
            Music -> "music"
            Infantry, Engineer -> "remote"
        }

    /** 该类型工程的向导步骤（顺序即界面顺序）。 */
    val steps: List<GuideStep>
        get() = when (this) {
            Infantry -> INFANTRY_STEPS
            Engineer -> ENGINEER_STEPS
            Debug -> DEBUG_STEPS
            Music -> MUSIC_STEPS
        }

    companion object {
        val ALL: List<ProjectKind> = entries

        /** 按存档里的稳定英文名解析；未知/非字符串返回 `null`。 */
        fun fromWire(raw: String?): ProjectKind? = entries.firstOrNull { it.wireName == raw }

        /**
         * Dart `enumValue(ProjectKind.values, raw, infantry)` 语义：
         * 未知值回退 [Infantry]（缺失 `project_kind` 的旧档按步兵打开）。
         */
        fun fromWireOr(raw: String?, fallback: ProjectKind = Infantry): ProjectKind =
            fromWire(raw) ?: fallback
    }
}

private val INFANTRY_STEPS: List<GuideStep> = listOf(
    GuideStep("remote", "遥控器与底盘"),
    GuideStep("mechanism", "云台与拨弹"),
    GuideStep("controls", "控制与摩擦轮"),
    GuideStep("review", "检查与摘要"),
    GuideStep("code", "生成代码"),
    GuideStep("deploy", "烧录"),
)

private val ENGINEER_STEPS: List<GuideStep> = listOf(
    GuideStep("remote", "遥控器与底盘"),
    GuideStep("pwm", "PWM 与引脚"),
    GuideStep("strategy", "模式切换"),
    GuideStep("mappings", "动作映射"),
    GuideStep("review", "检查与摘要"),
    GuideStep("code", "生成代码"),
    GuideStep("deploy", "烧录"),
)

private val DEBUG_STEPS: List<GuideStep> = listOf(
    GuideStep("tests", "测试序列"),
    GuideStep("review", "检查与摘要"),
    GuideStep("code", "生成代码"),
    GuideStep("deploy", "烧录"),
)

private val MUSIC_STEPS: List<GuideStep> = listOf(
    GuideStep("music", "钢琴卷帘"),
    GuideStep("review", "检查与摘要"),
    GuideStep("code", "生成代码"),
    GuideStep("deploy", "烧录"),
)
