@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package asia.pieblock.app.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.music.MusicSegment
import asia.pieblock.core.music.MusicTuning
import asia.pieblock.core.music.StaffSongData
import asia.pieblock.core.music.buildStaffSong
import asia.pieblock.core.music.forceStaffClef
import asia.pieblock.core.music.musicEditorData
import asia.pieblock.core.music.staffStartTickOf
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 「谱面与试听」页：OLED 五线谱预览（128×64 逐帧）+ 蜂鸣器方波试听数据图表。
 *
 * 两块数据都与固件同源：
 * - 谱面帧来自 `core-music` 的 [buildStaffSong] + [StaffPreviewRenderer]（与固件
 *   `StaffRender.c` 同一套版面/字形，预览逐像素可对拍）；
 * - 试听图表来自 [musicEditorData] 的 `segments`（与固件 `musicSegments` 表一致）。
 *
 * 试听通过 `javax.sound.sampled` 播放 [asia.pieblock.core.music.BuzzerPreview] 生成的
 * WAV；没有音频设备时可以「导出 WAV」带走。
 */
@Composable
internal fun MusicPreviewPane(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
    editor: MusicEditorState,
    playback: MusicPlaybackState,
) {
    val data = remember(config) { musicEditorData(config) }
    val song = remember(config, editor.forceClef) {
        val built = buildStaffSong(config)
        editor.forceClef?.let { clef -> forceStaffClef(built, clef) } ?: built
    }
    val frameIndex = remember(song, editor.playheadTick) {
        StaffPreviewRenderer.frameIndexForTick(song, editor.playheadTick)
    }
    val bitmap = remember(song, frameIndex) {
        frameIndex?.let { index ->
            runCatching { StaffPreviewRenderer.renderFrame(song, index) }.getOrNull()
        }
    }
    val totalTicks = max(1, StaffPreviewRenderer.totalTicks(song))

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
    ) {
        SectionHeader(
            title = "OLED 五线谱与蜂鸣器试听",
            subtitle = "逐帧预览与固件渲染同源；试听数据来自单音裁决后的蜂鸣器片段",
            trailing = {
                PillTag(
                    text = if (song.events.isEmpty()) "无谱面" else "共 ${song.events.size} 帧",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xl),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            ) {
                StaffPreviewCard(
                    song = song,
                    frameIndex = frameIndex,
                    bitmap = bitmap,
                    editor = editor,
                )
                StaffFrameControls(
                    song = song,
                    totalTicks = totalTicks,
                    frameIndex = frameIndex,
                    editor = editor,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
            ) {
                BuzzerPreviewCard(
                    config = config,
                    editor = editor,
                    data = data,
                    playback = playback,
                )
                BuzzerActions(
                    state = state,
                    controller = controller,
                    config = config,
                    editor = editor,
                    playback = playback,
                )
                MusicSummaryCard(config = config, data = data)
            }
        }
        playback.error?.let { error ->
            InlineNote(text = error, tone = StatusTone.Warning)
        }
    }
}

@Composable
private fun StaffPreviewCard(
    song: StaffSongData,
    frameIndex: Int?,
    bitmap: StaffBitmap?,
    editor: MusicEditorState,
) {
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("OLED 128×64 · 五线谱帧", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillTag(
                    text = if (frameIndex == null) "—" else "帧 ${frameIndex + 1}/${song.events.size}",
                )
                HGap(AppSpacing.Sm)
                PillTag(
                    text = "调号 ${song.keyFifths} · ${song.timeNumerator}/${song.timeDenominator}",
                )
            }
        }
        VGap(AppSpacing.Md)
        if (bitmap == null) {
            InlineNote(
                text = "没有可显示的乐谱事件：先在卷帘里添加音符（休止符会自动拆分生成）。",
                tone = StatusTone.Warning,
            )
        } else {
            StaffPreviewCanvas(
                bitmap = bitmap,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f)
                    .heightIn(max = 360.dp),
            )
        }
        VGap(AppSpacing.Sm)
        Text(
            text = "谱号自动分配（可下方强制）；字形、加线、临时记号与固件 StaffRender 同一套算法。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 把一个 128×64 位图按等比缩放画到 Canvas 上（1bit 像素 → 连续段矩形）。 */
@Composable
private fun StaffPreviewCanvas(bitmap: StaffBitmap, modifier: Modifier = Modifier) {
    val runs = remember(bitmap) { bitmap.pixelRuns() }
    val textMeasurer = rememberTextMeasurer()
    Canvas(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF05080B))
            .border(1.dp, Color(0xFF2A3A46), RoundedCornerShape(8.dp)),
    ) {
        val scale = min(size.width / bitmap.width, size.height / bitmap.height)
        val panelWidth = bitmap.width * scale
        val panelHeight = bitmap.height * scale
        val offsetX = (size.width - panelWidth) / 2f
        val offsetY = (size.height - panelHeight) / 2f
        drawRect(
            color = Color(0xFF000000),
            topLeft = Offset(offsetX, offsetY),
            size = Size(panelWidth, panelHeight),
        )
        // OLED 上像素为白色；预览里用偏冷的青白色并带一点辉光感。
        for (run in runs) {
            drawRect(
                color = Color(0xFFCFEFFF),
                topLeft = Offset(offsetX + run.startX * scale, offsetY + run.y * scale),
                size = Size((run.endX - run.startX + 1) * scale, scale),
            )
        }
        drawRect(
            color = Color(0x3345C8FF),
            topLeft = Offset(offsetX, offsetY),
            size = Size(panelWidth, panelHeight),
            style = Stroke(width = 1f),
        )
        drawText(
            textMeasurer = textMeasurer,
            text = "128 × 64",
            topLeft = Offset(offsetX + panelWidth - 52f, offsetY + panelHeight + 2f),
            style = TextStyle(
                color = Color(0x66FFFFFF),
                fontSize = 10.sp,
                fontFamily = MonoFontFamily,
            ),
        )
    }
}

