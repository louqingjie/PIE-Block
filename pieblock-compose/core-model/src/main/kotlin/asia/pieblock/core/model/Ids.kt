package asia.pieblock.core.model

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicLong

private val ISO_SECONDS_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)

/**
 * 当前 UTC 时间的 Dart `toIso8601String()` 形态。
 *
 * Dart 规则：微秒为 0 时输出 3 位毫秒（`.000Z`）；微秒非 0 时输出 6 位
 * （`.004500Z`）。两种形态都要与存档/黄金文本对齐。
 */
fun nowIso8601(): String = formatIso8601(Instant.now())

internal fun formatIso8601(instant: Instant): String {
    val truncated = instant.truncatedTo(ChronoUnit.MICROS)
    val micros = truncated.nano / 1_000
    val base = ISO_SECONDS_FORMATTER.format(truncated)
    return "$base.${formatFraction(micros)}Z"
}

/**
 * 无时区信息的 ISO-8601 时间（Dart `DateTime.tryParse` 得到的本地时间）的
 * `toIso8601String()` 形态：与输入墙钟时间一致，末尾没有 `Z`。
 */
internal fun formatLocalIso8601(local: java.time.LocalDateTime): String {
    val base = LOCAL_SECONDS_FORMATTER.format(local)
    val micros = local.nano / 1_000
    return "$base.${formatFraction(micros)}"
}

private val LOCAL_SECONDS_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

private fun formatFraction(micros: Int): String =
    if (micros % 1_000 == 0) {
        (micros / 1_000).toString().padStart(3, '0')
    } else {
        micros.toString().padStart(6, '0')
    }

/** 严格递增的微秒计数：同一微秒内连续取 id 也不会重复。 */
private val LAST_ID_MICROS = AtomicLong(0)

private fun nextMicrosId(): Long {
    while (true) {
        val previous = LAST_ID_MICROS.get()
        val candidate = maxOf(previous + 1, Instant.now().let { it.epochSecond * 1_000_000L + it.nano.toLong() / 1_000 })
        if (LAST_ID_MICROS.compareAndSet(previous, candidate)) return candidate
    }
}

/**
 * 与 Dart `DateTime.now().microsecondsSinceEpoch.toString()` 对齐的默认 id
 * （纯数字字符串；同一微秒内连续生成时自增保证唯一）。
 */
fun newId(): String = nextMicrosId().toString()

private val COPY_ID_SERIAL = AtomicLong(0)

/** Dart `'$prefix-copy-${microsecondsSinceEpoch}-${serial++}'` 语义的复制 id。 */
internal fun newCopyId(prefix: String): String =
    "$prefix-copy-${nextMicrosId()}-${COPY_ID_SERIAL.getAndIncrement()}"
