@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package asia.pieblock.app.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.music.MusicTimeline
import asia.pieblock.core.music.musicEditorData
import asia.pieblock.core.music.staffKeySignatureOptions
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.MenuEntry
import asia.pieblock.ui.kit.PieBlockDropdownMenu
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.MonoFontFamily
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 钢琴卷帘编辑页（M3E 风格深色网格，与 Flutter `music_editor.dart` 对齐）。
 *
 * 布局：工具栏（导入/导出、撤销/重做、工具、吸附、重叠策略、调号、速度/拍号、
 * 播放、视窗跟随、缩放）→ 事件栏 + 钢琴键 + 卷帘网格 → 状态栏。
 *
 * 交互：
 * - 选择：点音符单选、Ctrl+点击加减选、空白处拖动框选、拖动已选音符整组平移；
 * - 缩放时值：单选音符时从右缘热区拖动；
 * - 画笔：空白处按下即落笔（默认一个吸附格），向右拖即调时值；
 * - 删除：点中即删，按住拖动可连续删除；
 * - 平移：中键拖动或“平移”工具；
 * - 滚轮：纵向滚动、Shift+滚轮横向、Ctrl+滚轮以指针为中心缩放；
 * - 快捷键：Ctrl+A/C/V/Z/Y、Delete、方向键微调、空格播放/停止、Esc 取消选择。
 *
 * 灰色显示：真正发声的区间来自 `musicEditorData.noteCoverages`（与蜂鸣器/五线谱
 * /固件同源）；不发声的音符整段灰、被打断的尾巴灰，和 `MusicTimeline` 裁决一致。
 */
@Composable
internal fun MusicEditorPane(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
    editor: MusicEditorState,
    playback: MusicPlaybackState,
) {
    val density = LocalDensity.current
    val rowHeightPx = with(density) { ROLL_ROW_HEIGHT.toPx() }
    val metrics = remember(config.ticksPerQuarter, editor.zoom, rowHeightPx) {
        editor.metrics(config, rowHeightPx)
    }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) { /* 未挂载时忽略 */ }
    }
    LaunchedEffect(config, editor.zoom, editor.viewportWidth, editor.viewportHeight) {
        editor.clampScroll(config, metrics)
    }

    Column(
        Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                handleMusicKey(event, config, editor, controller, playback)
            },
    ) {
        MusicToolbar(
            state = state,
            controller = controller,
            config = config,
            editor = editor,
            playback = playback,
        )
        Hairline(alpha = 0.5f)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            PianoRoll(
                config = config,
                editor = editor,
                controller = controller,
                metrics = metrics,
                playback = playback,
                focusRequester = focusRequester,
            )
        }
        Hairline(alpha = 0.35f)
        MusicRollStatusBar(config = config, editor = editor)
    }
}

// ---------------------------------------------------------------------------
// 工具栏
// ---------------------------------------------------------------------------

