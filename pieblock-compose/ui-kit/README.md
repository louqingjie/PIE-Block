# ui-kit · Material 3 Expressive 设计系统

`pieblock-compose/ui-kit` 是 PIE-Block 桌面端（Compose Multiplatform）的设计系统模块：
品牌色板、十级形状/间距/按钮/动效令牌，以及一整套可复用的 M3E 组件。
Jetpack Compose 侧的全部界面（`app` 模块）只应通过本模块取值与拼装，不再各自写
圆角、颜色、动效曲线。

行为基准（只读参考，不参与编译）：

- `m3e-demo/`：同仓库里已跑通的 M3E 桌面 Demo；
- `lib/src/design/**`：Flutter 端设计系统（品牌色、10 级圆角、surface 层级、按钮/进度/徽章等）。

## 包结构

```text
ui-kit/src/main/kotlin/asia/pieblock/ui/
├── theme/                     # asia.pieblock.ui.theme：设计令牌与主题
│   ├── BrandColors.kt         # 品牌色、明/暗两套 ColorScheme
│   ├── Surfaces.kt            # page → card → block → inset 表面层级
│   ├── Shapes.kt              # ShapeToken 十级圆角 + AppShapes + MaterialShapes
│   ├── Typography.kt          # 字体族（CJK 系统回退 / 等宽）、M3E 30 字级
│   ├── Layout.kt              # 间距、控件尺寸、按钮尺寸、抬高令牌
│   ├── Status.kt              # 语义状态色（success/warning/error/info/neutral）
│   ├── Motion.kt              # MotionScheme 动效令牌 + Staggered 交错入场
│   └── Theme.kt               # PieBlockTheme / isPieBlockDark / brandAccent
└── kit/                       # asia.pieblock.ui.kit：通用组件
    ├── Buttons.kt             # ExpressiveButton / IconActionButton / NavPill / MotionSchemeSwitch / ConnectedButtonGroup
    ├── Cards.kt               # ExpressiveCard / ShapeBadge / PieBlockMark
    ├── Labels.kt              # PillTag / SectionHeader / PageHeader / StatusBadge / Hairline / InlineNote / KeyValueRow
    ├── Fields.kt              # LabeledField / ValueSlider / ToggleSettingRow / LocalLabeledFieldVariant
    ├── Spacing.kt             # VGap / HGap
    ├── StepRail.kt            # StepRail / CompactStepBar / StepRailState
    ├── CodeHighlight.kt       # 纯逻辑 C 语法分词（CodeHighlighter / CodeToken）
    ├── CodePanel.kt           # CodePanel + CodeReveal + CodeText
    ├── BuildPanel.kt          # BuildLogPanel / BuildArtifactPanel / BuildStatus
    ├── EmptyState.kt          # EmptyState
    ├── Progress.kt            # WavyProgress / LoadingSpinner
    ├── Dialogs.kt             # AppDialog / ConfirmDialog
    └── Menus.kt               # PieBlockMenu / PieBlockDropdownMenu / MenuEntry / SelectField
```

## 快速开始

```kotlin
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import asia.pieblock.ui.theme.PieBlockTheme

@Composable
fun PieBlockApp(dark: Boolean, expressiveMotion: Boolean) {
    PieBlockTheme(dark = dark, expressiveMotion = expressiveMotion) {
        Surface(color = MaterialTheme.colorScheme.background) {
            // 页面内容
        }
    }
}
```

`PieBlockTheme(dark, expressiveMotion, content)` 一次性装配：

- `MaterialExpressiveTheme` + 品牌明/暗 `ColorScheme`；
- `MotionScheme.expressive()`（表现型，物理弹簧）或 `MotionScheme.standard()`（标准型）；
- `AppShapes`（十级圆角映射到 M3 的形状槽位）与 `pieBlockTypography()`（30 个 M3E 字级）。

桌面组件里取当前主题：

```kotlin
val scheme = MaterialTheme.colorScheme
val dark = isPieBlockDark()          // 按背景亮度判定，不额外维护状态
val accent = brandAccent()           // 深色用青蓝亮档、浅色用青蓝深档
```

## 设计令牌

### 品牌色与语义色

