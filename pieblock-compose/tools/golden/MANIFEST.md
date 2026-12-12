# Golden 清单（Kotlin 迁移对拍基准）

本目录生成 `pieblock-compose/**/src/test/resources/golden/**` 下的全部快照。
**唯一事实来源是仓库里的 Flutter/Dart 实现**；本清单同时记录每份 golden 的来源、
生成命令、用例数、消费模块、与上游 `tui/parity/golden/**` 的差异，以及已知的
覆盖缺口。

- 生成工具：`pieblock-compose/tools/golden/`
- 产物：`pieblock-compose/<module>/src/test/resources/golden/`
- Kotlin 测试只读这些 JSON，**运行时不需要 Dart/Flutter**。
- 本工具不修改 `packages/**`、`lib/**`、`tui/parity/**`；`dart pub get` 只写
  `pieblock-compose/tools/golden/.dart_tool/`（已被仓库 `.gitignore` 忽略）。

---

## 1. 刷新方式

```bash
cd pieblock-compose/tools/golden
dart pub get --offline          # 仅 path 依赖，离线即可
dart run bin/refresh_all.dart   # 重新生成并写盘（会打印每份文件的用例数）
dart run bin/refresh_all.dart --check   # 只比对，不写盘；与当前 Dart 实现不一致时退出码 1
```

单独刷新某个模块：

```bash
dart run bin/export_projects.dart      # core-model
dart run bin/export_codegen.dart       # core-codegen
dart run bin/export_validation.dart    # core-validation
dart run bin/export_expression.dart    # core-expression
dart run bin/export_midi.dart          # core-music
dart run bin/export_proposal.dart      # core-proposal
dart run bin/export_m2.dart            # hid + toolchain（两份内容相同）
dart run bin/export_cli.dart           # cli（validate/codegen 输出快照）
dart run bin/export_cli_propose.dart   # cli（propose 输出快照）
```

`refresh_all.dart` 除了写盘，还会自动做以下校验（任一失败即抛异常，不会写出
坏快照）：

1. 全部 golden 必须是合法 JSON；
2. `projects.json` 的 `fromJson(sourceJson).toJson()` 必须逐字等于
   `migratedFormat23Json`；`codegen.json` 的 `documentJson` 必须能按同样缩进
   写入；
3. `codegen.json` 中 13 个文件型用例的 `expectedMainC` 必须与本机
   `dart run packages/pieblock_core/bin/pieblock.dart codegen <工程>` 的 stdout
   **逐字节一致**；
4. `cli.json` 的 codegen stdout 与 `core-codegen` golden 的 `expectedMainC`
   交叉一致。

> 修改 Dart 实现后（`packages/**`、`lib/**`）必须重跑 `refresh_all.dart`
> 并提交 golden 差异；否则 `--check` 会失败。
> 不要手工编辑 golden：所有文件都是生成物，格式（2 空格缩进 + 末尾换行）固定。

---

## 2. Golden 总表

| 模块 | 产物 | 生成脚本 | 用例规模 | 来源（Dart） |
|---|---|---|---|---|
| core-model | `core-model/src/test/resources/golden/projects.json` | `bin/export_projects.dart` | 17 个工程（9 fixture + 4 模板 + 4 默认文档） | `models.dart`（含 17→23 迁移） |
| core-codegen | `core-codegen/src/test/resources/golden/codegen.json` | `bin/export_codegen.dart` | 17 个用例（13 个 `expectedMainC` + 4 个 `expectedError`） | `code_generator.dart`、`validator.dart`（门禁）、`music.dart` / `staff_*.dart`（音乐用例） |
| core-validation | `core-validation/src/test/resources/golden/validation.json` | `bin/export_validation.dart` | 24 个校验场景 | `validator.dart`、`expression.dart` |
| core-expression | `core-expression/src/test/resources/golden/expression.json` | `bin/export_expression.dart` | 65 条表达式（38 合法 / 27 非法）+ 6 组 runtime + 15 条变量名 + 2 个模式试算 | `expression.dart` |
| core-music | `core-music/src/test/resources/golden/midi.json` | `bin/export_midi.dart` | 3 个写出用例 + 9 个解析用例 | `midi_codec.dart`、`music.dart` |
| core-proposal | `core-proposal/src/test/resources/golden/proposal.json` | `bin/export_proposal.dart` | 9 个编码/异常用例 + 5 个 fromJson 往返用例 | `proposal.dart` |
| hid | `hid/src/test/resources/golden/m2.json` | `bin/export_m2.dart` | hexParse 13 / hexValidate 13 / mapValidate 6 / packets 3 / blocks 3 / flasher 9 | `pieblock_toolchain/lib/**`、`pieblock_hid/lib/**` |
| toolchain | `toolchain/src/test/resources/golden/m2.json` | `bin/export_m2.dart` | 同 hid（两份文件内容完全相同） | 同上 |
| cli | `cli/src/test/resources/golden/cli.json` | `bin/export_cli.dart` | 19 份工程 × (validate + codegen) = 38 个用例 | `packages/pieblock_core/bin/pieblock.dart` 及 core-* |
| cli | `cli/src/test/resources/golden/cli_propose.json` | `bin/export_cli_propose.dart` | 7 个 propose 用例（5 份工程内容内嵌） | 同上 |

