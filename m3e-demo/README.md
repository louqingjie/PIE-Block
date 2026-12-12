# PIE-Block · M3E UI Demo（桌面端概念稿）

> 用 Kotlin + Compose Multiplatform 把 PIE-Block 的桌面界面按 **Material 3 Expressive（M3E）**
> 重新做一版，只验证设计与动效，不接编译、烧录、文件系统。

这个工程是给 Flutter 版做对照的：同一套产品流程（工作台 → 分步向导 → 检查 → 生成代码 → 烧录），
换到 Compose 后能直接用官方 M3E 组件、官方 motion scheme 与官方形状库，不需要像 Flutter 端那样
在 `lib/src/design/app_theme.dart` 里用 cubic 曲线近似 spring token、手工实现波浪进度条和 connected
button group。

## 运行

需要 JDK 17+（本机 JDK 25 可直接跑），首次运行会从 Maven Central 拉依赖。

```bash
cd m3e-demo
./gradlew run
```

常用环境变量（方便演示与截图）：

| 变量 | 作用 |
|---|---|
| `PIEBLOCK_DEMO_START=home\|wizard\|review\|code\|deploy\|lab` | 直接从某个页面启动 |
| `PIEBLOCK_DEMO_LIGHT=1` | 浅色主题启动 |
| `PIEBLOCK_DEMO_AUTOPLAY=1` | 自动演示：工作台 → 向导 → 生成代码 → 烧录 → 动效实验室循环 |
| `PIEBLOCK_DEMO_AUTORUN=1` | 进入代码页/烧录页后自动触发编译、烧录动画 |

例如录屏时：

```bash
PIEBLOCK_DEMO_AUTOPLAY=1 ./gradlew run
```

打包桌面安装包（jpackage）：

```bash
./gradlew packageDeb   # Linux
./gradlew packageRpm   # Linux
./gradlew packageMsi   # Windows（需在 Windows 上执行）
```

## 技术栈

| 组件 | 版本 |
|---|---|
| Kotlin | 2.5.0 |
| Compose Multiplatform | 1.13.0 |
| Material3 | `org.jetbrains.compose.material3:material3:1.13.0`（基于 Jetpack Material3 **1.5.0**，M3E 已转 stable） |
| Gradle | 9.3.1（wrapper 自带） |
| 运行时 | JDK 17+（本机 JDK 25） |

注意：CMP 的 `compose.material3` 快捷别名会解析到 1.9.0，M3E 组件不在其中，因此这里显式锁定了
Material3 1.13.0 坐标（见 `build.gradle.kts`）。

## 这版 Demo 里用到的 M3E 能力

- `MaterialExpressiveTheme(colorScheme, motionScheme, shapes, typography)`，动效方案可切换
  `MotionScheme.expressive()` / `MotionScheme.standard()`；
- M3E 组件：`ButtonGroup` 语义的 connected `ToggleButton`、`FloatingActionButtonMenu` +
  `ToggleFloatingActionButton`、`LoadingIndicator` / `ContainedLoadingIndicator`、
  `LinearWavyProgressIndicator` / `CircularWavyProgressIndicator`、`HorizontalFloatingToolbar`、
  `DropdownMenu`、Emphasized typography（`titleLargeEmphasized`、`displaySmallEmphasized` 等）；
- `MaterialShapes`（Cookie9Sided / Burst / SoftBurst / Pill / Clover4Leaf / PuffyDiamond / Boom / Heart）；
- 自带 `MotionScheme` 的 spatial spring 驱动所有按压形变、hover 抬升、页面转场与交错入场。

## 截图与录屏

静态截图与自动演示录屏在 [`screenshots/`](screenshots/)：

- `home_dark.png` / `home_light.png`：工作台；
- `wizard_dark.png`：遥控器与底盘；
- `review_dark.png`：检查与摘要；
- `code_dark.png`：生成代码 + 构建通过；
- `deploy_dark.png`：烧录完成；
- `lab_dark.png` / `lab_light.png`：M3E 动效实验室；
- `wizard_flow.gif`：自动演示中的工作台 → 向导转场；
- `lab_motion.gif`：动效实验室各 tile 的连续动画（≈5fps、真实时长）。

## 页面

- **工作台**：品牌区、最近工程卡片、官方组件实时预览、FAB 新建菜单；
- **分步向导**：左侧步骤栏 + 步骤切换转场、遥控器/底盘/云台/拨弹/控制/检查页；
- **生成代码**：C 代码高亮 + 生成逐行显现、构建产物面板（编译 → 波浪加载 → HEX 校验通过）、
  底部 `HorizontalFloatingToolbar`；
- **烧录**：板卡插画、圆形波浪进度、成功粒子爆发；
- **M3E 动效实验室**：弹簧 vs Flutter cubic 曲线对照、按压形变、FAB 菜单、加载指示器、形状系统、
  分步转场、交错入场、波浪进度，可一键重播并切换动效方案。

## 与 Flutter 版的对照点

- Flutter 端 `AppMotion` 用 5 条 cubic + 固定时长近似 M3E 的 spring token；本 Demo 直接消费
  `MaterialTheme.motionScheme`，切换方案时全部动效即时重算；
- Flutter 端 `WavyProgressIndicator`、`ConnectedButtonGroup`、`PressScale` 等是手写组件；
  本 Demo 对应的是官方组件或官方形状/弹簧；
- 桌面交互（hover、按压、转场、工具栏展开）在 Compose 侧有现成语义，M3E 的 press 形变、
  FAB 菜单级联、波浪相位都能直接复用。

## 局限

- 演示数据是写死的：`.pieproj` 结构与样例取自 `packages/pieblock_core/test/fixtures/`，但没有接
  Kotlin 版 core；没有文件选择、编译、HID 烧录；
- 目标窗口 1280×862（HiDPI 下自动放大），未做窗口缩放的完整自适应（M3E 适配布局留到正式迁移）；
- 只做桌面端（Windows / Linux），Android 端验证需要后续 KMP 工程化。