| 令牌 | 值 | 说明 |
|---|---|---|
| `BrandColors.Cyan` | `#02ACC0` | 品牌青蓝（渐变、插画、徽标） |
| `BrandColors.Coral` | `#EF685D` | 品牌珊瑚（次色） |
| `BrandColors.CyanDeep` / `CyanBright` | `#00696F` / `#4DD8E3` | 青蓝深/亮档 |
| `BrandColors.OnCyan` / `OnCoral` | `#00363D` / `#3D0B08` | 品牌色上的前景色 |

明/暗两套 `ColorScheme` 由 `pieBlockLightColorScheme()` / `pieBlockDarkColorScheme()`
给出：主色青蓝派生、次色珊瑚派生、第三色暖黄绿；`surfaceContainerLowest…Highest`、
`surfaceDim/Bright`、fixed 角色全部显式赋值，保证所有角色来自同一套色板。
单元测试会逐对校验 `on*` 与容器的 WCAG 对比度（≥ 4.5:1）。

M3 没有 success / warning 角色，`Status.kt` 提供成对语义色：

```kotlin
statusToneColors(StatusTone.Success, scheme)   // content / container / onContainer
statusToneColors(StatusTone.Warning, scheme)   // 深/浅色各一套，均通过对比度测试
```

### 形状（十级圆角）

| `ShapeToken` | 圆角 | 典型用途 |
|---|---|---|
| `None` | 0dp | 直角容器 |
| `ExtraSmall` | 4dp | chips、tiny 元素 |
| `Small` | 8dp | 小控件、按钮按下形态 |
| `Medium` | 12dp | 输入框、嵌套块 |
| `Large` | 16dp | 主卡片（M3 `large`） |
| `LargeIncreased` | 20dp | M3E large increased |
| `ExtraLarge` | 28dp | 英雄卡片、对话框 |
| `ExtraLargeIncreased` | 32dp | M3E extra large increased |
| `ExtraExtraLarge` | 48dp | 页面级大容器 |
| `Full` | 1000dp | 完整胶囊 / 圆形 |

```kotlin
val shape = ShapeToken.Medium.toShape()
val cardShape = AppCorner.shapeOf(AppCorner.Lg)
```

M3E 装饰形状来自官方 `MaterialShapes`（`PieBlockShapes.Cookie/Burst/Pill/Clover`），
按 M3E 规范只做装饰、不承载语义；`ShapeBadge` 负责把它画成色块底座。

### 间距、尺寸、抬高

| 令牌 | 值 |
|---|---|
| `AppSpacing` | 0 / 2 / 4 / 8 / 12 / 16 / 24 / 32 / 48 dp |
| `AppSizes.IconButton` / `StepBadge` / `BrandMark` | 40 / 28 / 44 dp |
| `AppSizes.CodeFontSize` / `CodeLineHeight` | 12.5sp / 19sp |
| `AppButtonMetrics` | 高 40、图标 20、左右内边距 16、图标间距 8、按下圆角 8、最小宽 64 |
| `AppElevation` | flat 0 / hover 2 / lift 10 / overlay 6 dp |

### 动效

M3E 的动效是物理弹簧、不是固定曲线表。组件只声明「空间位移还是透明度、
fast/default/slow 哪一档」，具体规格由官方主题统一下发：

```kotlin
defaultSpatialSpec<Float>()   // 默认空间位移
fastSpatialSpec<Dp>()         // 按下形变、短位移
defaultEffectsSpec<Color>()   // 颜色/透明度
playbackSpringSpec<Float>()   // 演示型回弹
```

`Staggered(index, modifier, travel, stepMillis = 45, content)` 做列表交错入场；
级联延迟是纯函数 `staggerDelayMillis(index, stepMillis)`，可单测。

## 组件清单与用法

### 按钮与交互