生成环境：Dart SDK 3.13.7（Linux x64）。所有文件 UTF-8、LF 换行。

---

## 3. 各 golden 明细

### 3.1 `projects.json`（core-model）

```jsonc
{
  "formatVersion": 23,
  "oldestSupportedFormatVersion": 17,
  "cases": [
    {
      "name": "format17_engineer_fixture",   // 用例名，与 codegen.json 一致
      "kind": "engineer",
      "source": "packages/pieblock_core/test/fixtures/format17_engineer.pieproj",
                                              // 仅文件型用例；默认文档无此字段
      "sourceFormatVersion": 17,              // 源文件 format_version（默认文档=23）
      "sourceJson": "…",                      // 源 JSON 文本（字符串）
      "migratedFormat23Json": "…"             // Dart 读入后写出的格式 23 JSON（字符串）
    }
  ]
}
```

- 用例名沿用 `tui/parity/golden/codegen/codegen.json` 的命名（fixture 后缀
  `_fixture`，模板后缀 `_template`，默认文档后缀 `_default`），便于与既有 Rust
  对拍用例、Kotlin codegen 用例互相引用。
- `sourceJson` 是**字符串**而不是对象：文件型用例是 `.pieproj` 文件原文；默认
  文档没有源文件，内容为 `ProjectDocument.create(kind)` 后**钉住时间戳/归一化
  运行时 id** 的规范保存文本（2 空格缩进 + 末尾换行）。
- `migratedFormat23Json` 是**字符串**：Dart `ProjectDocument.fromJson(sourceJson)`
  后的 `toJson()`（2 空格缩进、UTF-8、**无末尾换行**）。Kotlin 侧应当：
  `ProjectDocument.fromJson(case.sourceJson).toJson() == case.migratedFormat23Json`
  （含旧格式 17–22 的迁移语义与键顺序、null 省略规则）。
- 默认文档的确定性约定见第 4 节：`created_at`/`updated_at` 固定为
  `2026-01-01T00:00:00.000Z`，`modes[].id` 等运行时生成 id 归一化为
  `fixed-id-1`、`fixed-id-2`……；测试对比 `ProjectDocument.create(kind)` 时
  需忽略这些字段（或在测试里构造同样的固定值）。

### 3.2 `codegen.json`（core-codegen）

```jsonc
{
  "formatVersion": 23,
  "cases": [
    {
      "name": "engineer_template",
      "kind": "engineer",
      "source": "assets/templates/engineer.pieproj", // 文件型用例才有
      "sourceFormatVersion": 23,
      "documentJson": "…",       // 格式 23 文档 JSON 字符串（2 空格缩进、无末尾换行）
      "expectedMainC": "…",      // main.c 全文（字符串，逐字节=UTF-8 原样文本）
      "lineMap": { "行号": "字段路径", … }   // 表达式行映射；JSON 键是字符串形式整数
    },
    {
      "name": "engineer_default",
      // …无 expectedMainC/lineMap，
      "expectedError": "配置尚未完成，不能生成代码：遥控器通道号尚未填写"
    }
  ]
}
```

