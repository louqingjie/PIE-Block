package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.model.TimeSignatureEvent

/**
 * MIDI 文件读写错误。
 *
 * 对齐 Dart `FormatException`：解析与 [MidiFileData.selectTrack] 的错误文案全部
 * 面向最终用户直接展示，Kotlin 侧用独立异常类型承载（`message` 与 Dart 相同）。
 */
class MidiFormatException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/** MIDI 源音符（导入阶段的原始音高/通道/时值）。 */
data class MidiSourceNote(
    val pitch: Int,
    val channel: Int,
    val startTick: Int,
    val durationTicks: Int,
) {
    val endTick: Int get() = startTick + durationTicks
}

/** 单个 MIDI 轨道。 */
data class MidiTrackData(
    val name: String,
    val notes: List<MidiSourceNote>,
) {
    /** 旋律音符数（排除通道 10 / 下标 9 的打击乐通道）。 */
    val melodicNoteCount: Int get() = notes.count { it.channel != 9 }

    /** 轨道里是否有旋律音符；没有则不能作为音乐工程来源。 */
    val playable: Boolean get() = melodicNoteCount > 0

    /** 旋律音符是否有重叠（和弦/复音）。 */
    val polyphonic: Boolean
        get() {
            val melodic = notes.filter { it.channel != 9 }.sortedBy { it.startTick }
            var end = -1
            for (note in melodic) {
                if (note.startTick < end) return true
                if (note.endTick > end) end = note.endTick
            }
            return false
        }

    /** 轨道里最晚结束 tick（空轨道为 0）。 */
    val endTick: Int get() = notes.maxOfOrNull { it.endTick } ?: 0
}

/**
 * 解析后的 MIDI 文件。
 *
 * 支持 Format 0/1（不支持 Format 2 与 SMPTE）、running status、变速/拍号/调号
 * meta 事件；写出的文件固定为 Format 0 单轨道。
 */
data class MidiFileData(
    val format: Int,
    val ticksPerQuarter: Int,
    val tracks: List<MidiTrackData>,
    val tempoEvents: List<TempoEvent>,
    val timeSignatureEvents: List<TimeSignatureEvent>,
    /** MIDI 调号 meta（0x59）的升降号个数；0 = C 大调。 */
    val keySignatureFifths: Int = 0,
) {
    /**
     * 选择一条可播放轨道并生成音乐工程配置。
     *
     * 与 Dart `MidiFileData.selectTrack` 相同：不再在导入阶段丢弃和弦/重叠音，
     * 全部旋律音符都保留为发声候选，由 [MusicTimeline] 按工程里的重叠策略裁决。
     *
     * @throws MidiFormatException 轨道下标越界或该轨道没有旋律音符。
     */
    fun selectTrack(
        index: Int,
        sourceName: String? = null,
        overlapMode: MusicOverlapMode = MusicOverlapMode.Nearest,
        newNoteInterrupts: Boolean = true,
    ): MusicConfig {
        if (index < 0 || index >= tracks.size || !tracks[index].playable) {
            throw MidiFormatException("请选择包含旋律音符的 MIDI 轨道")
        }
        val source = tracks[index].notes
            .filter { it.channel != 9 }
            .sortedWith(compareBy<MidiSourceNote> { it.startTick }.thenByDescending { it.pitch })
        var serial = 0
        val notes = source.map { note ->
            MusicNote(
                id = "m${serial++}",
                pitch = note.pitch,
                startTick = note.startTick,
                durationTicks = note.durationTicks,
            )
        }
        return MusicConfig(
            ticksPerQuarter = ticksPerQuarter,
            sourceName = sourceName,
            trackName = tracks[index].name,
            notes = notes,
            overlapMode = overlapMode,
            newNoteInterrupts = newNoteInterrupts,
            tempoEvents = if (tempoEvents.isEmpty()) {
                listOf(TempoEvent(tick = 0, microsecondsPerQuarter = 500_000))
            } else {
                tempoEvents
            },
            keySignatureFifths = keySignatureFifths,
            timeSignatureEvents = if (timeSignatureEvents.isEmpty()) {
                listOf(TimeSignatureEvent(tick = 0, numerator = 4, denominator = 4))
            } else {
                timeSignatureEvents
            },
        )
    }
}

