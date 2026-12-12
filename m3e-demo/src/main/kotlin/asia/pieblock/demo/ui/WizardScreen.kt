@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.demo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.demo.AppState
import asia.pieblock.demo.data.CheckItem
import asia.pieblock.demo.data.Severity
import asia.pieblock.demo.data.demoBuildLog
import asia.pieblock.demo.data.demoChecks
import asia.pieblock.demo.data.demoCode
import asia.pieblock.demo.data.demoWheels
import asia.pieblock.demo.data.infantrySteps
import asia.pieblock.demo.theme.MonoFamily
import asia.pieblock.demo.theme.Staggered
import asia.pieblock.demo.theme.defaultSpatial
import asia.pieblock.demo.theme.fastSpatialFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WizardScreen(state: AppState) {
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(state.step) {
        saving = true
        delay(650)
        saving = false
    }
    Column(Modifier.fillMaxSize()) {
        WizardTopBar(state, saving)
        Hairline(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
        Row(Modifier.fillMaxSize()) {
            StepRail(
                steps = infantrySteps,
                current = state.step,
                onSelect = { state.step = it },
                modifier = Modifier.width(248.dp).fillMaxHeight(),
            )
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = state.step,
                        transitionSpec = {
                            if (targetState > initialState) {
                                (slideInHorizontally(
                                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
                                ) { it / 10 } + fadeIn(tween(180))) togetherWith
                                    (slideOutHorizontally(
                                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 460f),
                                    ) { -it / 14 } + fadeOut(tween(120)))
                            } else {
                                (slideInHorizontally(
                                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
                                ) { -it / 10 } + fadeIn(tween(180))) togetherWith
                                    (slideOutHorizontally(
                                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 460f),
                                    ) { it / 14 } + fadeOut(tween(120)))
                            }
                        },
                        label = "wizard-page",
                    ) { step ->
                        when (step) {
                            0 -> ChassisPage(state)
                            1 -> GimbalPage()
                            2 -> ControlsPage()
                            3 -> ReviewPage()
                            4 -> CodePage(autoplay = state.autoplay, onBurn = { state.step = 5 })
                            else -> DeployPage(autoplay = state.autoplay, onDone = { state.goHome() })
                        }
                    }
                }
                WizardBottomBar(state)
            }
        }
    }
}