```kotlin
// M3E 主按钮：按下时胶囊容器向 8dp 收缩；loading 时显示 spinner 并禁用点击。
ExpressiveButton(
    text = "生成 main.c",
    onClick = ::generate,
    leadingIcon = Icons.Default.PlayArrow,
)
ExpressiveButton(
    text = "烧录到主控板",
    onClick = ::burn,
    variant = ExpressiveButtonVariant.Filled,
    loading = burnInProgress,
)
ExpressiveButton(text = "取消", onClick = ::dismiss, variant = ExpressiveButtonVariant.Text)

IconActionButton(
    icon = Icons.Default.Refresh,
    contentDescription = "重新生成",
    onClick = ::regenerate,
)

// 表现型 / 标准型动效切换；切换后所有 motionScheme 动效立即重算。
MotionSchemeSwitch(expressive = expressive, onChange = { expressive = it })

// 顶部栏导航胶囊（选中态 primaryContainer）。
NavPill(text = "工作台", selected = screen == Screen.Home, onSelect = { screen = Screen.Home })

// M3E connected button group（互斥分段；形状来自官方 ButtonGroupDefaults）。
ConnectedButtonGroup(
    segments = listOf(
        ConnectedSegment(value = 0, label = "C 代码", icon = Icons.Default.Code),
        ConnectedSegment(value = 1, label = "汇编", icon = Icons.Default.Memory),
    ),
    selected = tab,
    onSelect = { tab = it },
)
```

按钮 variant：`Filled`（主操作）、`Tonal`（次主操作）、`Outlined`（低强调带描边）、
`Text`（最低强调）。`ButtonVariant` 是 `ExpressiveButtonVariant` 的别名。

### 卡片与品牌标记

```kotlin
ExpressiveCard(onClick = { open(project) }, variant = ExpressiveCardVariant.Hero) {
    Text("底盘工程", style = MaterialTheme.typography.titleMediumEmphasized)
}
ExpressiveCard(variant = ExpressiveCardVariant.Block) { /* 卡片内嵌套块 */ }

// 品牌标记（M3E cookie 形状 + 青蓝/珊瑚渐变）。
PieBlockMark(size = 40.dp)

// 装饰形状底座（可放图标；按规范排除读屏语义）。
ShapeBadge(shape = PieBlockShapes.Burst, size = 56.dp) {
    Icon(Icons.Default.Check, contentDescription = null)
}
```

`ExpressiveCardVariant`：`Dense`（16dp/卡片色，信息密集）、`Hero`（28dp/卡片色，
首页动作卡）、`Block`（12dp/block 色，嵌套块）。可点击卡片 hover 时抬起；
纯展示卡片传 `onClick = null`。

### 标签、标题与状态

```kotlin
PillTag(text = "只读", leading = Icons.Default.Terminal)
SectionHeader(
    title = "最近工程",
    subtitle = "点开任意工程进入分步向导",
    trailing = { PillTag("共 4 个") },
)
PageHeader(title = "生成代码", description = "只读，不会写回工程文件")

StatusBadge(label = "已保存", tone = StatusTone.Success)
StatusBadge(label = "保存失败", tone = StatusTone.Error)
InlineNote("检查未通过：3 个错误，返回检查页修正", tone = StatusTone.Error)

KeyValueRow("固件指纹", "sha256:9f3c…a71b")
Hairline()
```

状态色：`StatusTone.Neutral / Info / Success / Warning / Error`。
`StatusBadge` 的图标可显式传入，默认按 tone 取（成功对勾 / 警告 / 信息）。

### 字段与滑块

```kotlin
LabeledField(
    label = "主循环周期",
    value = period,
    onValueChange = { period = it },
    suffix = "ms",
    supporting = "取值 20–100ms",
)
LabeledField(
    label = "工程名称",
    value = name,
    onValueChange = { name = it },
    variant = LabeledFieldVariant.Outlined,   // 对话框内会自动切换
)

ValueSlider(
    title = "云台限位",
    value = angle,
    range = 0f..90f,
    onValueChange = { angle = it },
    format = { "${it.toInt()}°" },
)

ToggleSettingRow(
    title = "自动保存",
    subtitle = "修改后 2 秒写回 .pieproj",
    checked = autoSave,
    onCheckedChange = { autoSave = it },
)
```

`LocalLabeledFieldVariant` 默认为 `Filled`；`AppDialog` 内部提供 `Outlined`
（因为对话框容器 `surfaceContainerHigh` 与 filled 字段填充只差两个色阶，
M3 对该场景的标准答案是描边字段）。

### 步骤栏（向导）

```kotlin
val steps = listOf(
    StepRailStep("底盘", "电机 / 麦轮参数"),
    StepRailStep("云台", "舵机与限位"),
    StepRailStep("检查", "跨页与 IO 校验"),
)
StepRail(
    steps = steps,
    current = step,
    maxVisited = maxVisited,
    onSelect = { step = it },
    footer = { /* 品牌标记 / 帮助按钮等 */ },
)

// 窄窗口用横向紧凑条。
CompactStepBar(steps = steps, current = step, onSelect = { step = it })
```