- 17 个用例 = 9 fixture + 4 模板 + 4 默认文档；默认文档配置未通过校验，Dart
  `CodeGenerator.generate` 抛 `StateError`，golden 记录与之一致的
  `expectedError` 文案（`配置尚未完成，不能生成代码：<第一条 error>`）。
- `expectedMainC` 与 Dart CLI `codegen` 的 stdout 逐字节一致（每次刷新都会
  自动断言）。Kotlin `CodeGenerator.generate(document.config)` /
  `generateProgram` 的源码输出必须与它完全一致。
- `lineMap` 对应 Dart `GeneratedProgram.expressionLineFields`（`Map<int, String>`，
  行号→字段路径），JSON 里把 int 键写成字符串。**当前 17 个用例全部为空 map**
  （见第 5 节覆盖缺口）。
- 默认文档的 `documentJson` 同样适用第 4 节的时间戳/id 归一化。

### 3.3 `validation.json`（core-validation）

```jsonc
{
  "cases": [
    {
      "name": "engineer_bad_pwm",
      "kind": "engineer",
      "sourceFormatVersion": 23,
      "document": { … },                  // 格式 23 文档对象
      "issues": [
        {"severity": "error", "kind": "required", "fieldPath": "…",
         "message": "…", "stepId": "…"}
      ],
      "remoteIssues": [ … ]               // 仅非 debug 工程；stepId=remote 子集
    }
  ]
}
```

- 24 个场景来自上游校验器快照：模板、调试 fixture、四类默认文档，以及一组有
  意构造的非法/边界配置（非法通道/死区/速度、底盘 IO 冲突、PWM 角色、模式与
  动作表、变量类型冲突、音乐音符/事件等）。
- `issues` 是**完整**列表（不再按 Rust 移植进度裁剪）；Kotlin
  `ProjectValidator.validate(document.config).issues` 应逐条一致（severity、
  kind、fieldPath、message、stepId 全部字段）。
- 内嵌 `document` 的运行时 id 已归一化（校验结果与 id 无关）；文件型用例的
  内容是从仓库样本读入后的格式 23 文档。

### 3.4 `expression.json`（core-expression）

字段与上游完全一致：`cases`（65 条，`ok=true` 时带 `type`/`code`/`helpers`/`eval`，
失败时带 `diagnostics`）、`runtime`（6 组 helper 代码）、`variableNames`（15 条
合法性）、`engineerPreview`（engineer 模板 2 个模式的输入/变量/行试算）。
无时间戳/随机 id，内容与 `tui/parity/golden/expression/expression.json` 完全相同。

### 3.5 `midi.json`（core-music）

- `writeCases`（3）：`music_template`、`music_default`、`music_synthetic` 的
  文档与写出字节（`hex` 小写、无分隔）。
- `parseCases`（9）：3 个往返解析结构、5 个错误文案（`bad_header`、`format2`、
  `smpte`、`ppq_zero`、`truncated_header`）、1 个 running status 手工样本。
- 默认文档时间戳固定（见第 4 节）；`music_template`/`music_synthetic` 的写出
  字节与解析结构必须逐字节/逐结构对齐。

### 3.6 `proposal.json`（core-proposal）

- `cases`（9）：`valid_change`、`invalid_config`、`unroundtripped_unknown_key`、
  `unroundtripped_enum`、`empty_changes`、`kind_mismatch`、`missing_config`、
  `music_valid_change`、`debug_valid_change`。
- `roundtrip`（5）：`roundtrip_valid` + 4 个损坏 JSON（`schema_too_new`、
  `kind_mismatch`、`bad_base_sha`、`missing_document`）。
- 固定 `now=2026-01-01T00:00:00Z`、`baseSha256='a'*64`，编码文本逐字节可与
  `tui/parity/golden/proposal/proposal.json` 对齐（实测完全相同）。

### 3.7 `m2.json`（hid / toolchain，两份内容相同）

- `hexParse` 13 / `hexValidate` 13：合法、扩展地址、空文件、缺区、坏校验和、
  非法字符、错误记录类型等 Intel HEX 文本；`bytes` 是 `[地址, 字节]` 对。