@Composable
private fun MusicToolbar(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
    editor: MusicEditorState,
    playback: MusicPlaybackState,
) {
    val scope = rememberCoroutineScope()
    val data = remember(config) { musicEditorData(config) }

    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveButton(
                text = "导入 MIDI",
                onClick = { MusicMidiActions.importMidi(scope, state, controller, editor) },
                variant = ExpressiveButtonVariant.Tonal,
                leadingIcon = Icons.Default.FileOpen,
            )
            ExpressiveButton(
                text = "导出 MIDI",
                onClick = { MusicMidiActions.exportMidi(scope, state, controller, config) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.SaveAlt,
            )
            ExpressiveButton(
                text = "导出 WAV",
                onClick = { MusicMidiActions.exportWav(scope, state, controller, config) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.GraphicEq,
            )
            IconActionButton(
                icon = Icons.AutoMirrored.Filled.Undo,
                contentDescription = "撤销 Ctrl+Z",
                enabled = editor.undoHistory.canUndo,
                onClick = { undoMusicEdit(editor, controller) },
            )
            IconActionButton(
                icon = Icons.AutoMirrored.Filled.Redo,
                contentDescription = "重做 Ctrl+Y",
                enabled = editor.undoHistory.canRedo,
                onClick = { redoMusicEdit(editor, controller) },
            )
            HGap(AppSpacing.Xs)
            ConnectedButtonGroup(
                segments = listOf(
                    ConnectedSegment(MusicTool.Select, "选择"),
                    ConnectedSegment(MusicTool.Pencil, "画笔"),
                    ConnectedSegment(MusicTool.Erase, "删除"),
                    ConnectedSegment(MusicTool.Pan, "平移"),
                ),
                selected = editor.tool,
                onSelect = { editor.tool = it },
            )
            HGap(AppSpacing.Xs)
            ToolbarMenuButton(
                label = "吸附 ${MusicEditLimits.snapLabel(editor.snapDivisor)}",
                entries = MusicEditLimits.SNAP_DIVISORS.map { divisor ->
                    MenuEntry(
                        label = MusicEditLimits.snapLabel(divisor),
                        onClick = { editor.snapDivisor = divisor },
                        trailingIcon = if (divisor == editor.snapDivisor) Icons.Default.Check else null,
                    )
                },
            )
            ToolbarMenuButton(
                label = "重叠：${config.overlapMode.label}",
                entries = MusicOverlapMode.entries.map { mode ->
                    MenuEntry(
                        label = mode.label,
                        onClick = {
                            commitMusicConfig(editor, controller, config.copy(overlapMode = mode))
                        },
                        trailingIcon = if (mode == config.overlapMode) Icons.Default.Check else null,
                    )
                },
            )
            FilterChip(
                selected = config.newNoteInterrupts,
                onClick = {
                    commitMusicConfig(
                        editor,
                        controller,
                        config.copy(newNoteInterrupts = !config.newNoteInterrupts),
                    )
                },
                label = { Text("新音符打断") },
            )
            ToolbarMenuButton(
                label = "调号：${staffKeySignatureOptions.firstOrNull { it.fifths == config.keySignatureFifths }?.label ?: "C 大调 / A 小调"}",
                entries = staffKeySignatureOptions.map { option ->
                    MenuEntry(
                        label = option.label,
                        onClick = {
                            commitMusicConfig(
                                editor,
                                controller,
                                config.copy(keySignatureFifths = option.fifths),
                            )
                        },
                        trailingIcon = if (option.fifths == config.keySignatureFifths) {
                            Icons.Default.Check
                        } else {
                            null
                        },
                    )
                },
            )
            TempoMeterMenuButton(
                config = config,
                editor = editor,
                controller = controller,
            )
            if (data.overlapCount > 0) {
                PillTag(
                    text = "${data.overlapCount} 处重叠",
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            HGap(AppSpacing.Xs)
            ExpressiveButton(
                text = if (playback.isPlaying) "停止" else "播放",
                onClick = {
                    if (playback.isPlaying) {
                        playback.stop()
                    } else {
                        playback.loop = editor.loopPreview
                        playback.play(config)
                    }
                },
                variant = ExpressiveButtonVariant.Filled,
                leadingIcon = if (playback.isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
            )
            FilterChip(
                selected = editor.loopPreview,
                onClick = { editor.loopPreview = !editor.loopPreview },
                label = { Text("循环预览") },
            )
            ConnectedButtonGroup(
                segments = listOf(
                    ConnectedSegment(MusicViewportMode.Fixed, "固定"),
                    ConnectedSegment(MusicViewportMode.Paged, "逐页"),
                    ConnectedSegment(MusicViewportMode.Anchored, "跟随"),
                ),
                selected = editor.viewportMode,
                onSelect = { editor.viewportMode = it },
            )
            Row(
                modifier = Modifier.widthIn(min = 160.dp, max = 220.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
            ) {
                Text(
                    text = "缩放 ${(editor.zoom * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val zoomState = remember {
                    SliderState(
                        value = editor.zoom,
                        steps = 0,
                        trackRange = MusicRollMetrics.MIN_ZOOM..MusicRollMetrics.MAX_ZOOM,
                    )
                }
                LaunchedEffect(editor.zoom) {
                    if (zoomState.value != editor.zoom) zoomState.value = editor.zoom
                }
                Slider(
                    state = zoomState,
                    onValueChange = { editor.zoom = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (playback.error != null) {
            VGap(AppSpacing.Xs)
            Text(
                text = playback.error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** 下拉菜单按钮：只读当前值 + 点击展开菜单（工具栏用小控件）。 */
@Composable
private fun ToolbarMenuButton(
    label: String,
    entries: List<MenuEntry>,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ExpressiveButton(
            text = label,
            onClick = { expanded = true },
            variant = ExpressiveButtonVariant.Outlined,
            enabled = enabled,
        )
        PieBlockDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            entries = entries,
        )
    }
}

/** 速度/拍号事件菜单：列出现有事件（点击编辑）并提供“添加”。 */
@Composable
private fun TempoMeterMenuButton(
    config: MusicConfig,
    editor: MusicEditorState,
    controller: AppController,
) {
    var expanded by remember { mutableStateOf(false) }
    var tempoDialog by remember { mutableStateOf<TempoMeterDialogTarget?>(null) }
    Box {
        ExpressiveButton(
            text = "速度/拍号",
            onClick = { expanded = true },
            variant = ExpressiveButtonVariant.Outlined,
            leadingIcon = Icons.Default.Speed,
        )
        PieBlockDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            entries = buildList {
                config.tempoEvents.forEach { event ->
                    add(
                        MenuEntry(
                            label = "速度 · Tick ${event.tick} · ${formatBpm(event.microsecondsPerQuarter)} BPM",
                            onClick = {
                                tempoDialog = TempoMeterDialogTarget.Tempo(event)
                            },
                        ),
                    )
                }
                config.timeSignatureEvents.forEach { event ->
                    add(
                        MenuEntry(
                            label = "拍号 · Tick ${event.tick} · ${event.numerator}/${event.denominator}",
                            onClick = {
                                tempoDialog = TempoMeterDialogTarget.Meter(event)
                            },
                        ),
                    )
                }
                add(
                    MenuEntry(
                        label = "添加速度事件（播放头 Tick ${editor.playheadTick}）",
                        onClick = {
                            tempoDialog = TempoMeterDialogTarget.Tempo(null)
                        },
                        leadingIcon = Icons.Default.Add,
                    ),
                )
                add(
                    MenuEntry(
                        label = "添加拍号事件（播放头 Tick ${editor.playheadTick}）",
                        onClick = {
                            tempoDialog = TempoMeterDialogTarget.Meter(null)
                        },
                        leadingIcon = Icons.Default.Add,
                    ),
                )
            },
        )
    }
    tempoDialog?.let { target ->
        when (target) {
            is TempoMeterDialogTarget.Tempo -> TempoEventDialog(
                existing = target.event,
                suggestedTick = editor.playheadTick,
                onDismiss = { tempoDialog = null },
                onSave = { event ->
                    tempoDialog = null
                    if (event == null) return@TempoEventDialog
                    val rest = config.tempoEvents.filter { it.tick != event.tick }
                    commitMusicConfig(
                        editor,
                        controller,
                        config.copy(tempoEvents = (rest + event).sortedBy { it.tick }),
                    )
                },
            )
            is TempoMeterDialogTarget.Meter -> MeterEventDialog(
                existing = target.event,
                suggestedTick = editor.playheadTick,
                onDismiss = { tempoDialog = null },
                onSave = { event ->
                    tempoDialog = null
                    if (event == null) return@MeterEventDialog
                    val rest = config.timeSignatureEvents.filter { it.tick != event.tick }
                    commitMusicConfig(
                        editor,
                        controller,
                        config.copy(
                            timeSignatureEvents = (rest + event).sortedBy { it.tick },
                        ),
                    )
                },
            )
        }
    }
}

/** 速度/拍号弹窗的目标。 */
private sealed interface TempoMeterDialogTarget {
    data class Tempo(val event: TempoEvent?) : TempoMeterDialogTarget
    data class Meter(val event: TimeSignatureEvent?) : TempoMeterDialogTarget
}

// ---------------------------------------------------------------------------
// 卷帘
// ---------------------------------------------------------------------------

@Composable
private fun PianoRoll(
    config: MusicConfig,
    editor: MusicEditorState,
    controller: AppController,
    metrics: MusicRollMetrics,
    playback: MusicPlaybackState,
    focusRequester: FocusRequester,
) {
    val textMeasurer = rememberTextMeasurer()
    val data = remember(config) { musicEditorData(config) }
    val paint = remember(config, editor.zoom) { PianoRollPainter(config, data, metrics, editor) }
    val latestConfig by rememberUpdatedState(config)
    val latestMetrics by rememberUpdatedState(metrics)
    // 首帧把视窗纵向居中到 C4：打开工程就能看到中音区，不用先手动滚动。
    var initialPitchCentered by remember { mutableStateOf(false) }
    LaunchedEffect(editor.viewportHeight, metrics.rowHeight, editor.zoom) {
        if (initialPitchCentered || editor.viewportHeight <= 0f) return@LaunchedEffect
        val maxPanY = max(0f, metrics.contentHeight - editor.viewportHeight)
        editor.panY = clampPanY(metrics.yOfPitch(60) - editor.viewportHeight / 2f, maxPanY)
        initialPitchCentered = true
    }

    Row(Modifier.fillMaxSize()) {
        PianoKeys(
            metrics = metrics,
            editor = editor,
            playback = playback,
            modifier = Modifier
                .width(MusicRollMetrics.KEYS_WIDTH.dp)
                .fillMaxHeight()
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val delta = event.changes.first().scrollDelta.y
                    val maxPanY = max(0f, metrics.contentHeight - editor.viewportHeight)
                    editor.panY = clampPanY(editor.panY - delta * ROLL_WHEEL_STEP * 2, maxPanY)
                },
        )
        Column(Modifier.weight(1f).fillMaxHeight()) {
            EventLane(
                config = config,
                editor = editor,
                metrics = metrics,
                textMeasurer = textMeasurer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MusicRollMetrics.EVENT_LANE_HEIGHT.dp)
                    .onPointerEvent(PointerEventType.Scroll) { event ->
                        val delta = event.changes.first().scrollDelta.y
                        val maxPanX = max(0f, metrics.contentWidth(config) - editor.viewportWidth)
                        editor.panX = clampPanX(editor.panX - delta * ROLL_WHEEL_STEP, maxPanX)
                    },
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .background(RollColors.rollDark)
                    .onSizeChanged { size ->
                        editor.viewportWidth = size.width.toFloat().coerceAtLeast(1f)
                        editor.viewportHeight = size.height.toFloat().coerceAtLeast(1f)
                    }
                    .onPointerEvent(PointerEventType.Scroll) { event ->
                        handleRollScroll(event, config, editor, metrics)
                    }
                    .pointerInput(Unit) {
                        pianoRollGestures(
                            config = { controller.state.document?.musicConfig ?: latestConfig },
                            metrics = { latestMetrics },
                            editor = editor,
                            controller = controller,
                            focusRequester = focusRequester,
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    paint.drawRoll(this, textMeasurer)
                }
            }
        }
    }
}

/** 卷帘深色配色（与 Flutter 参考实现一致，浅色主题下也保持 DAW 深底）。 */
private object RollColors {
    val rollDark = Color(0xFF20252B)
    val rollLight = Color(0xFF2B3138)
    val keysDark = Color(0xFF111418)
    val keysWhite = Color(0xFFD7DCE1)
    val keysActive = Color(0xFFFFC857)
    val gridBar = Color(0x55FFFFFF)
    val gridBeat = Color(0x22FFFFFF)
    val gridRow = Color(0x0FFFFFFF)
    val muted = Color(0xFF59626C)
    val active = Color(0xFF02ACC0)
    val activeSelected = Color(0xFFFFC857)
    val border = Color(0x40FFFFFF)
    val borderSelected = Color(0xBFFFFFFF)
    val playhead = Color(0xFFEF685D)
    val laneBackground = Color(0xFF171B20)
    val tempoLabel = Color(0xFFFFB74D)
    val meterLabel = Color(0xFF4FC3F7)
    val barLabel = Color(0xBFFFFFFF)
    val selectionFill = Color(0x3329B6F6)
    val selectionBorder = Color(0xFF29B6F6)
}

private val ROLL_ROW_HEIGHT = 18.dp
private const val ROLL_WHEEL_STEP = 48f

/** 卷帘/事件栏绘制：由配置、裁决结果、几何参数决定，纯 UI 绘制。 */
private class PianoRollPainter(
    private val config: MusicConfig,
    private val data: asia.pieblock.core.music.MusicEditorData,
    private val metrics: MusicRollMetrics,
    private val editor: MusicEditorState,
) {
    private val gridLines: List<MusicGridLine> by lazy {
        MusicTimelineGrid.lines(config, MusicEdit.timelineTicks(config))
    }

    /** 画卷帘本体：行背景 → 网格 → 音符（灰底 + 发声彩色覆盖 + 边框）→ 播放头 → 框选。 */
    fun drawRoll(scope: androidx.compose.ui.graphics.drawscope.DrawScope, textMeasurer: androidx.compose.ui.text.TextMeasurer) {
        val panX = editor.panX
        val panY = editor.panY
        val width = scope.size.width
        val height = scope.size.height
        // 1) 行背景（黑键行更暗）。
        for (pitch in MusicEditLimits.MIN_PITCH..MusicEditLimits.MAX_PITCH) {
            val top = metrics.yOfPitch(pitch) - panY
            if (top > height || top + metrics.rowHeight < 0) continue
            scope.drawRect(
                color = if (isBlackPitch(pitch)) RollColors.rollDark else RollColors.rollLight,
                topLeft = Offset(0f, top),
                size = Size(width, metrics.rowHeight),
            )
        }
        // 2) 竖向网格：可见范围内只画拍线/小节线。
        val startTick = metrics.tickAtX(panX).coerceAtLeast(0)
        val endTick = metrics.tickAtX(panX + width)
        for (line in gridLines) {
            if (line.tick < startTick - metrics.ticksPerQuarter || line.tick > endTick) continue
            val x = metrics.xOfTick(line.tick) - panX
            scope.drawLine(
                color = if (line.bar) RollColors.gridBar else RollColors.gridBeat,
                start = Offset(x, 0f),
                end = Offset(x, height),
                strokeWidth = if (line.bar) 1.6f else 1f,
            )
        }
        // 3) 音符：先铺灰底，再叠发声区间，最后画选中边框。
        for (coverage in data.noteCoverages) {
            val note = coverage.note
            val body = metrics.bodyOf(note)
            val left = body.left - panX
            if (left > width || left + body.width < 0) continue
            scope.drawRoundRect(
                color = RollColors.muted,
                topLeft = Offset(left, body.top - panY),
                size = Size(body.width, body.height),
                cornerRadius = CornerRadius(3f),
            )
        }
        for (coverage in data.noteCoverages) {
            val span = coverage.span ?: continue
            val note = coverage.note
            val body = metrics.bodyOf(note)
            val spanLeft = metrics.xOfTick(span.startTick) - panX
            val spanRight = metrics.xOfTick(span.endTick) - panX
            val left = max(spanLeft, body.left - panX)
            val right = minOf(spanRight, body.left + body.width - panX)
            if (right <= left) continue
            if (right < -4f || left > width + 4f) continue
            val whole = span.startTick == note.startTick && span.endTick == note.endTick
            scope.drawRoundRect(
                color = if (note.id in editor.selectedIds) {
                    RollColors.activeSelected
                } else {
                    RollColors.active
                },
                topLeft = Offset(left, body.top - panY),
                size = Size(right - left, body.height),
                cornerRadius = CornerRadius(if (whole) 3f else 1.5f),
            )
        }
        for (note in config.notes) {
            val body = metrics.bodyOf(note)
            val left = body.left - panX
            if (left > width || left + body.width < 0) continue
            val selected = note.id in editor.selectedIds
            scope.drawRoundRect(
                color = if (selected) RollColors.borderSelected else RollColors.border,
                topLeft = Offset(left, body.top - panY),
                size = Size(body.width, body.height),
                cornerRadius = CornerRadius(3f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = if (selected) 1.6f else 1f,
                ),
            )
        }
        // 4) 播放头。
        val playheadX = metrics.xOfTick(editor.playheadTick) - panX
        if (playheadX >= -2f && playheadX <= width + 2f) {
            scope.drawLine(
                color = RollColors.playhead,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, height),
                strokeWidth = 2f,
            )
        }
        // 5) 框选。
        val marquee = editor.marquee
        if (marquee != null) {
            val left = marquee.left - panX
            val top = marquee.top - panY
            val w = marquee.right - marquee.left
            val h = marquee.bottom - marquee.top
            scope.drawRect(
                color = RollColors.selectionFill,
                topLeft = Offset(left, top),
                size = Size(w, h),
            )
            scope.drawRect(
                color = RollColors.selectionBorder,
                topLeft = Offset(left, top),
                size = Size(w, h),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f),
            )
        }
        // 6) 左上角提示（没有音符时）。
        if (config.notes.isEmpty()) {
            scope.drawText(
                textMeasurer = textMeasurer,
                text = "点击「画笔」工具在网格上落笔，或导入 MIDI",
                topLeft = Offset(16f, 16f),
                style = TextStyle(color = Color(0x88FFFFFF), fontSize = 12.sp),
            )
        }
    }

    /** 画时间轴/事件栏：拍线、小节号、速度/拍号标签、播放头。 */
    fun drawLane(scope: androidx.compose.ui.graphics.drawscope.DrawScope, textMeasurer: androidx.compose.ui.text.TextMeasurer) {
        val width = scope.size.width
        val height = scope.size.height
        scope.drawRect(color = RollColors.laneBackground, topLeft = Offset.Zero, size = Size(width, height))
        val startTick = metrics.tickAtX(editor.panX).coerceAtLeast(0)
        val endTick = metrics.tickAtX(editor.panX + width)
        val barLines = ArrayList<MusicGridLine>()
        for (line in gridLines) {
            if (line.tick < startTick || line.tick > endTick) continue
            barLines.add(line)
            val x = metrics.xOfTick(line.tick) - editor.panX
            scope.drawLine(
                color = if (line.bar) RollColors.gridBar else RollColors.gridBeat,
                start = Offset(x, 0f),
                end = Offset(x, height),
                strokeWidth = if (line.bar) 1.6f else 1f,
            )
            if (line.bar) {
                val barTicks = MusicEdit.barTicks(MusicEdit.meterAtTick(config, line.tick), config.ticksPerQuarter)
                val barPx = metrics.xOfTick(barTicks)
                if (barPx >= 30f) {
                    scope.drawText(
                        textMeasurer = textMeasurer,
                        text = line.barIndex.toString(),
                        topLeft = Offset(x + 3f, 3f),
                        style = TextStyle(
                            color = RollColors.barLabel,
                            fontSize = 9.sp,
                            fontFamily = MonoFontFamily,
                        ),
                    )
                }
            }
        }
        for (event in config.tempoEvents) {
            val x = metrics.xOfTick(event.tick) - editor.panX
            if (x < -60f || x > width) continue
            scope.drawText(
                textMeasurer = textMeasurer,
                text = "${formatBpm(event.microsecondsPerQuarter)} BPM",
                topLeft = Offset(x + 4f, 18f),
                style = TextStyle(color = RollColors.tempoLabel, fontSize = 9.sp),
            )
        }
        for (event in config.timeSignatureEvents) {
            val x = metrics.xOfTick(event.tick) - editor.panX
            if (x < -60f || x > width) continue
            scope.drawText(
                textMeasurer = textMeasurer,
                text = "${event.numerator}/${event.denominator}",
                topLeft = Offset(x + 4f, 31f),
                style = TextStyle(color = RollColors.meterLabel, fontSize = 9.sp),
            )
        }
        val playheadX = metrics.xOfTick(editor.playheadTick) - editor.panX
        if (playheadX >= -2f && playheadX <= width + 2f) {
            scope.drawLine(
                color = RollColors.playhead,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, height),
                strokeWidth = 2f,
            )
        }
        scope.drawLine(
            color = Color(0x40FFFFFF),
            start = Offset(0f, height - 1f),
            end = Offset(width, height - 1f),
            strokeWidth = 1f,
        )
    }
}

/** 顶部事件栏：点击可把播放头放到该 tick。 */
@Composable
private fun EventLane(
    config: MusicConfig,
    editor: MusicEditorState,
    metrics: MusicRollMetrics,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    modifier: Modifier = Modifier,
) {
    val painter = remember(config, editor.zoom) {
        PianoRollPainter(config, musicEditorData(config), metrics, editor)
    }
    val latestMetrics by rememberUpdatedState(metrics)
    val latestEditor by rememberUpdatedState(editor)
    Canvas(
        modifier
            .clipToBounds()
            .pointerInput(config) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tick = max(
                        0,
                        MusicEdit.snapTick(
                            latestMetrics.tickAtX(latestEditor.panX + down.position.x),
                            latestEditor.snapTicks(config),
                        ),
                    )
                    latestEditor.playheadTick = tick
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val next = max(
                            0,
                            MusicEdit.snapTick(
                                latestMetrics.tickAtX(latestEditor.panX + change.position.x),
                                latestEditor.snapTicks(config),
                            ),
                        )
                        if (next != latestEditor.playheadTick) latestEditor.playheadTick = next
                        change.consume()
                    }
                }
            },
    ) {
        painter.drawLane(this, textMeasurer)
    }
}

/** 左侧钢琴键：C 音标名 + 黑键配色；按下试听，拖动换音。 */
@Composable
private fun PianoKeys(
    metrics: MusicRollMetrics,
    editor: MusicEditorState,
    playback: MusicPlaybackState,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val latestMetrics by rememberUpdatedState(metrics)
    val latestEditor by rememberUpdatedState(editor)
    Canvas(
        modifier
            .clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var lastPitch = latestMetrics.pitchAtY(latestEditor.panY + down.position.y)
                    playback.audition(lastPitch)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val pitch = latestMetrics.pitchAtY(latestEditor.panY + change.position.y)
                        if (pitch != lastPitch) {
                            lastPitch = pitch
                            playback.audition(pitch)
                        }
                        change.consume()
                    }
                    playback.stopAudition()
                }
            },
    ) {
        val panY = editor.panY
        for (pitch in MusicEditLimits.MIN_PITCH..MusicEditLimits.MAX_PITCH) {
            val top = metrics.yOfPitch(pitch) - panY
            if (top > size.height || top + metrics.rowHeight < 0) continue
            val active = playback.auditionPitch == pitch
            val black = isBlackPitch(pitch)
            val color = when {
                active -> RollColors.keysActive
                black -> RollColors.keysDark
                else -> RollColors.keysWhite
            }
            drawRect(color = color, topLeft = Offset(0f, top), size = Size(size.width, metrics.rowHeight))
            drawLine(
                color = Color(0x33000000),
                start = Offset(0f, top),
                end = Offset(size.width, top),
                strokeWidth = 1f,
            )
            if (pitch % 12 == 0 && metrics.rowHeight >= 10f) {
                drawText(
                    textMeasurer = textMeasurer,
                    text = pitchName(pitch),
                    topLeft = Offset(6f, top + 2f),
                    style = TextStyle(
                        color = if (black) Color(0xCCFFFFFF) else Color(0xDD000000),
                        fontSize = 9.sp,
                        fontFamily = MonoFontFamily,
                    ),
                )
            }
        }
        drawLine(
            color = Color(0x40FFFFFF),
            start = Offset(size.width - 1f, 0f),
            end = Offset(size.width - 1f, size.height),
            strokeWidth = 1f,
        )
    }
}

