@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.AppPaths
import asia.pieblock.app.platform.ProjectFiles
import asia.pieblock.app.platform.RecentProject
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.SaveStatus
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.ui.kit.ConfirmDialog
import asia.pieblock.ui.kit.CnuWordmark
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.WpieWordmark
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.ShapeBadge
import asia.pieblock.ui.kit.StatusBadge
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSizes
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.PieBlockShapes
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.Staggered
import java.nio.file.Path

/**
 * 工作台首页（Material 3 Expressive）。
 *
 * 职责边界：首页只做「入口」——品牌区、新建/打开工程、最近工程、当前工程摘要、设置入口；
 * 工程打开后的分步配置由向导页面负责。打开/移除最近工程、新建四类工程、
 * 主题/动效切换都通过 [AppController] 触发，首页不直接碰文件系统。
 *
 * 已接线路由：新建/打开工程成功后由控制器切到 Wizard；点最近工程同理；
 * 当前工程卡片提供「向导 / 代码 / 烧录」三个入口（后两者现在是占位页）。
 */
@Composable
fun HomeScreen(state: AppState, controller: AppController) {
    var newProjectKind by remember { mutableStateOf<ProjectKind?>(null) }
    var pendingRemove by remember { mutableStateOf<RecentProject?>(null) }

    Box(Modifier.fillMaxSize()) {
        HomeBackdrop()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 760.dp
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 1160.dp)
                        .align(Alignment.CenterHorizontally)
                        .padding(
                            horizontal = if (compact) AppSpacing.Xl else AppSpacing.Xxxl,
                            vertical = AppSpacing.Xl,
                        ),
                ) {
                    HomeHero(
                        compact = compact,
                        onNewProject = { newProjectKind = ProjectKind.Infantry },
                        onOpenProject = { controller.openProjectFromDialog() },
                        onOpenSettings = { controller.navigate(AppRoute.Settings) },
                    )
                    VGap(AppSpacing.Xxl)
                    ActionCards(
                        compact = compact,
                        onNewProject = { newProjectKind = ProjectKind.Infantry },
                        onOpenProject = { controller.openProjectFromDialog() },
                    )
                    if (state.hasProject) {
                        VGap(AppSpacing.Xxl)
                        CurrentProjectCard(state, controller)
                    }
                    VGap(AppSpacing.Xxl)
                    RecentProjectsSection(
                        state = state,
                        controller = controller,
                        onRemove = { pendingRemove = it },
                        onNewProject = { newProjectKind = ProjectKind.Infantry },
                    )
                    VGap(AppSpacing.Xxxl)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CnuWordmark(height = 18.dp)
                        VGap(AppSpacing.Sm)
                        Text(
                            text = "PIE-Block Compose 0.1.0 · 工程格式 23（兼容读取 17–23）· " +
                                "Material 3 Expressive · 离线运行，无账号依赖",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            NewProjectFabMenu(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(AppSpacing.Xl),
                onSelectKind = { newProjectKind = it },
            )
        }
    }

    newProjectKind?.let { kind ->
        NewProjectDialog(
            initialKind = kind,
            defaultDirectory = AppPaths.defaultProjectDirectory(),
            onDismiss = { newProjectKind = null },
            onCreate = { path, projectKind, useTemplate ->
                newProjectKind = null
                controller.createProjectFromUi(path, projectKind, useTemplate)
            },
            chooseSavePath = { suggestedName, initialDirectory ->
                controller.chooseSaveProjectPath(suggestedName, initialDirectory)
            },
        )
    }

    pendingRemove?.let { project ->
        ConfirmDialog(
            title = "从最近工程中移除？",
            message = "只会把「${project.displayName}」从最近工程列表里移除，" +
                "不会删除磁盘上的 .pieproj 文件。",
            onConfirm = {
                controller.removeRecent(project)
                pendingRemove = null
            },
            onDismiss = { pendingRemove = null },
            confirmLabel = "移除",
        )
    }
}

/** 品牌区 + 主操作：新建/打开工程、设置入口，以及三枚关键规格。 */
@Composable
private fun HomeHero(
    compact: Boolean,
    onNewProject: () -> Unit,
    onOpenProject: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            PillTag(
                text = "ROBOMASTER · 图形化配置 IDE",
                container = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                leading = Icons.Default.Star,
            )
            VGap(AppSpacing.Lg)
            Text(
                text = "把机器人配置，做成一件看得见的事。",
                style = MaterialTheme.typography.displaySmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            VGap(AppSpacing.Md)
            Text(
                text = "四类工程的分步配置、代码生成与烧录都在同一个窗口里完成；" +
                    "存档兼容格式 17–23，旧工程打开即自动升级。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Xl)
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
                ExpressiveButton(
                    text = "新建工程",
                    onClick = onNewProject,
                    leadingIcon = Icons.Default.Add,
                )
                ExpressiveButton(
                    text = "打开已有工程",
                    onClick = onOpenProject,
                    leadingIcon = Icons.Default.FolderOpen,
                    variant = ExpressiveButtonVariant.Tonal,
                )
                ExpressiveButton(
                    text = "设置",
                    onClick = onOpenSettings,
                    leadingIcon = Icons.Default.Settings,
                    variant = ExpressiveButtonVariant.Text,
                )
            }
            VGap(AppSpacing.Xl)
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xxl)) {
                MiniStat("工程格式", "23", "兼容读取 17–23")
                MiniStat("工程类型", "4", "步兵 · 工程 · 调试 · 音乐")
                MiniStat("自动保存", "500ms", "防抖落盘 + 退出兜底")
            }
        }
        if (!compact) {
            HGap(AppSpacing.Xxl)
            BrandPanel(Modifier.width(340.dp))
        }
    }
}

