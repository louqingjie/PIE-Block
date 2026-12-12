package asia.pieblock.core.model

/**
 * 重叠音符的单音裁决策略（对齐 Dart `MusicOverlapMode`）。
 *
 * P33 蜂鸣器同时只能发一个音，重叠时按策略保留一个发声：其余音符（或被打断
 * 的尾巴）在卷帘里变灰。
 */
enum class MusicOverlapMode(
    override val wireName: String,
    val label: String,
) : WireEnum {
    /** 取音高最高的音符发声。 */
    Highest("highest", "取高音"),

    /** 取音高最低的音符发声。 */
    Lowest("lowest", "取低音"),

    /** 取音高最接近「上一个有效发声音高」的音符；曲首没有参照时取最高音。 */
    Nearest("nearest", "取最近音阶"),
}

/** 音乐工程的一个音符（对齐 Dart `MusicNote`）。 */
data class MusicNote(
    val id: String,
    val pitch: Int,
    val startTick: Int,
    val durationTicks: Int,
) {
    val endTick: Int get() = startTick + durationTicks

    fun toJson(): JsonObject = jsonObject {
        put("id", id)
        put("pitch", pitch)
        put("start_tick", startTick)
        put("duration_ticks", durationTicks)
    }

    companion object {
        fun fromJson(json: JsonObject): MusicNote = MusicNote(
            id = json.dartStringOr("id", ""),
            pitch = json.intOrNull("pitch") ?: 60,
            startTick = json.intOrNull("start_tick") ?: 0,
            durationTicks = json.intOrNull("duration_ticks") ?: 1,
        )
    }
}

/** 速度事件（模板曲目可能有多条，Dart 里叫 `TempoEvent`）。 */
data class TempoEvent(
    val tick: Int,
    val microsecondsPerQuarter: Int,
) {
    val bpm: Double get() = 60_000_000.0 / microsecondsPerQuarter

    fun toJson(): JsonObject = jsonObject {
        put("tick", tick)
        put("microseconds_per_quarter", microsecondsPerQuarter)
    }

    companion object {
        fun fromJson(json: JsonObject): TempoEvent = TempoEvent(
            tick = json.intOrNull("tick") ?: 0,
            microsecondsPerQuarter = json.intOrNull("microseconds_per_quarter") ?: 500_000,
        )
    }
}

/** 拍号事件。 */
data class TimeSignatureEvent(
    val tick: Int,
    val numerator: Int,
    val denominator: Int,
) {
    fun toJson(): JsonObject = jsonObject {
        put("tick", tick)
        put("numerator", numerator)
        put("denominator", denominator)
    }

    companion object {
        fun fromJson(json: JsonObject): TimeSignatureEvent = TimeSignatureEvent(
            tick = json.intOrNull("tick") ?: 0,
            numerator = json.intOrNull("numerator") ?: 4,
            denominator = json.intOrNull("denominator") ?: 4,
        )
    }
}

/** 音乐工程配置（对齐 Dart `MusicConfig`）。 */
data class MusicConfig(
    val ticksPerQuarter: Int = 480,
    val sourceName: String? = null,
    val trackName: String? = null,
    val notes: List<MusicNote> = emptyList(),
    val overlapMode: MusicOverlapMode = MusicOverlapMode.Nearest,
    /** 勾选后，后起始的音符会打断仍在发声的音符。 */
    val newNoteInterrupts: Boolean = true,
    /** 调号升降号个数（-7…7）；固件五线谱的调号显示用，0 = C 大调。 */
    val keySignatureFifths: Int = 0,
    val tempoEvents: List<TempoEvent> = defaultTempoEvents(),
    val timeSignatureEvents: List<TimeSignatureEvent> = defaultTimeSignatureEvents(),
) : ProjectConfig {
    override val kind: ProjectKind get() = ProjectKind.Music

    override fun toJson(): JsonObject = jsonObject {
        put("ticks_per_quarter", ticksPerQuarter)
        put("source_name", sourceName)
        put("track_name", trackName)
        putArray("notes", notes.map { it.toJson() })
        put("overlap_mode", overlapMode)
        put("new_note_interrupts", newNoteInterrupts)
        put("key_signature_fifths", keySignatureFifths)
        putArray("tempo_events", tempoEvents.map { it.toJson() })
        putArray("time_signature_events", timeSignatureEvents.map { it.toJson() })
    }

    companion object {
        fun fromJson(json: JsonObject): MusicConfig = MusicConfig(
            ticksPerQuarter = json.intOrNull("ticks_per_quarter") ?: 480,
            sourceName = json.dartStringOrNull("source_name"),
            trackName = json.dartStringOrNull("track_name"),
            notes = json.arrayOrEmpty("notes").objects().map(MusicNote::fromJson),
            overlapMode = wireEnumOr(json["overlap_mode"], MusicOverlapMode.entries, MusicOverlapMode.Nearest),
            newNoteInterrupts = json.boolOrNull("new_note_interrupts") ?: true,
            keySignatureFifths = json.intOrNull("key_signature_fifths") ?: 0,
            // 注意：Dart 的 fromJson 总是传入列表（缺失时是空列表），
            // 因此这里不能用默认事件兜底——空列表会原样保留。
            tempoEvents = json.arrayOrEmpty("tempo_events").objects().map(TempoEvent::fromJson),
            timeSignatureEvents = json.arrayOrEmpty("time_signature_events").objects()
                .map(TimeSignatureEvent::fromJson),
        )
    }
}

private fun defaultTempoEvents(): List<TempoEvent> =
    listOf(TempoEvent(tick = 0, microsecondsPerQuarter = 500_000))

private fun defaultTimeSignatureEvents(): List<TimeSignatureEvent> =
    listOf(TimeSignatureEvent(tick = 0, numerator = 4, denominator = 4))
