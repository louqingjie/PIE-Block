# 迁移验收工具：Kotlin CLI ↔ Dart CLI codegen 逐字节对拍

> 位置：`pieblock-compose/tools/acceptance/`
> 入口：`run.sh`（bash 薄入口）+ `acceptance.py`（Python 标准库实现）
> 依赖：bash / python3（仅标准库）/ dart，**零第三方依赖**

## 一、这个工具解决什么

按 [`pieblock-compose/ARCHITECTURE.md`](../../ARCHITECTURE.md) 的迁移约定：

- **Dart 实现是唯一行为基准（oracle）**，迁移期间不可修改；
- Kotlin 侧 `CodeGenerator.generate(document)` 生成的 `main.c` 必须与
  `dart run packages/pieblock_core/bin/pieblock.dart codegen <工程>` 的 stdout
  **逐字节一致**；
- 验收由**全新子智能体**独立执行，不能依赖实现方的自测。

因此本工具不读 Kotlin 源码、不 import 任何实现模块、不改工程 / golden /
Gradle 文件，只用**命令行契约**对拍，输出人类摘要 + 机器可读 JSON 报告。

## 二、快速开始

```bash
cd <仓库根>

# 1) 先构建 Kotlin CLI（installDist 产物，推荐；不要用 gradle run 直接对拍）
cd pieblock-compose && ./gradlew :cli:installDist && cd ..

# 2) 跑全量对拍（人类摘要 + 退出码）
pieblock-compose/tools/acceptance/run.sh

# 3) 需要机器报告时
pieblock-compose/tools/acceptance/run.sh --json /tmp/codegen-parity.json
```

未构建 Kotlin CLI 时脚本**不会 crash**，而是清晰报告 `KOTLIN_CLI_NOT_READY`
并以退出码 **3** 结束（同时仍会跑通 Dart 期望侧，输出 30/30 覆盖情况）。

## 三、Kotlin CLI 的指定方式（优先级从高到低）

| 顺序 | 来源 | 说明 |
|---|---|---|
| 1 | `--kotlin-cmd CMD` 或 `PIEBLOCK_KOTLIN_CLI` | shell 命令片段，脚本会在其后追加 `codegen <工程绝对路径>`（如 `java -cp ... MainKt`、包装脚本）。 |
| 2 | `pieblock-compose/cli/build/install/cli/bin/cli` | Gradle `:cli:installDist` 产物，存在且可执行时自动使用（推荐路径）。 |
| 3 | `--allow-gradle-run` / `PIEBLOCK_ALLOW_GRADLE_RUN=1` | 回退到 `cd pieblock-compose && ./gradlew --no-daemon -q :cli:run --args="codegen <文件>"`。**仅作最后手段**：慢、可能把构建输出混入 stdout、与其它 Gradle 构建并发时更慢。 |
| 4 | 都不可用 | 报告 `KOTLIN_CLI_NOT_READY`，退出码 3。 |

**Kotlin CLI 必须满足与 Dart CLI 相同的契约**（否则对拍必然失败，请先用包装脚本适配）：

1. 入参：`codegen <工程.pieproj 绝对路径>`；
2. stdout **只输出** `main.c` 源码（UTF-8，逐字节比较，不要 `println` 多加换行）；
3. stderr 输出人类可读摘要（脚本只记录首行，不比较文案）；
4. 退出码语义与 Dart CLI 一致：`0` 成功、`2` 校验失败（stdout 为空）、
   `3` IO/格式错误、`4` 生成失败；
5. 可选 `validate <工程>`：stdout 输出 JSON（仅在 `--validate` 时对拍，非致命）。

若实现方的 CLI 支持文件输入但参数不同，用包装脚本适配即可，例如：

```bash
cat > /tmp/kotlin-cli-wrapper.sh <<'EOF'
#!/usr/bin/env bash
exec java -cp "/path/to/cli-libs/*" asia.pieblock.cli.MainKt "$@"
EOF
PIEBLOCK_KOTLIN_CLI='bash /tmp/kotlin-cli-wrapper.sh' \
    pieblock-compose/tools/acceptance/run.sh
```

## 四、用例覆盖（共 30 个）

| 组 `case` | 数量 | 来源 | 说明 |
|---|---|---|---|
| `fixtures` | 9 | `packages/pieblock_core/test/fixtures/*.pieproj` | 格式 17–22 的旧存档，同时验证迁移到 23 后的生成行为 |
| `templates` | 4 | `assets/templates/*.pieproj` | 格式 23 四类工程模板（infantry / engineer / debug / music） |
| `golden` | 17 | `tui/parity/golden/codegen/codegen.json` | 13 个有 `source` + 4 个 default 文档（预期校验失败）。把 `document` 写入临时 `.pieproj` 后走同一 CLI 路径 |

