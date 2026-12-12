@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package asia.pieblock.app.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import asia.pieblock.app.navigation.AppScreen
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.SaveStatus
import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.codegen.CodegenException
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.music.MusicTimeline
import asia.pieblock.core.music.buildStaffSong
import asia.pieblock.core.music.musicEditorData
import asia.pieblock.ui.kit.CodePanel
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.KeyValueRow
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.StatusBadge
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import kotlinx.coroutines.delay

/**
 * 音乐工程页面（`AppRoute.Music`，由根协调者在 `AppScreens` 注册表里接线）。
 *
 * 四个子页：
 * - 钢琴卷帘：音符编辑（拖拽/缩放/多选/复制粘贴/撤销）；
 * - 谱面与试听：OLED 128×64 五线谱逐帧预览 + 蜂鸣器片段试听/导出；
 * - 检查与摘要：复用 `core-validation` 的 `ProjectValidator` 结果；
 * - 生成代码：复用 `core-codegen` 的音乐 main.c 分支（只读展示）。
 *
 * 页面只通过 [AppController] 修改工程；所有派生数据（裁决/谱面/代码）都复用
 * `core-music` / `core-codegen` 的实现，不在 UI 里重复乐理逻辑。
 */
@Composable
fun MusicScreen(state: AppState, controller: AppController) {
    val document = state.document
    val config = document?.musicConfig
    when {
        document == null -> MissingMusicProject()
        config == null -> WrongProjectKind(document.kind)
        else -> MusicScreenContent(state, controller, config)
    }
}

/** 音乐页在 `AppScreenRegistry` 里的注册入口（外壳只认这个对象）。 */
object MusicScreenEntry : AppScreen {
    @Composable
    override fun Content(state: AppState, controller: AppController) {
        MusicScreen(state, controller)
    }
}