/**
 * MIDI 编解码（对齐 Dart `midi_codec.dart`）。
 *
 * 写出字节、解析结构与错误文案都要求与 Dart 逐字节/逐字一致（golden 见
 * `src/test/resources/golden/midi.json`）；任何行为调整都要同步刷新 golden。
 */
object MidiCodec {
    /**
     * 解析 MIDI 字节。
     *
     * @throws MidiFormatException 非 MIDI、Format 2、SMPTE、PPQ=0、轨道越界、
     * 意外结束、VLQ 超长、非法 running status 等（文案与 Dart 逐字一致）。
     */
    fun parse(bytes: ByteArray): MidiFileData {
        val reader = Reader(bytes)
        if (reader.ascii(4) != "MThd") throw MidiFormatException("不是标准 MIDI 文件")
        val headerLength = reader.u32()
        if (headerLength < 6) throw MidiFormatException("MIDI 文件头损坏")
        val format = reader.u16()
        val trackCount = reader.u16()
        val division = reader.u16()
        if (format > 1) throw MidiFormatException("不支持 MIDI Format 2")
        if ((division and 0x8000) != 0) throw MidiFormatException("不支持 SMPTE 时间格式")
        if (division == 0) throw MidiFormatException("MIDI PPQ 不能为 0")
        reader.skip(headerLength - 6)
        val tracks = ArrayList<MidiTrackData>()
        val tempos = ArrayList<TempoEvent>()
        val meters = ArrayList<TimeSignatureEvent>()
        var keySignatureFifths = 0
        var keySignatureFound = false
        for (trackIndex in 0 until trackCount) {
            if (reader.ascii(4) != "MTrk") throw MidiFormatException("MIDI 轨道块损坏")
            val trackLength = reader.u32()
            val endLong = reader.position.toLong() + trackLength
            if (endLong > reader.length.toLong()) {
                throw MidiFormatException("MIDI 轨道长度越界")
            }
            val end = endLong.toInt()
            var tick = 0
            var runningStatus = 0
            var name = "轨道 ${trackIndex + 1}"
            val active = HashMap<Int, MutableList<Int>>()
            val notes = ArrayList<MidiSourceNote>()
            while (reader.position < end) {
                tick += reader.vlq()
                var status = reader.u8()
                if (status < 0x80) {
                    if (runningStatus == 0) {
                        throw MidiFormatException("无效的 running status")
                    }
                    reader.position--
                    status = runningStatus
                } else if (status < 0xf0) {
                    runningStatus = status
                }
                if (status == 0xff) {
                    val type = reader.u8()
                    val length = reader.vlq()
                    val data = reader.take(length)
                    if (type == 0x03) name = String(data, Charsets.UTF_8)
                    if (type == 0x51 && data.size == 3) {
                        tempos.add(
                            TempoEvent(
                                tick = tick,
                                microsecondsPerQuarter =
                                    ((data[0].toInt() and 0xff) shl 16) or
                                        ((data[1].toInt() and 0xff) shl 8) or
                                        (data[2].toInt() and 0xff),
                            ),
                        )
                    }
                    if (type == 0x59 && data.isNotEmpty() && !keySignatureFound) {
                        // MIDI 调号：第一个字节是有符号的升降号个数（-7…7）。
                        val raw = data[0].toInt() and 0xff
                        keySignatureFifths = if (raw > 127) raw - 256 else raw
                        keySignatureFound = true
                    }
                    if (type == 0x58 && data.size >= 2) {
                        meters.add(
                            TimeSignatureEvent(
                                tick = tick,
                                numerator = data[0].toInt() and 0xff,
                                denominator = 1 shl (data[1].toInt() and 0xff),
                            ),
                        )
                    }
                    continue
                }
                if (status == 0xf0 || status == 0xf7) {
                    reader.skip(reader.vlq().toLong())
                    continue
                }
                if (status >= 0xf0) {
                    val skip = when (status) {
                        0xf1, 0xf3 -> 1L
                        0xf2 -> 2L
                        else -> 0L
                    }
                    reader.skip(skip)
                    continue
                }
                val command = status and 0xf0
                val channel = status and 0x0f
                val a = reader.u8()
                val b = if (command == 0xc0 || command == 0xd0) 0 else reader.u8()
                if (command == 0x90 && b > 0) {
                    active.getOrPut((channel shl 8) or a) { ArrayList() }.add(tick)
                } else if (command == 0x80 || (command == 0x90 && b == 0)) {
                    val starts = active[(channel shl 8) or a]
                    if (starts != null && starts.isNotEmpty()) {
                        val start = starts.removeAt(0)
                        if (tick > start) {
                            notes.add(
                                MidiSourceNote(
                                    pitch = a,
                                    channel = channel,
                                    startTick = start,
                                    durationTicks = tick - start,
                                ),
                            )
                        }
                    }
                }
            }
            reader.position = end
            tracks.add(MidiTrackData(name = name, notes = notes.toList()))
        }
        return MidiFileData(
            format = format,
            ticksPerQuarter = division,
            tracks = tracks.toList(),
            tempoEvents = dedupeTempo(tempos),
            timeSignatureEvents = dedupeMeter(meters),
            keySignatureFifths = keySignatureFifths,
        )
    }