- `golden` 用例的 `source` / `error` **不参与通过判定**，只作为「golden 是否过期」的附加基准；
  判定一律以**当前 Dart CLI 输出**为准（见「七、已知限制」中 golden 漂移一节）。
- 用例数变化时（新增 fixture/template/golden 用例），脚本会在 JSON/人类摘要里提示
  「用例数与预期不同」，请同步更新本 README 的覆盖数字与 `EXPECTED_COUNTS` 常量。

## 五、选项与环境变量

```text
--json PATH              写机器可读 JSON 报告（目录不存在会自动创建）
--only GROUP             只跑 fixtures/templates/golden（可重复或逗号分隔）
--filter TEXT            只跑名称包含 TEXT 的用例（不区分大小写）
--kotlin-cmd CMD         指定 Kotlin CLI 命令（等价 PIEBLOCK_KOTLIN_CLI）
--allow-gradle-run       允许回退 ./gradlew :cli:run（默认关闭）
--validate               额外对拍 validate JSON（Dart vs Kotlin，非致命）
--timeout SECONDS        Dart/Kotlin 单次调用超时（默认 120）
--gradle-timeout SEC     Gradle :cli:run 单次超时（默认 900）
--content-limit BYTES    JSON 报告中 expected/actual 文本上限（默认 65536；
                         只影响报告展示，逐字节比较始终针对全文）
--keep-temp              保留临时目录并打印路径（默认自动清理）
-v, --verbose            逐用例打印调用 rc/字节数/耗时
-h, --help               帮助
```

| 环境变量 | 默认 | 用途 |
|---|---|---|
| `PIEBLOCK_KOTLIN_CLI` | 空 | Kotlin CLI 命令片段（优先级最高，见第三节） |
| `PIEBLOCK_ALLOW_GRADLE_RUN` | 空 | 设为 `1` 等价 `--allow-gradle-run` |
| `PIEBLOCK_DART` | `dart` | Dart 可执行文件/命令（允许带参数，shell 风格拆分） |
| `PIEBLOCK_REPO_ROOT` | 自动推断 | 指定仓库根（脚本在 `pieblock-compose/tools/acceptance/` 下时无需设置） |
| `PIEBLOCK_ACCEPTANCE_REPO_ROOT` | 自动推断 | 同上，优先级更高（便于在副本/临时目录中自测） |
| `PIEBLOCK_PYTHON` | `python3` | Python 解释器 |
| `PIEBLOCK_ACCEPTANCE_TIMEOUT` | `120` | 单次调用超时（秒） |
| `PIEBLOCK_ACCEPTANCE_GRADLE_TIMEOUT` | `900` | Gradle 回退单次超时（秒） |
| `PIEBLOCK_ACCEPTANCE_CONTENT_LIMIT` | `65536` | 报告文本上限（字节） |

## 六、输出与退出码

### 6.1 人类摘要（stdout，示例见下）

```text
PIE-Block codegen 对拍验收（Dart CLI 期望侧 vs Kotlin CLI 实际侧）
  仓库：/home/lou/program/PIE-Block
  Dart：Dart SDK version 3.13.7 ...
[用例覆盖]  fixtures: 9 / templates: 4 / golden: 17
[期望侧异常]（仅当 Dart oracle 异常时出现）
[实际侧 Kotlin CLI]  状态：就绪（install-dist）/ KOTLIN_CLI_NOT_READY + 原因与启用方式
[结果]  总计 30：通过 x / 失败 y / 跳过 z；失败用例给出首个差异 byte/行/列/长度
[golden 附加基准]  golden 与当前 Dart CLI 的一致性/漂移提示
[validate 对拍]（--validate 时）
[报告] 已写入 JSON：...
退出码 N：...
```

### 6.2 退出码约定

| 退出码 | 含义 |
|---|---|
| `0` | 全部用例 stdout 逐字节一致且退出码一致 |
| `1` | 存在差异（stdout 不一致或退出码不一致） |
| `2` | 环境/依赖缺失：找不到 dart、仓库根不对、用例缺失、Dart 期望侧异常、`--json` 写入失败 |
| `3` | Kotlin CLI 未就绪（`KOTLIN_CLI_NOT_READY`）：无可用命令、installDist 不存在、命令无法执行，或检测到迁移占位 scaffold 入口 |

### 6.3 JSON 报告字段（`--json PATH`）

顶层：