@Composable
private fun WizardTopBar(state: AppState, saving: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 0.dp,
                color = Color.Transparent,
                shape = RoundedCornerShape(0.dp),
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconActionButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回工作台",
            onClick = state::goHome,
        )
        BrandMark(size = 34.dp)
        Box(
            Modifier
                .size(34.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(
                    Brush.linearGradient(
                        listOf(state.project.accent, state.project.accent.copy(alpha = 0.4f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                state.project.kind.short,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFF06191C),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(state.project.name, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                "${state.project.kind.label} · 格式 ${state.project.format} · 自动保存",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusBadge(
            status = if (saving) "保存中" else "已保存",
            icon = if (saving) Icons.Default.Refresh else Icons.Default.CloudDone,
            container = if (saving) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            content = if (saving) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        IconActionButton(
            icon = if (state.dark) Icons.Default.LightMode else Icons.Default.DarkMode,
            contentDescription = "切换主题",
            onClick = { state.dark = !state.dark },
        )
    }
}

@Composable
private fun WizardBottomBar(state: AppState) {
    val isLast = state.step == infantrySteps.lastIndex
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 28.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressiveButton(
            text = "上一步",
            onClick = { if (state.step > 0) state.step-- },
            variant = ButtonVariant.Text,
            enabled = state.step > 0,
            leadingIcon = Icons.AutoMirrored.Filled.ArrowBack,
        )
        Spacer(Modifier.weight(1f))
        Text(
            "第 ${state.step + 1} / ${infantrySteps.size} 步 · ${infantrySteps[state.step]}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        NextActionButton(
            state = state,
            isLast = isLast,
            label = when (state.step) {
                3 -> "生成代码"
                4 -> "烧录"
                5 -> "完成"
                else -> "下一步"
            },
        )
    }
}

@Composable
private fun NextActionButton(state: AppState, isLast: Boolean, label: String) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ExpressiveButton(
                text = label,
                onClick = {
                    if (isLast) {
                        state.goHome()
                    } else {
                        state.step++
                    }
                },
                trailingIcon = if (!isLast) Icons.AutoMirrored.Filled.ArrowForward else null,
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
            )
            IconActionButton(
                icon = Icons.Default.KeyboardArrowDown,
                contentDescription = "更多步骤操作",
                onClick = { menuOpen = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("跳到检查与摘要") },
                onClick = { menuOpen = false; state.step = 3 },
            )
            DropdownMenuItem(
                text = { Text("跳到生成代码") },
                onClick = { menuOpen = false; state.step = 4 },
            )
            DropdownMenuItem(
                text = { Text("跳到烧录") },
                onClick = { menuOpen = false; state.step = 5 },
            )
        }
    }
}

@Composable
private fun PageHeader(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMediumEmphasized)
        Spacer(Modifier.height(6.dp))
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// Step 1：遥控器与底盘
// ---------------------------------------------------------------------------

@Composable
private fun ChassisPage(state: AppState) {
    var channel by remember { mutableStateOf("36") }
    var deadzone by remember { mutableStateOf("100") }
    val directions = remember { mutableStateListOf(*demoWheels.map { it.direction }.toTypedArray()) }
    var chassisEnabled by remember { mutableStateOf(true) }
    var sprintEnabled by remember { mutableStateOf(false) }
    var reverseTurn by remember { mutableStateOf(false) }
    var normalSpeed by remember { mutableFloatStateOf(6000f) }
    var sprintSpeed by remember { mutableFloatStateOf(8000f) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        PageHeader(
            title = "遥控器与底盘",
            description = "先确认通信参数和四轮接线；后续页面会据此检查 IO 冲突。",
        )
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("遥控器", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag("NRF24L01 · 2.4GHz")
            }
            VGap(14.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(
                    label = "通道号",
                    value = channel,
                    onValueChange = { channel = it },
                    modifier = Modifier.weight(1f),
                    suffix = "0–125",
                )
                LabeledField(
                    label = "摇杆死区",
                    value = deadzone,
                    onValueChange = { deadzone = it },
                    modifier = Modifier.weight(1f),
                    suffix = "0–2047",
                )
            }
            VGap(12.dp)
            InfoBanner("通道号必须与遥控器一致；摇杆死区建议不超过 500，过大会让微操变钝。")
        }
        VGap(16.dp)
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("四轮底盘", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag("duty 0–10000", leading = Icons.Default.Memory)
            }
            VGap(10.dp)
            ToggleSettingRow(
                title = "启用底盘控制",
                subtitle = "关闭后四个底盘电机引脚不再被占用，可在动作映射中作为普通输出使用。",
                checked = chassisEnabled,
                onCheckedChange = { chassisEnabled = it },
            )
            VGap(10.dp)
            InfoBanner(
                "IO 名称同时标明扩展板 PWM 与方向引脚；同侧前后轮可以共用一个 IO。",
                icon = Icons.Default.Info,
            )
            Hairline(Modifier.padding(vertical = 12.dp))
            demoWheels.forEachIndexed { index, wheel ->
                Staggered(index) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.width(84.dp)) {
                            Text(wheel.position, style = MaterialTheme.typography.bodyLargeEmphasized)
                            Text(
                                if (index % 2 == 0) "PWM" else "PWM + DIR",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LabeledField(
                            label = "IO 名称",
                            value = wheel.pin,
                            onValueChange = {},
                            modifier = Modifier.width(176.dp),
                        )
                        DirectionGroup(
                            forward = directions[index],
                            onChange = { directions[index] = it },
                            enabled = chassisEnabled,
                        )
                        Spacer(Modifier.weight(1f))
                        IconActionButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "翻转方向",
                            onClick = { directions[index] = !directions[index] },
                        )
                    }
                }
            }
        }
        VGap(16.dp)
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Text("速度与手感", style = MaterialTheme.typography.titleLargeEmphasized)
            VGap(6.dp)
            ValueSlider(
                title = "普通速度",
                value = normalSpeed,
                range = 0f..10000f,
                onValueChange = { normalSpeed = it },
                supporting = "按下左摇杆启用冲刺时，会在两者之间平滑切换",
                format = { "duty ${it.toInt()}" },
            )
            ValueSlider(
                title = "冲刺速度",
                value = sprintSpeed,
                range = 0f..10000f,
                onValueChange = { sprintSpeed = it },
                enabled = sprintEnabled,
                supporting = "建议不低于 9000，否则底盘移动速度可能变慢",
                format = { "duty ${it.toInt()}" },
            )
            ToggleSettingRow(
                title = "按下左摇杆启用冲刺",
                checked = sprintEnabled,
                onCheckedChange = { sprintEnabled = it },
            )
            Hairline(Modifier.padding(vertical = 10.dp))
            ToggleSettingRow(
                title = "反转左右转向",
                subtitle = "前后移动正常，但左右操控相反时启用",
                checked = reverseTurn,
                onCheckedChange = { reverseTurn = it },
            )
        }
        VGap(24.dp)
    }
}

