# Kotlin 迁移 golden 生成工具（开发期）

把仓库里的 Flutter/Dart 实现当作行为基准，导出成 `pieblock-compose/**/src/test/
resources/golden/**` 下的 JSON 快照，供 Kotlin 实现逐字节对拍。

- Kotlin 测试只读 JSON，**不需要安装 Dart/Flutter**；
- 生成工具只在开发期手动运行，不参与 Gradle 构建与发布产物；
- 不修改 `packages/**`、`lib/**`、`tui/parity/**`；`dart pub get` 只写本目录
  `.dart_tool/`（已由仓库 `.gitignore` 忽略）。

完整清单、每份 golden 的 schema、与上游快照的差异、已知覆盖缺口见
[`MANIFEST.md`](MANIFEST.md)。

## 快速开始

```bash
cd pieblock-compose/tools/golden
dart pub get --offline
dart run bin/refresh_all.dart          # 生成全部 golden 并写盘
dart run bin/refresh_all.dart --check  # 只校验仓库内 golden 是否仍与 Dart 实现一致
```

要求 Dart SDK 3.13.x（本仓库当前 3.13.7）；依赖只有三个 path 包
（`packages/pieblock_core`、`pieblock_hid`、`pieblock_toolchain`），离线可完成。

`refresh_all.dart` 会打印每份文件的用例数与字节数，并自动做这些断言：

1. 全部 golden 是合法 JSON；
2. `projects.json` 的 `fromJson(sourceJson).toJson()` 逐字等于
   `migratedFormat23Json`；`codegen.json` 的 `documentJson` 可原样往返；
3. `codegen.json` 的 13 个文件型用例 `expectedMainC` 与 Dart CLI `codegen`
   的 stdout 逐字节一致；
4. `cli.json` 的 codegen stdout 与 `codegen.json` 的 `expectedMainC` 一致。

## 目录结构

```
pieblock-compose/tools/golden/
├── README.md                    # 本文件
├── MANIFEST.md                  # golden 清单 / schema / 覆盖缺口 / 上游差异
├── pubspec.yaml / pubspec.lock
├── bin/
│   ├── golden_common.dart       # 仓库根定位、确定性时间戳/id、工程样本、写盘/校验
│   ├── export_projects.dart     # -> core-model/.../projects.json
│   ├── export_codegen.dart      # -> core-codegen/.../codegen.json
│   ├── export_validation.dart   # -> core-validation/.../validation.json
│   ├── export_expression.dart   # -> core-expression/.../expression.json
│   ├── export_midi.dart         # -> core-music/.../midi.json
│   ├── export_proposal.dart     # -> core-proposal/.../proposal.json
│   ├── export_m2.dart           # -> hid/.../m2.json + toolchain/.../m2.json
│   ├── export_cli.dart          # -> cli/.../cli.json（validate/codegen 自包含快照）
│   ├── export_cli_propose.dart  # -> cli/.../cli_propose.json（propose 自包含快照）
│   └── refresh_all.dart         # 一键刷新 + 自检；--check 只比对不写盘
└── .dart_tool/                  # pub get 生成，已 gitignore
```

## 规则

- **golden 是生成物，不要手工编辑。** 2 空格缩进 + 末尾换行、UTF-8、LF 是固定
  格式；`expectedMainC` 是 main.c 原样文本（字符串内 `\n` 转义，不经过换行转换）。
- 修改 Dart 实现（`packages/**`、`lib/**`）或新增工程样本后，必须重跑
  `dart run bin/refresh_all.dart` 并提交 golden 差异；否则 `--check` 会报不一致。
- 需要新增用例时优先改本目录的 `bin/export_*.dart`（从 Dart 实现真实导出），
  不要在 Kotlin 测试里手写期望值。
- 默认文档的时间戳/运行时 id 已归一化（`2026-01-01T00:00:00.000Z`、
  `fixed-id-N`），Kotlin 测试比较 `ProjectDocument.create` 时需忽略/固定这些字段。
- 生成脚本内部调用 Dart CLI 时使用绝对脚本路径 + 临时工作目录，不会写
  `packages/**/.dart_tool`，也不会在仓库里留下临时工程文件。
