@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.demo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.demo.AppState
import asia.pieblock.demo.theme.Staggered
import asia.pieblock.demo.theme.defaultSpatial
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MotionLabScreen(state: AppState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        MotionLabHeader(state)
        Column(Modifier.padding(horizontal = 32.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabTile(
                    title = "物理弹簧 vs 曲线近似",
                    spec = "MotionScheme vs Cubic",
                    description = "同一段位移，上面是官方 MotionScheme 的弹簧，下面是 Flutter 端用 Cubic 近似 M3E 的曲线。",
                    index = 0,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { SpringCurveDemo(state) }
                LabTile(
                    title = "按钮按压形变",
                    spec = "press morph",
                    description = "胶囊容器在按下时收缩到 8dp 圆角，回弹由当前动效方案驱动。",
                    index = 1,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { PressMorphDemo(state) }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabTile(
                    title = "官方 FAB 菜单",
                    spec = "FloatingActionButtonMenu",
                    description = "M3E 的 FAB 菜单会带着相邻项依次弹出，图标在展开/收起时形变。",
                    index = 2,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { FabMenuDemo(state) }
                LabTile(
                    title = "波浪加载与形状 morph",
                    spec = "LoadingIndicator",
                    description = "官方 LoadingIndicator 在形状之间连续 morph，波浪进度则用波的相位差表达进度。",
                    index = 3,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { LoadingDemo(state) }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabTile(
                    title = "M3E 形状系统",
                    spec = "MaterialShapes",
                    description = "cookie、burst、pill、clover：M3E 的 34 种形状，直接来自官方形状库。",
                    index = 4,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { ShapeDemo(state) }
                LabTile(
                    title = "分步转场",
                    spec = "AnimatedContent",
                    description = "向导页左右滑动 + 淡入淡出，这版转场用弹簧而不是固定时长。",
                    index = 5,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { StepTransitionDemo(replayTick = state.replayTick) }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LabTile(
                    title = "交错入场",
                    spec = "stagger + spring",
                    description = "卡片/标签以 45ms 级联入场，每个元素都走同一套 spatial spring。",
                    index = 6,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { StaggerDemo(state) }
                LabTile(
                    title = "波浪进度与数字",
                    spec = "CircularWavy",
                    description = "Circle 进度环同样使用波浪语义；数字用滚动动画跟随进度。",
                    index = 7,
                    state = state,
                    modifier = Modifier.weight(1f),
                ) { ProgressDemo(state) }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "切换顶部的「表现 / 标准」会实时替换 MaterialTheme.motionScheme，上面的所有动效立即重算；" +
                    "这正是 Compose 侧与 Flutter 侧最大的实现差异。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun MotionLabHeader(state: AppState) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconActionButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回工作台",
            onClick = state::goHome,
        )
        Column(Modifier.weight(1f)) {
            Text("M3E 动效实验室", style = MaterialTheme.typography.headlineMediumEmphasized)
            Text(
                "把官方 Material3 Expressive 组件和 motion scheme 摊开对比，看看和 Flutter 的差距在哪里。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MotionSchemeSwitch(
            expressive = state.expressiveMotion,
            onChange = { state.expressiveMotion = it },
        )
        ExpressiveButton(
            text = "重播全部",
            onClick = state::replay,
            variant = ButtonVariant.Tonal,
            leadingIcon = Icons.Default.Refresh,
        )
    }
}

@Composable
private fun LabTile(
    title: String,
    spec: String,
    description: String,
    index: Int,
    state: AppState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Staggered(index, modifier = modifier) {
        ExpressiveCard(
            modifier = Modifier.fillMaxWidth().height(246.dp),
            contentPadding = PaddingValues(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                Spacer(Modifier.weight(1f))
                PillTag(spec, container = MaterialTheme.colorScheme.surfaceContainerHigh)
            }
            VGap(4.dp)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
            Spacer(Modifier.height(10.dp))
            key(state.replayTick) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
                        .padding(14.dp),
                    content = content,
                )
            }
        }
    }
}

/** 弹簧 vs Flutter 曲线：同一条轨道的两个小球。 */
@Composable
private fun SpringCurveDemo(state: AppState) {
    val springSpec = defaultSpatial()
    val curvePos = remember { Animatable(0f) }
    val springPos = remember { Animatable(0f) }
    var cycle by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.replayTick) {
        while (true) {
            cycle++
            springPos.snapTo(0f)
            curvePos.snapTo(0f)
            launch { springPos.animateTo(1f, springSpec) }
            launch {
                curvePos.animateTo(
                    1f,
                    tween(
                        durationMillis = 500,
                        easing = CubicBezierEasing(0.38f, 1.21f, 0.22f, 1.0f),
                    ),
                )
            }
            delay(1200)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        TrackRow(
            label = "Compose · MotionScheme",
            color = MaterialTheme.colorScheme.primary,
            position = springPos.value,
        )
        TrackRow(
            label = "Flutter · Cubic 近似",
            color = MaterialTheme.colorScheme.secondary,
            position = curvePos.value,
        )
        Text(
            "上方弹簧会越界回弹；下方 Cubic 500ms 准时停住。",
            style = MaterialTheme.typography.bodySmall,
            fontSize = 10.sp,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrackRow(label: String, color: androidx.compose.ui.graphics.Color, position: Float) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BoxWithConstraintsCompat(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(100))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        ) { width ->
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = (width.toPx() - 28.dp.toPx()) * position.coerceIn(-0.06f, 1.08f)
                    }
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun BoxWithConstraintsCompat(
    modifier: Modifier,
    content: @Composable BoxScope.(width: androidx.compose.ui.unit.Dp) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        content(maxWidth)
    }
}

/** 三个按钮依次自动按下，展示 20dp ↔ 8dp 的按压形变。 */
@Composable
private fun PressMorphDemo(state: AppState) {
    var phase by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.replayTick) {
        while (true) {
            for (i in 0..2) {
                phase = i
                delay(700)
            }
            phase = -1
            delay(700)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            MorphButton("主要动作", phase == 0, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
            MorphButton("次要动作", phase == 1, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
            MorphButton("文本按钮", phase == 2, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DirectionGroupPreview()
    }
}

@Composable
private fun DirectionGroupPreview() {
    var forward by remember { mutableStateOf(true) }
    Row {
        DirectionGroup(forward = forward, onChange = { forward = it })
    }
}

@Composable
private fun MorphButton(label: String, pressed: Boolean, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    val corner by animateDpAsState(
        targetValue = if (pressed) 8.dp else 20.dp,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 600f),
        label = "morph-corner",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "morph-scale",
    )
    Box(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(corner))
            .background(container)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

/** 官方 FAB 菜单：自动展开再收起。 */
@Composable
private fun FabMenuDemo(state: AppState) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.replayTick) {
        expanded = false
        while (true) {
            delay(700)
            expanded = true
            delay(1800)
            expanded = false
            delay(900)
        }
    }
    Box(Modifier.fillMaxSize()) {
        FloatingActionButtonMenu(
            expanded = expanded,
            modifier = Modifier.align(Alignment.BottomEnd),
            button = {
                ToggleFloatingActionButton(
                    checked = expanded,
                    onCheckedChange = { expanded = it },
                ) {
                    Icon(if (expanded) Icons.Default.Close else Icons.Default.Add, contentDescription = "FAB")
                }
            },
        ) {
            FloatingActionButtonMenuItem(
                onClick = { expanded = false },
                icon = { Icon(Icons.Default.Star, null) },
                text = { Text("新建步兵") },
            )
            FloatingActionButtonMenuItem(
                onClick = { expanded = false },
                icon = { Icon(Icons.Default.Bolt, null) },
                text = { Text("新建工程") },
            )
            FloatingActionButtonMenuItem(
                onClick = { expanded = false },
                icon = { Icon(Icons.Default.KeyboardArrowRight, null) },
                text = { Text("导入工程") },
            )
        }
        Column(Modifier.align(Alignment.TopStart)) {
            Text("官方组件", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "展开时相邻菜单项依次弹出，收起时反向回收。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoadingDemo(state: AppState) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.replayTick) {
        while (true) {
            for (i in 0..100) {
                progress = i / 100f
                delay(22)
            }
            delay(500)
            progress = 0f
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator()
            ContainedLoadingIndicator()
            LoadingIndicator()
        }
        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularWavyProgressIndicator(progress = { progress })
            Text(
                "${(progress * 100).toInt()}% · 波浪相位跟进度解耦",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ShapeDemo(state: AppState) {
    val shapes = listOf(
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Burst,
        MaterialShapes.SoftBurst,
        MaterialShapes.Pill,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.PuffyDiamond,
        MaterialShapes.Boom,
        MaterialShapes.Heart,
    )
    val transition = rememberInfiniteTransition(label = "shape-demo")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse),
        label = "shape-spin",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        shapes.forEachIndexed { index, polygon ->
            val shape = polygon.toShape()
            Box(
                Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        rotationZ = spin * 12f * (if (index % 2 == 0) 1f else -1f)
                    }
                    .clip(shape)
                    .background(
                        when (index % 4) {
                            0 -> MaterialTheme.colorScheme.primary
                            1 -> MaterialTheme.colorScheme.secondary
                            2 -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                    ),
            )
        }
    }
}

@Composable
private fun StepTransitionDemo(replayTick: Int) {
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(replayTick) {
        while (true) {
            step = 0
            delay(1300)
            step = 1
            delay(1600)
        }
    }
    AnimatedContent(
        targetState = step,
        transitionSpec = {
            val forward = targetState > initialState
            val enter = slideInHorizontally(
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
            ) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(180))
            val exit = slideOutHorizontally(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 460f),
            ) { if (forward) -it / 8 else it / 8 } + fadeOut(tween(120))
            enter togetherWith exit
        },
        label = "lab-step",
    ) { target ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text("${target + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
            }
            Column {
                Text(
                    if (target == 0) "遥控器与底盘" else "云台与拨弹",
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Text(
                    if (target == 0) "通道 36 · 死区 100 · 四轮已分配" else "Yaw MP74 · Pitch MP03 · 拨弹 P60",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StaggerDemo(state: AppState) {
    var cycle by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.replayTick) {
        while (true) {
            cycle++
            delay(2600)
        }
    }
    key(cycle) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (0 until 6).forEach { index ->
                Staggered(index) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("步骤 ${index + 1}", style = MaterialTheme.typography.labelMedium)
                        Text(
                            listOf("遥控器", "底盘", "云台", "拨弹", "摩擦轮", "检查").getOrElse(index) { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressDemo(state: AppState) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.replayTick) {
        while (true) {
            for (i in 0..100) {
                progress = i / 100f
                delay(18)
            }
            delay(900)
            progress = 0f
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularWavyProgressIndicator(progress = { progress })
        Column {
            Text(
                "${(progress * 100).toInt()}%",
                style = MaterialTheme.typography.displaySmallEmphasized,
            )
            Text(
                "烧录进度 · 官方 CircularWavyProgressIndicator",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Flutter 侧目前需要自绘波浪；Compose 侧是官方组件，随 motion scheme 变化。",
                style = MaterialTheme.typography.bodySmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}