// ---------------------------------------------------------------------------
// 手势
// ---------------------------------------------------------------------------

/** 指针按下后进入的拖拽模式。 */
private enum class RollDragMode {
    None,
    MoveNotes,
    ResizeNote,
    Marquee,
    PanViewport,
    ErasePaint,
}

/**
 * 卷帘手势：按下判定 → 拖动更新 → 松开收尾。
 *
 * 用 `awaitEachGesture` 自己维护“移动超过触控阈值才算拖动”的状态，这样单击
 * 与拖动不会互相抢手势；配置/选区/几何都通过 lambda 取最新值，避免拖动中
 * 因重组重启手势。
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.pianoRollGestures(
    config: () -> MusicConfig,
    metrics: () -> MusicRollMetrics,
    editor: MusicEditorState,
    controller: AppController,
    focusRequester: FocusRequester,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        try { focusRequester.requestFocus() } catch (_: Exception) { /* 未挂载时忽略 */ }
        val downEvent = currentEvent
        val ctrl = downEvent.keyboardModifiers.isCtrlPressed
        val middle = downEvent.buttons.isTertiaryPressed
        val cfg = config()
        val m = metrics()
        val contentX = editor.panX + down.position.x
        val contentY = editor.panY + down.position.y
        val hit = MusicEdit.hitTest(cfg, m, contentX, contentY)
        val selectionAtDown = editor.selectedIds
        val snap = editor.snapTicks(cfg)
        val tool = editor.tool
        var mode = RollDragMode.None
        var originals: Map<String, MusicNote> = emptyMap()
        var resizeNoteId: String? = null
        var panStartX = editor.panX
        var panStartY = editor.panY
        var marqueeStartX = contentX
        var marqueeStartY = contentY
        var historyPending = false
        var dragging = false

        fun selectSingle(id: String) {
            editor.selectedIds = setOf(id)
        }

        fun toggleSelection(id: String) {
            editor.selectedIds = if (id in editor.selectedIds) {
                editor.selectedIds - id
            } else {
                editor.selectedIds + id
            }
        }

        fun moveOriginals(): Map<String, MusicNote> =
            cfg.notes.filter { it.id in editor.selectedIds }.associateBy { it.id }

        // ---- 按下判定 ----
        if (middle || tool == MusicTool.Pan) {
            mode = RollDragMode.PanViewport
        } else {
            when (tool) {
                MusicTool.Erase -> {
                    mode = RollDragMode.ErasePaint
                    if (hit != null) {
                        commitMusicConfig(editor, controller, MusicEdit.deleteNotes(cfg, setOf(hit.id)))
                        editor.selectedIds = editor.selectedIds - hit.id
                    }
                }
                MusicTool.Pencil -> {
                    if (hit != null) {
                        if (ctrl) toggleSelection(hit.id) else if (hit.id !in selectionAtDown) selectSingle(hit.id)
                        if (hit.id in editor.selectedIds) {
                            mode = RollDragMode.MoveNotes
                            originals = moveOriginals()
                        }
                    } else {
                        val startTick = MusicEdit.snapTick(m.tickAtX(contentX), snap)
                        val pitch = m.pitchAtY(contentY)
                        val newId = editor.newNoteId()
                        commitMusicConfig(
                            editor,
                            controller,
                            MusicEdit.addNote(cfg, pitch, startTick, snap, newId),
                        )
                        editor.selectedIds = setOf(newId)
                        mode = RollDragMode.ResizeNote
                        resizeNoteId = newId
                        originals = mapOf(
                            newId to MusicNote(newId, pitch, startTick, snap),
                        )
                    }
                }
                MusicTool.Select, MusicTool.Pan -> {
                    if (hit == null) {
                        editor.selectedIds = emptySet()
                        editor.marquee = null
                        mode = RollDragMode.Marquee
                        marqueeStartX = contentX
                        marqueeStartY = contentY
                    } else {
                        if (ctrl) {
                            toggleSelection(hit.id)
                        } else if (hit.id !in selectionAtDown) {
                            selectSingle(hit.id)
                        }
                        if (hit.id in editor.selectedIds) {
                            mode = RollDragMode.MoveNotes
                            originals = moveOriginals()
                        }
                    }
                }
            }
        }
        // 单选时右缘热区改为调时值。
        if (mode == RollDragMode.MoveNotes && hit != null && editor.selectedIds.size == 1 &&
            editor.selectedIds.first() == hit.id
        ) {
            val body = m.bodyOf(hit)
            if (contentX >= body.right - MusicEdit.resizeZoneWidth(body)) {
                mode = RollDragMode.ResizeNote
                resizeNoteId = hit.id
            }
        }

        down.consume()

        // ---- 拖动更新 ----
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                break
            }
            val total = change.position - down.position
            if (!dragging && total.getDistance() > viewConfiguration.touchSlop) {
                dragging = true
                historyPending = true
            }
            if (dragging) {
                val cfgNow = config()
                val mNow = metrics()
                when (mode) {
                    RollDragMode.PanViewport -> {
                        val maxPanX = max(0f, mNow.contentWidth(cfgNow) - editor.viewportWidth)
                        val maxPanY = max(0f, mNow.contentHeight - editor.viewportHeight)
                        editor.panX = clampPanX(panStartX - total.x, maxPanX)
                        editor.panY = clampPanY(panStartY - total.y, maxPanY)
                    }
                    RollDragMode.MoveNotes -> {
                        if (originals.isNotEmpty()) {
                            val anchorContentX = editor.panX + down.position.x
                            val anchorContentY = editor.panY + down.position.y
                            val currentContentX = editor.panX + change.position.x
                            val currentContentY = editor.panY + change.position.y
                            val rawTickDelta = mNow.tickAtX(currentContentX) - mNow.tickAtX(anchorContentX)
                            val tickDelta = MusicEdit.clampTickDelta(
                                originals.values,
                                MusicEdit.snapTick(rawTickDelta, snap),
                            )
                            val rawPitchDelta = mNow.pitchAtY(currentContentY) - mNow.pitchAtY(anchorContentY)
                            val pitchDelta = MusicEdit.clampPitchDelta(originals.values, rawPitchDelta)
                            val next = MusicEdit.moveNotes(cfgNow, originals, tickDelta, pitchDelta)
                            if (next != cfgNow) {
                                commitMusicConfig(editor, controller, next, history = historyPending)
                                historyPending = false
                            }
                        }
                    }
                    RollDragMode.ResizeNote -> {
                        val targetId = resizeNoteId
                        if (targetId != null) {
                            val note = originals[targetId] ?: cfgNow.notes.firstOrNull { it.id == targetId }
                            if (note != null) {
                                val newDuration = max(
                                    snap,
                                    MusicEdit.snapTick(
                                        mNow.tickAtX(editor.panX + change.position.x) - note.startTick,
                                        snap,
                                    ),
                                )
                                val next = MusicEdit.resizeNote(cfgNow, targetId, newDuration)
                                if (next != cfgNow) {
                                    commitMusicConfig(editor, controller, next, history = historyPending)
                                    historyPending = false
                                }
                            }
                        }
                    }
                    RollDragMode.Marquee -> {
                        val currentContentX = editor.panX + change.position.x
                        val currentContentY = editor.panY + change.position.y
                        val rect = MusicContentRect.between(
                            marqueeStartX,
                            marqueeStartY,
                            currentContentX,
                            currentContentY,
                        )
                        editor.marquee = rect
                        editor.selectedIds = MusicEdit.notesInRect(cfgNow, mNow, rect)
                    }
                    RollDragMode.ErasePaint -> {
                        val currentContentX = editor.panX + change.position.x
                        val currentContentY = editor.panY + change.position.y
                        val target = MusicEdit.hitTest(cfgNow, mNow, currentContentX, currentContentY)
                        if (target != null) {
                            commitMusicConfig(
                                editor,
                                controller,
                                MusicEdit.deleteNotes(cfgNow, setOf(target.id)),
                            )
                            editor.selectedIds = editor.selectedIds - target.id
                        }
                    }
                    RollDragMode.None -> Unit
                }
                change.consume()
            }
        }

        // ---- 松开收尾 ----
        editor.marquee = null
        editor.pruneSelection(config())
    }
}

