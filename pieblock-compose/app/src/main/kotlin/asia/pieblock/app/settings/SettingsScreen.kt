@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import asia.pieblock.app.platform.AppPaths
import asia.pieblock.app.platform.ColorSourcePreference
import asia.pieblock.app.platform.MotionPreference
import asia.pieblock.app.platform.RecentProjects
import asia.pieblock.app.platform.ThemePreference
import asia.pieblock.app.platform.ToolchainPaths
import asia.pieblock.app.platform.colorSeedToHex
import asia.pieblock.app.platform.parseColorSeed
import asia.pieblock.app.platform.rememberResolvedTheme
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.ui.kit.ConfirmDialog
import asia.pieblock.ui.kit.ConnectedButtonGroup
import asia.pieblock.ui.kit.ConnectedSegment
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.Hairline
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.kit.ValueSlider
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.DynamicSchemeStyle
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.isDarkScheme
import java.awt.Desktop
import java.nio.file.Path
import kotlinx.coroutines.launch

/**
 * 设置页：主题、动效方案、工程文件策略、工具链路径（占位）、关于/许可证。
 *
 * 所有设置改动都立即写进 [AppController.state] 并由控制器防抖持久化到
 * `<应用数据目录>/settings.json`；页面本身不碰文件系统，只有「打开数据目录」
 * 这一项是桌面操作系统动作。
 */
