# PIE-Block

PIE-Block 是面向 W.PIE RoboMaster 校内赛的桌面集成开发环境（Windows / Linux）。新版使用 Flutter 构建，通过分步向导帮助没有编程经验的同学完成机器人配置、生成代码、编译并烧录 STC32G 主控板。

## 当前版本

首版 Flutter 应用支持：

- 步兵机器人：遥控器、底盘、云台、拨弹、摩擦轮和按键配置；PWM 与引脚角色按硬件拓扑自动推导。摩擦轮按 0–100% 油门比例值控制，P64/P66 各配一个满油占空比以补偿两侧转速差
- 工程机器人：预制底盘可整体关闭以释放四轮引脚；1～4 个模式、轮换/一一对应切换和动态动作映射；P60/P62/P64/P66/P74–P77/MP03/MP74 任一输出脚可作摩擦轮，多脚共享一个油门并各自配置满油上限（与步兵同一套 500 启动、1000ms 激活、±1 斜坡安全栈）；输入未指定时可写整数/有理数变量与受限表达式（变量、比较/三元、abs/min/max/sign/sqrt/atan2 等），桌面端带表达式编译检查与试算
- 工程动作表：一个按键循环切档，每档是一列完整输出（舵机角度/电机 duty），可选上一档键与越界重复开关；切档用蜂鸣器按音高提示，卡片支持整表复制；动作行控制方式标签直接标出「按住 / 按下 / 跟随」的触发语义
- 十路 IO 状态分类回传：步兵/工程主循环按 5 次分频（首次立即发）把 P60/P62/P64/P66/P74/P75/P76/P77/MP03/MP74 的当前输出打包成 20 字节小端载荷经 NRF 发给遥控器，供手柄端显示与分类——舵机回传角度、电机/摩擦轮回传有符号 duty、没有输出的脚回传 0；调试与音乐工程不发送
- 调试工程：十路引脚的启停、排序、复制（同一引脚可配置多条测试），电机/舵机参数与安全摩擦轮渐变测试（摩擦轮测试项直接填目标占空比 500–800，低于 650 只给提醒）；测试序列跑完最后一项自动回到第 1 项循环执行，提示音逐项提示进度
- 音乐项目：原生钢琴卷帘作曲（Ctrl+A/C/V 全选、多选复制粘贴）、MIDI 导入导出、P33 蜂鸣器方波预览和单音固件生成；音符允许重叠，按「取高音/取低音/取最近音阶」与「新音符打断」单音裁决，不发声的部分在卷帘里显示为灰色
- 字段范围、引脚占用、按键冲突和跨模式静态检查
- `.pieproj` 格式 23 项目文件，保存向导进度并以 500ms 防抖自动保存；可读入格式 17–22 的旧存档（打开后按 23 写回），旧版打不开 23 文件时会提示升级
- Material 3 浅色、深色和跟随系统主题
- 只读 C 代码预览、搜索、复制和导出 `main.c`；代码区右上角可切到「汇编」，按需用内置 SDCC 做一次完整构建并显示链接后的列表文件 `main.rst`（地址 + 机器码 + 汇编 + C 锚点，列表列弱化、汇编按 as251 着色）
- 随应用发布的离线 SDCC C251，以及可选的本地 Keil C251 全量构建
- HEX 地址与校验和检查、按内容哈希复用构建结果、库目标文件按工具链/固件指纹增量复用、导出 HEX
- STC32G ROM USB-HID 主控板烧录、进度、取消和失败提示
- AI 改动提案：外部 AI / 脚本通过 `pieblock-cli propose` 提交 `<工程>.proposed`，应用检测到后显示横幅和差异对话框，用户在应用里确认才写入工程；应用仍是唯一写者，提案不引入新的校验错误才被接受，应用后 6 秒内可撤销
- 命令行工具 `pieblock-cli`：随安装包附带独立可执行文件，无需 Dart SDK；`validate`
  输出 JSON、`codegen` 输出 C 源码、`propose` 生成改动提案并由用户在应用里确认后写入、
  `describe` 输出命令契约；AI 不直接改写工程，免安装版首次启动会自动把 `cli` 目录加入
  当前用户 PATH，见 [命令行工具（CLI）](docs/guides/PIE-Block命令行工具.md)