/** 滚轮：Ctrl 以指针为中心缩放，Shift 横向，普通纵向（面板里还有少量横向）。 */
private fun handleRollScroll(
    event: androidx.compose.ui.input.pointer.PointerEvent,
    config: MusicConfig,
    editor: MusicEditorState,
    metrics: MusicRollMetrics,
) {
    val change = event.changes.firstOrNull() ?: return
    val delta = change.scrollDelta.y
    if (event.keyboardModifiers.isCtrlPressed) {
        val pointerX = change.position.x
        val tickUnder = metrics.tickAtX(editor.panX + pointerX)
        val nextZoom = (editor.zoom - delta * 0.1f)
            .coerceIn(MusicRollMetrics.MIN_ZOOM, MusicRollMetrics.MAX_ZOOM)
        if (nextZoom != editor.zoom) {
            editor.zoom = nextZoom
            val nextMetrics = editor.metrics(config, metrics.rowHeight)
            val maxPanX = max(0f, nextMetrics.contentWidth(config) - editor.viewportWidth)
            editor.panX = clampPanX(nextMetrics.xOfTick(tickUnder) - pointerX, maxPanX)
        }
        change.consume()
        return
    }
    if (event.keyboardModifiers.isShiftPressed) {
        val maxPanX = max(0f, metrics.contentWidth(config) - editor.viewportWidth)
        editor.panX = clampPanX(editor.panX - delta * ROLL_WHEEL_STEP, maxPanX)
    } else {
        val maxPanY = max(0f, metrics.contentHeight - editor.viewportHeight)
        val maxPanX = max(0f, metrics.contentWidth(config) - editor.viewportWidth)
        editor.panY = clampPanY(editor.panY - delta * ROLL_WHEEL_STEP, maxPanY)
        editor.panX = clampPanX(editor.panX - delta * ROLL_WHEEL_STEP * 0.2f, maxPanX)
    }
    change.consume()
}

