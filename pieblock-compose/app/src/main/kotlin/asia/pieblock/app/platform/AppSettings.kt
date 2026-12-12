package asia.pieblock.app.platform

import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.boolOrNull
import asia.pieblock.core.model.dartStringOrNull
import asia.pieblock.core.model.intOrNull
import asia.pieblock.core.model.jsonObject
import asia.pieblock.core.model.objectOrEmpty
import java.nio.file.Path

/** 主题偏好：跟随系统 / 浅色 / 深色（对齐 Flutter `ThemeMode`）。 */
enum class ThemePreference(val wireName: String, val label: String) {
    /** 跟随系统深色模式。 */
    System("system", "跟随系统"),

    /** 强制浅色。 */
    Light("light", "浅色"),

    /** 强制深色。 */
    Dark("dark", "深色"),
    ;

    /** 点一下切换到的下一档（跟随系统 → 浅色 → 深色 → 跟随系统，与 Flutter `cycleTheme` 一致）。 */
    val next: ThemePreference
        get() = when (this) {
            System -> Light
            Light -> Dark
            Dark -> System
        }

    companion object {
        /** 按设置文件里的稳定名解析；未知/缺失回退 [System]（与 Flutter 一致）。 */
        fun fromWire(raw: String?): ThemePreference =
            entries.firstOrNull { it.wireName == raw } ?: System
    }
}

/** 动效方案：M3E 表现型（物理弹簧）/ M3 标准型。 */
enum class MotionPreference(val wireName: String, val label: String, val description: String) {
    /** 表现型：弹簧动效，M3E 默认。 */
    Expressive("expressive", "表现", "物理弹簧，操作反馈更有质感"),

    /** 标准型：M3 标准动效。 */
    Standard("standard", "标准", "更克制，适合低性能设备或偏好静态的用户"),
    ;

    companion object {
        /** 按稳定名解析；未知/缺失回退 [Expressive]（M3E 桌面端默认）。 */
        fun fromWire(raw: String?): MotionPreference =
            entries.firstOrNull { it.wireName == raw } ?: Expressive
    }
}

/**
 * 工具链路径设置（当前里程碑为占位：编译/烧录接入后由 deploy 任务消费）。
 *
 * 空字符串按 `null` 存，避免设置文件里出现无意义的空值；路径只做记录，
 * 真正的可用性校验由工具链接入时执行。
 */
data class ToolchainPaths(
    val sdccPath: String? = null,
    val keilPath: String? = null,
    val cliPath: String? = null,
) {
    /** 去掉首尾空白并把空串折成 `null`。 */
    fun normalized(): ToolchainPaths = ToolchainPaths(
        sdccPath = sdccPath?.trim()?.ifEmpty { null },
        keilPath = keilPath?.trim()?.ifEmpty { null },
        cliPath = cliPath?.trim()?.ifEmpty { null },
    )

    fun toJson(): JsonObject = jsonObject {
        putIfNotNull("sdcc_path", sdccPath)
        putIfNotNull("keil_path", keilPath)
        putIfNotNull("cli_path", cliPath)
    }

    companion object {
        fun fromJson(json: JsonObject): ToolchainPaths = ToolchainPaths(
            sdccPath = json.dartStringOrNull("sdcc_path")?.ifBlank { null },
            keilPath = json.dartStringOrNull("keil_path")?.ifBlank { null },
            cliPath = json.dartStringOrNull("cli_path")?.ifBlank { null },
        )

        /** 空配置。 */
        val EMPTY: ToolchainPaths = ToolchainPaths()
    }
}