@Composable
fun DirectionGroup(
    forward: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val groupColors = ToggleButtonDefaults.colors(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        disabledContainerColor = Color.Transparent,
        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.5f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleButton(
            checked = forward,
            onCheckedChange = { if (enabled) onChange(true) },
            enabled = enabled,
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = groupColors,
        ) {
            Text("正向", style = MaterialTheme.typography.labelMedium)
        }
        ToggleButton(
            checked = !forward,
            onCheckedChange = { if (enabled) onChange(false) },
            enabled = enabled,
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = groupColors,
        ) {
            Text("反向", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun InfoBanner(
    text: String,
    icon: ImageVector = Icons.Default.Info,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(container.copy(alpha = 0.65f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = content)
    }
}

// ---------------------------------------------------------------------------
// Step 2 / 3：云台与拨弹、控制与摩擦轮
// ---------------------------------------------------------------------------

@Composable
private fun GimbalPage() {
    var yawPin by remember { mutableStateOf("MP74") }
    var pitchPin by remember { mutableStateOf("MP03") }
    var yawLimit by remember { mutableFloatStateOf(60f) }
    var pitchLimit by remember { mutableFloatStateOf(45f) }
    var feederPin by remember { mutableStateOf("P60") }
    var feederTime by remember { mutableFloatStateOf(12f) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        PageHeader(
            title = "云台与拨弹",
            description = "描述云台两轴与拨弹机构的输出脚，下一页会据此推导控制映射。",
        )
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("云台两轴", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag("舵机 · 50Hz")
            }
            VGap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ServoCard("Yaw 水平", yawPin, { yawPin = it }, yawLimit, { yawLimit = it }, Modifier.weight(1f))
                ServoCard("Pitch 俯仰", pitchPin, { pitchPin = it }, pitchLimit, { pitchLimit = it }, Modifier.weight(1f))
            }
        }
        VGap(16.dp)
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("拨弹机构", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag("P60 / PWM")
            }
            VGap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LabeledField("拨弹 IO", feederPin, { feederPin = it }, Modifier.width(180.dp))
                Column {
                    Text("触发方向", style = MaterialTheme.typography.bodyLargeEmphasized)
                    Spacer(Modifier.height(6.dp))
                    DirectionGroup(forward = true, onChange = {})
                }
            }
            VGap(8.dp)
            ValueSlider(
                title = "单发时长",
                value = feederTime,
                range = 4f..60f,
                onValueChange = { feederTime = it },
                supporting = "时间过长时，单发期间底盘和云台会失去响应",
                format = { "${it.toInt()} ms" },
            )
        }
        VGap(24.dp)
    }
}

@Composable
private fun ServoCard(
    title: String,
    pin: String,
    onPinChange: (String) -> Unit,
    limit: Float,
    onLimitChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f))
            .padding(14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmallEmphasized)
        VGap(10.dp)
        LabeledField("IO 名称", pin, onPinChange, Modifier.fillMaxWidth(), suffix = "PWM")
        VGap(8.dp)
        Text(
            "机械限位 ±${limit.toInt()}°",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(value = limit, onValueChange = onLimitChange, valueRange = 0f..90f)
    }
}