@Composable
fun SettingsScreen(state: AppState, controller: AppController) {
    var showAbout by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var confirmClearRecent by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val settings = state.settings

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 820.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1080.dp)
                    .padding(
                        horizontal = if (compact) AppSpacing.Xl else AppSpacing.Xxxl,
                        vertical = AppSpacing.Xl,
                    ),
            ) {
                PageHeader(
                    title = "设置",
                    description = "偏好写入系统应用数据目录的 settings.json；工程文件内容不受这些设置影响",
                    trailing = { PillTag("本地 · 无账号") },
                )
                VGap(AppSpacing.Xxl)

                SettingsSection(
                    title = "外观",
                    subtitle = "主题与动效立即生效，无需重启",
                ) {
                    Text("主题", style = MaterialTheme.typography.labelLargeEmphasized)
                    VGap(AppSpacing.Xs)
                    Text(
                        "浅色 / 深色 / 跟随系统决定整个窗口的色板。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VGap(AppSpacing.Md)
                    ConnectedButtonGroup(
                        segments = ThemePreference.entries.map { preference ->
                            ConnectedSegment(
                                value = preference,
                                label = preference.label,
                                icon = preference.settingsIcon,
                            )
                        },
                        selected = settings.theme,
                        onSelect = controller::setTheme,
                    )
                    VGap(AppSpacing.Xl)
                    Hairline()
                    VGap(AppSpacing.Lg)
                    Text("动效方案", style = MaterialTheme.typography.labelLargeEmphasized)
                    VGap(AppSpacing.Xs)
                    Text(
                        settings.motion.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VGap(AppSpacing.Md)
                    ConnectedButtonGroup(
                        segments = MotionPreference.entries.map { preference ->
                            ConnectedSegment(value = preference, label = preference.label)
                        },
                        selected = settings.motion,
                        onSelect = controller::setMotion,
                    )
                    VGap(AppSpacing.Md)
                    Text(
                        "表现型使用 M3E 的物理弹簧规格；切换后所有组件的过渡动画立即按新方案计算。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SettingsSection(
                    title = "动态配色",
                    subtitle = "品牌 / 壁纸 / 系统色 / 自选；改动立即生效并写入设置文件",
                ) {
                    Text("配色来源", style = MaterialTheme.typography.labelLargeEmphasized)
                    VGap(AppSpacing.Xs)
                    Text(
                        settings.colorSource.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VGap(AppSpacing.Md)
                    ConnectedButtonGroup(
                        segments = ColorSourcePreference.entries.map { source ->
                            ConnectedSegment(value = source, label = source.label)
                        },
                        selected = settings.colorSource,
                        onSelect = controller::setColorSource,
                    )

                    VGap(AppSpacing.Xl)
                    Hairline()
                    VGap(AppSpacing.Lg)
                    Text("M3 色板风格", style = MaterialTheme.typography.labelLargeEmphasized)
                    VGap(AppSpacing.Xs)
                    Text(
                        settings.colorStyle.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VGap(AppSpacing.Md)
                    ConnectedButtonGroup(
                        segments = DynamicSchemeStyle.entries.map { style ->
                            ConnectedSegment(value = style, label = style.label)
                        },
                        selected = settings.colorStyle,
                        onSelect = controller::setColorStyle,
                    )

                    if (settings.colorSource == ColorSourcePreference.Seed) {
                        VGap(AppSpacing.Xl)
                        Hairline()
                        VGap(AppSpacing.Lg)
                        Text("自选种子", style = MaterialTheme.typography.labelLargeEmphasized)
                        VGap(AppSpacing.Xs)
                        Text(
                            "挑一个预设，或输入 #RRGGBB；整套色板会自动生成，不需要手填 40 个角色。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        VGap(AppSpacing.Md)
                        val presets = listOf(
                            0xFF02ACC0.toInt() to "品牌青蓝",
                            0xFFEF685D.toInt() to "珊瑚",
                            0xFF6750A4.toInt() to "紫",
                            0xFF386A20.toInt() to "绿",
                            0xFFFF8A00.toInt() to "橙",
                            0xFFB3261E.toInt() to "砖红",
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                            presets.forEach { (argb, label) ->
                                val selected = settings.colorSeedArgb == argb
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = CircleShape,
                                        )
                                        .clickable { controller.setColorSeed(argb) },
                                )
                            }
                        }
                        VGap(AppSpacing.Sm)
                        var seedText by remember(settings.colorSeedArgb) {
                            mutableStateOf(colorSeedToHex(settings.colorSeedArgb))
                        }
                        LabeledField(
                            label = "种子色（HEX）",
                            value = seedText,
                            onValueChange = { text ->
                                seedText = text
                                parseColorSeed(text)?.let(controller::setColorSeed)
                            },
                            supporting = "支持 #RRGGBB、#AARRGGBB 或 0xAARRGGBB；输入非法时保留上一次有效值",
                            suffix = "HEX",
                        )
                    }

                    VGap(AppSpacing.Xl)
                    Hairline()
                    VGap(AppSpacing.Lg)
                    ValueSlider(
                        title = "对比度",
                        value = settings.colorContrast.toFloat(),
                        range = -1f..1f,
                        onValueChange = { controller.setColorContrast(it.toDouble()) },
                        steps = 4,
                        format = { value ->
                            if (kotlin.math.abs(value) < 0.05) "标准" else "%+.2f".format(value)
                        },
                    )
                    VGap(AppSpacing.Xs)
                    Text(
                        "负值更柔和，正值更强调对比；M3 的无障碍对比度下限仍由角色配色保证。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    VGap(AppSpacing.Xl)
                    Hairline()
                    VGap(AppSpacing.Lg)
                    val resolved = rememberResolvedTheme(
                        settings = settings,
                        dark = MaterialTheme.colorScheme.isDarkScheme(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    ) {
                        Text(
                            "当前取色",
                            style = MaterialTheme.typography.labelLargeEmphasized,
                        )
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(resolved.seed.argb)),
                        )
                        Text(
                            "${resolved.seed.sourceLabel} · ${resolved.seed.hex}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (settings.colorSource == ColorSourcePreference.Wallpaper ||
                            settings.colorSource == ColorSourcePreference.SystemAccent
                        ) {
                            ExpressiveButton(
                                text = "重新取色",
                                onClick = controller::refreshDynamicTheme,
                                variant = ExpressiveButtonVariant.Outlined,
                            )
                        }
                    }
                    resolved.seed.detail?.let { detail ->
                        VGap(AppSpacing.Xs)
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    VGap(AppSpacing.Md)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                        listOf(
                            "primary" to resolved.scheme.primary,
                            "secondary" to resolved.scheme.secondary,
                            "tertiary" to resolved.scheme.tertiary,
                            "error" to resolved.scheme.error,
                            "surface" to resolved.scheme.surface,
                        ).forEach { (name, color) ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    Modifier
                                        .widthIn(min = 64.dp)
                                        .size(width = 64.dp, height = 26.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                        .background(color)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                            androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                        ),
                                )
                                Text(
                                    name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                SettingsSection(
                    title = "工程文件",
                    subtitle = "自动保存、可读格式与应用数据位置",
                ) {
                    KeyValueLine("自动保存", "修改后 500ms 防抖写盘；手动保存 / 关闭工程 / 退出应用前同步兜底")
                    KeyValueLine("写入方式", "同目录临时文件 + 原子改名，不会留下半截 JSON")
                    KeyValueLine("可读格式", "17–23；保存统一写当前格式 23，旧存档打开即自动升级")
                    KeyValueLine(
                        "应用数据目录",
                        controller.settingsLocation.toString(),
                        mono = true,
                        maxLines = 2,
                    )
                    VGap(AppSpacing.Lg)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                        ExpressiveButton(
                            text = "打开数据目录",
                            onClick = { openDirectory(AppPaths.appDataDirectory(), controller) },
                            variant = ExpressiveButtonVariant.Tonal,
                            leadingIcon = Icons.Default.Terminal,
                        )
                        ExpressiveButton(
                            text = "清空最近工程",
                            onClick = { confirmClearRecent = true },
                            variant = ExpressiveButtonVariant.Text,
                            enabled = settings.recentProjects.isNotEmpty(),
                        )
                    }
                    VGap(AppSpacing.Sm)
                    Text(
                        "最近工程最多保留 ${RecentProjects.MAX_ENTRIES} 条；移除记录不会删除磁盘上的 .pieproj 文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SettingsSection(
                    title = "工具链路径",
                    subtitle = "占位设置：编译与烧录任务接入后消费这些路径",
                ) {
                    ToolchainPathField(
                        label = "SDCC 工具链目录",
                        value = settings.toolchain.sdccPath,
                        supporting = "离线 SDCC MCS-251 工具链目录；留空时使用应用内置副本",
                        onValueChange = { path ->
                            controller.setToolchain(settings.toolchain.copy(sdccPath = path))
                        },
                        onBrowse = {
                            scope.launch {
                                val picked = controller.chooseDirectoryPath(
                                    title = "选择 SDCC 工具链目录",
                                    initialDirectory = settings.toolchain.sdccPath
                                        ?.let { runCatching { Path.of(it) }.getOrNull() },
                                )
                                if (picked != null) {
                                    controller.setToolchain(settings.toolchain.copy(sdccPath = picked.toString()))
                                }
                            }
                        },
                    )
                    VGap(AppSpacing.Md)
                    ToolchainPathField(
                        label = "Keil 安装目录",
                        value = settings.toolchain.keilPath,
                        supporting = "Keil C251 安装目录；仅在选择 Keil 编译后端时使用",
                        onValueChange = { path ->
                            controller.setToolchain(settings.toolchain.copy(keilPath = path))
                        },
                        onBrowse = {
                            scope.launch {
                                val picked = controller.chooseDirectoryPath(
                                    title = "选择 Keil 安装目录",
                                    initialDirectory = settings.toolchain.keilPath
                                        ?.let { runCatching { Path.of(it) }.getOrNull() },
                                )
                                if (picked != null) {
                                    controller.setToolchain(settings.toolchain.copy(keilPath = picked.toString()))
                                }
                            }
                        },
                    )
                    VGap(AppSpacing.Md)
                    ToolchainPathField(
                        label = "pieblock-cli 可执行文件",
                        value = settings.toolchain.cliPath,
                        supporting = "外部 AI/脚本调用 CLI 提案流程时使用的可执行文件路径（占位）",
                        onValueChange = { path ->
                            controller.setToolchain(settings.toolchain.copy(cliPath = path))
                        },
                        onBrowse = {
                            scope.launch {
                                val picked = controller.chooseDirectoryPath(
                                    title = "选择 CLI 所在目录",
                                    initialDirectory = settings.toolchain.cliPath
                                        ?.let { runCatching { Path.of(it).parent }.getOrNull() },
                                )
                                if (picked != null) {
                                    controller.setToolchain(settings.toolchain.copy(cliPath = picked.toString()))
                                }
                            }
                        },
                    )
                    VGap(AppSpacing.Md)
                    InlineNote(
                        text = "这些路径目前只做记录与展示；toolchain / deploy 任务接入后会用于构建计划生成。",
                        tone = StatusTone.Info,
                    )
                }

                SettingsSection(
                    title = "关于与许可证",
                    subtitle = "版本、存档格式与第三方软件声明",
                ) {
                    KeyValueLine("应用", "PIE-Block Compose 0.1.0（Kotlin + Compose Desktop）")
                    KeyValueLine("存档格式", "23（兼容读取 17–23）")
                    KeyValueLine("界面系统", "Material 3 Expressive · asia.pieblock.ui-kit")
                    KeyValueLine(
                        "第三方组件",
                        "SDCC（GPL）、OpenCode（MIT）、JetBrains Mono（OFL-1.1）等，详见第三方声明",
                    )
                    VGap(AppSpacing.Lg)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                        ExpressiveButton(
                            text = "关于 PIE-Block",
                            onClick = { showAbout = true },
                            leadingIcon = Icons.Default.LightMode,
                        )
                        ExpressiveButton(
                            text = "第三方声明与许可证",
                            onClick = { showLicenses = true },
                            variant = ExpressiveButtonVariant.Tonal,
                        )
                    }
                }
            }
        }
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }
    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
    if (confirmClearRecent) {
        ConfirmDialog(
            title = "清空最近工程？",
            message = "只会清空首页的最近工程列表，不会删除磁盘上的 .pieproj 文件。",
            onConfirm = {
                controller.clearRecentProjects()
                confirmClearRecent = false
            },
            onDismiss = { confirmClearRecent = false },
            confirmLabel = "清空列表",
        )
    }
}

/** 设置页分区：标题 + 说明 + 卡片内容。 */
@Composable
private fun SettingsSection(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    SectionHeader(title = title, subtitle = subtitle)
    VGap(AppSpacing.Md)
    ExpressiveCard(
        modifier = Modifier.fillMaxWidth(),
        variant = ExpressiveCardVariant.Dense,
        contentPadding = PaddingValues(AppSpacing.Xl),
    ) {
        content()
    }
    VGap(AppSpacing.Xxl)
}

/** 键值行：支持换行路径（等宽字体），避免长路径撑破卡片。 */
@Composable
private fun KeyValueLine(
    label: String,
    value: String,
    mono: Boolean = false,
    maxLines: Int = 1,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = AppSpacing.Sm)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodySmall
                    .copy(fontFamily = asia.pieblock.ui.theme.MonoFontFamily)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 工具链路径输入行：文本框 + 「浏览」目录选择按钮。 */
@Composable
private fun ToolchainPathField(
    label: String,
    value: String?,
    supporting: String,
    onValueChange: (String?) -> Unit,
    onBrowse: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        LabeledField(
            label = label,
            value = value.orEmpty(),
            onValueChange = { text -> onValueChange(text.ifBlank { null }) },
            modifier = Modifier.weight(1f),
            supporting = supporting,
        )
        ExpressiveButton(
            text = "浏览…",
            onClick = onBrowse,
            variant = ExpressiveButtonVariant.Tonal,
        )
    }
}

/** 用桌面默认程序打开目录；失败时弹统一错误对话框。 */
private fun openDirectory(directory: Path, controller: AppController) {
    try {
        AppPaths.ensureDirectory(directory)
        if (!Desktop.isDesktopSupported()) {
            controller.showError("无法打开目录", "当前运行环境不支持桌面文件管理器。")
            return
        }
        Desktop.getDesktop().open(directory.toFile())
    } catch (error: Exception) {
        controller.showError("无法打开目录", error.message ?: error.toString())
    }
}

/** 主题在设置页的图标。 */
private val ThemePreference.settingsIcon: androidx.compose.ui.graphics.vector.ImageVector
    get() = when (this) {
        ThemePreference.System -> Icons.Default.Contrast
        ThemePreference.Light -> Icons.Default.LightMode
        ThemePreference.Dark -> Icons.Default.DarkMode
    }