// ---------------------------------------------------------------------------
// 快捷键
// ---------------------------------------------------------------------------

/**
 * 卷帘快捷键。
 *
 * @return 是否已处理（`true` 会阻止事件继续传递）。
 */
private fun handleMusicKey(
    event: KeyEvent,
    config: MusicConfig,
    editor: MusicEditorState,
    controller: AppController,
    playback: MusicPlaybackState,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val ctrl = event.isCtrlPressed
    val shift = event.isShiftPressed
    when {
        ctrl && event.key == Key.Z -> {
            undoMusicEdit(editor, controller)
            return true
        }
        ctrl && event.key == Key.Y -> {
            redoMusicEdit(editor, controller)
            return true
        }
        ctrl && event.key == Key.A -> {
            editor.selectAll(config)
            return true
        }
        ctrl && event.key == Key.C -> {
            editor.clipboard = MusicEdit.normalizedClipboard(config, editor.selectedIds)
            if (editor.clipboard.isNotEmpty()) {
                controller.showMessage("已复制 ${editor.clipboard.size} 个音符")
            }
            return true
        }
        ctrl && event.key == Key.V -> {
            if (editor.clipboard.isNotEmpty()) {
                val snap = editor.snapTicks(config)
                val baseTick = MusicEdit.snapTick(editor.playheadTick, snap)
                val result = MusicEdit.paste(config, editor.clipboard, baseTick, editor.newNoteId())
                commitMusicConfig(editor, controller, result.config)
                editor.selectedIds = result.pasted.mapTo(LinkedHashSet()) { it.id }
            }
            return true
        }
        event.key == Key.Delete || event.key == Key.Backspace -> {
            if (editor.selectedIds.isNotEmpty()) {
                commitMusicConfig(
                    editor,
                    controller,
                    MusicEdit.deleteNotes(config, editor.selectedIds),
                )
                editor.clearSelection()
            }
            return true
        }
        event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
            if (editor.selectedIds.isNotEmpty()) {
                val selected = config.notes.filter { it.id in editor.selectedIds }
                val delta = MusicEdit.clampPitchDelta(selected, if (event.key == Key.DirectionUp) 1 else -1)
                commitMusicConfig(
                    editor,
                    controller,
                    MusicEdit.moveNotes(config, selected.associateBy { it.id }, 0, delta),
                )
            }
            return true
        }
        event.key == Key.DirectionLeft || event.key == Key.DirectionRight -> {
            if (editor.selectedIds.isNotEmpty()) {
                val selected = config.notes.filter { it.id in editor.selectedIds }
                val step = if (shift) editor.snapTicks(config) * 4 else editor.snapTicks(config)
                val raw = if (event.key == Key.DirectionRight) step else -step
                commitMusicConfig(
                    editor,
                    controller,
                    MusicEdit.moveNotes(
                        config,
                        selected.associateBy { it.id },
                        MusicEdit.clampTickDelta(selected, raw),
                        0,
                    ),
                )
            }
            return true
        }
        event.key == Key.Spacebar -> {
            playback.loop = editor.loopPreview
            playback.toggle(config)
            return true
        }
        event.key == Key.Escape -> {
            editor.clearSelection()
            playback.stop()
            return true
        }
    }
    return false
}

