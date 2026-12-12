# toolchain — SDCC/Keil 固件构建与产物校验（Kotlin/JVM）

`pieblock-compose` 的 M2 里程碑模块，对应 Dart 包 `packages/pieblock_toolchain`
（约 11 个源文件）与 Rust 对照 `tui/crates/pieblock-toolchain`。职责：SDCC/Keil 构建计划、
编译器后端抽象、子进程构建、HEX/MAP 布局校验、构建产物缓存、SDCC 目标文件缓存、
运行时部署、工具输出文案。

模块按《ARCHITECTURE.md》约定**不依赖任何其它模块**，`toolchain/build.gradle.kts`
由根协调者维护（本模块只用 Kotlin 标准库 + JDK；JSON 解析见 `Json.kt`）。

## 构建与测试

```bash
cd pieblock-compose
./gradlew --no-daemon :toolchain:test --console=plain
```

测试用 `kotlin.test`（JUnit4 runner），golden 放在 `src/test/resources/golden/`。
当前结果：**40 个用例，0 失败**（含真实 SDCC 冒烟，见下文）。

## 公共 API

| Kotlin | Dart 对照 | 说明 |
|---|---|---|
| `CompilerKind` / `BuildStage` / `BuildEventLevel` / `ProjectKind` | `models.dart` | `wireName` 与 Dart 枚举 `name` 逐字一致（构建指纹依赖它） |
| `BuildRequest` / `BuildEvent` / `BuildFingerprint` / `BuildArtifact` / `BuildResult` | `models.dart` | 产物 JSON 字段名与 Dart 完全一致（`toJson` / `fromJson` 可互读） |
| `BuildOperation` | `models.dart` | 异步构建句柄；Dart 的 `Stream<BuildEvent>` 改为 `start()` 的 `onEvent` 回调 |
| `BuildEventSink` / `NoopBuildEventSink` | `compiler_backend.dart` | `(stage, message, level, current, total) -> Unit`；内部 `emit(...)` 扩展支持默认参数 |
| `CompilerBackendResult` / `SdccCompilerBackend` | `compiler_backend.dart` | 平台编译器后端接口（Android 原生库实现由宿主持有注入） |
| `ProcessRunner` / `ProcessOutput` / `JvmProcessRunner` | 新增（Dart 直接 `Process.start`） | 可注入的进程执行抽象；默认 JVM 实现合并 stderr、逐行回调、取消时杀进程树 |
| `HexImage` / `HexValidationResult` / `IntelHexValidator` | `hex_validator.dart` | `parse` / `validateApplication` / `validateSdccLayout`，文案逐字对齐 |
| `SdccBuildPlan` | `sdcc_build_plan.dart` | Android 资源布局 `resourceRoot/{firmware,toolchain}` 的构建计划 |
| `SdccObjectCache` / `CachedSdccObject` / `SDCC_OBJECT_CACHE_VERSION` | `sdcc_object_cache.dart` | `<runtimeRoot>/object-cache/v1/<指纹>/<工程>` 目标文件缓存 |
| `SdccRuntimeDeployer` / `SdccRuntimeDeployment` / `SdccDeploymentException` | `sdcc_runtime_deployer.dart` | 内置工具链部署（staging + 校验 + `.ready` + 晋升退避重试） |
| `BuildArtifactRepository` | `artifact_repository.dart` | 产物仓库：`<root>/<指纹>/firmware.hex|build.log|artifact.json` |
| `FileOps.kt`：`retryFileSystem` / `copyDirectory` | `file_ops.dart` | 瞬时文件占用重试；复制时保留 POSIX 可执行位 |
| `readToolOutputText` | `tool_output_text.dart` | 宽松 UTF-8 解码 MAP/LST/Keil 日志（中文用户名 GBK 字节） |
| `ToolchainDiscovery` / `KeilInstallation` | `builder.dart` 内 | Keil 发现、指纹、`TOOLS.INI` 许可证写入、受限版本识别 |
| `FirmwareBuilder` / `firmwareProjectFor` / `BUILD_SCHEMA_VERSION` / `firmwareContentHash` | `builder.dart` | 固件构建器（SDCC + Keil 两条路径） |
| `Json`（`internal`） | `package:json` 的替代 | 最小 JSON 解析/序列化（产物 pretty 格式与 Dart `JsonEncoder.withIndent('  ')` 等价） |

### 行为约定

- **构建指纹**：`SHA-256("flutter_build_v5|STC32G12K128|<工程>|<编译器>|<编译器指纹>|<源码哈希>")`，
  `sourceHash = SHA-256(sourceCode UTF-8)`；sourceCode/工程类型/编译器/工具链任一变化都会失效。
