package asia.pieblock.app.code

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 一条构建事件里携带的进度信息。
 *
 * 工具链按 `[7/22] 编译 libraries/…/Encoder.c` 报告逐文件进度；准备工具链、链接等
 * 阶段没有编号，此时 [index]/[total] 为 `null`，界面显示为不确定进度。
 *
 * @property index 当前序号（1 起）；无编号时为 `null`。
 * @property total 总步数；无编号时为 `null`。
 * @property detail 去掉编号后的阶段说明。
 */
data class BuildStageProgress(
    val index: Int? = null,
    val total: Int? = null,
    val detail: String = "",
) {
    /** 确定进度 0..1；没有编号/总数为 0 时为 `null`（不确定进度）。 */
    val fraction: Float?
        get() {
            val index = index ?: return null
            val total = total ?: return null
            if (total <= 0) return null
            return (index.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    /** `12 / 22` 形式的计数文案；无编号时为 `null`。 */
    val counter: String?
        get() {
            val index = index ?: return null
            val total = total ?: return null
            return if (total > 0) "$index / $total" else null
        }

    /** 是否携带有效的编号进度。 */
    val determinate: Boolean
        get() = fraction != null

    companion object {
        /** 按 `[a/b] rest` 解析构建阶段文案（与 Flutter 版 `_BuildStage.parse` 一致）。 */
        fun parse(message: String?): BuildStageProgress {
            val text = message?.trim().orEmpty()
            if (text.isEmpty()) return BuildStageProgress()
            val match = STAGE_PATTERN.matchEntire(text) ?: return BuildStageProgress(detail = text)
            val index = match.groupValues[1].toIntOrNull()
            val total = match.groupValues[2].toIntOrNull()
            if (index == null || total == null) return BuildStageProgress(detail = text)
            return BuildStageProgress(
                index = index,
                total = total,
                detail = match.groupValues[3].trim(),
            )
        }

        private val STAGE_PATTERN = Regex("""^\[(\d+)\s*/\s*(\d+)]\s*(.*)$""")
    }
}

/**
 * 构建/烧录界面的展示口径（纯函数，便于 kotlin.test 断言）。
 *
 * 时间、字节数、行数、时间戳的格式化统一放在这里，避免页面里散落 `String.format`。
 */
object BuildFormat {
    /** 毫秒耗时：`842 ms`；超过 1 秒保留一位小数；超过 60 秒显示分秒。 */
    fun duration(millis: Long?): String {
        if (millis == null || millis < 0) return "—"
        if (millis < 1_000) return "$millis ms"
        if (millis < 60_000) {
            val seconds = millis / 1000.0
            return "${trimTrailingZero(seconds)} 秒"
        }
        val minutes = millis / 60_000
        val seconds = (millis % 60_000) / 1000
        return "${minutes} 分 ${seconds} 秒"
    }

    /** 固件字节数：`4096 字节`；超过 1024 时附带 KB 便于估算闪存占用。 */
    fun bytes(count: Int?): String {
        if (count == null || count < 0) return "—"
        if (count < 1024) return "$count 字节"
        val kb = count / 1024.0
        return "$count 字节（${trimTrailingZero(kb)} KB）"
    }

    /** 本地时间：`2026-12-13 01:40`；跨平台只依赖 JVM 时区。 */
    fun timestamp(instant: Instant?): String {
        if (instant == null) return "—"
        return TIMESTAMP_FORMAT.format(instant.atZone(ZoneId.systemDefault()))
    }

    /** 固件 SHA-256：展示前 12 位，够核对又不会撑爆面板。 */
    fun shortHash(hash: String?): String {
        val trimmed = hash?.trim().orEmpty()
        if (trimmed.isEmpty()) return "—"
        return if (trimmed.length <= 12) trimmed else trimmed.take(12) + "…"
    }

    /** 日志最后一行非空内容；用于失败时的一行摘要。 */
    fun lastLogLine(log: String): String {
        val lines = log.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        return lines.lastOrNull() ?: "请查看编译日志"
    }

    /** 计数文案：`12 行`。 */
    fun lines(count: Int): String = "$count 行"

    private fun trimTrailingZero(value: Double): String {
        val text = String.format("%.1f", value)
        return if (text.endsWith(".0")) text.dropLast(2) else text
    }

    private val TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
}
