package asia.pieblock.core.music

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.model.TimeSignatureEvent

/** 十六进制串（小写、无分隔）→ 字节。 */
internal fun hexToBytes(hex: String): ByteArray {
    require(hex.length % 2 == 0) { "十六进制长度必须为偶数：${hex.length}" }
    return ByteArray(hex.length / 2) { index ->
        hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}

/** 字节 → 十六进制串（小写、无分隔），便于与 golden 的 `hex` 逐字比较。 */
internal fun toHex(bytes: ByteArray): String =
    bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

/** 读取模块测试资源目录 `src/test/resources/golden` 里的 JSON。 */
internal fun readGoldenJson(name: String): JsonObject {
    val stream = DartMusicReference::class.java.getResourceAsStream("/golden/$name")
        ?: error("缺少测试资源 golden/$name")
    val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
    return JsonParser.parseObject(text)
}

/**
 * 与 Dart 参考数据生成脚本（/tmp/gen_music_ref.dart）完全一致的配置集合。
 *
 * 用同一个配置同时喂给 Kotlin 实现与 Dart 参考结果，才能做逐字段对拍；
 * 修改这里的任何音符都必须重新生成参考数据。
 */
internal fun musicReferenceConfigs(): Map<String, MusicConfig> = linkedMapOf(
    "twinkle_c" to twinkleConfig(),
    "twinkle_f" to twinkleConfig(fifths = -1),
    "twinkle_g" to twinkleConfig(fifths = 1),
    "rests" to MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 480),
            MusicNote(id = "b", pitch = 62, startTick = 1440, durationTicks = 480),
        ),
    ),
    "flats" to MusicConfig(
        ticksPerQuarter = 480,
        keySignatureFifths = -1,
        notes = listOf(
            MusicNote(id = "ab", pitch = 68, startTick = 0, durationTicks = 480),
            MusicNote(id = "bb", pitch = 70, startTick = 480, durationTicks = 480),
            MusicNote(id = "gb", pitch = 66, startTick = 960, durationTicks = 480),
        ),
    ),
    "accidentals" to MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "fsharp", pitch = 66, startTick = 0, durationTicks = 480),
            MusicNote(id = "f", pitch = 65, startTick = 480, durationTicks = 480),
            MusicNote(id = "fsharp2", pitch = 66, startTick = 960, durationTicks = 480),
        ),
    ),
    "cross_measure" to MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "a", pitch = 66, startTick = 0, durationTicks = 480),
            MusicNote(id = "b", pitch = 65, startTick = 1920, durationTicks = 480),
        ),
    ),
    "bass_clef" to MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "a", pitch = 43, startTick = 0, durationTicks = 480),
            MusicNote(id = "b", pitch = 45, startTick = 480, durationTicks = 480),
            MusicNote(id = "c", pitch = 72, startTick = 960, durationTicks = 480),
            MusicNote(id = "d", pitch = 74, startTick = 1440, durationTicks = 480),
        ),
    ),
    "tempo_change" to MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote(id = "a", pitch = 60, startTick = 240, durationTicks = 960),
            MusicNote(id = "b", pitch = 62, startTick = 720, durationTicks = 480),
            MusicNote(id = "c", pitch = 64, startTick = 1440, durationTicks = 960),
        ),
        tempoEvents = listOf(
            TempoEvent(tick = 0, microsecondsPerQuarter = 500_000),
            TempoEvent(tick = 480, microsecondsPerQuarter = 1_000_000),
        ),
        timeSignatureEvents = listOf(
            TimeSignatureEvent(tick = 0, numerator = 3, denominator = 4),
            TimeSignatureEvent(tick = 1440, numerator = 4, denominator = 4),
        ),
    ),
    "overlap_synthetic" to MusicConfig(
        ticksPerQuarter = 96,
        trackName = "测试曲目",
        notes = listOf(
            MusicNote(id = "n1", pitch = 60, startTick = 0, durationTicks = 480),
            MusicNote(id = "n2", pitch = 64, startTick = 0, durationTicks = 480),
            MusicNote(id = "n3", pitch = 67, startTick = 240, durationTicks = 720),
            MusicNote(id = "n4", pitch = 72, startTick = 960, durationTicks = 240),
            MusicNote(id = "n5", pitch = 55, startTick = 1200, durationTicks = 480),
        ),
        overlapMode = MusicOverlapMode.Highest,
        newNoteInterrupts = false,
        keySignatureFifths = -3,
        tempoEvents = listOf(
            TempoEvent(tick = 0, microsecondsPerQuarter = 500_000),
            TempoEvent(tick = 960, microsecondsPerQuarter = 400_000),
        ),
        timeSignatureEvents = listOf(
            TimeSignatureEvent(tick = 0, numerator = 3, denominator = 4),
            TimeSignatureEvent(tick = 1440, numerator = 4, denominator = 4),
        ),
    ),
    "first_note_late" to MusicConfig(
        ticksPerQuarter = 192,
        notes = listOf(
            MusicNote(id = "a", pitch = 81, startTick = 192, durationTicks = 192),
            MusicNote(id = "b", pitch = 45, startTick = 384, durationTicks = 96),
        ),
        keySignatureFifths = 3,
    ),
)

/** twinkle 旋律：14 个音符，全部 480/960 tick 时值（与 Dart 测试同源）。 */
internal fun twinkleConfig(fifths: Int = 0): MusicConfig {
    val melody = listOf(60, 60, 67, 67, 69, 69, 67, 65, 65, 64, 64, 62, 62, 60)
    val durations = listOf(480, 480, 480, 480, 480, 480, 960, 480, 480, 480, 480, 480, 480, 960)
    val notes = ArrayList<MusicNote>()
    var tick = 0
    for (index in melody.indices) {
        notes.add(
            MusicNote(
                id = "n$index",
                pitch = melody[index],
                startTick = tick,
                durationTicks = durations[index],
            ),
        )
        tick += durations[index]
    }
    return MusicConfig(ticksPerQuarter = 480, notes = notes, keySignatureFifths = fifths)
}