// ---------------------------------------------------------------------------
// 状态栏
// ---------------------------------------------------------------------------

/** 卷帘底部状态栏：音符数、选区、播放头位置、吸附/缩放、时长与重叠提示。 */
@Composable
private fun MusicRollStatusBar(config: MusicConfig, editor: MusicEditorState) {
    val data = remember(config) { musicEditorData(config) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Xs),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${config.notes.size} 个音符 · 选中 ${editor.selectedIds.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "播放头 ${MusicEdit.barBeatLabel(config, editor.playheadTick)} " +
                "(tick ${editor.playheadTick})",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "吸附 ${MusicEditLimits.snapLabel(editor.snapDivisor)} · " +
                "缩放 ${(editor.zoom * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "发声 ${data.soundingSpans.size} 段 · 总时长 ${formatMillis(data.totalDurationMs.toLong())}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (data.overlapCount > 0) {
            PillTag(
                text = "${data.overlapCount} 处重叠按「${config.overlapMode.label}」单音发声",
                container = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = "中键拖动平移 · Ctrl+滚轮缩放",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

// ---------------------------------------------------------------------------
// 速度/拍号弹窗
// ---------------------------------------------------------------------------

/** 添加/编辑速度事件（tick 0 的默认事件不可删除）。 */
@Composable
private fun TempoEventDialog(
    existing: TempoEvent?,
    suggestedTick: Int,
    onDismiss: () -> Unit,
    onSave: (TempoEvent?) -> Unit,
) {
    var tickText by remember {
        mutableStateOf((existing?.tick ?: suggestedTick.coerceAtLeast(0)).toString())
    }
    var bpmText by remember {
        mutableStateOf(
            if (existing == null) "120" else formatBpm(existing.microsecondsPerQuarter),
        )
    }
    val bpmValid = bpmText.toDoubleOrNull()?.let { it in 1.0..999.0 } == true
    val tickValid = tickText.toIntOrNull()?.let { it >= 0 } == true
    asia.pieblock.ui.kit.AppDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) "添加速度事件" else "编辑速度事件",
        actions = {
            if (existing != null && existing.tick != 0) {
                ExpressiveButton(
                    text = "删除",
                    onClick = { onSave(null) },
                    variant = ExpressiveButtonVariant.Text,
                )
                HGap(AppSpacing.Sm)
            }
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "保存",
                onClick = {
                    val bpm = bpmText.toDoubleOrNull() ?: 120.0
                    val tick = tickText.toIntOrNull() ?: 0
                    onSave(
                        TempoEvent(
                            tick = tick,
                            microsecondsPerQuarter =
                                (60_000_000.0 / bpm.coerceIn(1.0, 999.0)).roundToInt(),
                        ),
                    )
                },
                variant = ExpressiveButtonVariant.Filled,
                enabled = bpmValid && tickValid,
            )
        },
    ) {
        asia.pieblock.ui.kit.LabeledField(
            label = "Tick",
            value = tickText,
            onValueChange = { tickText = it },
            supporting = if (tickValid) null else "Tick 必须是非负整数",
            isError = !tickValid,
            enabled = existing?.tick != 0,
        )
        VGap(AppSpacing.Md)
        asia.pieblock.ui.kit.LabeledField(
            label = "BPM",
            value = bpmText,
            onValueChange = { bpmText = it },
            supporting = if (bpmValid) null else "BPM 必须在 1–999 之间",
            isError = !bpmValid,
        )
    }
}

/** 添加/编辑拍号事件（tick 0 的默认事件不可删除）。 */
@Composable
private fun MeterEventDialog(
    existing: TimeSignatureEvent?,
    suggestedTick: Int,
    onDismiss: () -> Unit,
    onSave: (TimeSignatureEvent?) -> Unit,
) {
    var tickText by remember {
        mutableStateOf((existing?.tick ?: suggestedTick.coerceAtLeast(0)).toString())
    }
    var numeratorText by remember { mutableStateOf((existing?.numerator ?: 4).toString()) }
    var denominator by remember { mutableStateOf(existing?.denominator ?: 4) }
    val numeratorValid = numeratorText.toIntOrNull()?.let { it in 1..256 } == true
    val tickValid = tickText.toIntOrNull()?.let { it >= 0 } == true
    asia.pieblock.ui.kit.AppDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) "添加拍号事件" else "编辑拍号事件",
        actions = {
            if (existing != null && existing.tick != 0) {
                ExpressiveButton(
                    text = "删除",
                    onClick = { onSave(null) },
                    variant = ExpressiveButtonVariant.Text,
                )
                HGap(AppSpacing.Sm)
            }
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
            HGap(AppSpacing.Sm)
            ExpressiveButton(
                text = "保存",
                onClick = {
                    onSave(
                        TimeSignatureEvent(
                            tick = tickText.toIntOrNull() ?: 0,
                            numerator = numeratorText.toIntOrNull() ?: 4,
                            denominator = denominator,
                        ),
                    )
                },
                variant = ExpressiveButtonVariant.Filled,
                enabled = numeratorValid && tickValid,
            )
        },
    ) {
        asia.pieblock.ui.kit.LabeledField(
            label = "Tick",
            value = tickText,
            onValueChange = { tickText = it },
            supporting = if (tickValid) null else "Tick 必须是非负整数",
            isError = !tickValid,
            enabled = existing?.tick != 0,
        )
        VGap(AppSpacing.Md)
        asia.pieblock.ui.kit.LabeledField(
            label = "分子",
            value = numeratorText,
            onValueChange = { numeratorText = it },
            supporting = if (numeratorValid) null else "分子必须在 1–256 之间",
            isError = !numeratorValid,
        )
        VGap(AppSpacing.Md)
        asia.pieblock.ui.kit.SelectField(
            label = "分母（2 的幂）",
            value = denominator,
            options = listOf(1, 2, 4, 8, 16, 32, 64).map { value ->
                asia.pieblock.ui.kit.SelectOption(value, "/$value")
            },
            onValueChange = { denominator = it },
        )
    }
}
