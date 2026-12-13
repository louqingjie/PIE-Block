@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.shell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import asia.pieblock.app.home.displayIcon
import asia.pieblock.app.home.shortLabel
import asia.pieblock.app.navigation.AppRoute
import asia.pieblock.app.platform.MotionPreference
import asia.pieblock.app.platform.ThemePreference
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.MenuEntry
import asia.pieblock.ui.kit.MotionSchemeSwitch
import asia.pieblock.ui.kit.NavPill
import asia.pieblock.ui.kit.WpieWordmark
import asia.pieblock.ui.kit.PieBlockDropdownMenu
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.StatusBadge
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone

/**
 * 应用顶栏：品牌、路由导航、当前工程与保存状态、主题/动效切换、设置与文件菜单。
 *
 * 导航只改路由，不负责保存：切换页面不会中断 500ms 防抖自动保存；
 * 退出/关闭工程/手动 Ctrl+S 才显式触发写盘（见 [AppController]）。
 */
@Composable
fun AppTopBar(state: AppState, controller: AppController) {
    var fileMenuExpanded by remember { mutableStateOf(false) }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.Lg, vertical = AppSpacing.Md),
    ) {
        val compact = maxWidth < 980.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            WpieWordmark(height = 26.dp)
            Column {
                Text("PIE-Block", style = MaterialTheme.typography.titleMediumEmphasized)
                if (!compact) {
                    Text(
                        "RoboMaster 图形化配置 IDE · 桌面端",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HGap(AppSpacing.Sm)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavPill(
                    text = AppRoute.Home.label,
                    selected = state.route == AppRoute.Home,
                    onSelect = controller::goHome,
                )
                if (state.hasProject) {
                    NavPill(
                        text = AppRoute.Wizard.label,
                        selected = state.route == AppRoute.Wizard,
                        onSelect = { controller.navigate(AppRoute.Wizard) },
                    )
                    if (state.projectKind == asia.pieblock.core.model.ProjectKind.Music) {
                        NavPill(
                            text = AppRoute.Music.label,
                            selected = state.route == AppRoute.Music,
                            onSelect = { controller.navigate(AppRoute.Music) },
                        )
                    }
                    NavPill(
                        text = AppRoute.Code.label,
                        selected = state.route == AppRoute.Code,
                        onSelect = { controller.navigate(AppRoute.Code) },
                    )
                    NavPill(
                        text = AppRoute.Deploy.label,
                        selected = state.route == AppRoute.Deploy,
                        onSelect = { controller.navigate(AppRoute.Deploy) },
                    )
                }
            }
            if (state.hasProject) {
                ProjectChip(state)
                HGap(AppSpacing.Sm)
                state.saveStatus.label?.let { label ->
                    StatusBadge(
                        label = label,
                        tone = when (state.saveStatus) {
                            SaveStatus.Saving -> StatusTone.Info
                            SaveStatus.Failed -> StatusTone.Error
                            SaveStatus.Saved -> StatusTone.Success
                            SaveStatus.Idle -> StatusTone.Neutral
                        },
                        animated = false,
                    )
                }
                HGap(AppSpacing.Xs)
                IconActionButton(
                    icon = Icons.Default.Save,
                    contentDescription = "保存工程（Ctrl+S）",
                    onClick = { controller.saveNowFromUi() },
                )
                Box {
                    IconActionButton(
                        icon = Icons.Default.MoreVert,
                        contentDescription = "工程文件菜单",
                        onClick = { fileMenuExpanded = true },
                    )
                    PieBlockDropdownMenu(
                        expanded = fileMenuExpanded,
                        onDismissRequest = { fileMenuExpanded = false },
                        entries = listOf(
                            MenuEntry(
                                label = "保存（Ctrl+S）",
                                onClick = { controller.saveNowFromUi() },
                                leadingIcon = Icons.Default.Save,
                            ),
                            MenuEntry(
                                label = "另存为…",
                                onClick = { controller.saveAsFromDialog() },
                                leadingIcon = Icons.Default.SaveAs,
                            ),
                            MenuEntry(
                                label = "打开其它工程…",
                                onClick = { controller.openProjectFromDialog() },
                                leadingIcon = Icons.Default.FolderOpen,
                            ),
                            MenuEntry(
                                label = "AI 提案",
                                onClick = { controller.navigate(AppRoute.Proposal) },
                                leadingIcon = Icons.Outlined.AutoAwesome,
                            ),
                            MenuEntry(
                                label = "关闭工程",
                                onClick = { controller.closeProject() },
                                leadingIcon = Icons.Default.Close,
                            ),
                        ),
                    )
                }
            }
            if (!compact) {
                HGap(AppSpacing.Sm)
                MotionSchemeSwitch(
                    expressive = state.settings.motion == MotionPreference.Expressive,
                    onChange = { expressive ->
                        controller.setMotion(
                            if (expressive) MotionPreference.Expressive else MotionPreference.Standard,
                        )
                    },
                )
            }
            HGap(AppSpacing.Xs)
            IconActionButton(
                icon = state.settings.theme.icon,
                contentDescription = state.settings.theme.tooltip,
                onClick = controller::cycleTheme,
            )
            IconActionButton(
                icon = Icons.Default.Settings,
                contentDescription = "打开设置",
                onClick = { controller.navigate(AppRoute.Settings) },
            )
        }
    }
}

/** 当前工程胶囊：类型标签 + 工程名（窄窗口只留名称，避免顶栏溢出）。 */
@Composable
private fun ProjectChip(state: AppState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.Xs)) {
        state.projectKind?.let { kind ->
            PillTag(
                text = kind.shortLabel,
                leading = kind.displayIcon,
                container = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(
            text = state.projectName,
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 主题偏好的图标（顶栏按钮）。 */
private val ThemePreference.icon: ImageVector
    get() = when (this) {
        ThemePreference.System -> Icons.Default.Contrast
        ThemePreference.Light -> Icons.Default.LightMode
        ThemePreference.Dark -> Icons.Default.DarkMode
    }

/** 主题按钮的提示：说明当前档位与点击后的下一档。 */
private val ThemePreference.tooltip: String
    get() = when (this) {
        ThemePreference.System -> "主题：跟随系统，点击切换到浅色"
        ThemePreference.Light -> "主题：浅色，点击切换到深色"
        ThemePreference.Dark -> "主题：深色，点击切换到跟随系统"
    }