@Composable
private fun StaffFrameControls(
    song: StaffSongData,
    totalTicks: Int,
    frameIndex: Int?,
    editor: MusicEditorState,
) {
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            ConnectedButtonGroup(
                segments = listOf(
                    ConnectedSegment<Int?>(null, "自动谱号"),
                    ConnectedSegment<Int?>(0, "高音谱号"),
                    ConnectedSegment<Int?>(1, "低音谱号"),
                ),
                selected = editor.forceClef,
                onSelect = { editor.forceClef = it },
            )
            HGap(AppSpacing.Xs)
            IconActionButton(
                icon = Icons.Default.ChevronLeft,
                contentDescription = "上一帧",
                enabled = frameIndex != null && frameIndex > 0,
                onClick = {
                    frameIndex?.let { current ->
                        if (current > 0) {
                            editor.playheadTick = staffStartTickOf(song, current - 1)
                        }
                    }
                },
            )
            IconActionButton(
                icon = Icons.Default.ChevronRight,
                contentDescription = "下一帧",
                enabled = frameIndex != null && frameIndex < song.events.lastIndex,
                onClick = {
                    frameIndex?.let { current ->
                        if (current < song.events.lastIndex) {
                            editor.playheadTick = staffStartTickOf(song, current + 1)
                        }
                    }
                },
            )
            Text(
                text = "播放头 " +
                    MusicEdit.barBeatLabel(
                        song.ticksPerQuarter,
                        song.timeNumerator,
                        song.timeDenominator,
                        editor.playheadTick,
                    ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "tick ${editor.playheadTick}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        VGap(AppSpacing.Xs)
        val sliderState = remember(totalTicks) {
            SliderState(
                value = editor.playheadTick.coerceIn(0, totalTicks).toFloat(),
                steps = 0,
                trackRange = 0f..totalTicks.toFloat(),
            )
        }
        LaunchedEffect(editor.playheadTick) {
            val value = editor.playheadTick.coerceIn(0, totalTicks).toFloat()
            if (sliderState.value != value) sliderState.value = value
        }
        Slider(
            state = sliderState,
            onValueChange = { editor.playheadTick = it.roundToInt() },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "拖动定位播放头：卷帘与谱面预览共用同一个播放头。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BuzzerPreviewCard(
    config: MusicConfig,
    editor: MusicEditorState,
    data: asia.pieblock.core.music.MusicEditorData,
    playback: MusicPlaybackState,
) {
    val textMeasurer = rememberTextMeasurer()
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("蜂鸣器片段预览（P33 单音）", style = MaterialTheme.typography.titleMedium)
            PillTag(
                text = "总时长 ${formatMillis(data.totalDurationMs.toLong())} · " +
                    "${data.soundingSpans.size} 段发声",
                container = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        VGap(AppSpacing.Md)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF11161C)),
        ) {
            val width = size.width
            val height = size.height
            val totalMs = max(1, data.totalDurationMs)
            val pxPerMs = width / totalMs
            // 时间刻度：每秒一条细线 + 秒数。
            var second = 0
            while (second * 1000 <= totalMs) {
                val x = second * 1000f * pxPerMs
                drawLine(
                    color = Color(0x22FFFFFF),
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 1f,
                )
                if (second % 2 == 0 && width > 240f) {
                    drawText(
                        textMeasurer = textMeasurer,
                        text = "$second s",
                        topLeft = Offset(x + 2f, height - 14f),
                        style = TextStyle(
                            color = Color(0x66FFFFFF),
                            fontSize = 9.sp,
                            fontFamily = MonoFontFamily,
                        ),
                    )
                }
                second++
            }
            // 片段：有音画彩色横条（高度随音高），静音画底部灰条。
            var cursorMs = 0f
            for (segment in data.segments) {
                val startX = cursorMs * pxPerMs
                val segmentWidth = max(1.4f, segment.durationMs.toFloat() * pxPerMs)
                if (segment.pitch == null) {
                    drawLine(
                        color = Color(0xFF3A424B),
                        start = Offset(startX, height - 6f),
                        end = Offset(startX + segmentWidth, height - 6f),
                        strokeWidth = 2.5f,
                        cap = StrokeCap.Round,
                    )
                } else {
                    val pitch = segment.pitch ?: 0
                    val normalized = (pitch - MusicEditLimits.MIN_PITCH).toFloat() /
                        (MusicEditLimits.MAX_PITCH - MusicEditLimits.MIN_PITCH)
                    val barHeight = 10f + normalized * (height - 48f)
                    val centerY = height - 16f - normalized * (height - 46f)
                    drawLine(
                        color = buzzerColorForPitch(pitch),
                        start = Offset(startX, centerY - barHeight / 2f),
                        end = Offset(startX + segmentWidth, centerY - barHeight / 2f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round,
                    )
                }
                cursorMs += segment.durationMs.toFloat()
            }
            // 播放头。
            if (playback.isPlaying || editor.playheadTick > 0) {
                val positionMs = if (playback.isPlaying) {
                    playback.positionMs.toFloat()
                } else {
                    (asia.pieblock.core.music.MusicTimeline.microsecondsAtTick(
                        config,
                        editor.playheadTick,
                    ) / 1000).toFloat()
                }
                val x = positionMs * pxPerMs
                drawLine(
                    color = Color(0xFFEF685D),
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 2f,
                )
            }
        }
        VGap(AppSpacing.Sm)
        Text(
            text = "彩色横条 = 真正发声的片段（灰条为静音）；重叠音符按「${config.overlapMode.label}」" +
                (if (config.newNoteInterrupts) "、新音符打断前一个" else "") + "裁决。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 试听/导出按钮区。 */
@Composable
private fun BuzzerActions(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
    editor: MusicEditorState,
    playback: MusicPlaybackState,
) {
    val scope = rememberCoroutineScope()
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            ExpressiveButton(
                text = if (playback.isPlaying) "停止试听" else "播放试听",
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
                label = { Text("循环") },
            )
            HGap(AppSpacing.Xs)
            ExpressiveButton(
                text = "导出 WAV",
                onClick = { MusicMidiActions.exportWav(scope, state, controller, config) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.SaveAlt,
            )
            ExpressiveButton(
                text = "导出 MIDI",
                onClick = { MusicMidiActions.exportMidi(scope, state, controller, config) },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.GraphicEq,
            )
        }
        VGap(AppSpacing.Sm)
        Text(
            text = "试听使用 JDK 自带音频设备；没有可用声卡时请改用「导出 WAV」。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 工程摘要（检查页与试听页共用的数据）。 */
@Composable
private fun MusicSummaryCard(
    config: MusicConfig,
    data: asia.pieblock.core.music.MusicEditorData,
) {
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
        Text("音乐工程摘要", style = MaterialTheme.typography.titleMedium)
        VGap(AppSpacing.Sm)
        KeyValueRow(label = "音符数", value = "${config.notes.size}")
        KeyValueRow(label = "PPQ", value = "${config.ticksPerQuarter}")
        KeyValueRow(label = "总时长", value = formatMillis(data.totalDurationMs.toLong()))
        KeyValueRow(label = "重叠处数", value = "${data.overlapCount}")
        KeyValueRow(label = "速度事件", value = "${config.tempoEvents.size}")
        KeyValueRow(label = "拍号事件", value = "${config.timeSignatureEvents.size}")
        KeyValueRow(label = "调号升降号", value = "${config.keySignatureFifths}")
        val sourceName = config.sourceName
        if (sourceName != null) {
            Hairline()
            VGap(AppSpacing.Sm)
            KeyValueRow(label = "来源", value = sourceName, mono = false)
            config.trackName?.let { KeyValueRow(label = "轨道", value = it, mono = false) }
        }
    }
}

/** 片段音高 → 颜色（低音偏蓝、高音偏青/黄，便于一眼看出旋律走向）。 */
private fun buzzerColorForPitch(pitch: Int): Color {
    val hue = (200f - (pitch - MusicEditLimits.MIN_PITCH) * 1.4f).coerceIn(38f, 210f)
    val hsv = Color.hsv(hue, 0.85f, 0.95f)
    // `Color.hsv` 返回的就是 sRGB 颜色；直接用于绘制。
    return Color(hsv.red, hsv.green, hsv.blue, 1f)
}

/** 便于在其它页复用的频响文案（保留一个入口避免重复实现）。 */
internal fun buzzerFrequencyLabel(pitch: Int): String {
    val frequency = MusicTuning.frequencyForPitch(pitch)
    return "${pitchName(pitch)} · ${frequency.roundToInt()} Hz"
}

/** 计算片段列表的累计起点（图表与调试展示用）。 */
internal fun segmentStartMillis(segments: List<MusicSegment>): List<Int> {
    val starts = ArrayList<Int>(segments.size)
    var cursor = 0
    for (segment in segments) {
        starts.add(cursor)
        cursor += segment.durationMs
    }
    return starts
}