- `mapValidate` 6：SDCC HEX/MAP 布局（HOME/CSEG/XSEG/DSEG、缺符号、缺 MAP）。
- `packets` 3：HID 帧编码 + 报告拆分；`blocks` 3：HEX→ISP 写块映射。
- `flasher` 9：脚本化假设备下的 9 个烧录场景（`success`、`zero_devices`、
  `two_devices`、`retry_block`、`interrupted_dead`、`interrupted_alive`、
  `write_failure`、`bad_ack_command`、`short_frame`），逐场景提供
  `devices`、`image`、`inputScript`（喂给假设备的输入脚本，`null`=无回包）、
  `events`、`result`、`writes`、`closed`。`responses` 只是运行后剩余的脚本，
  **回放请用 `inputScript`**。
- hid 与 toolchain 各消费其中一部分，但文件必须整份拷贝（内容相同，便于两个
  模块独立跑测试、不跨模块依赖）。

### 3.8 `cli.json` / `cli_propose.json`（cli）

`cli.json` 是**自包含**的：不引用仓库内 `.pieproj` 文件。

```jsonc
{
  "cliScript": "packages/pieblock_core/bin/pieblock.dart",
  "projects": [
    {
      "name": "format17_engineer_fixture",
      "kind": "engineer",
      "path": "projects/format17_engineer_fixture.pieproj", // 相对临时工作目录
      "content": "…"                                        // 工程文件完整内容
    }
  ],
  "cases": [
    {
      "name": "format17_engineer_fixture_codegen",
      "kind": "engineer",
      "command": "codegen",
      "args": ["codegen", "projects/format17_engineer_fixture.pieproj"],
      "exitCode": 0,
      "stdout": "…",   // 逐字节
      "stderr": "…"    // 逐字节
    }
  ]
}
```

回放方式（Kotlin CLI 集成测试）：

1. 建临时目录，把每个 `projects[].content` 按 `projects[].path` 原样写入
   （目录 `projects/`，文件后缀 `.pieproj`；**内容不得改写**）；
2. 以该临时目录为工作目录运行 Kotlin CLI，参数用 `cases[].args`；
3. 对 `exitCode`、`stdout`、`stderr` 做逐字节比较。

覆盖：9 fixture + 4 模板 + 4 默认文档 + 2 份版本不兼容样本（format 16 过旧、
24 过新），各跑 `validate`/`codegen`，共 38 个用例。默认文档内容同样钉住时间
戳、归一化 id。

`cli_propose.json` 结构相同（额外字段 `preCreateProposal`、`proposal`），内嵌
5 份工程内容（`infantry_template`、`engineer_template` 与 3 份候选），7 个用例：
`success_channel`、`success_force`、`conflict_existing`、`invalid_config`、
`kind_mismatch`、`empty_changes`、`missing_candidate`。`createdAt` 已归一化为
`<iso>`；**baseSha256 依赖 base 工程文件原始字节，回放时不得改写 content**。

生成本清单时还用独立脚本按上述回放约定，把 `cli.json` 的 38 个用例与
`cli_propose.json` 的 7 个用例全部对 Dart CLI 重放了一遍（逐字节比较
exitCode/stdout/stderr/提案文件，0 失败），证明内嵌工程内容与相对路径约定
足以复现完全相同的输出。

---

## 4. 确定性约定（重要）

为保证“同一 Dart 实现 → 同一 golden”，生成器做了以下归一化：

| 项 | 约定 |
|---|---|
| 默认文档时间戳 | `ProjectDocument.create` 内部用 `DateTime.now()`；golden 统一钉为 `2026-01-01T00:00:00.000Z` |
| 运行时生成 id | Dart 用 `DateTime.now().microsecondsSinceEpoch` 生成 `modes[].id` 等；golden 统一替换为 `fixed-id-1`、`fixed-id-2`…… |
| 提案时间 | `now=DateTime.utc(2026,1,1)`；CLI propose 的 `createdAt` 归一化为 `<iso>` |
| 换行/编码 | 全部 UTF-8、LF；JSON 2 空格缩进 + 末尾换行；main.c 字符串原样（不被换行转换） |
| 临时文件 | 只在 `mktemp` 风格临时目录（`Directory.systemTemp`）写工程/HEX 样本，脚本结束即删 |

