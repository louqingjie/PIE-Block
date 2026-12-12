package asia.pieblock.app.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.music.BuzzerPreview
import asia.pieblock.core.music.MidiCodec
import asia.pieblock.core.music.MidiFileData
import asia.pieblock.core.music.MidiFormatException
import asia.pieblock.core.music.MusicTimeline
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** MIDI 多轨道导入时待用户选择的轨道信息。 */
data class MidiTrackChoice(
    val midi: MidiFileData,
    val fileName: String,
    val directory: Path?,
)

/**
 * 音乐页的 MIDI 导入/导出与 WAV 导出动作（界面只负责触发，IO 全在协程里）。
 *
 * 解析/编码复用 `core-music` 的 [MidiCodec]（与 Dart 侧逐字节对拍过），
 * 蜂鸣器试听数据复用 [BuzzerPreview]（与 Flutter 试听 WAV 逐字节等价）。
 */
object MusicMidiActions {
    /** 弹出 MIDI 文件对话框并导入；多条旋律轨道时先让用户选轨。 */
    fun importMidi(
        scope: CoroutineScope,
        state: AppState,
        controller: AppController,
        editor: MusicEditorState,
    ) {
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    MusicFileDialogs.chooseOpenMidi(initialDirectory = initialDirectory(state))
                }.getOrElse { error ->
                    controller.showError("无法打开文件选择器", describe(error))
                    null
                }
            } ?: return@launch
            val bytes = withContext(Dispatchers.IO) {
                runCatching { Files.readAllBytes(path) }
            }.getOrElse { error ->
                controller.showError("MIDI 导入失败", "读取文件失败：${describe(error)}")
                return@launch
            }
            val midi = try {
                MidiCodec.parse(bytes)
            } catch (error: MidiFormatException) {
                controller.showError("MIDI 导入失败", error.message ?: "MIDI 文件格式错误")
                return@launch
            } catch (error: Exception) {
                controller.showError("MIDI 导入失败", describe(error))
                return@launch
            }
            val playable = midi.tracks.withIndex().filter { it.value.playable }
            if (playable.isEmpty()) {
                controller.showError("MIDI 导入失败", "MIDI 中没有可用的非鼓组旋律轨道")
                return@launch
            }
            if (playable.size == 1) {
                applyTrack(midi, playable.first().index, path, controller, editor)
            } else {
                editor.midiTrackChoice = MidiTrackChoice(
                    midi = midi,
                    fileName = path.fileName?.toString() ?: "MIDI",
                    directory = path.parent,
                )
            }
        }
    }

    /**
     * 把某条轨道转成音乐工程配置并写回（导入流程的最终一步）。
     *
     * 重叠策略/“新音符打断”沿用当前工程的设置，与 Flutter `selectTrack` 一致：
     * 导入阶段不丢和弦音，交给 `MusicTimeline` 按工程策略单音裁决。
     */
    fun applyTrack(
        midi: MidiFileData,
        trackIndex: Int,
        path: Path,
        controller: AppController,
        editor: MusicEditorState,
    ) {
        val current = controller.state.document?.musicConfig
        if (current == null) {
            controller.showError("MIDI 导入失败", "当前没有打开的工程")
            return
        }
        val imported = try {
            midi.selectTrack(
                trackIndex,
                sourceName = path.fileName?.toString(),
                overlapMode = current.overlapMode,
                newNoteInterrupts = current.newNoteInterrupts,
            )
        } catch (error: MidiFormatException) {
            controller.showError("MIDI 导入失败", error.message ?: "轨道选择失败")
            return
        }
        replaceMusicConfig(editor, controller, imported)
        val overlaps = MusicTimeline.overlapCount(imported)
        val suffix = if (overlaps > 0) {
            " · 检测到 $overlaps 处重叠，将按「${imported.overlapMode.label}」只发声一个"
        } else {
            ""
        }
        controller.showMessage("已导入 ${imported.notes.size} 个音符$suffix")
    }

    /** 把当前音乐工程写成 Format 0 单轨 MIDI 文件。 */
    fun exportMidi(
        scope: CoroutineScope,
        state: AppState,
        controller: AppController,
        config: MusicConfig,
    ) {
        scope.launch {
            val target = chooseTarget(
                controller = controller,
                picker = {
                    MusicFileDialogs.chooseSaveMidi(
                        suggestedName = config.trackName?.trim().orEmpty().ifEmpty { "pieblock_music" },
                        initialDirectory = initialDirectory(state),
                    )
                },
            ) ?: return@launch
            val bytes = runCatching { MidiCodec.write(config) }.getOrElse { error ->
                controller.showError("导出 MIDI 失败", describe(error))
                return@launch
            }
            runCatching {
                withContext(Dispatchers.IO) { Files.write(target, bytes) }
            }.onSuccess {
                controller.showMessage("已导出 MIDI：${target.fileName}")
            }.onFailure { error ->
                controller.showError("导出 MIDI 失败", "写入文件失败：${describe(error)}")
            }
        }
    }

    /** 把蜂鸣器试听 WAV 导出到文件（没有音频设备时也能用）。 */
    fun exportWav(
        scope: CoroutineScope,
        state: AppState,
        controller: AppController,
        config: MusicConfig,
    ) {
        scope.launch {
            val target = chooseTarget(
                controller = controller,
                picker = {
                    MusicFileDialogs.chooseSaveWav(
                        suggestedName = config.trackName?.trim().orEmpty().ifEmpty { "pieblock_music" },
                        initialDirectory = initialDirectory(state),
                    )
                },
            ) ?: return@launch
            val wav = withContext(Dispatchers.Default) {
                runCatching { BuzzerPreview.renderMusicPreviewWav(config) }
            }.getOrElse { error ->
                controller.showError("导出试听 WAV 失败", describe(error))
                return@launch
            }
            runCatching {
                withContext(Dispatchers.IO) { Files.write(target, wav) }
            }.onSuccess {
                controller.showMessage("已导出试听 WAV：${target.fileName}（${wav.size / 1024} KB）")
            }.onFailure { error ->
                controller.showError("导出试听 WAV 失败", "写入文件失败：${describe(error)}")
            }
        }
    }

    private suspend fun chooseTarget(
        controller: AppController,
        picker: () -> Path?,
    ): Path? = withContext(Dispatchers.IO) {
        runCatching { picker() }.getOrElse { error ->
            controller.showError("无法打开文件选择器", describe(error))
            null
        }
    }

    /** 默认目录：工程文件所在目录；没有工程路径时交给对话框默认值。 */
    private fun initialDirectory(state: AppState): Path? = state.path?.parent

    private fun describe(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: error.toString()
}

