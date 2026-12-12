package asia.pieblock.app.music

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import asia.pieblock.app.shell.AppController
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import kotlin.math.max

/**
 * 音乐页的编辑状态：当前子页、工具、吸附、缩放、选区、剪贴板、撤销栈、
 * 播放头、视窗滚动偏移等。
 *
 * 单独抽出来是为了让 `MusicScreen` 的各个子页（卷帘/谱面/检查/代码）共享同一份
 * 状态；改工程数据一律通过 [commitMusicConfig] 写回 [AppController]，页面不直接
 * 改 [asia.pieblock.app.shell.AppState]。
 */
enum class MusicTab(val label: String) {
    /** 钢琴卷帘编辑器。 */
    Roll("钢琴卷帘"),

    /** OLED 五线谱 + 蜂鸣器试听。 */
    Preview("谱面与试听"),

    /** 校验器结果与工程摘要。 */
    Review("检查与摘要"),

    /** 生成代码（音乐 main.c）。 */
    Code("生成代码"),
}

/** 卷帘拖动中的框选矩形（内容坐标）。 */
@Stable
class MusicEditorState {
    /** 当前子页（默认卷帘）。 */
    var tab by mutableStateOf(MusicTab.Roll)

    /** 当前工具。 */
    var tool by mutableStateOf(MusicTool.Select)

    /** 吸附档位（每四分音符切几份；0 = 不吸附）。 */
    var snapDivisor by mutableStateOf(4)

    /** 横向缩放（0.5…3）。 */
    var zoom by mutableStateOf(1f)

    /** 播放视窗跟随模式。 */
    var viewportMode by mutableStateOf(MusicViewportMode.Paged)

    /** 当前选中的音符 id。 */
    var selectedIds by mutableStateOf<Set<String>>(emptySet())

    /** 多选剪贴板（起始 tick 已归一化到最小时刻）。 */
    var clipboard by mutableStateOf<List<MusicNote>>(emptyList())

    /** 播放头 tick（停止时也可以手动拖动定位）。 */
    var playheadTick by mutableStateOf(0)

    /** 循环预览开关（下次播放生效）。 */
    var loopPreview by mutableStateOf(false)

    /** 五线谱预览的强制谱号：`null` = 自动。 */
    var forceClef by mutableStateOf<Int?>(null)

    /** 卷帘横向滚动偏移（像素）。 */
    var panX by mutableStateOf(0f)

    /** 卷帘纵向滚动偏移（像素）。 */
    var panY by mutableStateOf(0f)

    /** 卷帘视窗尺寸（像素，由 `onSizeChanged` 写入；跟随播放头用）。 */
    var viewportWidth by mutableStateOf(0f)
    var viewportHeight by mutableStateOf(0f)

    /** 拖动中的框选矩形（内容坐标）；`null` 表示没有框选。 */
    var marquee by mutableStateOf<MusicContentRect?>(null)

    /** MIDI 多轨道导入时待选择的轨道；`null` 表示不显示选轨弹窗。 */
    var midiTrackChoice by mutableStateOf<MidiTrackChoice?>(null)

    /** 撤销/重做栈。 */
    val undoHistory: MusicUndoHistory = MusicUndoHistory()

    /** 当前是否处于播放（由播放状态同步到这里，供工具栏/子页共用）。 */
    var isPlaying by mutableStateOf(false)

    /** 按当前缩放换算卷帘几何。 */
    fun metrics(config: MusicConfig, rowHeightPx: Float): MusicRollMetrics = MusicRollMetrics(
        ticksPerQuarter = config.ticksPerQuarter.coerceAtLeast(1),
        pixelsPerQuarter = MusicRollMetrics.pixelsPerQuarterFor(zoom),
        rowHeight = rowHeightPx,
    )

    /** 当前吸附格 tick 数。 */
    fun snapTicks(config: MusicConfig): Int = MusicEdit.snapTicks(config, snapDivisor)

    /** 生成新音符 id（时间戳 + 序号，保证同一次操作内不重复）。 */
    fun newNoteId(serial: Int = 0): String = "n${System.nanoTime()}_$serial"

    /** 把选区限制在仍存在的音符上（撤销/删除后调用）。 */
    fun pruneSelection(config: MusicConfig) {
        val next = MusicEdit.pruneSelection(selectedIds, config)
        if (next !== selectedIds) selectedIds = next
    }

    /** 全选。 */
    fun selectAll(config: MusicConfig) {
        selectedIds = MusicEdit.allNoteIds(config)
    }

    /** 清空选区。 */
    fun clearSelection() {
        if (selectedIds.isNotEmpty()) selectedIds = emptySet()
    }

    /** 把播放头夹到卷帘内容范围。 */
    fun clampPlayhead(config: MusicConfig) {
        val limit = max(config.ticksPerQuarter.coerceAtLeast(1) * 4, MusicEdit.timelineTicks(config))
        if (playheadTick > limit) playheadTick = limit
        if (playheadTick < 0) playheadTick = 0
    }

    /** 视窗尺寸变化时重算滚动偏移的上限。 */
    fun clampScroll(config: MusicConfig, metrics: MusicRollMetrics) {
        val maxPanX = max(0f, metrics.contentWidth(config) - viewportWidth)
        val maxPanY = max(0f, metrics.contentHeight - viewportHeight)
        panX = clampPanX(panX, maxPanX)
        panY = clampPanY(panY, maxPanY)
    }
}

/**
 * 提交一次配置修改：记录撤销快照后经控制器写回工程。
 *
 * @return 是否真的写入（配置相同/没有工程时返回 `false`）。
 */
internal fun commitMusicConfig(
    editor: MusicEditorState,
    controller: AppController,
    next: MusicConfig,
    history: Boolean = true,
): Boolean {
    val current = controller.state.document?.musicConfig ?: return false
    if (current == next) return false
    if (history) editor.undoHistory.record(current)
    controller.updateConfig(next)
    return true
}

/** 撤销一步（恢复上一份配置并修剪选区）。 */
internal fun undoMusicEdit(editor: MusicEditorState, controller: AppController): Boolean {
    val current = controller.state.document?.musicConfig ?: return false
    val previous = editor.undoHistory.undo(current) ?: return false
    controller.updateConfig(previous)
    editor.pruneSelection(previous)
    return true
}

/** 重做一步。 */
internal fun redoMusicEdit(editor: MusicEditorState, controller: AppController): Boolean {
    val current = controller.state.document?.musicConfig ?: return false
    val next = editor.undoHistory.redo(current) ?: return false
    controller.updateConfig(next)
    editor.pruneSelection(next)
    return true
}

/**
 * 整体替换音乐配置（MIDI 导入等）：记录撤销快照，清空选区并把播放头归零。
 *
 * 与 [commitMusicConfig] 的差别在于“换了整首曲子”后选区/播放头不再有意义。
 */
internal fun replaceMusicConfig(
    editor: MusicEditorState,
    controller: AppController,
    next: MusicConfig,
) {
    if (!commitMusicConfig(editor, controller, next)) return
    editor.clearSelection()
    editor.playheadTick = 0
    editor.panX = 0f
}