因此 Kotlin 侧对比 `ProjectDocument.create(kind)` 时，时间戳、`modes[].id`
必然与 golden 不同；测试应显式构造固定值，或只比较 `config`/`guide_progress`
等语义字段。

---

## 5. 与上游 `tui/parity/golden/**` 的差异（上游快照已过期/不完整处）

生成本清单时逐项与上游快照做了比对，结论如下（**上游目录未做任何修改**）：

| Golden | 与上游对比 | 结论 |
|---|---|---|
| model（13 文件） | 文件型用例的 `document`/`kind`/`sourceFormatVersion` 全部相同 | 上游快照有效；本清单改为单文件 `projects.json` 并与 codegen 用例名统一 |
| expression | 与上游逐字段相同 | 直接沿用上游内容 |
| proposal | 与上游逐字节相同 | 直接沿用上游内容 |
| midi | 写出 `hex` / 解析结构相同；默认文档时间戳不同 | 上游默认文档带生成当天时间戳；本清单钉住时间戳保证可重复 |
| validation | 24 个场景的 `issues`/`remoteIssues` 全部相同 | 上游快照仍有效；本清单合并为单文件并附带 `sourceFormatVersion`、归一化 id |
| m2 | `hexParse`/`hexValidate`/`mapValidate`/`packets`/`blocks` 逐字段相同；`flasher` 上游为空 | **上游导出脚本 bug**：`export_m2_goldens.dart` 的 `_flasherCases()` 把结果写进外层 list，却返回 `_runAsync` 自己新建的空 list，导致 9 个烧录场景从未落入 golden，Rust `hid_golden.rs` 的 flasher 测试实际上是空循环。本清单已修正导出逻辑并输出 9 个场景（另附 `inputScript` 供回放） |
| codegen | 13 个成功用例中 10 个（engineer/infantry）`source` 不同；debug/music/默认用例相同 | 上游快照生成于 2026-11-21（commit `7fa6a8b`），而 Dart code generator 在 2026-11-28（commit `c2ea80b`「生成代码增加断链安全状态与阻塞收包」）改过：断链保护 `#if PIEBLOCK_RADIO_API`、`remoteControlInitWithTimeout` 返回值、阻塞收包等。**当前 Dart 实现才是基准**，本清单已重新生成 |
| cli | 10 个 codegen 用例 stdout/stderr 随 codegen 变化；19 个 validate 用例完全相同 | 同上；另外上游 `tui/parity/cli/projects/**` 因 `.gitignore` 的 `*.pieproj` 规则并未入库，`cli.json` 实际无法回放。本清单改为自包含内嵌工程内容 |
| cli_propose | 输出在路径归一化后相同；提案内 `tool` 从 `pieblock-cli/1.0.0` 变为 `1.1.0` | 上游生成于 CLI 1.0.0；当前 CLI 版本 1.1.0。路径改为相对临时目录，便于 Kotlin 回放 |

> 结论：`tui/parity/golden/**` 中 codegen/cli、m2-flasher、cli 工程快照已不可
> 直接作为 Kotlin 迁移基准；本目录产物是对**当前 Dart 实现**重新导出的结果。

### 5.1 提交注意（仓库 `.gitignore` 的历史规则会误伤新模块）

根目录 `.gitignore` 第 89 行的历史规则 `toolchain/` 会忽略任何名为
`toolchain` 的目录（原本用于忽略 `vendor/` 下的编译器 staging），因此
**`pieblock-compose/toolchain/` 整目录（含本任务生成的
`toolchain/src/test/resources/golden/m2.json` 以及该模块 Kotlin 源码）默认
不会被 `git add` 收录**。生成工具与 golden 任务无权修改根 `.gitignore`，提交
前需要二选一：

1. 在根 `.gitignore` 里加白名单（推荐，位置需在 `toolchain/` 之后）：

   ```gitignore
   !pieblock-compose/toolchain/
   ```

