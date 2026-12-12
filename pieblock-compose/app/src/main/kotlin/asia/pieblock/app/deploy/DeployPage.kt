@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.deploy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.UsbOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import asia.pieblock.app.code.ClipboardSupport
import asia.pieblock.app.code.FirmwareToolchain
import asia.pieblock.app.platform.AppPaths
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.toolchain.ToolchainDiscovery
import asia.pieblock.ui.kit.BuildArtifact as UiBuildArtifact
import asia.pieblock.ui.kit.BuildArtifactPanel
import asia.pieblock.ui.kit.BuildLogPanel
import asia.pieblock.ui.kit.ConfirmDialog
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.ExpressiveCard
import asia.pieblock.ui.kit.ExpressiveCardVariant
import asia.pieblock.ui.kit.HGap
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.InlineNote
import asia.pieblock.ui.kit.LabeledField
import asia.pieblock.ui.kit.LoadingSpinner
import asia.pieblock.ui.kit.PageHeader
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.SectionHeader
import asia.pieblock.ui.kit.SelectField
import asia.pieblock.ui.kit.SelectOption
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.kit.WavyProgress
import asia.pieblock.ui.theme.AppSpacing
import asia.pieblock.ui.theme.StatusTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

/**
 * 「编译与烧录」页（对齐 Flutter `wizard_pages_deploy.dart`）。
 *
 * 页面分区：编译器 → 构建产物（编译日志/HEX 校验/大小/耗时/失败态） → 主控板 USB-HID
 * （板卡插画、设备检测、Linux udev 提示/安装） → 进度与日志。
 *
 * 所有编译/烧录动作都在后台线程执行（见 [DeployController]），UI 只读状态；
 * 烧录前弹一次安全确认（只烧主控板、关闭四个供电开关、断电重新上电进 ISP）。
 * Linux 上未安装 udev 规则时显示「安装 udev 规则」入口（pkexec 系统授权）与
 * 可复制的命令行；开发模式（`PIEBLOCK_DEMO_HID=1`）用假设备演示全流程。
 */