状态计算是纯函数 `stepRailState(index, current, maxVisited)`，返回
`Current / Completed / Available / Locked`；业务上被阻断的步骤用
`StepRailStep(enabled = false)`。只依赖标题与下标，不依赖任何业务模型。

### 代码面板

```kotlin
// 逐行显现：revealProgress 从 0 动画到 1。
CodePanel(
    lines = remember { CodeText.splitLines(mainC) },
    revealProgress = reveal,
    showLineNumbers = true,
)

// 字符串重载。
CodePanel(code = mainC, revealProgress = 1f)
```

高亮是纯函数（可单测、可复用于导出）：

```kotlin
CodeHighlighter.tokenize("uint8_t led = 0x80;")   // List<CodeToken>
CodeHighlighter.tokenizeLines(lines)              // 块注释可跨行
CodeReveal.lineAlpha(index, lineCount, progress)  // 每行显现程度
CodeReveal.visibleLineCount(lineCount, progress)  // 已显现行数（向上取整）
```

token 类型：`Keyword / TypeName / Preprocessor / StringLiteral / CharLiteral /
Number / Comment / Macro / Plain`，拼起来与原行逐字节一致（测试里有无损断言）。

### 构建日志与产物壳

```kotlin
BuildLogPanel(lines = log, revealedCount = revealed, title = "构建日志")

BuildArtifactPanel(
    status = BuildStatus.Running,          // Idle / Running / Success / Failed
    progress = progress,                   // null 表示不确定进度
    log = log,
    revealedLogCount = revealed,
    artifacts = listOf(BuildArtifact("main.hex", "12.4 KB · 0x0000–0x2FFF")),
    actions = {
        ExpressiveButton(text = "烧录到主控板", onClick = ::burn)
    },
)
```

这一组只是**壳**：不执行编译、不持有业务状态，状态与数据全部由调用方传入；
`BuildStatus` 与 `BuildLogTone` 到语义色的映射是纯函数（`buildStatusTone`、
`buildLogColor`），便于测试。

### 进度与加载

```kotlin
WavyProgress(progress = 0.42f, contentDescription = "编译进度")
WavyProgress(progress = null)                 // 不确定进度
LoadingSpinner()                              // 官方 M3E LoadingIndicator
LoadingSpinner(contained = true)              // cookie 形状容器版
```

### 空状态、对话框、菜单

```kotlin
EmptyState(
    title = "还没有工程",
    message = "新建一个工程，或从 .pieproj 导入",
    icon = Icons.Default.Add,
    action = { ExpressiveButton(text = "新建工程", onClick = ::newProject) },
)

// 对话框壳：extraLarge 圆角 + surfaceContainerHigh；内部字段自动切 Outlined。
AppDialog(
    title = "重命名工程",
    onDismissRequest = ::dismiss,
    actions = {
        ExpressiveButton("取消", onClick = ::dismiss, variant = ExpressiveButtonVariant.Text)
        ExpressiveButton("确定", onClick = ::rename)
    },
) {
    LabeledField("名称", name, onValueChange = { name = it })
}

ConfirmDialog(title = "删除工程？", message = "此操作不可撤销。", onConfirm = ::delete, onDismiss = ::dismiss)

// 菜单封装：数据驱动的 MenuEntry。
PieBlockDropdownMenu(
    expanded = expanded,
    onDismissRequest = { expanded = false },
    entries = listOf(
        MenuEntry("新建工程", onClick = ::newProject, leadingIcon = Icons.Default.Add),
        MenuEntry("删除工程", onClick = ::delete, destructive = true),
    ),
)

// 下拉选择字段。
SelectField(
    label = "工程类型",
    value = kind,
    options = listOf(
        SelectOption(ProjectKind.Infantry, "步兵"),
        SelectOption(ProjectKind.Engineer, "工程"),
    ),
    onValueChange = { kind = it },
)
```

注意 `AppDialog` 的 `content` 是最后一个（尾随 lambda）参数，`actions` 需要具名传参。

### 布局工具

```kotlin
VGap(16.dp)
HGap(8.dp)
```

## M3E 依据

