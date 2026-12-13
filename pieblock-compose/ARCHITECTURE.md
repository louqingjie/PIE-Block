# 架构与并行迁移约定

## Golden 策略（唯一事实来源）

Dart 实现是行为基准。所有 Kotlin 行为必须用两套 oracle 验证：

1. **迁移专属 golden**：`pieblock-compose/**/src/test/resources/golden/**`，
   由 `pieblock-compose/tools/golden/` 的 Dart 脚本从**当前** Dart 实现导出
   （model 17、codegen 17、validation 24、expression 65+、midi 12、m2、
   proposal、cli 38+7）。刷新/校验：
   `cd pieblock-compose/tools/golden && dart pub get --offline && dart run bin/refresh_all.dart`
   （`--check` 只比对不写盘）。这些 golden 才是 Kotlin 测试与验收的目标。
2. 需要新增用例时，直接运行 Dart CLI / Dart 脚本：
   `dart run packages/pieblock_core/bin/pieblock.dart codegen <工程.pieproj>`。

> `tui/parity/golden/**` 是 2025-11 的旧快照，**已与当前 Dart codegen 漂移**
> （13 个成功用例中 10 个 main.c 不同）。它只可作为交叉校验/回退，不得作为
> Kotlin 实现或验收的唯一基准；`pieblock-compose/tools/acceptance/run.sh`
> 的判定以实时 Dart CLI 输出为准。

迁移期间 **不得修改** `packages/**`、`lib/**`、`tui/parity/**` 等 Dart/Flutter 代码。

## 模块边界（互不越界写文件）

| 模块 | 职责 | 关键参考（Dart） | 依赖 |
|---|---|---|---|
| `core-model` | 工程模型、JSON 读写、17–23 迁移、默认文档、模板加载 | `packages/pieblock_core/lib/src/models.dart` | 无 |
| `core-expression` | 表达式词法/语法/类型/求值/C 代码生成/变量名 | `src/expression.dart` | 无 |
| `core-music` | 音乐域：MIDI 编解码、五线谱记谱/布局/字形/OLED 固件 C、音乐代码生成、调试提示音 WAV | `music.dart`、`midi_codec.dart`、`staff_*.dart`、`debug_cues.dart` | `core-model` |
| `core-codegen` | `main.c` 生成器（四类工程）、行号映射 | `code_generator.dart`、`debug_cues.dart` | `core-model`、`core-expression` |
| `core-validation` | `ProjectValidator`、跨页/IO/摩擦轮/动作行校验 | `validator.dart` | `core-model`、`core-expression` |
| `core-proposal` | `.proposed` 提案编解码、diff、错误码 | `proposal.dart` | `core-model` |
| `toolchain` | SDCC/Keil 构建计划、编译后端、HEX/MAP 校验、产物缓存、列表文件解析、工具输出文案 | `packages/pieblock_toolchain/lib/src/**` | 无 |
| `hid` | HID 协议、烧录状态机、传输抽象（JNA/native、假设备测试） | `packages/pieblock_hid/lib/src/**` | 无（JNA） |
| `ui-kit` | M3E 主题、形状/动效令牌、通用组件、代码面板、步骤栏、对话框壳；动态色板（MCU → Compose `ColorScheme`） | `lib/src/design/**`、`m3e-demo` | Compose、material-color-utilities-jvm |
| `app` | 窗口、导航、首页、向导（四类工程）、音乐编辑器、代码/汇编、烧录、提案横幅、设置 | `lib/src/**` | 全部 |
| `cli` | `pieblock-cli` 契约：validate/codegen/propose/describe | `packages/pieblock_core/bin/pieblock.dart` | core-* |

## 公共 API 约定（跨模块调用名）

Kotlin 侧尽量沿用 Dart 命名，减少 UI 迁移成本：

```kotlin
// core-model
ProjectDocument.fromJson(text: String, oldestSupportedFormatVersion: Int = 17): ProjectDocument
ProjectDocument.toJson(): String
ProjectDocument.migratedToCurrentFormat(): ProjectDocument
ProjectTemplates  // 四类工程的默认文档/模板
ProjectKind        // Infantry / Engineer / Debug / Music

// core-codegen
CodeGenerator.generate(document: ProjectDocument): String   // 逐字节对齐 Dart
GenerateResult(code: String, lineMap: ...)

// core-validation
ProjectValidator.validate(document: ProjectDocument): ValidationResult
ValidationResult(issues: List<ValidationIssue>, remoteIssues: List<ValidationIssue>)

// core-expression
ExpressionParser / ExpressionAnalyzer / ExpressionCompiler

// toolchain
ToolchainBuilder.build(plan) / SdccBackend / HexValidator / ArtifactRepository

// hid
HidFlasher / HidProtocol / HidTransport

// ui-kit
PieBlockTheme { ... } / ExpressiveCard / ExpressiveButton / StatusBadge / StepRail / CodePanel
```

如果实现时发现 Dart 中有更合适的签名，以 Dart 公开 API 为准并在本文件补一节说明。

## 构建与验证

```bash
cd pieblock-compose
./gradlew build          # 全量编译 + 单元测试
./gradlew :core-codegen:test
./gradlew :app:run
```

每个模块的测试必须自带 golden：测试资源放模块的 `src/test/resources/golden/`，
不允许在测试里依赖 Dart 运行时（否则 CI 需要 Flutter）。golden 由
`tools/golden/**`（Dart，开发期工具）生成后提交。

## 并行任务规则

- 子智能体只写自己任务 `write_scopes` 内的文件；模块 `build.gradle.kts` 由根协调者维护。
- 发现需要跨模块改动或新依赖时，先在共享任务板留言，不要擅自修改别人文件。
- 新增公共类型放在自己模块内；跨模块签名变化通过任务板通知协调者。
- 测试使用 `kotlin.test.Test`（JUnit4 runner），不要引入 JUnit5 平台。

## 验收（最终）

由全新子智能体独立执行：

1. 构建 `app` 与 `cli`；
2. 用 Kotlin CLI 读取 9 份 fixture + 4 份模板 + 4 类默认文档，逐字节对比
   Dart CLI 的 `codegen` 输出；
3. 通过 GUI（或 CLI）打开/保存/迁移工程，确认格式 23 写回与旧格式迁移语义；
4. 抽查四类工程的检查结果与 Dart `validate` JSON 对齐。

验收子智能体不参与实现，只读代码与运行测试，并独立报告通过/失败。