@Composable
private fun ControlsPage() {
    var frictionPin by remember { mutableStateOf("P64") }
    var frictionMax by remember { mutableFloatStateOf(800f) }
    var activation by remember { mutableFloatStateOf(1000f) }
    var p64Only by remember { mutableStateOf(true) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        PageHeader(
            title = "控制与摩擦轮",
            description = "摩擦轮的安全栈与按键映射：这里的参数会直接影响生成的代码。",
        )
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("摩擦轮", style = MaterialTheme.typography.titleLargeEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag("安全栈", leading = Icons.Default.Bolt)
            }
            VGap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField("摩擦轮 IO", frictionPin, { frictionPin = it }, Modifier.weight(1f))
                LabeledField("满油占空比", "800", {}, Modifier.weight(1f), suffix = "500–800")
            }
            VGap(10.dp)
            ValueSlider(
                title = "满油路线",
                value = frictionMax,
                range = 500f..800f,
                onValueChange = { frictionMax = it },
                supporting = "低于 650 只会提醒；真实上限受电池电压影响",
                format = { it.toInt().toString() },
            )
            ValueSlider(
                title = "启动延时",
                value = activation,
                range = 0f..2000f,
                onValueChange = { activation = it },
                format = { "${it.toInt()} ms" },
            )
            ToggleSettingRow(
                title = "P64 单路控制",
                subtitle = "关闭后可让 P66 同时参与差速补偿",
                checked = p64Only,
                onCheckedChange = { p64Only = it },
            )
        }
        VGap(16.dp)
        ExpressiveCard(modifier = Modifier.fillMaxWidth()) {
            Text("按键映射预览", style = MaterialTheme.typography.titleLargeEmphasized)
            VGap(10.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KeyCap("R1", "拨弹")
                KeyCap("R2", "取弹")
                KeyCap("L1", "摩擦轮")
                KeyCap("L2", "反转")
            }
            VGap(10.dp)
            InfoBanner("演示页只做映射预览；正式版本会与 pieblock_core 的校验器联动。", icon = Icons.Default.Info)
        }
        VGap(24.dp)
    }
}