/** 首页右侧的品牌卡：产品名、版本与三个产品承诺（纯展示）。 */
@Composable
private fun BrandPanel(modifier: Modifier = Modifier) {
    ExpressiveCard(
        modifier = modifier,
        variant = ExpressiveCardVariant.Hero,
        contentPadding = PaddingValues(AppSpacing.Xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WpieWordmark(height = 30.dp)
            HGap(AppSpacing.Md)
            Column(Modifier.weight(1f)) {
                Text("PIE-Block", style = MaterialTheme.typography.titleLargeEmphasized)
                Text(
                    "Compose 迁移版 · 0.1.0",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        VGap(AppSpacing.Xl)
        BrandPoint("一次配置，四类工程", "遥控器、底盘、PWM、动作表与音乐轨道都走同一套存档格式。")
        VGap(AppSpacing.Md)
        BrandPoint("离线工具链", "SDCC 随应用分发，不联网也能构建与烧录。")
        VGap(AppSpacing.Md)
        BrandPoint("可恢复的自动保存", "修改后 500ms 落盘；写文件走临时文件 + 原子替换，不丢半截 JSON。")
        Spacer(Modifier.height(AppSpacing.Lg))
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            PillTag("格式 17–23")
            PillTag("M3E")
        }
    }
}

@Composable
private fun BrandPoint(title: String, description: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmallEmphasized)
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MiniStat(label: String, value: String, hint: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLargeEmphasized)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
        )
    }
}

/** 两张英雄动作卡：新建 / 打开；窄窗口改纵向排列。 */
@Composable
private fun ActionCards(
    compact: Boolean,
    onNewProject: () -> Unit,
    onOpenProject: () -> Unit,
) {
    if (compact) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
            ActionCard(
                icon = Icons.Default.Add,
                title = "新建机器人工程",
                subtitle = "从四类工程开始分步配置，或载入模板快速起步。",
                buttonText = "新建工程",
                onClick = onNewProject,
            )
            ActionCard(
                icon = Icons.Default.FolderOpen,
                title = "打开已有工程",
                subtitle = "支持格式 17–23 的 .pieproj，旧存档自动升级。",
                buttonText = "打开工程…",
                onClick = onOpenProject,
                accent = true,
            )
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xl)) {
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Add,
                title = "新建机器人工程",
                subtitle = "从步兵、工程、调试或音乐类型开始分步配置；也可以载入模板工程快速起步。",
                buttonText = "新建工程",
                onClick = onNewProject,
            )
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.FolderOpen,
                title = "打开已有工程",
                subtitle = "支持格式 17–23 的 .pieproj；旧存档首次打开会自动升级到格式 23。",
                buttonText = "打开工程…",
                onClick = onOpenProject,
                accent = true,
            )
        }
    }
}

@Composable
private fun ActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    buttonText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    ExpressiveCard(
        modifier = modifier,
        onClick = onClick,
        variant = ExpressiveCardVariant.Hero,
        contentPadding = PaddingValues(AppSpacing.Xl),
    ) {
        ShapeBadge(
            shape = if (accent) PieBlockShapes.Clover else PieBlockShapes.Cookie,
            color = if (accent) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            size = 56.dp,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = if (accent) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
        VGap(AppSpacing.Lg)
        Text(title, style = MaterialTheme.typography.titleLargeEmphasized)
        VGap(AppSpacing.Sm)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VGap(AppSpacing.Xl)
        ExpressiveButton(
            text = buttonText,
            onClick = onClick,
            leadingIcon = Icons.AutoMirrored.Filled.ArrowForward,
            variant = if (accent) ExpressiveButtonVariant.Tonal else ExpressiveButtonVariant.Filled,
        )
    }
}

