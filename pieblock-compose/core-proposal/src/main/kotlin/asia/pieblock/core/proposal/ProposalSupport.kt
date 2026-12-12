package asia.pieblock.core.proposal

import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonValue
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 计算文件/字节的 SHA-256 十六进制摘要（对齐 Dart `sha256Hex`）。
 *
 * 提案用它对工程文件内容做基线哈希（[asia.pieblock.core.proposal.ProjectProposal.baseSha256]）。
 */
fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = StringBuilder(digest.size * 2)
    for (byte in digest) {
        hex.append((byte.toInt() and 0xFF).toString(16).padStart(2, '0'))
    }
    return hex.toString()
}

private val UTC_SECONDS_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)

/**
 * 提案 `createdAt` 的写出形态：Dart `createdAt.toUtc().toIso8601String()`。
 *
 * Dart 规则：微秒为 0 时输出 3 位毫秒（`.000Z`）；微秒非 0 时输出 6 位（`.004500Z`）。
 */
internal fun formatProposalTimestamp(instant: Instant): String {
    val truncated = instant.truncatedTo(ChronoUnit.MICROS)
    val micros = truncated.nano / 1_000
    val fraction = if (micros % 1_000 == 0) {
        (micros / 1_000).toString().padStart(3, '0')
    } else {
        micros.toString().padStart(6, '0')
    }
    return "${UTC_SECONDS_FORMATTER.format(truncated)}.$fraction" + "Z"
}

/**
 * Dart `DateTime.tryParse(raw)?.toUtc()` 的 Kotlin 对应：ISO-8601 文本转 [Instant]。
 *
 * 对齐 Dart 接受的形态：带 `Z`/偏移的时间直接换算；不带时区的时间按本机时区当作
 * 本地时间（`DateTime.parse` 的语义）再转 UTC；无法解析时返回 `null`。
 */
internal fun parseProposalTimestamp(raw: String): Instant? {
    if (raw.isEmpty()) return null
    // Dart DateTime.parse 接受日期与时间之间的空格分隔（`2002-10-15 11:25:30`）。
    val text = if (raw.length > 10 && raw[10] == ' ') {
        raw.substring(0, 10) + "T" + raw.substring(11)
    } else {
        raw
    }
    try {
        return Instant.parse(text)
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return OffsetDateTime.parse(text).toInstant()
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant()
    } catch (_: Exception) {
        // 继续尝试其它 Dart 接收的形态。
    }
    try {
        return LocalDate.parse(text).atStartOfDay(ZoneId.systemDefault()).toInstant()
    } catch (_: Exception) {
        return null
    }
}

/** Dart `num ==` 语义：JSON 数字按数值比较（`1 == 1.0` 为真）。 */
internal fun jsonNumberEqualsInt(value: JsonValue?, expected: Long): Boolean = when (value) {
    is JsonInteger -> value.value == expected
    is JsonDecimal -> value.value.isFinite() && BigDecimal(value.value).compareTo(BigDecimal(expected)) == 0
    else -> false
}
