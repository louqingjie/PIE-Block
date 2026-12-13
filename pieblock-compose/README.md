# PIE-Block Compose（桌面端迁移）

把仓库根目录的 Flutter 桌面应用全量迁移为 **Kotlin + Compose Multiplatform**，
UI 按 Material 3 Expressive 重新设计。目标平台：Windows 10+ / Linux（JVM 桌面），
Android 在后续里程碑接入。

本目录是独立 Gradle 工程，不参与 Flutter 构建；Dart 侧代码仅作为行为基准
（oracle），迁移期间保持只读。

## 运行

```bash
cd pieblock-compose
./gradlew :app:run
```

命令行：

```bash
./gradlew :cli:run --args="describe"
./gradlew :cli:run --args="codegen ../../packages/pieblock_core/test/fixtures/format22_infantry.pieproj"
```

（Gradle `run` 的工作目录是模块目录 `pieblock-compose/cli`，所以仓库内文件要用
`../../` 前缀；也可以直接用安装产物 `cli/build/install/cli/bin/cli`，那样路径按
进程工作目录解析，参见 [tools/acceptance/README.md](tools/acceptance/README.md)。）

## 验收标准（当前里程碑）

1. 能打开 `packages/pieblock_core/test/fixtures/*.pieproj`（格式 17–22）
   与 `assets/templates/*.pieproj`（格式 23），迁移到当前格式 23 后语义不变；
2. 对全部文件生成的 `main.c` 与 Dart `pieblock-cli codegen` **逐字节一致**；
3. 桌面 UI 可完成“打开工程 → 浏览/编辑关键字段 → 检查 → 生成代码 → 编译/烧录”
   主流程（编译/烧录在后续里程碑逐项接通）。

详细模块划分、并行任务边界与 API 约定见 [`ARCHITECTURE.md`](ARCHITECTURE.md)。

## 动态配色（Material You / M3E）

设置 →「动态配色」提供四档配色来源，改动立即生效并写入 `settings.json`：

| 来源 | 取色方式 | 回退 |
|---|---|---|
| 品牌（默认） | 品牌青蓝作为唯一 seed，生成整套 M3 色板；珊瑚只保留在 logo/插画 | — |
| 壁纸 | 读取当前桌面壁纸 → MCU `QuantizerCelebi` + `Score` 取种 | 系统强调色 → 品牌 |
| 系统色 | Windows/GNOME/KDE 的系统强调色 | 品牌 |
| 自选 | 设置里的 `#RRGGBB` 种子（含预设色板） | 品牌 |

同一来源可选择 M3 色板风格（`Expressive` / `TonalSpot` / `Fidelity` /
`Content` / `Monochrome`）并调整对比度。桌面端没有 Android 的系统级动态色
API，壁纸取色由 `app/platform/WallpaperTheme.kt` 自行完成：Windows 读
`HKCU\Control Panel\Desktop`（幻灯片回退 `TranscodedWallpaper`），Linux 读
GNOME `gsettings` / KDE `kwinrc`，macOS 暂只支持系统强调色。壁纸模式每 15 秒
检查一次壁纸签名，变化后自动重新取色；取色失败不会阻塞 UI。

色板生成用 JVM 版 Material Color Utilities
（`com.materialkolor:material-color-utilities-jvm:6.1.0`，`ui-kit` 依赖），
`ui-kit` 的 `materialDynamicColorScheme()` 负责把 MCU 角色映射为 Compose
`ColorScheme`。Logo/品牌插画仍用固定 `BrandColors.Cyan/Coral`，不随主题旋转。

开发/截图钩子（不设置时不生效）：

```bash
PIEBLOCK_COLOR_SOURCE=brand|wallpaper|system_accent|seed
PIEBLOCK_COLOR_STYLE=expressive|tonal_spot|fidelity|content|monochrome
PIEBLOCK_COLOR_SEED='#02ACC0'
PIEBLOCK_COLOR_CONTRAST=0.0
```

## 品牌标识

顶栏、首页、向导步骤栏与关于对话框使用官方 **W.PIE 词标**，不再使用占位的
「cookie + P」标记。词标来自仓库根 `assets/images/wpie-wordmark-light.png` /
`wpie-wordmark-dark.png` 的透明版本（已去背景，浅色为彩色、深色为白色单通道，
两套裁切与 500×192 宽高比一致），复制到
`ui-kit/src/main/resources/asia/pieblock/ui/kit/` 后由
`WpieWordmark` 按主题自动切换。

`assets/images/icon.png` 是珊瑚底色的方块启动图标（文字/图形带白底），不适合直接
塞进 20–40dp 的界面标记里；界面标记使用上面已经处理好的透明词标。应用启动图标/
安装包图标仍可使用 `icon.png`，待 jpackage 打包里程碑接入。

首都师范大学书法字标（`cnu-blue.png` / `cnu-white.png`，2353×388 透明图）用于
机构署名：**关于 PIE-Block 对话框**底部、**首页页脚**各一处；浅色主题用蓝色版，
深色主题用白色版。顶栏保持 W.PIE 词标 + 产品名，不再叠加首师大字标，避免
品牌层被两个机构标识抢占。

## 迁移状态（2026-12-13）

本里程碑已完成桌面端迁移与验收：

- **核心层**：`core-model`（17–23 迁移/JSON 逐字节）、`core-expression`、
  `core-codegen`（四类工程，golden 17/17 + 31 个 Dart 差分）、`core-validation`
  （24/24 golden + 131 边界场景零差异）、`core-music`（MIDI 12/12 + 谱面/固件表）、
  `core-proposal`。
- **平台层**：`toolchain`（SDCC 全流程 + 真实工具链冒烟通过、HEX/MAP 校验、产物缓存；
  Keil 路径/许可证逻辑已移植但未在 Windows 实测）、`hid`（协议/烧录状态机 37 tests，
  真机未验证）。
- **CLI**：`cli/` 的 describe/validate/codegen/propose 与 Dart CLI 逐字节一致；
  `tools/acceptance/run.sh` 30/30 通过（9 fixtures + 4 模板 + 17 golden 文档）。
- **UI**：M3E 主题与 ui-kit（53 tests，含动态色板/壁纸取色 8 tests）、应用外壳/首页/设置/文件 IO/自动保存
  （62 tests）、步兵/工程/调试四类向导、钢琴卷帘 + MIDI + 谱面 + 蜂鸣器预览、
  生成代码/汇编 + 编译 + 烧录页、AI 提案横幅/差异确认/撤销；App 共 327 tests。
- **验收**：4 个全新子智能体独立验收全部 PASS；全模块 clean build
  **764 tests / 0 failures / 0 skipped**；10 份 golden 经
  `tools/golden/bin/refresh_all.dart --check` 确认与当前 Dart 实现一致。
- **验证截图**：`screenshots/` 保存了 home / settings / 三类向导 / code / music 的
  实机启动截图（由独立验收子智能体在 1280×862 窗口下抓取）。

尚未完成（后续里程碑）：

1. 真机 STC32G USB-HID 烧录、Windows Keil 实机验证；Android 目标尚未接入；
2. 调试提示音试听在 UI 端仍为占位（WAV 渲染能力已在 `core-music` 提供）；
3. 向导内嵌烧录页已复用 deploy 页，但真实点击/焦点交互仍需人工验收；
4. 安装包打包（jpackage/MSI/deb）、自动更新、CI 尚未迁移；
5. `core-codegen` 与 `core-music`/`core-validation` 存在少量重复的音乐时间线/字形实现，
   后续可统一依赖去重。