| 字段 | 说明 |
|---|---|
| `schema` / `schemaVersion` | 固定 `pieblock-acceptance/codegen-parity` / `1` |
| `generatedAt` / `repoRoot` / `options` / `tooling` | 时间、仓库根、运行参数、Dart/Python 版本 |
| `kotlinCli` | `state`（`ready`/`not-ready`/`scaffold`）、`mode`（`env`/`install-dist`/`gradle-run`/`null`）、`command`、`reason`、`installDistPath`、`installDistExists`、`sourcesChecked` |
| `environment` | `ok`、`oracleFailures`（Dart 期望侧异常列表）、`notes` |
| `goldenSourceCheck` | `checked`/`consistent`/`drifted`/`errorCases`/`errorBehaviorOk` + 漂移明细（含首个差异） |
| `cases` | 每个用例一条记录（见下） |
| `summary` | `total`/`passed`/`failed`/`skipped`、`groups`（每个组的 total/passed/failed/skipped）、`dartExpected`、`validate` |
| `exitCode` / `exitCodeReason` / `notes` | 最终退出码与说明 |

`cases[]` 每个用例记录（字段名稳定，供后续自动化消费）：

| 字段 | 说明 |
|---|---|
| `case` | 组：`fixtures` / `templates` / `golden` |
| `name` | 用例名（文件名或 golden case 名） |
| `projectPath` | 真实文件相对路径，或 `tui/parity/golden/codegen/codegen.json#<name>` |
| `expected` | Dart CLI stdout 全文（超过 `--content-limit` 时按字节截断，见 `expectedTruncated`） |
| `actual` | Kotlin CLI stdout 全文（未运行时为 `null`） |
| `expectedExitCode` / `exitCode` | Dart / Kotlin 退出码 |
| `exitCodeMatch` / `stdoutMatch` | 两类比较结果（未运行时为 `null`） |
| `pass` | `true` 通过 / `false` 失败 / `null` 跳过（Kotlin 未就绪或被提前中止） |
| `skipped` / `skipReason` | 是否跳过及原因（未就绪时为 `KOTLIN_CLI_NOT_READY：...`） |
| `diffFirst` | stdout 不一致时的首个差异：`index`（0 起字节偏移）、`line`/`column`（1 起）、`expectedByte`/`actualByte`（`null`=EOF）、`expectedLength`/`actualLength`/`lengthDelta`、`expectedLinePreview`/`actualLinePreview` |
| `timedOut` / `notes` | 超时标记与诊断备注 |
| `expectedMeta` / `actualMeta` | `stdoutSha256`/`stdoutBytes`/`stdoutLines`/`stderrSummary`/`stderrBytes`/`exitCode`/`timedOut`/`spawnError`/`durationSeconds` |

`--validate` 时 `summary.validate` 额外包含：`enabled`、`checked`、`passed`、
`failed`（JSON 不一致数）、`errors`（调用/解析异常数）、`entries`（逐用例
`dartExitCode`/`kotlinExitCode`/`exitCodeMatch`/`jsonEqual`/`diffPaths`/`pass`/`note`）。

> JSON 报告默认包含每个用例的完整 stdout 文本（30 例约 400 KB），便于离线核对；
> 只需要结论时可用 `--content-limit` 调小展示文本（比较不受影响）。

## 七、已知限制与注意事项

1. **golden 已漂移（重要）**：截至 2026-12-12，`tui/parity/golden/codegen/codegen.json`
   的 13 个有 `source` 的用例中，**只有 3 个与当前 Dart CLI 输出一致**，10 个不一致
   （差异从第 5 行的 `PIEBLOCK_RADIO_API` 断链保护块开始，golden 是旧版本快照）。
   按 ARCHITECTURE「Dart 实现是唯一行为基准」，本工具**以 Dart CLI 为准**，
   golden 漂移只作为 warning 记录（退出码不受影响）。如果实现方拿旧 golden 当
   Kotlin 目标，会与 Dart CLI 对不上——请先由维护者在独立任务中重新生成 golden，
   不要在本工具内修改任何 golden。
2. **Gradle `:cli:run` 回退的 stdout 混杂**：Gradle 会把构建输出与程序 stdout 混在
   一起，且每次调用都有构建开销。脚本把每例输出原样与 Dart stdout 比较，若
   实现方用 Gradle 回退验收，可能出现「构建日志导致的差异」。正式验收请使用
   `installDist` 产物或 `PIEBLOCK_KOTLIN_CLI`；不要与其它 Gradle 构建并发跑回退模式。
3. **Kotlin CLI 的编码/换行**：逐字节比较要求 UTF-8 与平台无关的换行（Dart 侧输出
   为 `\n`）。JVM 在 Java 18 之后默认 UTF-8，但若实现方用 `println` 追加换行、或
   在 Windows 上显式用 GBK/CRLF 写 stdout，会被判为差异（这是预期行为，不是脚本 bug）。
4. **覆盖范围**：本工具只覆盖 9 fixtures + 4 templates + 17 golden 用例的
   **codegen stdout/退出码**（可选 validate JSON）。音乐工程只覆盖 `music_template`
   与 `music_default`（default 预期校验失败）；音乐编辑器进阶行为、GUI 交互、
   model migration 的对象语义、proposal、表达式行号映射等**不在本工具范围**，
   由对应模块的单元测试/golden 负责。
