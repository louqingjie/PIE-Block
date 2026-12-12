@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors

/** 构建状态机（纯 UI 壳用，不包含任何构建实现）。 */
enum class BuildStatus {
    /** 尚未构建。 */
    Idle,

    /** 构建中。 */
    Running,

    /** 构建成功。 */
    Success,

    /** 构建失败。 */
    Failed,
}

/** 构建日志行的语气。 */
enum class BuildLogTone {
    /** 普通输出。 */
    Output,

    /** 信息。 */
    Info,

    /** 成功。 */
    Success,

    /** 警告。 */
    Warning,

    /** 错误。 */
    Error,
}

/**
 * 一行构建日志。
 *
 * @param text 日志内容（已格式化好的最终文本）。
 * @param tone 语气，决定颜色。
 */
data class BuildLogLine(
    val text: String,
    val tone: BuildLogTone = BuildLogTone.Output,
)

/**
 * 一条构建产物。
 *
 * @param name 产物名（例如 main.hex）。
 * @param detail 说明（大小、地址范围、指纹等）。
 */
data class BuildArtifact(
    val name: String,
    val detail: String = "",
)

/** 构建状态对应的语义色调。纯函数。 */
fun buildStatusTone(status: BuildStatus): StatusTone = when (status) {
    BuildStatus.Idle -> StatusTone.Neutral
    BuildStatus.Running -> StatusTone.Info
    BuildStatus.Success -> StatusTone.Success
    BuildStatus.Failed -> StatusTone.Error
}

/** 构建状态的中文文案。纯函数。 */
fun buildStatusLabel(status: BuildStatus): String = when (status) {
    BuildStatus.Idle -> "尚未构建"
    BuildStatus.Running -> "正在构建"
    BuildStatus.Success -> "构建完成"
    BuildStatus.Failed -> "构建失败"
}

/** 日志语气在给定色板下的文字颜色。纯函数。 */
fun buildLogColor(tone: BuildLogTone, scheme: androidx.compose.material3.ColorScheme): Color =
    when (tone) {
        BuildLogTone.Output -> scheme.onSurfaceVariant
        BuildLogTone.Info -> scheme.primary
        BuildLogTone.Success -> statusToneColors(StatusTone.Success, scheme).content
        BuildLogTone.Warning -> statusToneColors(StatusTone.Warning, scheme).content
        BuildLogTone.Error -> scheme.error
    }

/**
 * 构建日志面板：等宽字体 + 按语气着色 + 可滚动，新日志自动滚到底。
 *
 * @param lines 全量日志。
 * @param revealedCount 已显示的行数（上层按构建进度递增）；默认全部显示。
 * @param title 面板标题；null 表示不显示标题行。
 * @param emptyText 没有日志时的占位文案。
 */
@Composable
fun BuildLogPanel(
    lines: List<BuildLogLine>,
    modifier: Modifier = Modifier,
    revealedCount: Int = lines.size,
    title: String? = null,
    emptyText: String = "尚无日志",
) {
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    val visible = lines.take(revealedCount.coerceIn(0, lines.size))
    LaunchedEffect(revealedCount) {
        scrollState.animateScrollTo(Int.MAX_VALUE)
    }
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerLowest)
            .border(
                width = 1.dp,
                color = scheme.outlineVariant.copy(alpha = 0.4f),
                shape = MaterialTheme.shapes.large,
            )
            .padding(12.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (visible.isEmpty()) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            } else {
                visible.forEach { line ->
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = MonoFontFamily,
                            fontSize = AppSizes.LogFontSize,
                        ),
                        color = buildLogColor(line.tone, scheme),
                    )
                }
            }
        }
    }
}

/**
 * 构建产物面板壳：标题 + 状态徽章 + 进度 / 日志 / 产物信息 + 操作区。
 *
 * 它只负责布局与状态呈现，不执行编译、不持有业务状态；上层把
 * [status] / [progress] / [log] / [artifacts] 传进来即可。
 *
 * @param status 当前构建状态。
 * @param title 面板标题。
 * @param subtitle 副标题（例如工具链描述）。
 * @param progress 构建进度 0..1；null 表示不确定进度（构建中默认）。
 * @param log 构建日志。
 * @param revealedLogCount 已显示的日志行数。
 * @param artifacts 构建产物列表。
 * @param placeholder 空闲/无产物时的说明。
 * @param actions 底部操作区（编译 / 烧录 / 导出按钮）。
 */
@Composable
fun BuildArtifactPanel(
    status: BuildStatus,
    modifier: Modifier = Modifier,
    title: String = "构建产物",
    subtitle: String? = null,
    progress: Float? = null,
    log: List<BuildLogLine> = emptyList(),
    revealedLogCount: Int = log.size,
    artifacts: List<BuildArtifact> = emptyList(),
    placeholder: String = "尚未编译。",
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val tone = buildStatusTone(status)
    ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StatusBadge(label = buildStatusLabel(status), tone = tone)
        }
        Spacer(Modifier.height(14.dp))
        when (status) {
            BuildStatus.Idle -> {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BuildStatus.Running -> {
                WavyProgress(progress = progress)
                if (log.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    BuildLogPanel(lines = log, revealedCount = revealedLogCount, modifier = Modifier.fillMaxWidth())
                }
            }
            BuildStatus.Success -> {
                artifacts.forEach { artifact ->
                    KeyValueRow(label = artifact.name, value = artifact.detail, modifier = Modifier.fillMaxWidth())
                }
            }
            BuildStatus.Failed -> {
                val colors = statusToneColors(StatusTone.Error, MaterialTheme.colorScheme)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(colors.container)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "构建失败，请查看日志后重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onContainer,
                    )
                }
                if (log.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    BuildLogPanel(
                        lines = log,
                        revealedCount = revealedLogCount,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Hairline()
        Spacer(Modifier.height(14.dp))
        actions()
    }
}