@Composable
private fun KeyCap(key: String, action: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        Text(action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------
// Step 4：检查与摘要
// ---------------------------------------------------------------------------

@Composable
private fun ReviewPage() {
    var revision by remember { mutableIntStateOf(0) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        PageHeader(
            title = "检查与配置摘要",
            description = "生成前完成跨页面检查；点击问题的箭头可以回到对应步骤。",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryCard("错误", 2, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer, Modifier.weight(1f))
            SummaryCard("警告", 3, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.tertiaryContainer, Modifier.weight(1f))
            SummaryCard("提示", 1, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            ExpressiveButton(
                text = "重新检查",
                onClick = { revision++ },
                variant = ButtonVariant.Tonal,
                leadingIcon = Icons.Default.Refresh,
            )
        }
        VGap(16.dp)
        ExpressiveCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
            key(revision) {
                demoChecks.forEachIndexed { index, item ->
                    Staggered(index) { CheckRow(item) }
                    if (index != demoChecks.lastIndex) {
                        Hairline(Modifier.padding(vertical = 2.dp))
                    }
                }
            }
        }
        VGap(24.dp)
    }
}

@Composable
private fun SummaryCard(
    label: String,
    count: Int,
    accent: Color,
    container: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(container.copy(alpha = 0.6f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$count", style = MaterialTheme.typography.headlineSmallEmphasized, color = accent)
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CheckRow(item: CheckItem) {
    val (icon, accent) = when (item.severity) {
        Severity.Error -> Icons.Default.ErrorOutline to MaterialTheme.colorScheme.error
        Severity.Warning -> Icons.Default.Warning to MaterialTheme.colorScheme.tertiary
        Severity.Info -> Icons.Default.Info to MaterialTheme.colorScheme.primary
        Severity.Ok -> Icons.Default.CheckCircle to MaterialTheme.colorScheme.primary
    }
    var hovered by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(
                if (hovered) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f) else Color.Transparent,
            )
            .clickable { hovered = !hovered }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium)
            Text(
                item.field,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Step 5：生成代码
// ---------------------------------------------------------------------------

private enum class BuildState { Idle, Compiling, Success }

@Composable
private fun CodePage(autoplay: Boolean, onBurn: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var build by remember { mutableStateOf(BuildState.Idle) }
    var logCount by remember { mutableIntStateOf(0) }
    var toolbarExpanded by remember { mutableStateOf(true) }
    val lines = remember(tab) { if (tab == 0) demoCode else asmLines() }
    val reveal = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(tab) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(950))
    }
    LaunchedEffect(build) {
        if (build == BuildState.Compiling) {
            logCount = 0
            progress.snapTo(0f)
            launch { progress.animateTo(1f, tween(2200)) }
            demoBuildLog.forEach {
                delay(460)
                logCount++
            }
            delay(160)
            build = BuildState.Success
        }
    }
    LaunchedEffect(autoplay) {
        if (autoplay) {
            delay(1600)
            build = BuildState.Compiling
            delay(900)
            toolbarExpanded = false
            delay(1100)
            toolbarExpanded = true
        } else if (System.getenv("PIEBLOCK_DEMO_AUTORUN") == "1") {
            delay(1400)
            build = BuildState.Compiling
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "生成代码",
            description = "代码根据项目配置实时生成；只读，不会写回工程文件。",
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("main.c", style = MaterialTheme.typography.titleLargeEmphasized)
                PillTag("只读", leading = Icons.Default.Terminal)
                Spacer(Modifier.weight(1f))
                val tabColors = ToggleButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    ToggleButton(
                        checked = tab == 0,
                        onCheckedChange = { tab = 0 },
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        colors = tabColors,
                    ) { Text("C 代码", style = MaterialTheme.typography.labelMedium) }
                    ToggleButton(
                        checked = tab == 1,
                        onCheckedChange = { tab = 1 },
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        colors = tabColors,
                    ) { Text("汇编", style = MaterialTheme.typography.labelMedium) }
                }
                IconActionButton(
                    icon = Icons.Default.ContentCopy,
                    contentDescription = "复制代码",
                    onClick = {},
                )
                IconActionButton(
                    icon = Icons.Default.Download,
                    contentDescription = "导出 main.c",
                    onClick = {},
                )
            }
            VGap(14.dp)
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CodePanel(
                        lines = lines,
                        revealProgress = reveal.value,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    BuildInspector(
                        build = build,
                        progress = progress.value,
                        logCount = logCount,
                        onCompile = { build = BuildState.Compiling },
                        onBurn = onBurn,
                        modifier = Modifier.width(320.dp).fillMaxHeight(),
                    )
                }
                HorizontalFloatingToolbar(
                    expanded = toolbarExpanded,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                    leadingContent = {
                        Text(
                            "main.c · ${demoCode.size} 行",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    trailingContent = {
                        IconActionButton(
                            icon = if (toolbarExpanded) {
                                Icons.Default.KeyboardArrowDown
                            } else {
                                Icons.Default.KeyboardArrowUp
                            },
                            contentDescription = "展开/折叠工具栏",
                            onClick = { toolbarExpanded = !toolbarExpanded },
                        )
                    },
                    content = {
                        ToolbarAction(Icons.Default.ContentCopy, "复制")
                        ToolbarAction(Icons.Default.Search, "搜索")
                        ToolbarAction(Icons.Default.Download, "导出")
                    },
                )
                Spacer(Modifier.height(72.dp))
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ToolbarAction(icon: ImageVector, label: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(100))
            .clickable {}
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun BuildInspector(
    build: BuildState,
    progress: Float,
    logCount: Int,
    onCompile: () -> Unit,
    onBurn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExpressiveCard(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(18.dp),
    ) {
        Text("构建产物", style = MaterialTheme.typography.titleMediumEmphasized)
        Text(
            "SDCC C251 · 离线工具链",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VGap(16.dp)
        when (build) {
            BuildState.Idle -> {
                Text("尚未编译", style = MaterialTheme.typography.titleSmallEmphasized)
                VGap(4.dp)
                Text(
                    "生成代码是纯配置推导；点下面的按钮跑一次完整的离线构建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                ExpressiveButton(
                    text = "编译固件",
                    onClick = onCompile,
                    leadingIcon = Icons.Default.Bolt,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BuildState.Compiling -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ContainedLoadingIndicator()
                    Column {
                        Text("正在编译", style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            "main.c → main.rel → main.hex",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                VGap(12.dp)
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                VGap(14.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    demoBuildLog.forEachIndexed { index, log ->
                        AnimatedVisibility(
                            visible = index < logCount,
                            enter = fadeIn(tween(160)) + slideInHorizontally(tween(200)) { it / 6 },
                        ) {
                            Text(
                                log,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonoFamily,
                                    fontSize = 11.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "构建中会进行地址与校验和检查",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BuildState.Success -> {
                val pop = remember { Animatable(0.4f) }
                LaunchedEffect(Unit) {
                    pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = pop.value
                                scaleY = pop.value
                            }
                            .clip(MaterialShapes.Cookie9Sided.toShape())
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Column {
                        Text("HEX 校验通过", style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            "main.hex · 12.4 KB",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                VGap(14.dp)
                InspectRow("地址范围", "0x0000 – 0x2FFF")
                InspectRow("固件指纹", "sha256:9f3c…a71b")
                InspectRow("构建耗时", "1.8 s")
                Spacer(Modifier.weight(1f))
                ExpressiveButton(
                    text = "烧录到主控板",
                    onClick = onBurn,
                    leadingIcon = Icons.Default.Usb,
                    modifier = Modifier.fillMaxWidth(),
                )
                VGap(8.dp)
                ExpressiveButton(
                    text = "查看列表文件",
                    onClick = {},
                    variant = ButtonVariant.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun InspectRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// ---------------------------------------------------------------------------
// Step 6：烧录
// ---------------------------------------------------------------------------

private enum class BurnState { Idle, Running, Success }

@Composable
private fun DeployPage(autoplay: Boolean, onDone: () -> Unit) {
    var burn by remember { mutableStateOf(BurnState.Idle) }
    val progress = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    var replayKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(burn, replayKey) {
        if (burn == BurnState.Running) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(2400))
            burn = BurnState.Success
        }
        if (burn == BurnState.Success) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(900, easing = LinearEasing))
        }
    }
    LaunchedEffect(autoplay) {
        if (autoplay || System.getenv("PIEBLOCK_DEMO_AUTORUN") == "1") {
            delay(700)
            burn = BurnState.Running
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(600.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PageHeader(
                title = "烧录到主控板",
                description = "USB-HID 直连 STC32G；Windows 即插即用，Linux 需要 udev 规则。",
            )
            ExpressiveCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("STC32G · USB-HID", style = MaterialTheme.typography.titleLargeEmphasized)
                    Spacer(Modifier.weight(1f))
                    PillTag(
                        when (burn) {
                            BurnState.Idle -> "已连接"
                            BurnState.Running -> "写入中"
                            BurnState.Success -> "已完成"
                        },
                        container = if (burn == BurnState.Success) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (burn == BurnState.Success) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                VGap(18.dp)
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    BoardIllustration(
                        modifier = Modifier.fillMaxSize(),
                        active = burn != BurnState.Idle,
                        success = burn == BurnState.Success,
                        progress = progress.value,
                    )
                }
                VGap(18.dp)
                when (burn) {
                    BurnState.Idle -> {
                        Text(
                            "将主控板靠近 USB 口，确认 BOOT 开关在 ROM 模式。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        VGap(14.dp)
                        ExpressiveButton(
                            text = "开始烧录",
                            onClick = { burn = BurnState.Running },
                            leadingIcon = Icons.Default.Bolt,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BurnState.Running -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            CircularWavyProgressIndicator(progress = { progress.value })
                            Column {
                                Text("正在写入固件…", style = MaterialTheme.typography.titleSmallEmphasized)
                                Text(
                                    "${(progress.value * 100).toInt()}% · 20 字节状态回传",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        VGap(14.dp)
                        LinearWavyProgressIndicator(
                            progress = { progress.value },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BurnState.Success -> {
                        val scale by animateFloatAsState(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f),
                            label = "burn-success-scale",
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(
                                Modifier
                                    .size(56.dp)
                                    .graphicsLayer { scaleX = scale; scaleY = scale }
                                    .clip(MaterialShapes.Cookie9Sided.toShape())
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Column {
                                Text("烧录完成", style = MaterialTheme.typography.titleLargeEmphasized)
                                Text(
                                    "12.4 KB · 校验和 0x5AC3 · 1.9 s",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        VGap(18.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExpressiveButton(
                                text = "重新烧录",
                                onClick = { replayKey++; burn = BurnState.Running },
                                variant = ButtonVariant.Tonal,
                                leadingIcon = Icons.Default.Refresh,
                            )
                            ExpressiveButton(
                                text = "回到工作台",
                                onClick = onDone,
                                leadingIcon = Icons.Default.Check,
                            )
                        }
                    }
                }
            }
            VGap(12.dp)
            Text(
                "Linux 用户：烧录页可一键安装 udev 规则；Demo 不接触真实 USB 设备。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ConfettiBurst(trigger = burn, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun BoardIllustration(
    modifier: Modifier = Modifier,
    active: Boolean,
    success: Boolean,
    progress: Float,
) {
    val scheme = MaterialTheme.colorScheme
    val pulse = rememberInfiniteTransition(label = "board-pulse")
    val glow by pulse.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "board-glow",
    )
    Canvas(modifier) {
        val boardWidth = size.width * 0.78f
        val boardHeight = size.height * 0.66f
        val left = (size.width - boardWidth) / 2f
        val top = (size.height - boardHeight) / 2f
        val boardColor = scheme.surfaceContainerHighest
        drawRoundRect(
            color = boardColor,
            topLeft = Offset(left, top),
            size = Size(boardWidth, boardHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
        )
        drawRoundRect(
            color = if (success) scheme.primary.copy(alpha = 0.9f) else scheme.outlineVariant.copy(alpha = 0.7f),
            topLeft = Offset(left, top),
            size = Size(boardWidth, boardHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx()),
        )
        // 芯片
        val chipSize = boardHeight * 0.32f
        val chipLeft = left + boardWidth * 0.36f
        val chipTop = top + boardHeight * 0.28f
        drawRoundRect(
            color = scheme.surfaceContainerLowest,
            topLeft = Offset(chipLeft, chipTop),
            size = Size(chipSize, chipSize),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
        )
        drawRoundRect(
            color = if (active) scheme.primary.copy(alpha = glow) else scheme.tertiary.copy(alpha = 0.4f),
            topLeft = Offset(chipLeft + 4.dp.toPx(), chipTop + 4.dp.toPx()),
            size = Size(chipSize - 8.dp.toPx(), chipSize - 8.dp.toPx()),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
            style = Stroke(width = 1.dp.toPx()),
        )
        // 引脚
        repeat(6) { i ->
            val y = top + boardHeight * 0.16f + i * boardHeight * 0.12f
            drawRoundRect(
                color = scheme.outlineVariant.copy(alpha = 0.7f),
                topLeft = Offset(left + boardWidth * 0.08f, y),
                size = Size(boardWidth * 0.12f, 2.5.dp.toPx()),
            )
            drawRoundRect(
                color = scheme.outlineVariant.copy(alpha = 0.7f),
                topLeft = Offset(left + boardWidth * 0.80f, y),
                size = Size(boardWidth * 0.12f, 2.5.dp.toPx()),
            )
        }
        // USB 连接
        val usbColor = if (success) scheme.primary else scheme.secondary.copy(alpha = 0.8f)
        drawRoundRect(
            color = usbColor,
            topLeft = Offset(left + boardWidth * 0.44f, top + boardHeight - 4.dp.toPx()),
            size = Size(boardWidth * 0.18f, 4.dp.toPx()),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
        )
        // 进度描边
        if (active && !success) {
            drawRect(
                color = scheme.primary.copy(alpha = progress * 0.25f),
                topLeft = Offset(left, top),
                size = Size(boardWidth, boardHeight * progress),
            )
        }
    }
}

/** 烧录成功时的粒子爆发（纯 Canvas，不依赖第三方库）。 */
@Composable
private fun ConfettiBurst(trigger: BurnState, modifier: Modifier = Modifier) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger == BurnState.Success) {
            t.snapTo(0f)
            t.animateTo(1f, tween(900, easing = LinearEasing))
        }
    }
    val particles = remember {
        List(28) { index ->
            val angle = (index * 360f / 28f + (index % 5) * 13f)
            Particle(angle, (0.7f + (index % 4) * 0.18f), 6f + (index % 3) * 3f)
        }
    }
    if (t.value > 0f && t.value < 1f) {
        val scheme = MaterialTheme.colorScheme
        Canvas(modifier) {
            val center = Offset(size.width / 2f, size.height / 2f)
            particles.forEachIndexed { index, particle ->
                val angle = Math.toRadians(particle.angle.toDouble())
                val distance = t.value * 360.dp.toPx() * particle.speed
                val x = center.x + kotlin.math.cos(angle).toFloat() * distance
                val y = center.y + kotlin.math.sin(angle).toFloat() * distance + (t.value * t.value) * 160.dp.toPx()
                val color = when (index % 4) {
                    0 -> scheme.primary
                    1 -> scheme.secondary
                    2 -> scheme.tertiary
                    else -> scheme.primaryContainer
                }
                drawCircle(
                    color = color.copy(alpha = 1f - t.value),
                    radius = particle.radius.dp.toPx() * (1f - t.value * 0.4f),
                    center = Offset(x, y),
                )
            }
        }
    }
}

private data class Particle(val angle: Float, val speed: Float, val radius: Float)