/** 「当前工程」摘要卡：工程打开后回首页时给出继续编辑与跳转页面的入口。 */
@Composable
private fun CurrentProjectCard(state: AppState, controller: AppController) {
    val document = state.document ?: return
    ExpressiveCard(
        modifier = Modifier.fillMaxWidth(),
        variant = ExpressiveCardVariant.Dense,
        contentPadding = PaddingValues(AppSpacing.Xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                shape = PieBlockShapes.Cookie,
                color = MaterialTheme.colorScheme.primaryContainer,
                size = 44.dp,
            ) {
                Icon(
                    imageVector = document.kind.displayIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            HGap(AppSpacing.Md)
            Column(Modifier.weight(1f)) {
                Text(state.projectName, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    "${document.kind.label} · ${state.path?.toString() ?: "未保存"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            state.saveStatus.label?.let { label ->
                StatusBadge(
                    label = label,
                    tone = when (state.saveStatus) {
                        SaveStatus.Saving -> StatusTone.Info
                        SaveStatus.Failed -> StatusTone.Error
                        else -> StatusTone.Success
                    },
                    animated = false,
                )
            }
        }
        VGap(AppSpacing.Lg)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
            ExpressiveButton(
                text = "继续编辑",
                onClick = { controller.navigate(AppRoute.Wizard) },
                leadingIcon = Icons.Default.PlayArrow,
            )
            ExpressiveButton(
                text = "生成代码",
                onClick = { controller.navigate(AppRoute.Code) },
                variant = ExpressiveButtonVariant.Tonal,
            )
            ExpressiveButton(
                text = "编译与烧录",
                onClick = { controller.navigate(AppRoute.Deploy) },
                variant = ExpressiveButtonVariant.Tonal,
            )
            ExpressiveButton(
                text = "关闭工程",
                onClick = controller::closeProject,
                variant = ExpressiveButtonVariant.Text,
            )
        }
    }
}

/** 最近工程列表：每条可打开、可移除（只移除记录，不删文件）。 */
@Composable
private fun RecentProjectsSection(
    state: AppState,
    controller: AppController,
    onRemove: (RecentProject) -> Unit,
    onNewProject: () -> Unit,
) {
    val recent = state.settings.recentProjects
    SectionHeader(
        title = "最近工程",
        subtitle = "点开任意工程进入分步向导；列表只记录路径，不会自动删除任何文件",
        trailing = { PillTag("共 ${recent.size} 个") },
    )
    VGap(AppSpacing.Lg)
    if (recent.isEmpty()) {
        ExpressiveCard(
            modifier = Modifier.fillMaxWidth(),
            variant = ExpressiveCardVariant.Dense,
            contentPadding = PaddingValues(AppSpacing.Sm),
        ) {
            EmptyState(
                title = "还没有打开过工程",
                message = "新建一个四类工程，或从磁盘打开已有的 .pieproj 文件。",
                icon = Icons.Default.FolderOpen,
                modifier = Modifier.fillMaxWidth(),
                action = {
                    ExpressiveButton(
                        text = "新建工程",
                        onClick = onNewProject,
                        leadingIcon = Icons.Default.Add,
                    )
                },
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
            recent.forEachIndexed { index, project ->
                Staggered(index, modifier = Modifier.fillMaxWidth()) {
                    RecentProjectCard(
                        project = project,
                        onOpen = { controller.openProjectFromHistory(project.path) },
                        onRemove = { onRemove(project) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentProjectCard(
    project: RecentProject,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    ExpressiveCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
        variant = ExpressiveCardVariant.Dense,
        contentPadding = PaddingValues(horizontal = AppSpacing.Lg, vertical = AppSpacing.Md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                shape = PieBlockShapes.Cookie,
                color = MaterialTheme.colorScheme.secondaryContainer,
                size = 44.dp,
            ) {
                Icon(
                    imageVector = project.kind?.displayIcon ?: Icons.Default.Description,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            HGap(AppSpacing.Md)
            Column(Modifier.weight(1f)) {
                Text(project.displayName, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    project.path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HGap(AppSpacing.Md)
            PillTag(project.kind?.shortLabel ?: "未知类型")
            HGap(AppSpacing.Sm)
            IconActionButton(
                icon = Icons.Default.DeleteOutline,
                contentDescription = "从最近工程中移除",
                onClick = onRemove,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** M3E 悬浮操作按钮菜单：展开后列出四类工程的新建入口。 */
@Composable
private fun NewProjectFabMenu(
    onSelectKind: (ProjectKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = { expanded = it },
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = if (expanded) "收起新建菜单" else "新建工程",
                )
            }
        },
    ) {
        ProjectKind.entries.forEach { kind ->
            FloatingActionButtonMenuItem(
                onClick = {
                    expanded = false
                    onSelectKind(kind)
                },
                icon = { Icon(kind.displayIcon, contentDescription = null) },
                text = { Text("新建${kind.shortLabel}工程") },
            )
        }
    }
}

/** 新建工程对话框默认路径（名字取自 [ProjectFiles]，目录取桌面）。 */
internal fun defaultProjectPath(directory: Path?, projectName: String = "我的机器人"): Path =
    ProjectFiles.suggestedPath(directory, projectName)