- **产物仓库哈希**：HEX 按 LF 规范化（CRLF→LF）后取 SHA-256，保证 Windows/Android 两端
  逐字节一致；`findFresh` 会重新校验 HEX 文件哈希与 INTEL HEX 应用区布局，任何异常按未命中。
  `FirmwareBuilder.build()` 在调用真实编译器前先查仓库，命中则直接返回（事件文案「复用已有构建产物」）。
- **SDCC 目标文件缓存**：`<runtimeRoot>/object-cache/v1/<编译器指纹>/<工程>/<源文件相对路径>.rel`，
  同时缓存 `.lst` 与元数据（大小 + SHA-256 + 可见警告数）；复用前校验，损坏按未命中；
  构建时清理其它指纹目录。
- **运行时部署**：`<runtimeRoot>/sdcc/<指纹>/{toolchain,firmware,.ready}`；先写唯一暂存目录
  `<指纹>.staging-<pid>-<纳秒>`，按 `bundle_manifest.json` 校验每个文件哈希，写 `.ready` 后
  晋升；rename 被占用时退避重试 8 次，失败抛出带「关闭杀毒/加白名单」建议的
  `SdccDeploymentException`；同一 JVM 进程内串行化部署。
- **构建事件文案**与 Dart 逐字对齐（如「正在校验 HEX 地址和校验和…」「HEX 布局有效，共 N 字节」
  「SDCC HEX/MAP 布局校验通过，共 N 字节」「增量编译：复用 N 个模块，重新编译 M 个模块」
  「SDCC 未产出列表文件（main_*.rst）」）；指定可执行路径的注入实现见下文。
- **列表文件**：链接成功后读回 `output/main_<序号>.rst`，经 `BuildResult.listing` 返回，供
  UI 汇编栏展示；读取必须在工作目录删除前完成。

### 路径注入（不写死用户目录）

| 注入点 | 默认值 / 顺序 |
|---|---|
| `FirmwareBuilder(runtimeRoot=...)` | `%LOCALAPPDATA%\PIE-Block\runtime`（或 `java.io.tmpdir` 下同名目录） |
| `FirmwareBuilder(workRoot=...)` | `%LOCALAPPDATA%\PIE-Block\work`（同上） |
| `FirmwareBuilder(artifacts=BuildArtifactRepository(root))` | 同上 `...\builds` |
| `FirmwareBuilder(assetsRoot=...)` | 资源根：环境变量 `PIEBLOCK_RUNTIME_ROOT` → `assetsRoot` → 当前目录向上 8 层；每层依次找 `sdcc-toolchain/`、`vendor/sdcc-toolchain/`，并要求同层有 `stc32g_sdcc/` 与 `stc32g/` |
| `FirmwareBuilder(sdccToolchainRoot, sdccFirmwareRoot, keilAssetsRoot)` | 三者同时给出时直接使用，跳过资源搜索（测试/嵌入式宿主用） |
| `FirmwareBuilder(runner=...)` | 默认 `JvmProcessRunner()`；测试注入假编译器 |
| `FirmwareBuilder(sdccBackend=...)` | 平台后端（Android 等） |
| `BuildRequest.keilRoot` / `ToolchainDiscovery.resolveKeil` | 请求指定 → 环境变量 `PIEBLOCK_KEIL` → `C:\Keil_v5` → `C:\Keil` |
| `SdccBuildPlan.prepare(resourceRoot, …, outputDirectory)` | Android 资源根与输出目录均由调用方传入 |

## 外部依赖

1. **内置 SDCC C251 发布资源**（真实构建必需）：
   - `sdcc-toolchain/`：`bin/sdcc`、`include/`、`lib/mcs251-large-stack-auto/`、`bundle_manifest.json`（文件哈希清单）；
   - `stc32g_sdcc/`：`build_manifest.json`（源码组/编译与链接参数/运行时库）与固件源码；
   - `stc32g/`：Keil 工程资源（`Libraries/`、`Projects/<工程>/MDK`）。
   仓库里可用于开发的资源根：`build/linux/x64/{profile,release}/bundle/data/pieblock_runtime/`，
   或仓库根（`vendor/sdcc-toolchain/` + `stc32g_sdcc/` + `stc32g/`）。
2. **Keil C251**（可选）：目录必须含 `UV4/uVision.com`（或 `UV4.exe`）与
   `C251/BIN/C251.EXE`；构建固定 `-r` 全量重建，日志含 `RESTRICTED VERSION` / `LICENSE ERROR` /
   `ERROR L250` 判定为许可证受限。