5. **Dart 期望侧必须可用**：若 Dart CLI 对有效工程返回非零或输出为空，脚本按
   「环境/依赖」退出码 2 处理并在报告中列出 `oracleFailures`——这表示机器上的
   oracle 本身不可信，而不是 Kotlin 差异。
6. **不写仓库文件**：脚本只在临时目录（`tempfile.mkdtemp`，等价 `mktemp` 语义）写 golden 用例的临时 `.pieproj`
   与命令输出，默认结束即删除（`--keep-temp` 仅用于排查）。不会修改
   `packages/`、`assets/`、`tui/`、`pieblock-compose/` 内任何源码或 golden，
   也不会 `git add/commit`。
7. **超时**：单次调用超时会被杀进程组并按失败/跳过记录，不会让脚本挂死；
   Gradle 回退单独使用更长的 `--gradle-timeout`。
8. **用例数变化**：新增/删除 fixture、template 或 golden 用例后，请同步更新
   `acceptance.py` 顶部 `EXPECTED_COUNTS` 与本 README 的覆盖数字，否则摘要会出现
   「用例数与预期不同」提示（不致命）。

## 八、当前机器实测状态（2026-12-12，供后续验收参考）

| 项目 | 结果 |
|---|---|
| Dart 期望侧 | Dart SDK 3.13.7；30/30 用例可生成（4 个 golden default 预期校验失败，退出码 2） |
| Kotlin CLI | **未就绪**：`pieblock-compose/cli/build/install/cli/bin/cli` 不存在，`cli/src/.../Main.kt` 仍是 scaffold 占位入口；`./run.sh` 退出码 3 |
| 全量对拍 | 待 Kotlin CLI 构建后执行（`cd pieblock-compose && ./gradlew :cli:installDist`） |
| golden 附加基准 | 13 个有 source 用例中 3 个一致、10 个漂移；4 个预期失败用例的 Dart 行为符合预期 |

自测已覆盖的场景（不依赖真实 Kotlin CLI）：

- 无 Kotlin CLI / installDist 缺失 / 命令不存在 → 均报 `KOTLIN_CLI_NOT_READY`、退出码 3，不 crash；
- 用 Dart CLI 冒充 Kotlin CLI → 30/30 通过、退出码 0（比较逻辑正确）；
- 只改一个字节的冒充 CLI → 精确报出首个差异 byte/行/列（`diffFirst`）；
- 输出完全错误的冒充 CLI → 30/30 失败、退出码 1；
- 占位 scaffold 输出 → 识别为 scaffold、退出码 3；
- 永不返回的冒充 CLI + `--timeout 1` → 超时杀进程、记录失败、脚本继续/不挂；
- install-dist 与 `--allow-gradle-run` 分支（假仓库布局）→ 均能自动识别并跑通；
- `--validate` 全通过；validate JSON 不一致 → 只进报告、不影响退出码；
- 环境错误（仓库根不对 / dart 缺失）→ 退出码 2；`--json` 写不进去 → 退出码 2；
- 临时目录自动清理、重复运行结果一致（幂等）。

## 九、给后续验收子智能体的操作清单

```bash
# 0. 确认没有未提交的实现方改动（本工具不改任何仓库文件）
cd <仓库根>

# 1. 构建 CLI 与 app（按 ARCHITECTURE 验收第 1 步）
cd pieblock-compose && ./gradlew :cli:installDist && cd ..

# 2. 全量对拍 + 机器报告
pieblock-compose/tools/acceptance/run.sh --json /tmp/codegen-parity.json

# 3. 判读
#    退出码 0  => codegen 逐字节一致；查看 JSON summary 与 golden 漂移 warning
#    退出码 1  => 看 cases[pass=false] 的 diffFirst（byte/行/列/期望 vs 实际）；
#                 可用 --filter <用例名> -v 单独复现
#    退出码 2  => 环境问题（Dart/仓库/报告路径），先修环境
#    退出码 3  => Kotlin CLI 未就绪，按摘要提示构建或指定 PIEBLOCK_KOTLIN_CLI

# 4. 可选：validate 对拍（非致命）
pieblock-compose/tools/acceptance/run.sh --validate --json /tmp/codegen-validate.json

# 5. 可选：单例定位
pieblock-compose/tools/acceptance/run.sh \
    --only fixtures --filter format17_engineer -v --keep-temp
```

> 本工具的目标是「独立、可重复、零第三方依赖」：只需要 bash、python3 标准库和
> Dart；验收结论以退出码 + JSON 报告为准，不依赖任何实现方自测脚本。