/** 窗口默认尺寸（M3E 桌面端 1280×862，与 Flutter 桌面截图一致）。 */
data class WindowSettings(
    val width: Float = DEFAULT_WIDTH,
    val height: Float = DEFAULT_HEIGHT,
    val x: Float? = null,
    val y: Float? = null,
) {
    /** 合法化：尺寸限制在可用范围内；坐标允许为空（为空时窗口居中）。 */
    fun sanitized(): WindowSettings = copy(
        width = width.coerceIn(MIN_WIDTH, MAX_WIDTH),
        height = height.coerceIn(MIN_HEIGHT, MAX_HEIGHT),
    )

    /** 是否有可恢复的屏幕坐标。 */
    val hasPosition: Boolean
        get() = x != null && y != null

    fun toJson(): JsonObject = jsonObject {
        put("width", JsonDecimal(width.toDouble()))
        put("height", JsonDecimal(height.toDouble()))
        putIfNotNull("x", x?.let { JsonDecimal(it.toDouble()) })
        putIfNotNull("y", y?.let { JsonDecimal(it.toDouble()) })
    }

    companion object {
        /** 默认宽度（dp）。 */
        const val DEFAULT_WIDTH: Float = 1280f

        /** 默认高度（dp）。 */
        const val DEFAULT_HEIGHT: Float = 862f

        /** 最小尺寸，避免设置文件被写坏后窗口小到看不见。 */
        const val MIN_WIDTH: Float = 960f
        const val MIN_HEIGHT: Float = 640f
        const val MAX_WIDTH: Float = 7680f
        const val MAX_HEIGHT: Float = 4320f

        /** 默认窗口设置（1280×862、居中）。 */
        val DEFAULT: WindowSettings = WindowSettings()

        fun fromJson(json: JsonObject): WindowSettings {
            val raw = json.objectOrEmpty("window")
            return WindowSettings(
                width = (raw.numberOrNull("width") ?: DEFAULT_WIDTH).toFloat(),
                height = (raw.numberOrNull("height") ?: DEFAULT_HEIGHT).toFloat(),
                x = raw.numberOrNull("x")?.toFloat(),
                y = raw.numberOrNull("y")?.toFloat(),
            ).sanitized()
        }
    }
}

private fun JsonObject.numberOrNull(key: String): Double? = when (val value = get(key)) {
    is JsonDecimal -> value.value
    is asia.pieblock.core.model.JsonInteger -> value.value.toDouble()
    else -> null
}

/**
 * 应用设置（持久化为 `<应用数据目录>/settings.json`）。
 *
 * 字段名尽量沿用 Flutter 端设置文件的键（`theme` / `recent` / `keil_path` /
 * `suppress_*`），方便两个实现共用/迁移同一份 settings.json；新增的
 * `motion` / `toolchain` / `window` 是 Kotlin 桌面端独有的键，旧实现读到时忽略。
 */
data class AppSettings(
    val theme: ThemePreference = ThemePreference.System,
    val motion: MotionPreference = MotionPreference.Expressive,
    val toolchain: ToolchainPaths = ToolchainPaths.EMPTY,
    val recentProjects: List<RecentProject> = emptyList(),
    val suppressTemplateGuide: Boolean = false,
    val suppressFlashGuide: Boolean = false,
    val window: WindowSettings = WindowSettings.DEFAULT,
) {
    fun toJson(): JsonObject = jsonObject {
        put("theme", theme.wireName)
        put("motion", motion.wireName)
        put("toolchain", toolchain.toJson())
        putArray("recent", recentProjects.map { it.toJson() })
        put("suppress_template_guide", suppressTemplateGuide)
        put("suppress_flash_guide", suppressFlashGuide)
        put("window", window.toJson())
    }

    /** 设置文件文本：2 空格缩进 + 末尾换行（与工程文件相同的写出器）。 */
    fun toText(): String = asia.pieblock.core.model.JsonWriter.write(toJson()) + "\n"

    companion object {
        /** 默认设置（首次启动）。 */
        val DEFAULT: AppSettings = AppSettings()

        /**
         * 解析设置 JSON。刻意宽松：所有未知键忽略、非法类型回退默认值，
         * 让用户手改坏的 settings.json 不至于阻止应用启动。
         */
        fun fromJson(json: JsonObject): AppSettings {
            val recent = json.arrayOrEmpty("recent").mapNotNull(RecentProject::fromJson)
            val toolchain = if (json["toolchain"] is JsonObject) {
                ToolchainPaths.fromJson(json.objectOrEmpty("toolchain"))
            } else {
                // 兼容 Flutter 端只写扁平 `keil_path` 的设置文件。
                ToolchainPaths(keilPath = json.dartStringOrNull("keil_path")?.ifBlank { null })
            }
            return AppSettings(
                theme = ThemePreference.fromWire(json.dartStringOrNull("theme")),
                motion = MotionPreference.fromWire(json.dartStringOrNull("motion")),
                toolchain = toolchain.normalized(),
                recentProjects = RecentProjects.merge(emptyList(), recent),
                suppressTemplateGuide = json.boolOrNull("suppress_template_guide") == true,
                suppressFlashGuide = json.boolOrNull("suppress_flash_guide") == true,
                window = WindowSettings.fromJson(json),
            )
        }

        /**
         * 从设置文件文本解析；文本不是 JSON 对象时返回 `null`（调用方回退默认值）。
         * 读设置永远不抛异常（与 Flutter `settings_store` 的「尽力而为」一致）。
         */
        fun fromText(text: String): AppSettings? = try {
            fromJson(JsonParser.parseObject(text))
        } catch (_: Exception) {
            null
        }
    }
}
