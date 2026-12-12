# pieblock-cli（Kotlin 迁移实现）

`pieblock-compose/cli` 把 Dart 基准 `packages/pieblock_core/bin/pieblock.dart` 的
命令行契约完整移植到 Kotlin/JVM：同一套命令、同一套 stdout/stderr 语义、同一套
退出码，输出与 Dart CLI **逐字节一致**（以 Dart CLI 为唯一 oracle）。

- 入口：`asia.pieblock.cli.MainKt`（`application` 插件配置，Gradle `:cli:run` /
  `:cli:installDist` 直接可用）；
- 依赖：`core-model` / `core-codegen` / `core-validation` / `core-proposal`；
- CLI 自身不编译、不烧录、不改工程文件：`propose` 只写 `<工程>.proposed`。

## 一、命令契约

| 命令 | stdout | 退出码 |
| --- | --- | --- |
| `validate <工程.pieproj>` | 单行 JSON `{ok, valid, project:{kind,format,sourceFormat}, counts:{errors,warnings}, issues:[...]}` | 0 无 error / 2 有 error / 3 IO 或格式错误 |
| `codegen <工程.pieproj> [--out <main.c>]` | 纯 C 源码（未给 `--out` 时）；给 `--out` 时源码写文件、stdout 为空 | 0 成功 / 2 校验失败 / 3 写出失败 / 4 生成失败 |
| `propose <工程.pieproj> --config <候选.pieproj> [--force]` | 单行 JSON `{ok, proposal, changed, paths, baseSha256, createdAt}` | 0 / 1 / 2 / 3 / 6（已有提案且未加 `--force`） |
| `describe` | 单行 JSON（命令契约：版本/格式/退出码/命令表） | 0 |
| `--help` / `-h` / `help` | 帮助文案 | 0 |
| 无参数 | 帮助文案 | 1 |
| 未知命令 | （stdout 为空）stderr `未知命令：…` | 1 |

通用约定（与 Dart 一致）：

- stdout 只放机器可读数据，stderr 只放人类可读的进度/错误；
- 退出码全集：0 成功 / 1 参数错误 / 2 校验失败 / 3 IO 或格式错误 / 4 生成失败 /
  5 内部错误（兜底，`PIEBLOCK_DEBUG=1` 可看调用栈）/ 6 已有待处理提案；
- `codegen` 的 stderr 行数按 Dart `code.split('\n').length` 口径（源码以换行结尾时
  = 换行数 + 1）；
- 非法 JSON 的 stderr 类别文案按 Dart `jsonDecode` 的 `FormatException.message`
  翻译（`Unexpected character` / `Unexpected end of input` / `Unterminated string` …）。

## 二、构建与运行

在 Gradle 工程根 `pieblock-compose/` 目录下执行：

```bash
# 单元测试：golden 回放 + 契约用例
./gradlew --no-daemon :cli:test

# 安装产物（脚本里可直接调用），产物路径相对仓库根：
./gradlew --no-daemon :cli:installDist
pieblock-compose/cli/build/install/cli/bin/cli --help
pieblock-compose/cli/build/install/cli/bin/cli validate <工程.pieproj>
pieblock-compose/cli/build/install/cli/bin/cli codegen <工程.pieproj> --out main.c
```

`bin/cli` 是 Gradle `installDist` 生成的启动脚本（JVM 17+），可在任意工作目录
执行；相对路径按**进程工作目录**解析（与 Dart `File(path)` 一致）。

## 三、测试覆盖

测试资源位于 `src/test/resources/golden/`（由 task-1 的 Dart exporter 生成，
本模块只读消费）：

### `CliGoldenReplayTest`

- `golden/cli.json`：19 份工程 × `validate`/`codegen` = **38 条**。把
  `projects[].content` 原样写进临时目录的 `projects[].path`，以该目录为工作目录
  重放 `cases[].args`，逐字节断言 stdout / stderr / 退出码。覆盖格式 17–22 迁移、
  4 类模板、4 类默认文档（校验失败退出码 2）、版本过旧/过新（退出码 3）。
- `golden/cli_propose.json`：**7 条** propose 用例（成功 / `--force` / 已有提案
  冲突退出码 6 / 新增校验错误退出码 2 / 类型不一致 / 无差异 / 候选缺失）。除
  stdout/stderr/退出码外，还逐字节比对写入的 `<工程>.proposed` 文件；
  `createdAt` 两侧都按 exporter 规则归一化为 `<iso>` 后比较（并额外校验原始
  输出是 Dart `toIso8601String()` 形态）。

### `CliContractTest`