3. 不需要 Python、不需要 Dart/Flutter 运行时，也不需要网络。

## 测试

| 文件 | 覆盖 |
|---|---|
| `HexGoldenTest` | golden `m2.json` 的 `hexParse` / `hexValidate` / `mapValidate` 向量逐字对拍（ok、message、字节镜像） |
| `ToolchainTest` | 应用区校验、SDCC 布局、GBK MAP、宽松文本解码、Keil 高地址应用区、固件内容哈希、构建指纹、工程映射、产物仓库命中/失效、prune 保护、Keil 发现/许可证/指纹、可注入后端、构建计划顺序与中断声明、产物 JSON 往返 |
| `FileOpsTest` | 瞬时占用重试、重试耗尽抛错、目录递归复制 |
| `SdccObjectCacheTest` | 缓存命中复制 + 警告数、对象/元数据损坏按未命中、清理其它指纹 |
| `SdccRuntimeDeployerTest` | 首次部署、复用已就绪部署、半成品重建、崩溃残留清理、并发收敛、失败提示与暂存清理 |
| `FirmwareBuilderTest` | 假编译器全流程（编译/链接/校验/入库/列表）、对象缓存增量复用、产物仓库复用、非法 HEX 拒绝、显式工具链根注入、取消语义、Keil 假 UV4 全流程、真实进程缺失报错 |
| `RealSdccSmokeTest` | 存在真实 SDCC 运行时则做一次 ROBOMASTER_INFANTRY 固件构建冒烟，否则跳过 |

**golden 来源**：`src/test/resources/golden/m2.json`（golden-oracle 用
`pieblock-compose/tools/golden/bin/export_m2.dart` 从 Dart 实现导出，含 `hexParse/hexValidate/
mapValidate` 向量）；测试优先读模块资源，仅在资源缺失时回退仓库快照
`tui/parity/golden/m2/m2.json`。

**真实 SDCC 冒烟（本机已验证）**：资源根
`build/linux/x64/profile/bundle/data/pieblock_runtime`（`sdcc -v` = SDCC mcs51/mcs251 TD- 4.6.0），
注入临时 `runtimeRoot/workRoot/artifactsRoot` 后完整构建
`ROBOMASTER_INFANTRY`（22 个源文件）：成功，`byteCount=46095`、`warningCount=24`、
`hex_sha256=2c911478dc14fcf65e7f7b15e0a8e6805edb77d49ddbc9f02cbcb9feb00ffbd5`、
列表文件 `main_*.rst` 约 330 KB（长度随临时工作目录名略有差异）；同请求第二次构建命中产物仓库。
工具链缺失时该用例打印跳过原因并直接返回，不阻塞离线 CI。

## 未移植 / 已知差异

- **Android 原生编译后端**：`SdccCompilerBackend` 接口已移植，但由
  `libpieblock_sdcc_native.so` 支撑的具体实现属于 Android 宿主工程，本模块不提供；桌面默认
  走子进程实现。
- **`BuildOperation` 事件流**：Dart 用 `Stream<BuildEvent>` + `Future<BuildResult>`；Kotlin
  不引入协程/Flow 依赖，改为 `build(request, onEvent)` 阻塞式与 `start(request, onEvent)` +
  `await()` 异步式。
- **`ProjectKind`**：Dart 从 `pieblock_core` 导入；本模块按架构约定不依赖 `core-model`，自带
  同序枚举。集成时用 `ProjectKind.fromWireName(coreKind.name)` 互转（`wireName` 与 Dart 枚举名一致）。
- **JSON**：不引入 kotlinx.serialization（模块 Gradle 文件由根协调者维护），`Json.kt` 为内置
  最小解析器；`artifact.json` 字段与 Dart 对齐，时间戳为 `Instant` 的 ISO-8601 UTC 文本
  （`2026-01-01T00:00:00Z`，Dart `toUtc().toIso8601String()` 可解析）。
- **HEX 扩展地址记录截断**：长度不足 6 字节的 type 2/4 记录归为「HEX 第 N 行长度错误」
  （Dart 会抛 `RangeError`）；无 golden 向量覆盖，属防御性硬化。
- **Keil 路径**：发现/指纹/许可证写入/假 UV4 构建均有单测，但未在真实 Windows Keil C251 上
  验证；`TOOLS.INI` 写入按 CRLF 整体重写，行拆分与 Dart `LineSplitter` 在混合换行文件上略有差异。
- **Web/`models.dart` 分离 barrel**：JVM 模块不需要（无 dart:io 隔离问题）。
- **`SdccBuildPlan`**：资源布局移植完整，但尚未接入 Android 打包/资源放置流程。