/**
 * MIDI 多轨道选择弹窗：列出可播放轨道（音符数、是否含重叠音），点击即导入。
 */
@Composable
fun MidiTrackPickerDialog(
    choice: MidiTrackChoice,
    controller: AppController,
    editor: MusicEditorState,
    onDismiss: () -> Unit,
) {
    val playable = choice.midi.tracks.withIndex().filter { it.value.playable }
    AppDialog(
        onDismissRequest = onDismiss,
        title = "选择旋律轨道",
        actions = {
            ExpressiveButton(
                text = "取消",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Text,
            )
        },
    ) {
        Text(
            text = "文件 ${choice.fileName} 共 ${choice.midi.tracks.size} 条轨道，" +
                "其中 ${playable.size} 条含旋律音符。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VGap(AppSpacing.Md)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            playable.forEach { entry ->
                val track = entry.value
                ExpressiveCard(
                    onClick = {
                        val path = choice.directory?.resolve(choice.fileName)
                            ?: Path.of(choice.fileName.ifEmpty { "MIDI" })
                        onDismiss()
                        MusicMidiActions.applyTrack(
                            midi = choice.midi,
                            trackIndex = entry.index,
                            path = path,
                            controller = controller,
                            editor = editor,
                        )
                    },
                    variant = ExpressiveCardVariant.Dense,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        HGap(AppSpacing.Md)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "轨道 ${entry.index + 1} · ${track.name}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            VGap(AppSpacing.Xxs)
                            Text(
                                text = "${track.melodicNoteCount} 个旋律音符" +
                                    if (track.polyphonic) {
                                        " · 包含重叠音，导入后按重叠策略单音发声"
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