本模块依赖 Material3 **1.13.0**（对应 Jetpack Material3 1.5.0，M3E stable），
优先使用官方组件而不是自绘仿制：

| 能力 | 官方 API | 在本模块中的入口 |
|---|---|---|
| M3E 主题装配（色板 + MotionScheme + Shapes + Typography） | `MaterialExpressiveTheme` | `PieBlockTheme` |
| 表现型 / 标准型动效 | `MotionScheme.expressive()` / `.standard()`；`motionScheme.*Spec()` | `theme/Motion.kt` 全部动效令牌 |
| 30 个 M3E 字级（含 emphasized） | `Typography` 的 `*Emphasized` | `pieBlockTypography()`，组件统一用 emphasized 字级 |
| 34 种抽象形状 | `MaterialShapes` / `RoundedPolygon.toShape()` | `PieBlockShapes`、`ShapeBadge`、`PieBlockMark` |
| 形状 morph 加载指示器 | `LoadingIndicator` | `LoadingSpinner` |
| 波浪进度 | `LinearWavyProgressIndicator` | `WavyProgress` |
| 连接按钮组（选中项形变胶囊） | `ToggleButton` + `ButtonGroupDefaults` | `ConnectedButtonGroup` |
| 交互态（ripple / hover / press） | `Surface(onClick)`、`MutableInteractionSource` | 按钮、卡片、图标按钮 |
| segmented 选择 | `ToggleButtonDefaults.colors` | `MotionSchemeSwitch` 的选项胶囊 |

按钮的 press 形变（胶囊 → 8dp 圆角 + 轻微压缩）按 M3E 的
`md.comp.button.small` 语义实现：官方 `Button` 在 1.13 里没有暴露逐状态 shape
动画，因此本模块用 `animateDpAsState` + MotionScheme 的 fast spatial 规格复刻，
并锁定同样的尺寸令牌（40 / 20 / 16 / 8 / 8）。

### 与 Flutter 设计系统的对照

| Flutter（`lib/src/design/**`） | Kotlin（ui-kit） |
|---|---|
| `AppBrand.cyan` / `coral` | `BrandColors.Cyan` / `Coral` |
| `AppCorner.xs…full`（10 级） | `AppCorner.Xs…Full` / `ShapeToken` |
| `AppShape`（超级椭圆） | `ShapeToken.toShape()`（RoundedCornerShape）+ `MaterialShapes` |
| `AppSurface.page/card/block/inset` | `SurfaceLevel.Page/Card/Block/Inset` |
| `AppButton`（40/20/16/8/8） | `AppButtonMetrics` |
| `AppMotion.*` 曲线近似 | `MotionScheme` 官方弹簧（`defaultSpatialSpec()` 等） |
| `AppText.sectionTitle` 等 | `MaterialTheme.typography.titleLargeEmphasized` 等 30 字级 |
| `AppStatusColors.ok/warn` | `statusToneColors(StatusTone.Success/Warning)` |
| `AppCard` | `ExpressiveCard` |
| `AppDialog` | `AppDialog` / `ConfirmDialog` |
| `ConnectedButtonGroup` | `ConnectedButtonGroup` |
| `PressScale` | 内建在 `ExpressiveCard` / `ExpressiveButton` 的按压反馈 |
| `WavyProgressIndicator` | `WavyProgress` |
| `ShapeBadge` | `ShapeBadge` |
| `WpieLogo`（图片资源） | `PieBlockMark`（形状 + 渐变矢量标记） |

### 与 m3e-demo 的对照

Demo 的 `theme/Theme.kt`、`theme/Motion.kt`、`ui/Widgets.kt`、`ui/StepRail.kt`、
`ui/CodeView.kt` 已提取到本模块并**改写包名**（`asia.pieblock.demo.*` →
`asia.pieblock.ui.theme` / `asia.pieblock.ui.kit`），同时：

- 去掉了 `AppState`、`DemoProject` 等业务引用，ui-kit 不依赖任何业务模型；
- `ButtonVariant` 保留为别名，老调用可平滑迁移；
- `CodeView.kt` 的 `highlightCodeLine` 拆成纯函数 `CodeHighlighter`，供测试与导出复用；
- `asmLines()` 之类的演示数据没有迁入（属于 Demo 内容，不属于设计系统）。

## 测试与验证