/** 音乐工程页的主体：标题栏 + 子页切换 + 各子页内容。 */
@Composable
private fun MusicScreenContent(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
) {
    // 换工程（路径变化）时重建编辑器状态，避免上一首曲子的选区/撤销栈串台。
    val editor = remember(state.path) { MusicEditorState() }
    val playback = rememberMusicPlayback()
    val latestConfig by rememberUpdatedState(config)
    val data = remember(config) { musicEditorData(config) }

    LaunchedEffect(playback.isPlaying) {
        editor.isPlaying = playback.isPlaying
    }
    // 播放中把音频位置换算成播放头 tick（卷帘与谱面预览共用）。
    LaunchedEffect(playback.isPlaying) {
        if (!playback.isPlaying) return@LaunchedEffect
        while (true) {
            delay(50)
            editor.playheadTick = MusicEdit.tickAtMillis(latestConfig, playback.positionMs)
        }
    }
    LaunchedEffect(config) {
        editor.clampPlayhead(config)
        editor.pruneSelection(config)
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = AppSpacing.Xl,
                    vertical = AppSpacing.Lg,
                )
                .widthIn(max = 1400.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        ) {
            PageHeader(
                title = "音乐工程",
                description = "${state.projectName} · 单声部蜂鸣器 + OLED 五线谱（音符编辑后自动防抖保存）",
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    ) {
                        PillTag(
                            text = "${config.notes.size} 音符 · ${data.overlapCount} 处重叠 · " +
                                formatMillis(data.totalDurationMs.toLong()),
                        )
                        state.saveStatus.toBadge()
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            ) {
                ConnectedButtonGroup(
                    segments = MusicTab.entries.map { tab ->
                        ConnectedSegment(value = tab, label = tab.label)
                    },
                    selected = editor.tab,
                    onSelect = { editor.tab = it },
                )
                HGap(AppSpacing.Xs)
                if (config.notes.isEmpty() && editor.tab == MusicTab.Roll) {
                    InlineNote(
                        text = "还没有音符：用「画笔」在卷帘上落笔，或导入 MIDI。",
                        modifier = Modifier.widthIn(max = 520.dp),
                        tone = StatusTone.Info,
                    )
                }
                if (data.overlapCount > 0) {
                    PillTag(
                        text = "重叠按「${config.overlapMode.label}」单音发声",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            Hairline(alpha = 0.35f)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (editor.tab) {
                MusicTab.Roll -> MusicEditorPane(
                    state = state,
                    controller = controller,
                    config = config,
                    editor = editor,
                    playback = playback,
                )
                MusicTab.Preview -> MusicPreviewPane(
                    state = state,
                    controller = controller,
                    config = config,
                    editor = editor,
                    playback = playback,
                )
                MusicTab.Review -> MusicReviewPane(
                    state = state,
                    controller = controller,
                    config = config,
                    editor = editor,
                )
                MusicTab.Code -> MusicCodePane(
                    config = config,
                    editor = editor,
                )
            }
        }
    }

    editor.midiTrackChoice?.let { choice ->
        MidiTrackPickerDialog(
            choice = choice,
            controller = controller,
            editor = editor,
            onDismiss = { editor.midiTrackChoice = null },
        )
    }
}

/** 保存状态 → 顶栏徽章。 */
@Composable
private fun SaveStatus.toBadge() {
    val label = label ?: return
    val tone = when (this) {
        SaveStatus.Saving -> StatusTone.Info
        SaveStatus.Saved -> StatusTone.Success
        SaveStatus.Failed -> StatusTone.Error
        SaveStatus.Idle -> StatusTone.Neutral
    }
    StatusBadge(label = label, tone = tone)
}

/** 未打开工程时的空状态（正常路径下不会走到：路由要求先打开工程）。 */
@Composable
private fun MissingMusicProject() {
    Box(Modifier.fillMaxSize().padding(AppSpacing.Xxl), contentAlignment = Alignment.Center) {
        InlineNote(text = "请先新建或打开一个音乐工程。", tone = StatusTone.Info)
    }
}

/** 打开的不是音乐工程时的提示（路由不拦截类型，页面自己兜底）。 */
@Composable
private fun WrongProjectKind(kind: ProjectKind) {
    Box(Modifier.fillMaxSize().padding(AppSpacing.Xxl), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
        ) {
            Text(
                text = "当前工程是「${kind.label}」",
                style = MaterialTheme.typography.headlineSmall,
            )
            InlineNote(
                text = "钢琴卷帘只适用于音乐工程。请在工作台新建一个音乐项目，" +
                    "或打开 .pieproj 音乐工程后再进入本页。",
                tone = StatusTone.Warning,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 检查与摘要
// ---------------------------------------------------------------------------

/**
 * 检查与摘要页：复用 `core-validation` 的完整校验结果 + 音乐工程摘要。
 *
 * 校验项与 Dart `ProjectValidator._music` 逐条一致（错误/警告、fieldPath、
 * 文案都直接来自 core-validation，不在 UI 里另写一套）。
 */
@Composable
internal fun MusicReviewPane(
    state: AppState,
    controller: AppController,
    config: MusicConfig,
    editor: MusicEditorState,
) {
    val issues = remember(config) {
        asia.pieblock.core.validation.ProjectValidator.validate(config).issues
    }
    val data = remember(config) { musicEditorData(config) }
    val staffSong = remember(config) { buildStaffSong(config) }
    val errors = issues.count { it.severity == IssueSeverity.Error }
    val warnings = issues.count { it.severity == IssueSeverity.Warning }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
    ) {
        SectionHeader(
            title = "检查与摘要",
            subtitle = "错误会阻止生成代码；重叠/长曲目等只给警告",
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    PillTag(
                        text = "错误 $errors",
                        container = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    PillTag(
                        text = "警告 $warnings",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Lg),
            verticalAlignment = Alignment.Top,
        ) {
            ExpressiveCard(
                variant = ExpressiveCardVariant.Dense,
                modifier = Modifier.weight(1f),
            ) {
                Text("校验结果", style = MaterialTheme.typography.titleMedium)
                VGap(AppSpacing.Sm)
                if (issues.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        HGap(AppSpacing.Sm)
                        Text("配置检查通过，可以生成代码/烧录。")
                    }
                } else {
                    issues.forEach { issue -> ValidationIssueRow(issue) }
                }
            }
            ExpressiveCard(
                variant = ExpressiveCardVariant.Dense,
                modifier = Modifier.weight(1f),
            ) {
                Text("音乐工程摘要", style = MaterialTheme.typography.titleMedium)
                VGap(AppSpacing.Sm)
                KeyValueRow(label = "音符数", value = "${config.notes.size}")
                KeyValueRow(label = "重叠处数", value = "${data.overlapCount}")
                KeyValueRow(label = "总时长", value = formatMillis(data.totalDurationMs.toLong()))
                KeyValueRow(label = "发声片段", value = "${data.soundingSpans.size}")
                KeyValueRow(label = "PPQ", value = "${config.ticksPerQuarter}")
                KeyValueRow(label = "谱面事件", value = "${staffSong.events.size}")
                KeyValueRow(label = "来源", value = config.sourceName ?: "手工编辑", mono = false)
                KeyValueRow(label = "轨道", value = config.trackName ?: "未命名", mono = false)
                Hairline()
                VGap(AppSpacing.Sm)
                Text(
                    text = "重叠时按「${config.overlapMode.label}」只发声一个" +
                        (if (config.newNoteInterrupts) "，后起始音符打断前一个" else "") +
                        "；不发声的音符/片段在卷帘里显示为灰色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
            Text("蜂鸣器与五线谱", style = MaterialTheme.typography.titleMedium)
            VGap(AppSpacing.Sm)
            KeyValueRow(
                label = "片段表",
                value = "${data.segments.size} 段（含静音）",
            )
            KeyValueRow(
                label = "五线谱显示",
                value = "SDCC 分支内置 ${staffSong.events.size} 个事件 + 字形表",
            )
            KeyValueRow(
                label = "Keil 分支",
                value = "只播放蜂鸣器片段（无 OLED 显示）",
            )
            VGap(AppSpacing.Sm)
            Text(
                text = "标注：五线谱调号取自音乐工程的 keySignatureFifths；" +
                    "事件、临时记号、时值由 core-music 预计算，固件只做几何渲染。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            ExpressiveButton(
                text = "去卷帘编辑",
                onClick = { editor.tab = MusicTab.Roll },
                variant = ExpressiveButtonVariant.Tonal,
                leadingIcon = Icons.Default.Edit,
            )
            ExpressiveButton(
                text = "查看生成代码",
                onClick = { editor.tab = MusicTab.Code },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.Code,
            )
            if (issues.any { it.severity == IssueSeverity.Error }) {
                Text(
                    text = "存在 $errors 条错误，生成代码会被阻止",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** 单条校验问题：按严重度着色。 */
@Composable
private fun ValidationIssueRow(issue: ValidationIssue) {
    val error = issue.severity == IssueSeverity.Error
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        androidx.compose.material3.Icon(
            imageVector = if (error) Icons.Default.Warning else Icons.Default.Info,
            contentDescription = null,
            tint = if (error) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.tertiary
            },
        )
        Column(Modifier.weight(1f)) {
            Text(issue.message, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = issue.fieldPath + " · " + issue.stepId,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PillTag(
            text = if (error) "错误" else "警告",
            container = if (error) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            contentColor = if (error) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 生成代码
// ---------------------------------------------------------------------------

/**
 * 生成代码页：音乐 main.c 的只读预览（复用 `core-codegen` 的音乐分支）。
 *
 * 生成失败（如还没有音符/调号越界）时展示 [CodegenException] 的第一条阻断原因，
 * 并给出去检查页的入口，而不是让页面崩掉。
 */
@Composable
internal fun MusicCodePane(config: MusicConfig, editor: MusicEditorState) {
    val generated = remember(config) {
        runCatching { CodeGenerator.generateProgram(config) }
    }
    val source = generated.getOrNull()?.source
    var reveal by remember(source) { mutableStateOf(0f) }
    LaunchedEffect(source) {
        reveal = 0f
        // 逐行显现（0 → 1），与代码页其它分支一致的“生成”观感。
        while (reveal < 1f) {
            delay(16)
            reveal = (reveal + 0.08f).coerceAtMost(1f)
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(AppSpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.Md),
    ) {
        SectionHeader(
            title = "生成代码",
            subtitle = "音乐工程 main.c：SDCC 分支带 128×64 五线谱显示，Keil 分支只播放",
            trailing = {
                if (source != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                        PillTag(text = "${source.lines().size} 行")
                        PillTag(text = "${source.length} 字符")
                        PillTag(
                            text = "表达式行 ${generated.getOrNull()?.expressionLineFields?.size ?: 0}",
                        )
                    }
                }
            },
        )
        val success = generated.getOrNull()
        if (success != null) {
            ExpressiveCard(
                variant = ExpressiveCardVariant.Block,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    HGap(AppSpacing.Sm)
                    Text(
                        text = "已按当前音乐配置生成 main.c（与 Dart golden 逐字节一致）。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            CodePanel(
                code = success.source,
                revealProgress = reveal,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            InlineNote(
                text = "无法生成代码：${generated.exceptionOrNull()?.message ?: generated.exceptionOrNull()}",
                tone = StatusTone.Error,
            )
            VGap(AppSpacing.Sm)
            Text(
                text = "常见原因：还没有音符、调号超出 -7–7、PPQ 越界、速度/拍号事件未从 tick 0 开始。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ExpressiveButton(
                text = "去检查页定位问题",
                onClick = { editor.tab = MusicTab.Review },
                variant = ExpressiveButtonVariant.Tonal,
            )
        }
    }
}
