package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote

/**
 * 音乐编辑器 UI 的一次性数据快照。
 *
 * 把「卷帘显示 / 试听播放 / 五线谱预览 / 重叠提示」需要的派生数据一次算好，
 * UI 每帧只需读字段，不必重复跑裁决：
 *
 * ```kotlin
 * // Compose / Flutter 侧（示例）：
 * val editor = remember(config) { musicEditorData(config) }
 * // 1) 钢琴卷帘：editor.noteCoverages 决定每个音符是正常/灰色/被打断；
 * // 2) 试听：BuzzerPreview.renderMusicPreviewWav(config)，或直接按 segments 播放；
 * // 3) 五线谱预览：editor.staffFrame(playIndex)（见 [StaffFrame]）；
 * // 4) 工具栏：editor.overlapCount 显示「N 处重叠」，editor.totalDurationMs 显示总时长。
 * ```
 */
data class MusicEditorData(
    val config: MusicConfig,
    /** 每个原始音符的单声部覆盖区间（`null` = 整段不发声，卷帘里显示灰色）。 */
    val noteCoverages: List<MusicNoteCoverage>,
    /** 裁决后的单声部发声区间（按起始 tick 升序、互不重叠）。 */
    val soundingSpans: List<MusicSoundingSpan>,
    /** 蜂鸣器片段（相邻同音高已合并；`pitch == null` 为静音）。 */
    val segments: List<MusicSegment>,
    /** 重叠处数（同时活动音符 ≥ 2 的极大区间个数）。 */
    val overlapCount: Int,
    /** 播放总时长（毫秒，= 各片段时长之和，与试听 WAV 一致）。 */
    val totalDurationMs: Int,
    /** 五线谱显示歌曲（与固件代码生成同源）。 */
    val staffSong: StaffSongData,
) {
    /** 是否至少有一个真正发声的音（空工程/全是休止为 false）。 */
    val hasSoundingNotes: Boolean get() = segments.any { it.pitch != null }

    /** 渲染某一帧五线谱的版面数据（`index` 为播放头/选中事件下标）。 */
    fun staffFrame(index: Int): StaffFrame = staffFrame(staffSong, index)
}

/** 单个音符在单声部裁决后的覆盖情况。 */
data class MusicNoteCoverage(
    val note: MusicNote,
    /** 实际发声区间；`null` = 该音符整段不发声。 */
    val span: MusicSoundingSpan?,
) {
    /** 卷帘里显示灰色的音符（和弦输家 / 被完全压住的音符）。 */
    val isSilent: Boolean get() = span == null

    /** 发声区间被后起始音符打断（卷帘里尾巴显示灰色）。 */
    val isTruncated: Boolean get() = span != null && span.endTick < note.endTick

    /** 实际发声 tick 数（未被裁决掉时等于音符时值）。 */
    val soundingTicks: Int get() = span?.durationTicks ?: 0
}

/**
 * 计算音乐编辑器 UI 的完整数据快照。
 *
 * 与 Dart `music_editor.dart` 的 `_resolutionSpans` / `_resolutionOverlaps` 语义一致：
 * 裁决结果一次算好，UI 只读。
 */
fun musicEditorData(config: MusicConfig): MusicEditorData {
    val spans = MusicTimeline.soundingSpans(config)
    val spanByNoteId = HashMap<String, MusicSoundingSpan>(spans.size)
    for (span in spans) {
        // 同一音符最多只有一段发声区间；id 重复时保底取第一段。
        spanByNoteId.putIfAbsent(span.noteId, span)
    }
    val coverages = config.notes.map { note ->
        MusicNoteCoverage(note = note, span = spanByNoteId[note.id])
    }
    val segments = MusicTimeline.segments(config)
    return MusicEditorData(
        config = config,
        noteCoverages = coverages,
        soundingSpans = spans,
        segments = segments,
        overlapCount = MusicTimeline.overlapCount(config),
        totalDurationMs = segments.sumOf { it.durationMs },
        staffSong = buildStaffSong(config),
    )
}