```bash
cd pieblock-compose
./gradlew --no-daemon :ui-kit:compileKotlin   # 仅编译
./gradlew --no-daemon :ui-kit:test            # 53 个纯逻辑单元测试
```

测试全部是 `kotlin.test` 的纯逻辑断言（不启动 Compose UI，因此不需要额外测试依赖）：

| 测试类 | 覆盖 |
|---|---|
| `theme/BrandAndSchemeTest` | 品牌色十六进制、明暗角色齐全、每对前景/背景 WCAG ≥ 4.5、surface 层级单调、状态色对比度、深色判定 |
| `theme/ShapesAndTokensTest` | 十级圆角数值与严格单调、ShapeToken↔Shape 映射、M3 Shapes 槽位、间距/尺寸/按钮/抬高令牌、30 字级非空、等宽字体、Staggered 延迟 |
| `kit/CodeHighlightTest` | 关键字/类型/宏/预处理/字符串转义/字符/行注释/跨行块注释/未闭合注释/数字字面量、token 无损、逐行切分 |
| `kit/CodeRevealAndStepRailTest` | reveal 行透明度边界/clamp、可见行数向上取整、行号位数、步骤栏四态（含 current=-1 与 maxVisited 落后） |
| `kit/ComponentDefaultsTest` | 按钮 variant→语义角色、卡片 variant→表面层级/圆角/内边距、构建状态→语义色、日志语气→颜色 |

UI 级测试（截图/交互）暂未纳入：模块 `build.gradle.kts` 由根协调者维护，
目前测试依赖只有 `kotlin.test`；如需 Compose UI 测试，需要根协调者统一加
`ui-test-junit4` 等依赖后再补。

## 约束与已知限制

- **不持有业务状态**：ui-kit 只做 UI；项目文档、构建、烧录等状态归 `app` 与各 core 模块。
- **不依赖业务模型**：组件参数只接受基本类型、`ImageVector`、`List<...>` 与纯 UI 数据类；
  `StepRail`/`CodePanel`/`BuildArtifactPanel` 等均与 `.pieproj` 解耦。
- **中文字体**：正文族用 `FontFamily.Default`，由 Compose Desktop/Skia 走系统字体回退
  （Linux fontconfig → Noto Sans CJK SC；macOS → PingFang SC；Windows → Microsoft YaHei）。
  不打包字体资源，避免发布物膨胀；`CjkFontFallbacks` 列出预期回退链供排查。
- **连续曲率（超级椭圆）**：Compose 没有 Flutter `RoundedSuperellipseBorder` 的等价 API，
  十级圆角用 `RoundedCornerShape`；M3E 的自定义曲率语言交给官方 `MaterialShapes`。
- **`Staggered` 在 theme 包**（`asia.pieblock.ui.theme.Staggered`），与 m3e-demo 的组织一致。
- **`AppDialog` 是窗口内浮层**（Compose Desktop `Dialog`/`ComposeSceneLayer`），不是独立 OS 窗口。
- **`CodePanel` 只读**：不做编辑、不接管光标；真正的编辑器如有需要由 app 另行实现。
- **模块边界**：`ui-kit` 的 Gradle 依赖（Compose Desktop、material3 1.13.0、icons）由根协调者维护；
  本模块不修改 `build.gradle.kts`、不修改其他模块、不提交 git。

## API 稳定性约定

- `theme` 包导出：`PieBlockTheme`、`pieBlockLightColorScheme`/`pieBlockDarkColorScheme`、
  `BrandColors`、`AppCorner`/`ShapeToken`/`AppShapes`/`PieBlockShapes`、`SurfaceLevel`、
  `StatusTone`/`statusToneColors`、`AppSpacing`/`AppSizes`/`AppButtonMetrics`/`AppElevation`、
  `pieBlockTypography`/`MonoFontFamily`/`codeTextStyle`、`Staggered` 及各动效 spec。
- `kit` 包导出：本 README「组件清单」里列出的全部 `@Composable` 与纯数据类型/函数。
- 新增/修改公共签名时，必须同步更新本文件与 `src/test/kotlin` 中的纯逻辑断言；
  跨模块的 API 名称变化要在共享任务板通知协调者（见 `ARCHITECTURE.md` 的公共 API 约定：
  `PieBlockTheme / ExpressiveCard / ExpressiveButton / StatusBadge / StepRail / CodePanel`）。