- `describe` / `--help` / `-h` / `help` / 无参数：与**运行时 Dart CLI 抓取文本**
  （内嵌在 `DartCliExpectations.kt`）逐字节一致；`describe` 另做结构化断言
  （version / release / formatVersion / 命令数量）。
- 参数错误、未知命令、工程文件缺失（含目录路径/空路径）、内容不是 JSON 对象、
  非法 JSON 的消息类别（期望值来自 Dart CLI 现场差分）。
- `codegen --out`：以 `cli.json` 的 codegen stdout 作为文件内容 oracle，断言
  stdout 为空、文件逐字节一致、摘要行数正确、自动创建多级父目录；
- `validate` 忽略 `--out`（Dart 行为：参数被解析但不写文件）。
- `RuntimePaths`：仓库根探测与 `PIEBLOCK_REPO_ROOT` / 构造参数注入。

### 与验收脚本的关系

`pieblock-compose/tools/acceptance/run.sh` 会优先使用
`pieblock-compose/cli/build/install/cli/bin/cli` 做**与实时 Dart CLI 的 codegen
逐字节对拍**（fixtures 9 + templates 4 + golden 17 = 30 例）。本实现已跑通
30/30；该脚本是迁移验收的独立入口，不依赖本模块测试。

## 四、资源/资产路径

当前所有命令的机器可读输出都来自 core 模块，不读取 `assets/`；`RuntimePaths`
仍集中实现了「仓库根 → assets → assets/templates」的探测，便于后续命令与
桌面端/工具链复用：

1. 环境变量 `PIEBLOCK_REPO_ROOT` 显式注入（优先）；
2. 从工作目录向上最多 6 层，按「同时含 `pubspec.yaml` 与
   `packages/pieblock_core/pubspec.yaml`」判定仓库根；
3. 也可以通过 `runCli(..., runtimePaths = RuntimePaths(...))` 直接注入。

## 五、已知差异与未覆盖项（如实记录）

1. **数字前导零**：core-model 的 JSON 解析器接受 `01` 这类 Dart `jsonDecode`
   拒绝的非法数字；正常 `.pieproj` 不会出现，golden 不覆盖。
2. **字段结构错误的宽容度**：Dart CLI 对「字段类型不对」（如 `config` 为数组）
   报 `工程内容无法解析`（退出码 3）；core-model 的设计是宽松解析（缺失/异常类型
   回退缺省），个别此类输入可能走到「校验失败」（退出码 2）。合法工程与版本门禁
   行为不受影响（golden 38 条覆盖后者）。
3. **IO 错误文案**：Dart 的 `PathNotFoundException` / OS Error 文本是 Dart VM 与
   平台相关的，JVM 侧对应 `java.nio.file.*` 异常文本，无法逐字节一致；退出码
   （3）与「写出失败/读取失败」前缀一致。
4. **退出码 4 / 5**：`codegen` 先跑完整校验，正常输入下生成器异常（4）与未预期
   异常（5）属于防御分支，golden 无法构造稳定用例，仅实现兜底行为。
5. `describe` 的 `release` 常量固定自 Dart `release.dart`（当前 `1.10.0`）；
   Dart 发布号变化时需同步本模块常量，`CliContractTest` 会用内嵌抓取文本发现漂移。

## 六、文件结构

```text
cli/
├── build.gradle.kts                  # application 主类 + core 依赖（迁移期未改动）
├── src/main/kotlin/asia/pieblock/cli/
│   ├── Main.kt                       # main / runCli（可注入输出流、环境、工作目录）
│   ├── Cli.kt                        # 命令分发、参数解析、validate/codegen/propose
│   ├── Describe.kt                   # describe 契约 JSON
│   ├── Usage.kt                      # 帮助文案（与 Dart _usage 逐字节一致）
│   ├── CompactJson.kt                # Dart jsonEncode 紧凑写出器
│   ├── JsonErrors.kt                 # Dart jsonDecode 错误文案翻译
│   └── RuntimePaths.kt               # 资产/模板路径探测与注入
├── src/test/kotlin/asia/pieblock/cli/
│   ├── CliGoldenReplayTest.kt        # cli.json 38 条 + cli_propose.json 7 条回放
│   ├── CliContractTest.kt            # describe/help/参数错误/--out/路径注入
│   ├── CliTestSupport.kt             # 进程内调用、逐字节断言、golden 读取
│   └── DartCliExpectations.kt        # 运行时 Dart CLI 抓取文本（测试 oracle）
└── src/test/resources/golden/        # task-1 生成的 Dart golden（只读）
```