    /**
     * 把音乐工程配置写成 Format 0 单轨道 MIDI。
     *
     * 事件顺序与 Dart 一致：轨名 → 调号 → 变速 → 拍号 → 音符；同一 tick 上
     * note-off（优先级 1）先于 note-on（优先级 2），调号/变速/拍号/轨名同为
     * 优先级 0（列表顺序：轨名、调号、变速、拍号）。排序稳定，输出逐字节确定。
     */
    fun write(config: MusicConfig): ByteArray {
        val events = ArrayList<WriteEvent>()
        val name = (config.trackName ?: "PIE-Block Music").toByteArray(Charsets.UTF_8)
        events.add(WriteEvent(0, 0, byteArrayOf(0xff.toByte(), 0x03) + vlq(name.size) + name))
        // 调号 meta（0x59）：sf 有符号字节 + 0 表示大调。
        val keyFifths = config.keySignatureFifths.coerceIn(-7, 7)
        events.add(
            WriteEvent(
                0,
                0,
                byteArrayOf(0xff.toByte(), 0x59, 0x02, (keyFifths and 0xff).toByte(), 0x00),
            ),
        )
        for (tempo in config.tempoEvents) {
            val value = tempo.microsecondsPerQuarter
            events.add(
                WriteEvent(
                    tempo.tick,
                    0,
                    byteArrayOf(
                        0xff.toByte(),
                        0x51,
                        0x03,
                        ((value ushr 16) and 0xff).toByte(),
                        ((value ushr 8) and 0xff).toByte(),
                        (value and 0xff).toByte(),
                    ),
                ),
            )
        }
        for (meter in config.timeSignatureEvents) {
            var exponent = 0
            var denominator = meter.denominator
            while (denominator > 1) {
                denominator = denominator shr 1
                exponent++
            }
            events.add(
                WriteEvent(
                    meter.tick,
                    0,
                    byteArrayOf(
                        0xff.toByte(),
                        0x58,
                        0x04,
                        (meter.numerator and 0xff).toByte(),
                        (exponent and 0xff).toByte(),
                        24,
                        8,
                    ),
                ),
            )
        }
        for (note in config.notes) {
            events.add(
                WriteEvent(
                    note.startTick,
                    2,
                    byteArrayOf(0x90.toByte(), (note.pitch and 0xff).toByte(), 100),
                ),
            )
            events.add(
                WriteEvent(
                    note.endTick,
                    1,
                    byteArrayOf(0x80.toByte(), (note.pitch and 0xff).toByte(), 0),
                ),
            )
        }
        events.sortWith(compareBy<WriteEvent> { it.tick }.thenBy { it.priority })
        val track = ArrayList<Byte>()
        var previousTick = 0
        for (event in events) {
            track.addAll(vlq(event.tick - previousTick).toList())
            track.addAll(event.bytes.toList())
            previousTick = event.tick
        }
        track.addAll(byteArrayOf(0, 0xff.toByte(), 0x2f, 0).toList())
        val output = ArrayList<Byte>(14 + 8 + track.size)
        output.addAll(ascii("MThd").toList())
        output.addAll(u32(6).toList())
        output.addAll(byteArrayOf(0, 0, 0, 1).toList())
        output.addAll(
            byteArrayOf(
                ((config.ticksPerQuarter ushr 8) and 0xff).toByte(),
                (config.ticksPerQuarter and 0xff).toByte(),
            ).toList(),
        )
        output.addAll(ascii("MTrk").toList())
        output.addAll(u32(track.size).toList())
        output.addAll(track)
        return output.toByteArray()
    }