2. 或对该模块用 `git add -f pieblock-compose/toolchain/...` 强制加入（后续
   新增文件仍会被忽略，不推荐）。

其余 9 份 golden 与 `pieblock-compose/tools/golden/**` 均不被忽略（本清单
生成时已用 `git check-ignore` 逐个核对）。

---

## 6. 覆盖范围与未覆盖项

已覆盖：

- 工程模型：9 份 17–22 旧格式 fixture + 4 份 23 模板的读入→迁移→写出，四类
  默认文档；
- 代码生成：debug/engineer/infantry 的 9 fixture + 4 模板 main.c 全文；四类
  默认文档的校验门禁错误文案；音乐模板的 main.c（含五线谱固件表）；
- 校验器：24 个跨四类工程的合法/非法场景的完整 `issues`；
- 表达式：65 条合法/非法表达式、6 组 helper、15 条变量名、2 个模式试算；
- MIDI：3 份配置写出 + 9 个解析/错误/手工样本；
- 提案：9 个编码/异常 + 5 个往返；
- HEX/MAP/HID：13 HEX 解析 + 13 应用区校验 + 6 MAP 布局 + 3 帧 + 3 写块 +
  9 个烧录场景；
- CLI：19 份工程 × validate/codegen 的退出码与逐字节输出；7 个 propose 场景。

未覆盖 / 缺口（按模块）：

1. **音乐代码生成（重点）**：`codegen.json` 里音乐只有 `music_template` 一个
   成功用例 + `music_default` 一个失败用例；没有多轨道、重叠策略
   （`overlap_mode`）、`new_note_interrupts`、变速/拍号/调号多事件、长曲目等
   合成配置的 main.c 变体。音乐 main.c 依赖 `music.dart` 的
   `MusicTimeline.segments`、`buildStaffSong`、`staff_*.dart` 的
   `emitStaffFirmwareTables`（按 `ARCHITECTURE.md` 属 `core-music` 职责）。
   若 Kotlin `core-codegen` 不实现音乐分支，这 1 个用例应由 `core-music`
   测试消费同一份 `codegen.json`（当前没有为 core-music 单独复制；需要时可在
   任务板提出补一份 `core-music` 音乐代码 golden）。
2. **codegen 行号映射**：17 个用例的 `lineMap` 全为空——9 fixture/4 模板都
   没有使用表达式变量，Dart 的 `expressionLineFields` 只在源码含
   `/*@expr:…*/` 标记时才有值。**`lineMap` 的 Kotlin 实现目前没有 golden
   覆盖**；如需覆盖，需在 `export_codegen.dart` 增加一个带表达式动作的
   engineer 合成配置用例（会改变“17 个用例”的约定，建议另行确认）。
3. **模型异常路径**：`projects.json` 只含合法版本 17–23 的读入；缺失字段、
   非法 JSON、格式 16/24 的报错文案只在 `cli.json` 的 stderr 出现（未单独
   作为 model 用例）。
4. **校验器穷举**：24 个场景是“模板/default/定向破坏”，不保证覆盖每条规则的
   全部边界值组合。
5. **表达式**：65 条固定用例未穷举所有运算符组合；`engineerPreview` 只覆盖
   模板的 2 个模式。
6. **MIDI/五线谱**：`midi.json` 只覆盖 MIDI 编解码；五线谱记谱/布局/字形/
   OLED 固件 C（`staff_notation.dart`、`staff_layout.dart`、`staff_glyphs.dart`、
   `staff_firmware_c.dart`）没有独立 golden（仅通过音乐 main.c 的模板用例间接
   覆盖）。
7. **CLI**：未覆盖 `codegen --out <文件>` 的落盘行为、`describe`/`--help`、
   大部分 IO 错误分支（工程不存在/非法 JSON 等）；`propose` 仅 7 个场景。
8. **m2**：HEX/MAP 为固定向量集；HID 只覆盖 3 个帧/报告样本、3 个写块样本；
   烧录状态机使用假设备，无真实硬件。
9. **默认文档**：`created_at`/`updated_at`/`modes[].id` 被归一化；测试不能
   断言这些字段的真实生成值（见第 4 节）。