- AI Skills（仓库 [`skills/`](skills/)）：`pieblock-config` 把自然语言需求（底盘、机械臂、发射机构等）
  翻译成工程参数提案，`pieblock-troubleshooting` 对照参数与生成代码排查问题；两者都禁止直接改
  `main.c`、绕过代码生成器或自行编译烧录固件。DSH 用户可直接在插件页输入
  [`pieblock-dsh-skills`](https://www.npmjs.com/package/pieblock-dsh-skills) 安装，装一次全局生效。
  见 [AI Skills 使用指南](docs/guides/AI-Skills使用指南.md)；其他 AI 工具把
  [安装提示词](docs/guides/agent-skill-install-prompt.md)发给 Agent，它会自己完成安装。

暂不提供云端编译、串口/蓝牙烧录、3D 仿真；AI 接入走命令行 + 提案确认，不内置常驻服务或端口监听。官网嵌了一个 Web 版（默认暗色、打开即用），可以配置项目、看生成的 C 代码（汇编列表仅桌面版），烧录仍然只能在桌面版完成——浏览器里既没有本地工具链也访问不到 USB-HID。Web 版的项目存在浏览器 localStorage 里，导入导出走文件上传下载。USB-HID 烧录在 Windows 直接可用，Linux 需先安装 udev 规则（见烧录指南）；Android 版可配置、编辑与预览，但 Release 包未启用本地编译流水线、不能编译固件，烧录也受固件入场时序限制暂不可用（见 Android 移植文档）。

## 项目结构

```text
./                       Flutter 应用（pubspec.yaml 位于仓库根目录）
packages/pieblock_core/  纯 Dart 项目模型、校验器与 C 代码生成器
packages/pieblock_toolchain/ Dart SDCC/Keil 构建、HEX 校验与产物缓存
packages/pieblock_hid/   Dart 烧录协议与 Windows 原生 HID 传输
packages/pieblock_sdcc_native/ Android C ABI 5 与多进程编译桥接
stc32g/                  STC32G 固件和硬件参考代码
stc32g_sdcc/             SDCC C251 支持库与离线测试
keil_server/             独立云编译服务（不由当前应用调用）
docs/                    分类文档（guides / reference / design / releases / pitfall / playbook / legal 等）
skills/                  AI Agent 规程：配置 Skill 与排障 Skill（SKILL.md + references）
book/                    面向大学生的教材（LaTeX 源码，见 book/README.md）
m3e-demo/                桌面端 M3E UI 概念稿（Kotlin + Compose Multiplatform，独立 Gradle 工程，见 m3e-demo/README.md）
pieblock-compose/        Flutter 桌面端的 Kotlin + Compose 全量迁移工程（见 pieblock-compose/README.md）
```

Flutter UI 不包含生成规则。`pieblock_core` 是配置、检查和 C 代码生成的唯一实现；`pieblock_toolchain` 负责把生成的 C 编译成固件，并在构建结果里带回链接后的列表文件（`BuildResult.listing`）供「生成代码」页的汇编栏展示。

## 开发

需要 Flutter stable，并启用 Windows Desktop：

```powershell
flutter config --enable-windows-desktop
flutter pub get
flutter analyze
flutter test
flutter build windows --release
```

三个 Dart 包可独立运行 `dart analyze` 与 `dart test`：

Windows Release 产物位于 `build/windows/x64/runner/Release/`，发布时必须保留整个目录；`pieblock_hid.dll`、`data/pieblock_runtime` 和 `data/flutter_assets` 都是运行所必需的。

Windows 单文件便携版（单 exe、免安装，适合直接分发给没有开发环境的同学）：

```powershell
.\tools\package_flutter_windows_portable.ps1            # 完整构建并生成
.\tools\package_flutter_windows_portable.ps1 -SkipBuild # 复用已有 Release 产物
```

输出 `output/PIEBlock-<版本>-windows-portable.exe`（约 27MB）。它把整个 `Release` 目录作为内嵌载荷塞进 exe 资源，首次启动解压到 `%LOCALAPPDATA%\PIE-Block\portable\app\<版本号+载荷哈希>\`（约 1–2 秒），之后直接复用缓存；不需要管理员权限，也不写注册表。可用 `PIEBLOCK_PORTABLE_ROOT` 覆盖解压目录，`PIEBLOCK_PORTABLE_EXTRACT_ONLY=1` 只解压不启动（打包脚本的 `-Verify` 自检即用该模式），`PIEBLOCK_PORTABLE_LOG` 指定启动器日志文件。

注意两点：Flutter 官方明确不支持把 `flutter_windows.dll` 与 `data/` 静态链接进单个 exe（[flutter#75200](https://github.com/flutter/flutter/issues/75200)），所以这里是「自解压启动器 + 本地缓存」而不是真正的单文件运行；另外应用设置仍保存在系统应用数据目录，配置不会随 exe 一起带走。未签名的单 exe 首次运行可能触发 SmartScreen 提示，正式分发请先代码签名。

Linux 构建与打包（x64）：

```bash
tools/prepare_sdcc_toolchain.sh   # 从 sdcc-c251 子模块编译并暂存内置 SDCC 工具链
flutter build linux --release     # CMake 会把工具链与固件模板装进 bundle
tools/package_flutter_linux.sh    # 校验并打包 build/dist/PIEBlock-<版本>-linux-x64.tar.gz
```

`flutter build linux --release` 直接产出自包含 bundle（`build/linux/x64/release/bundle/`），`data/pieblock_runtime` 由 `linux/CMakeLists.txt` 在构建时安装，发布时保留整个目录；Linux 端支持 SDCC 离线编译与 USB-HID 烧录，烧录前需安装 udev 规则（可在「烧录」页一键安装，走系统授权对话框；或命令行 `sudo tools/install_udev_rules.sh`，详见烧录指南）。

编译与主控板接线、开关位置和故障排查见 [Flutter 编译与烧录指南](docs/guides/Flutter编译与烧录指南.md)。
Android 离线 SDCC 的架构、安全门和验收状态见 [Android SDCC 多进程移植](docs/design/android-sdcc-port.md)。

## 官网与在线体验

官网是 `website/` 下的零依赖静态站（`wrangler.jsonc` 把整个目录交给 Cloudflare
Workers 托管）。英雄区右列就是 Flutter Web 版：页面加载完之后才拉取应用，应用画出第一帧会
`postMessage` 通知页面淡入，10 秒内没就绪就换成一句提示加一个重试按钮。

应用右上角有个全屏按钮：优先原地全屏（`requestFullscreen`，填到一半的配置不会
丢，Esc 就回到页面）；iOS Safari 不给非视频元素全屏，那种情况下按钮退化成在新
标签页打开独立的 `/app/` ——那个页面本来就在，iframe 加载的就是它。

发布：

```bash
tools/build_website.sh      # Windows: tools\build_website.ps1
ls website/app/main.dart.js # 没有这个文件说明没构建，此时部署会让 /app/ 404
wrangler deploy
curl -sI https://pieblock.asia/app/ | head -1  # 部署后应返回 200
```

构建脚本做三件事：`flutter build web --base-href /app/ --pwa-strategy=none`、
把产物拷进 `website/app/`、删掉不会被下载的 `*.symbols`。产物约 40MB 且**不进 git**
（`.gitignore` 已忽略 `website/app/`），所以每次改完代码要重新跑一遍脚本再部署。
**部署前必须确认 `website/app/main.dart.js` 存在**：它不随仓库走，在干净检出里直接
`wrangler deploy` 只会把静态文件传上去，线上的在线体验会一直是 404（2026-12 的
线上事故就是这么发生的）。

Cloudflare Worker 上的 **Git 自动构建已关闭**（Workers Builds 的“Disable builds”开关，
2026-12-12）：它的 Deploy command 是 `npx wrangler deploy`，而 Cloudflare 的构建环境里
没有本地构建出来的 `website/app/`，只要 push 一次 `main` 就会把线上的 `/app/` 刷成
404。官网的发布只能走上面这条“本地构建 → 手动 `wrangler deploy` → 验证 `/app/` 200”
的流程；改动 Worker 设置后记得再看一眼 `/app/` 是否仍可访问。

### 工作流区的界面截图

`#flow` 区那 4 张图是**真实应用截图**，不是画的：`website/assets/shots/*.webp`，
每张 1440×902、约 40KB。界面改了以后重拍的办法：

1. 起本地服务：`python3 -m http.server 8765 -d website`
2. 把 `website/assets/shots/demo/<名字>.json` 灌进浏览器的 localStorage：
   键 `pieblock.project:<项目名>.pieproj` 放该 JSON，键 `pieblock.settings` 放
   `{"theme":"dark","recent":["<项目名>.pieproj"],"compiler":"sdcc"}`
3. 打开 `/app/`，在首页点开那个项目——它就落在 JSON 里
   `guide_progress.current_step_id` 指定的那一步（演示工程是格式 17，应用打开后会
   自动升级并写回格式 23，不影响截图内容）
4. 把视口设成 1438×901（等价于原来 1740×1090 窗口里页面报出的 1438×901），
   整屏截图
5. 转格式：`magick in.png -resize 1440x -quality 82 out.webp`

四份演示项目与图片一一对应：`wizard` 向导「遥控器与底盘」、`review` 检查与摘要、
`code` 生成代码、`music` 钢琴卷帘。**`review` 那份是故意带错的**（引脚冲突、
摩擦轮满油占空比超出 500–800、死区超建议值），问题列表才有内容——四份 JSON 由
`packages/pieblock_core` 的模型构造，改完模型可以照着重生成。当前 4 张图是 1.10.0
（M3E 界面）重拍的；音乐页在 1438 宽会把工具栏挤出滚动条，可以按 1600×1002 拍再
`-resize 1440x`，仍然输出 1440×902。

「烧录」没有真图：Web 版的这一步是「请用桌面版」引导页，而桌面端的烧录
进行中状态需要插着真实主控板才出现。所以第三块的配图是生成代码页，文案也相应
改成了讲代码生成，编译烧录缩成一条「在桌面版完成」。

`--pwa-strategy=none` 是刻意的：Flutter 默认的 service worker 缓存很激进，网页版
迭代时用户容易卡在旧版本。`--base-href /app/` 也是必需的：Cloudflare 只能托管一个
目录，应用必须能识别自己在子路径下，否则会去根路径找 `main.dart.js`。

Web 版与桌面版共用同一套代码，差异都由 `lib/src/platform/` 下的条件导入隔离
（设置存 localStorage 还是 settings.json、项目存浏览器还是文件、导出走下载还是路径
对话框、有没有本地 Keil 与编译器）。`deploy_controller` 在 Web 上是空桩，这也顺带
把两个 `dart:ffi` 包挡在 Web 构建之外。

## 持续集成

`.github/workflows/windows.yml` 在 push / PR 到 `main` 以及手动触发时校验 Windows 构建，分两段执行：

1. **静态分析与单元测试**（ubuntu，约 2 分钟）：`pieblock_core`、`pieblock_hid`、`pieblock_toolchain` 三个包分别 `dart analyze` + `dart test`，再跑根目录的 `flutter analyze` + `flutter test`。
2. **Windows 构建与打包**（windows-latest，首次 20–35 分钟，工具链缓存命中后 5–8 分钟）：在 MSYS2 UCRT64 里跑 `tools/build_sdcc_windows_package.sh` 编译 Windows 版内置 SDCC 工具链（按 `sdcc-c251` 子模块提交与脚本哈希缓存），再用 `tools/prepare_sdcc_toolchain.ps1 -PackageOnly` 暂存并生成 `bundle_manifest.json`；随后校验平台字段，再 `flutter build windows --release` 并用 `tools/package_flutter_windows.ps1 -SkipBuild` 出安装包、用 `tools/package_flutter_windows_portable.ps1 -SkipBuild -Verify` 出单文件便携版。

产物保留 14 天，名称为 `PIEBlock-<版本>-windows-setup.exe`（Inno 安装包）、`PIEBlock-<版本>-windows-portable.exe`（单文件便携版）与 `PIEBlock-<版本>-windows-x64-release.zip`（免安装 `Release` 目录）。

SDCC 黄金固件比对不在桌面发版流水线里跑：桌面版编固件用的就是随包发布的同一条工具链，跨平台一致性对它不构成风险。该比对只在 Android 验收时按需运行（`tools/run_android_sdcc_ci.ps1` 的无设备验收，以及真机上的黄金矩阵），见 [Android SDCC 多进程移植](docs/design/android-sdcc-port.md)。

推送 `v*` 标签会额外触发 `release` job：校验标签与 `pubspec.yaml` 版本一致后，用该版本的产物创建 GitHub Release。Release 正文优先取 `docs/releases/<版本>.md`，没有该文件时用自动生成的变更说明——发版请同时提交版本说明文件。

`.github/workflows/android.yml` 在同样的触发条件下执行 Android 构建（windows-latest，首次冷缓存 60–90 分钟，缓存命中后 25–35 分钟），分两段执行：

1. **Android 构建与打包**：用 `sdkmanager` 补装基线要求的 NDK 28.2.13676358；在 MSYS2 UCRT64 里固定 Boost 1.89.0-1 头文件（`build_android_sdcc_stages.ps1` 硬校验 `BOOST_VERSION 108900`，头文件随 `sdcc-c251` 提交与脚本哈希一起缓存），按 windows.yml 同样流程准备 `vendor/sdcc-toolchain`（Android 资源包只收头文件与运行库，不收编译器可执行文件），再编译两个 ABI 的 SDCC 阶段对象（编译参数用 `-ffile-prefix-map` 归一化临时构建路径，保证跨机器可复现）并核对 `tools/android_sdcc_baseline.json` 的阶段对象哈希；随后构建 Release AAB 与通用 APK，用 `tools/verify_android_package.ps1` 校验包内 `.so` 的 `stage-object` 哈希、许可证与资源清单。产物保留 14 天，名称为 `PIEBlock-<版本>-android.aab` 与 `PIEBlock-<版本>-android.apk`。
2. **发布 GitHub Release**：与桌面版同一 tag 幂等协作，同时提供稳定命名副本 `PIEBlock-android.aab` / `PIEBlock-android.apk`（预留给官网直链）。

Android 签名走仓库 Secrets（`ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`）：配置后产物为正式签名 Release 包；未配置时按 Flutter 模板惯例退回 debug 签名（可安装验收、不可上架），且 `v*` 标签发版会被强制拦截。

本地复现 CI 的检查：

```powershell
git submodule update --init sdcc-c251
.\tools\prepare_sdcc_toolchain.ps1 -Force   # 需要 MSYS2 UCRT64 的 bison/flex/make、toolchain 与 boost/zlib
Push-Location packages\pieblock_toolchain; dart test; Pop-Location
.\tools\package_flutter_windows.ps1
```

## 项目文件

新版继续使用 `.pieproj` 扩展名，可读入 `format_version: 17–21`，新保存统一写 22。项目名称不再写入存档，界面标题与最近项目只取文件名；打开 17–20 的旧项目会自动重写为当前格式。格式 16 及更早的版本不会自动转换，需在新版中重新创建配置。新项目默认不预填任何必填配置（在新建弹窗显式打开「模板工程」开关除外，模板会一次性预填当前类型的全部机器人字段）；步兵云台轴默认各有一个未填执行器，可增删为多个或留空；调试工程预置十路停用引脚和 3 秒安全时长。音乐工程默认 480 PPQ、120 BPM 和 4/4 拍，可重新导入原始 MIDI。详细结构见 [项目文件格式](docs/reference/Flutter项目文件格式.md)。