@Composable
fun DeployPage(state: AppState, controller: AppController) {
    val scope = rememberCoroutineScope()
    val settingsProvider = remember(controller) { { controller.state.settings } }
    val deploy = remember(scope) { DeployController(scope, settingsProvider) }
    DisposableEffect(deploy) {
        onDispose { deploy.dispose() }
    }

    val document = state.document
    val config = document?.config
    val settings = state.settings
    val keilRoot = settings.toolchain.keilPath
    var compiler by remember(document?.kind) {
        mutableStateOf(if (!keilRoot.isNullOrBlank()) CompilerKind.Keil else CompilerKind.Sdcc)
    }
    var pendingFlash by remember { mutableStateOf(false) }
    var licenseDialog by remember { mutableStateOf(false) }
    var licenseKey by remember { mutableStateOf("") }
    val deployState = deploy.state
    val busy = deployState.busy
    val demo = deployState.demo || DemoMode.enabled()
    val linux = UdevRuleSupport.isLinux()

    // 进入页面/切换编译器/改动 Keil 目录时重新解析指纹与缓存产物。
    LaunchedEffect(document?.config, compiler, keilRoot) {
        val current = document?.config ?: return@LaunchedEffect
        deploy.prepare(current, compiler, keilRoot)
    }
    // 周期性检测 ISP 设备（IO 线程；busy 时控制器内部直接跳过）。
    LaunchedEffect(document?.kind, compiler) {
        if (document == null) return@LaunchedEffect
        while (true) {
            deploy.refreshDevices()
            delay(1200)
        }
    }

    fun saveThen(action: suspend () -> Unit) {
        scope.launch {
            runCatching { controller.saveNow() }
            action()
        }
    }

    fun startPrimaryAction() {
        val current = config ?: return
        scope.launch {
            runCatching { controller.saveNow() }
            if (deploy.state.artifact == null) {
                val built = deploy.buildFirmware(current, compiler, keilRoot)
                if (!built || deploy.state.artifact == null) return@launch
            }
            pendingFlash = true
        }
    }

    fun chooseKeilDirectory() {
        scope.launch {
            val initial = keilRoot?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { Path.of(raw) }.getOrNull()
            } ?: AppPaths.defaultProjectDirectory()
            val chosen = runCatching {
                controller.chooseDirectoryPath("选择 Keil C251 安装目录", initialDirectory = initial)
            }.getOrNull() ?: return@launch
            val installation = withContext(Dispatchers.IO) {
                ToolchainDiscovery().validateKeil(chosen.toString())
            }
            if (installation == null) {
                controller.showError(
                    "Keil 目录无效",
                    "所选目录缺少 UV4/uVision.com 或 C251/BIN/C251.EXE",
                )
            } else {
                val toolchain = controller.state.settings.toolchain.copy(keilPath = installation.root)
                controller.setToolchain(toolchain)
            }
        }
    }

    fun copyUdevCommand() {
        val command = deploy.udevCommandLine()
        if (ClipboardSupport.copyText(command)) {
            controller.showMessage("已复制 udev 安装命令：$command")
        } else {
            controller.showError("复制失败", "无法访问系统剪贴板")
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 980.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = if (compact) AppSpacing.Xl else AppSpacing.Xxl,
                    vertical = AppSpacing.Xl,
                ),
        ) {
            PageHeader(
                title = "编译与烧录",
                description = "把当前配置编译为 STC32G12K128 固件，经 HEX 校验后通过免驱 USB-HID 写入主控板。",
                trailing = {
                    PillTag(
                        text = if (demo) "演示设备" else "USB-HID ISP",
                        leading = Icons.Default.Usb,
                    )
                },
            )
            VGap(AppSpacing.Xxl)
            if (config == null) {
                InlineNote(
                    text = "请先新建或打开一个工程，再进行编译与烧录。",
                    tone = StatusTone.Warning,
                    modifier = Modifier.fillMaxWidth(),
                )
                return@Column
            }

            // ---------------------------------------------------------- 编译器
            DeploySection(
                title = "编译器",
                subtitle = when (compiler) {
                    CompilerKind.Sdcc -> "内置 SDCC C251，可完全离线编译；首次使用会把工具链部署到应用数据目录。"
                    CompilerKind.Keil -> "本地 Keil C251：调用已安装的 uVision 全量重建（-r），需要有效许可证。"
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectField(
                        label = "本地编译器",
                        value = compiler,
                        options = listOf(
                            SelectOption(CompilerKind.Sdcc, "内置 SDCC C251"),
                            SelectOption(CompilerKind.Keil, "本地 Keil C251"),
                        ),
                        onValueChange = { selected -> compiler = selected },
                        modifier = Modifier.widthIn(max = 360.dp),
                        enabled = !busy,
                    )
                    if (compiler == CompilerKind.Keil) {
                        HGap(AppSpacing.Md)
                        ExpressiveButton(
                            text = "选择 Keil 目录",
                            onClick = ::chooseKeilDirectory,
                            leadingIcon = Icons.Default.FolderOpen,
                            enabled = !busy,
                            variant = ExpressiveButtonVariant.Tonal,
                        )
                    }
                }
                if (compiler == CompilerKind.Keil) {
                    VGap(AppSpacing.Sm)
                    Text(
                        text = keilRoot ?: "尚未指定 Keil 安装目录：目录必须包含 UV4/uVision.com 与 C251/BIN/C251.EXE。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (keilRoot == null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (document?.kind == ProjectKind.Music) {
                        VGap(AppSpacing.Sm)
                        InlineNote(
                            text = "Keil 音乐构建只播放声音，不包含 OLED 五线谱显示；需要屏幕显示请切换为内置 SDCC C251。",
                            tone = StatusTone.Warning,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (deployState.licenseFailure) {
                    VGap(AppSpacing.Sm)
                    InlineNote(
                        text = "Keil 日志出现许可证受限特征（RESTRICTED VERSION / LICENSE ERROR / ERROR L250）。" +
                            "可在下方应用 C251 许可证，或改用 Keil License Management。",
                        tone = StatusTone.Error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    VGap(AppSpacing.Sm)
                    ExpressiveButton(
                        text = "应用 C251 许可证",
                        onClick = {
                            licenseKey = ""
                            licenseDialog = true
                        },
                        leadingIcon = Icons.Default.Key,
                        variant = ExpressiveButtonVariant.Outlined,
                    )
                }
            }
            VGap(AppSpacing.Lg)

            // ---------------------------------------------------------- 构建产物
            val artifactDetails = FirmwareToolchain.artifactDetails(
                artifact = deployState.artifact,
                hex = deployState.hex,
                durationMillis = deployState.durationMillis,
                listing = null,
            ).map { UiBuildArtifact(name = it.label, detail = it.value) }
            val buildSubtitle = when {
                deployState.activity == DeployActivity.Building -> deployState.message ?: "正在编译固件…"
                deployState.activity == DeployActivity.Preparing -> deployState.message ?: "正在准备构建环境…"
                deployState.artifact != null -> "产物已通过 SHA-256 与 HEX 应用区布局校验"
                else -> "尚未编译"
            }
            val buildActions: @Composable ColumnScope.() -> Unit = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                ) {
                    ExpressiveButton(
                        text = if (deployState.artifact == null) "编译并烧录" else "烧录当前固件",
                        onClick = ::startPrimaryAction,
                        leadingIcon = Icons.Default.RocketLaunch,
                        enabled = !busy,
                    )
                    ExpressiveButton(
                        text = "仅编译",
                        onClick = {
                            saveThen { deploy.buildFirmware(config, compiler, keilRoot) }
                        },
                        leadingIcon = Icons.Default.Build,
                        enabled = !busy,
                        loading = deployState.activity == DeployActivity.Building,
                        variant = ExpressiveButtonVariant.Tonal,
                    )
                    ExpressiveButton(
                        text = "导出 HEX",
                        onClick = {
                            val target = HexFileExport.chooseTarget() ?: return@ExpressiveButton
                            scope.launch { deploy.exportHex(target) }
                        },
                        leadingIcon = Icons.Default.SaveAlt,
                        enabled = deployState.artifact != null && !busy,
                        variant = ExpressiveButtonVariant.Outlined,
                    )
                    if (busy) {
                        ExpressiveButton(
                            text = "取消任务",
                            onClick = deploy::cancel,
                            leadingIcon = Icons.Default.StopCircle,
                            variant = ExpressiveButtonVariant.Text,
                        )
                    }
                }
            }
            BuildArtifactPanel(
                status = deployState.buildPanelStatus,
                modifier = Modifier.fillMaxWidth(),
                title = "构建产物",
                subtitle = buildSubtitle,
                progress = if (deployState.activity == DeployActivity.Building) deployState.progress else null,
                log = deployState.log,
                artifacts = artifactDetails,
                placeholder = "编译成功后这里显示 HEX 校验、固件大小、耗时与产物指纹。",
                actions = buildActions,
            )
            if (deployState.activity == DeployActivity.Idle && deployState.message != null &&
                deployState.buildPanelStatus == asia.pieblock.ui.kit.BuildStatus.Success
            ) {
                VGap(AppSpacing.Md)
                InlineNote(
                    text = deployState.message!!,
                    tone = StatusTone.Success,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            VGap(AppSpacing.Lg)

            // ---------------------------------------------------------- USB-HID
            DeploySection(
                title = "主控板 USB-HID",
                subtitle = "STC32G ROM ISP：info → unlock → erase → 128 字节分块写入 → reset；硬超时 90 秒。",
            ) {
                MainboardIllustration(deviceCount = deployState.deviceCount, demo = demo)
                VGap(AppSpacing.Md)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (deployState.deviceCount == 1) Icons.Default.Usb else Icons.Default.UsbOff,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = when {
                            demo -> MaterialTheme.colorScheme.tertiary
                            deployState.deviceCount == 1 -> MaterialTheme.colorScheme.primary
                            deployState.deviceCount > 1 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    HGap(AppSpacing.Sm)
                    Text(
                        text = "${deployState.deviceLabel}（VID 34BF / PID 1001）",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (busy) {
                        LoadingSpinner(size = 20.dp)
                    } else {
                        IconActionButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "重新检测主控板",
                            onClick = {
                                scope.launch {
                                    deploy.refreshDevices()
                                    deploy.refreshUdev()
                                }
                            },
                        )
                    }
                }
                VGap(AppSpacing.Md)
                InlineNote(
                    text = when {
                        demo ->
                            "演示模式使用内置假设备：可完整演示检测、烧录进度、成功与取消，不会访问真实 USB 硬件。" +
                                "取消演示请删除环境变量 PIEBLOCK_DEMO_HID。"
                        linux && deployState.udevInstalled == false ->
                            "尚未安装 udev 规则，应用可能无法访问 hidraw 设备。点下方「安装 udev 规则」通过系统授权安装，" +
                                "或复制命令行到终端执行（等价于 sudo tools/install_udev_rules.sh）。"
                        linux && deployState.udevInstalled == true ->
                            "已安装 udev 规则。未检测到时请关闭四个供电开关，把主控板断电后重新连接 USB；" +
                                "烧录成功后 HID 设备自动消失是正常现象。"
                        else ->
                            "未检测到时，请关闭四个供电开关（主控板 SERVO/POWER、扩展板 POWER/BOOSTER），" +
                                "给主控板断电后重新上电/插 USB；烧录成功后 HID 设备自动消失是正常现象。"
                    },
                    tone = if (linux && deployState.udevInstalled == false) StatusTone.Warning else StatusTone.Info,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (linux && deployState.udevInstalled == false) {
                    VGap(AppSpacing.Md)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                    ) {
                        ExpressiveButton(
                            text = if (deployState.udevInstalling) "正在安装…" else "安装 udev 规则",
                            onClick = { scope.launch { deploy.installUdev() } },
                            leadingIcon = Icons.Default.Shield,
                            enabled = !deployState.udevInstalling,
                            loading = deployState.udevInstalling,
                        )
                        ExpressiveButton(
                            text = "复制安装命令",
                            onClick = ::copyUdevCommand,
                            variant = ExpressiveButtonVariant.Outlined,
                        )
                    }
                }
                if (deployState.udevMessage != null) {
                    VGap(AppSpacing.Md)
                    InlineNote(
                        text = deployState.udevMessage!!,
                        tone = if (deployState.udevInstalled == true) StatusTone.Success else StatusTone.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                VGap(AppSpacing.Md)
                InlineNote(
                    text = "只能烧录主控板，绝不能向机械扩展板烧录程序。主控板必须断电后重新上电才能进入 ROM ISP；" +
                        "烧录完成会自动复位，再次烧录前需要重新断电上电。",
                    tone = StatusTone.Error,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            VGap(AppSpacing.Lg)

            // ---------------------------------------------------------- 进度与日志
            DeploySection(
                title = "进度与日志",
                subtitle = "编译与烧录事件按顺序追加；失败时在日志末尾给出可操作的下一步。",
            ) {
                if (busy) {
                    WavyProgress(
                        progress = deployState.progress,
                        contentDescription = if (deployState.activity == DeployActivity.Flashing) {
                            "烧录进度"
                        } else {
                            "编译进度"
                        },
                    )
                    VGap(AppSpacing.Sm)
                }
                Text(
                    text = deployState.activityLabel ?: "等待操作…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                VGap(AppSpacing.Md)
                BuildLogPanel(
                    lines = deployState.log,
                    title = "构建 / 烧录日志",
                    emptyText = "等待操作…",
                    modifier = Modifier.fillMaxWidth(),
                )
                VGap(AppSpacing.Sm)
                Text(
                    text = "当前编译器指纹与产物缓存会参与构建指纹；源码或工具链变化后必须重新编译。" +
                        "导出 HEX 只允许当前经过校验的产物。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (pendingFlash) {
        ConfirmDialog(
            title = "烧录主控板前请确认",
            message = "只能烧录主控板，绝不能向机械扩展板烧录程序。\n\n" +
                "烧录前请关闭四个开关：\n" +
                "1. 主控板 SERVO\n2. 主控板 POWER\n3. 扩展板 POWER\n4. 扩展板 BOOSTER\n\n" +
                "主控板必须断电后重新上电进入 ROM ISP。烧录完成会自动复位；再次烧录前需重新断电上电。",
            confirmLabel = "已关闭开关，继续烧录",
            dismissLabel = "取消",
            onConfirm = {
                pendingFlash = false
                scope.launch { deploy.flashFirmware() }
            },
            onDismiss = { pendingFlash = false },
        )
    }

    if (licenseDialog) {
        asia.pieblock.ui.kit.AppDialog(
            onDismissRequest = { licenseDialog = false },
            title = "应用 Keil C251 许可证",
            actions = {
                ExpressiveButton(
                    text = "取消",
                    onClick = { licenseDialog = false },
                    variant = ExpressiveButtonVariant.Text,
                )
                Spacer(Modifier.width(AppSpacing.Sm))
                ExpressiveButton(
                    text = "应用许可证",
                    onClick = {
                        val key = licenseKey.trim()
                        licenseDialog = false
                        if (key.isNotEmpty()) scope.launch { deploy.applyKeilLicense(key) }
                    },
                    variant = ExpressiveButtonVariant.Filled,
                )
            },
        ) {
            Text(
                text = "密钥只写入 Keil 的 TOOLS.INI，不会保存到 PIE-Block 设置或构建日志；写入前会创建 .pieblock.bak 备份。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Md)
            LabeledField(
                label = "C251 许可证密钥",
                value = licenseKey,
                onValueChange = { licenseKey = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        }
    }
}

/** 页面分区：标题 + 说明 + 紧凑卡片。 */
@Composable
private fun DeploySection(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(title = title, subtitle = subtitle)
        VGap(AppSpacing.Md)
        ExpressiveCard(variant = ExpressiveCardVariant.Dense, modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}