    private fun dedupeTempo(source: List<TempoEvent>): List<TempoEvent> {
        val values = LinkedHashMap<Int, TempoEvent>()
        for (event in source) values[event.tick] = event
        return values.values.sortedBy { it.tick }
    }

    private fun dedupeMeter(source: List<TimeSignatureEvent>): List<TimeSignatureEvent> {
        val values = LinkedHashMap<Int, TimeSignatureEvent>()
        for (event in source) values[event.tick] = event
        return values.values.sortedBy { it.tick }
    }

    private fun u32(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xff).toByte(),
        ((value ushr 16) and 0xff).toByte(),
        ((value ushr 8) and 0xff).toByte(),
        (value and 0xff).toByte(),
    )

    /** MIDI 变长量（VLQ）编码；与 Dart `_vlq` 相同的位移算法。 */
    private fun vlq(value: Int): ByteArray {
        var remaining = value
        var buffer = remaining and 0x7f
        while (true) {
            remaining = remaining shr 7
            if (remaining <= 0) break
            buffer = buffer shl 8
            buffer = buffer or ((remaining and 0x7f) or 0x80)
        }
        val bytes = ArrayList<Byte>()
        while (true) {
            bytes.add((buffer and 0xff).toByte())
            if ((buffer and 0x80) == 0) break
            buffer = buffer shr 8
        }
        return bytes.toByteArray()
    }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    private class WriteEvent(val tick: Int, val priority: Int, val bytes: ByteArray)

    private class Reader(private val bytes: ByteArray) {
        var position = 0
        val length: Int get() = bytes.size

        fun u8(): Int {
            if (position >= length) throw MidiFormatException("MIDI 文件意外结束")
            return bytes[position++].toInt() and 0xff
        }

        fun u16(): Int = (u8() shl 8) or u8()

        fun u32(): Long =
            (u8().toLong() shl 24) or (u8().toLong() shl 16) or (u8().toLong() shl 8) or u8().toLong()

        fun ascii(count: Int): String = String(take(count), Charsets.US_ASCII)

        fun take(count: Int): ByteArray {
            if (count < 0 || position.toLong() + count > length.toLong()) {
                throw MidiFormatException("MIDI 数据长度越界")
            }
            val value = bytes.copyOfRange(position, position + count)
            position += count
            return value
        }

        fun skip(count: Long) {
            if (count < 0 || count > Int.MAX_VALUE) throw MidiFormatException("MIDI 数据长度越界")
            take(count.toInt())
        }

        fun vlq(): Int {
            var value = 0
            for (i in 0 until 4) {
                val byte = u8()
                value = (value shl 7) or (byte and 0x7f)
                if ((byte and 0x80) == 0) return value
            }
            throw MidiFormatException("MIDI VLQ 超过四字节")
        }
    }
}
