@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package asia.pieblock.demo.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.demo.AppState
import asia.pieblock.demo.data.DemoProject
import asia.pieblock.demo.data.HERO_SUBTITLE
import asia.pieblock.demo.data.HERO_TITLE
import asia.pieblock.demo.data.ProjectKind
import asia.pieblock.demo.data.demoProjects
import asia.pieblock.demo.theme.Staggered
import asia.pieblock.demo.theme.accentCyan
import asia.pieblock.demo.theme.fastSpatialFor
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: AppState,
    onOpenProject: (DemoProject) -> Unit,
    onOpenMotionLab: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        HomeBackdrop()
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            HomeTopBar(state, onOpenMotionLab)
            Hairline(Modifier.padding(horizontal = 32.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
            Column(Modifier.padding(horizontal = 40.dp)) {
                HeroSection(
                    onOpenDemo = { onOpenProject(demoProjects.first()) },
                    onOpenMotionLab = onOpenMotionLab,
                )
                VGap(36.dp)
                SectionHeader(
                    title = "最近工程",
                    subtitle = "点开任意工程，走进 M3E 化的分步向导",
                    trailing = { PillTag("共 4 个") },
                )
                VGap(16.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    demoProjects.forEachIndexed { index, project ->
                        Staggered(index, modifier = Modifier.weight(1f)) {
                            ProjectCard(
                                project = project,
                                onClick = { onOpenProject(project) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                VGap(36.dp)
                SectionHeader(
                    title = "这次重写想验证的三件事",
                    subtitle = "都是官方 Material3 1.5.0 能力，不靠自绘仿制",
                )
                VGap(16.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    DesignPointCard(
                        modifier = Modifier.weight(1f),
                        index = 0,
                        icon = Icons.Outlined.AutoAwesome,
                        title = "官方 M3E 组件",
                        description = "ButtonGroup、FAB 菜单、波浪加载与形状系统全部来自 material3 1.5.0 stable。",
                    ) {
                        ContainedLoadingIndicator()
                    }
                    DesignPointCard(
                        modifier = Modifier.weight(1f),
                        index = 1,
                        icon = Icons.Default.Bolt,
                        title = "物理弹簧动效",
                        description = "MotionScheme.expressive() 统一下发 spring，不再像 Flutter 端那样维护曲线近似表。",
                    ) {
                        SpringDots()
                    }
                    DesignPointCard(
                        modifier = Modifier.weight(1f),
                        index = 2,
                        icon = Icons.Default.Star,
                        title = "10 级形状系统",
                        description = "M3E 的 cookie / burst / pill 形状让卡片和徽标拥有连续的曲率语言。",
                    ) {
                        ShapeSwatches()
                    }
                }
                VGap(30.dp)
                Text(
                    "数据来自 PIE-Block 真实工程结构（.pieproj 格式 23 与 17–22 兼容样本）；" +
                        "Demo 不接编译、烧录与文件系统，只验证设计与动效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VGap(40.dp)
            }
        }
        NewProjectFab(
            modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp),
            onOpenProject = onOpenProject,
        )
    }
}

@Composable
private fun HomeTopBar(state: AppState, onOpenMotionLab: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BrandMark(size = 40.dp)
        Column {
            Text("PIE-Block", style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                "RoboMaster 图形化配置 IDE · 桌面端",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        NavPill("工作台", selected = true, onClick = {})
        NavPill("动效实验室", selected = false, onClick = onOpenMotionLab)
        Spacer(Modifier.width(8.dp))
        MotionSchemeSwitch(
            expressive = state.expressiveMotion,
            onChange = { state.expressiveMotion = it },
        )
        IconActionButton(
            icon = if (state.dark) Icons.Default.LightMode else Icons.Default.DarkMode,
            contentDescription = "切换主题",
            onClick = { state.dark = !state.dark },
        )
    }
}

@Composable
private fun HeroSection(onOpenDemo: () -> Unit, onOpenMotionLab: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        Column(Modifier.weight(1f).padding(top = 22.dp)) {
            Staggered(0) {
                PillTag(
                    text = "MATERIAL 3 EXPRESSIVE · 桌面概念稿",
                    container = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    leading = Icons.Default.Star,
                )
            }
            VGap(20.dp)
            Staggered(1) {
                Text(
                    buildAnnotatedString {
                        val accent = ReferenceAccent
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                            append("把机器人配置，\n做成一件")
                        }
                        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Black)) {
                            append("让人想反复点击")
                        }
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                            append("的事。")
                        }
                    },
                    style = MaterialTheme.typography.displaySmallEmphasized.copy(
                        fontSize = 33.sp,
                        lineHeight = 44.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            VGap(16.dp)
            Staggered(2) {
                Text(
                    HERO_SUBTITLE,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            VGap(26.dp)
            Staggered(3) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExpressiveButton(
                        text = "打开演示工程",
                        onClick = onOpenDemo,
                        leadingIcon = Icons.Default.PlayArrow,
                    )
                    ExpressiveButton(
                        text = "M3E 动效实验室",
                        onClick = onOpenMotionLab,
                        variant = ButtonVariant.Tonal,
                        leadingIcon = Icons.Default.Refresh,
                    )
                }
            }
            VGap(30.dp)
            Staggered(4) {
                Row(horizontalArrangement = Arrangement.spacedBy(34.dp)) {
                    MiniStat("格式版本", "23", "兼容 17–22")
                    MiniStat("回归样本", "9", "golden fixtures")
                    MiniStat("离线工具链", "SDCC", "C251 · 主控板")
                }
            }
        }
        Box(Modifier.width(404.dp).height(410.dp)) {
            Staggered(2) {
                LiveM3ECard()
            }
        }
    }
}

private val ReferenceAccent: Color
    @Composable get() = accentCyan()

@Composable
private fun MiniStat(label: String, value: String, hint: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLargeEmphasized)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
    }
}

/**
 * 首屏右侧的“活体”组件预览：按钮按压缩形、官方加载指示器、
 * 波浪进度、connected 按钮组都在自动循环，全部使用官方组件。
 */
@Composable
private fun LiveM3ECard() {
    ExpressiveCard(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(22.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("官方组件实时预览", style = MaterialTheme.typography.titleMediumEmphasized)
            PillTag("LIVE", container = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        VGap(16.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("按压缩形", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AutoPressButton()
                }
                Hairline()
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator()
                    ContainedLoadingIndicator()
                    Box(Modifier.weight(1f)) {
                        AutoProgress()
                    }
                }
                Hairline()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("方向", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AutoConnectedGroup()
                }
                Hairline()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("形状", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ShapeSwatches()
                }
            }
        }
        VGap(14.dp)
        Text(
            "以上均为 Material3 1.5.0 的 Expressive API：M3E 主题、组件与动效已转正 stable。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoPressButton() {
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            pressed = true
            delay(280)
            pressed = false
        }
    }
    val corner by animateDpAsState(
        targetValue = if (pressed) 8.dp else 20.dp,
        animationSpec = fastSpatialFor(),
        label = "auto-press-corner",
    )
    Box(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "下一步",
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun AutoProgress() {
    var progress by remember { mutableStateOf(0.05f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(40)
            progress = (progress + 0.012f) % 1f
        }
    }
    LinearWavyProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

@Composable
private fun AutoConnectedGroup() {
    var selected by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2200)
            selected = (selected + 1) % 2
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        ToggleButton(
            checked = selected == 0,
            onCheckedChange = { selected = 0 },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
        ) { Text("正向", style = MaterialTheme.typography.labelMedium) }
        ToggleButton(
            checked = selected == 1,
            onCheckedChange = { selected = 1 },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
        ) { Text("反向", style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun SpringDots() {
    val transition = rememberInfiniteTransition(label = "spring-dots")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse),
        label = "spring-dot-t",
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.tertiary,
        ).forEachIndexed { index, color ->
            val phase = ((t + index * 0.3f) % 1f)
            Box(
                Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        translationY = -phase * 26f
                        scaleX = 1f + (1f - phase) * 0.15f
                        scaleY = scaleX
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun ShapeSwatches() {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            MaterialShapes.Cookie9Sided to MaterialTheme.colorScheme.primary,
            MaterialShapes.Burst to MaterialTheme.colorScheme.secondary,
            MaterialShapes.Pill to MaterialTheme.colorScheme.tertiary,
            MaterialShapes.Clover4Leaf to MaterialTheme.colorScheme.primaryContainer,
        ).forEachIndexed { index, (polygon, color) ->
            val shape = polygon.toShape()
            val transition = rememberInfiniteTransition(label = "shape-$index")
            val spin by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(5200, delayMillis = index * 260, easing = LinearEasing),
                    RepeatMode.Reverse,
                ),
                label = "shape-spin-$index",
            )
            Box(
                Modifier
                    .size(34.dp)
                    .graphicsLayer {
                        rotationZ = spin * 18f
                        scaleX = 1f + spin * 0.06f
                        scaleY = scaleX
                    }
                    .clip(shape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun ProjectCard(
    project: DemoProject,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExpressiveCard(
        modifier = modifier.height(200.dp),
        onClick = onClick,
        contentPadding = PaddingValues(18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Box(
                Modifier.size(46.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(
                    Brush.linearGradient(
                        listOf(project.accent, project.accent.copy(alpha = 0.45f)),
                    ),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    project.kind.short,
                    color = Color(0xFF06191C),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        VGap(14.dp)
        Text(project.name, style = MaterialTheme.typography.titleLargeEmphasized)
        VGap(6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PillTag(project.kind.label)
            PillTag("格式 ${project.format}")
        }
        Spacer(Modifier.weight(1f))
        Text(
            project.progress,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DesignPointCard(
    modifier: Modifier = Modifier,
    index: Int,
    icon: ImageVector,
    title: String,
    description: String,
    visual: @Composable () -> Unit,
) {
    Staggered(index, modifier = modifier) {
        ExpressiveCard(modifier = Modifier.fillMaxWidth().height(182.dp), contentPadding = PaddingValues(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(34.dp).clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            }
            VGap(8.dp)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            visual()
        }
    }
}

@Composable
private fun NewProjectFab(
    modifier: Modifier = Modifier,
    onOpenProject: (DemoProject) -> Unit,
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
                    if (expanded) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = "新建工程",
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = { expanded = false; onOpenProject(demoProjects[0]) },
            icon = { Icon(Icons.Default.DeveloperBoard, null) },
            text = { Text("新建步兵工程") },
        )
        FloatingActionButtonMenuItem(
            onClick = { expanded = false; onOpenProject(demoProjects[1]) },
            icon = { Icon(Icons.Default.Terminal, null) },
            text = { Text("新建工程机器人") },
        )
        FloatingActionButtonMenuItem(
            onClick = { expanded = false; onOpenProject(demoProjects[2]) },
            icon = { Icon(Icons.Default.MusicNote, null) },
            text = { Text("新建音乐工程") },
        )
    }
}

@Composable
private fun NavPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(100),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLargeEmphasized,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
        )
    }
}


/**
 * 背景：径向渐变 + 几个缓慢旋转的 M3E 形状，保持极低对比度。
 */
@Composable
private fun HomeBackdrop() {
    val transition = rememberInfiniteTransition(label = "home-backdrop")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(90_000, easing = LinearEasing)),
        label = "backdrop-rotation",
    )
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        radius = 900f,
                    ),
                ),
        )
        val cookie = MaterialShapes.Cookie9Sided.toShape()
        val burst = MaterialShapes.SoftBurst.toShape()
        Box(
            Modifier
                .size(360.dp)
                .graphicsLayer { rotationZ = rotation; alpha = 0.35f }
                .clip(cookie)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.05f))
                .align(Alignment.TopEnd)
                .offset(x = 110.dp, y = (-90).dp),
        )
        Box(
            Modifier
                .size(240.dp)
                .graphicsLayer { rotationZ = -rotation * 0.6f; alpha = 0.4f }
                .clip(burst)
                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.05f))
                .align(Alignment.BottomStart)
                .offset(x = (-80).dp, y = 90.dp),
        )
    }
}
