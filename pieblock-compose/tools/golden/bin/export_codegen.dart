// core-codegen golden：17 个用例（9 fixture + 4 模板 + 4 默认文档）的
// {name, kind, sourceFormatVersion, documentJson, expectedMainC, lineMap}；
// 配置未通过校验的默认文档记录 Dart 抛出的错误文案（expectedError）。
//
// 运行：cd pieblock-compose/tools/golden && dart run bin/export_codegen.dart
//
// Kotlin core-codegen 侧的用法：
//   val document = ProjectDocument.fromJson(case.documentJson)
//   val program = CodeGenerator.generateProgram(document.config)
//   assertEquals(case.expectedMainC, program.source)        // UTF-8 逐字节
//   assertEquals(case.lineMap, program.lineMap)             // 行号 -> 字段路径
//
// 成功用例的 expectedMainC 与本机 Dart CLI
// `dart run packages/pieblock_core/bin/pieblock.dart codegen <工程>` 的 stdout
// 逐字节一致（生成时自动断言，见 [_verifyAgainstCli]）。
import 'dart:convert';
import 'dart:io';

import 'package:pieblock_core/pieblock_core.dart';

import 'golden_common.dart';

const String outputPath =
    'pieblock-compose/core-codegen/src/test/resources/golden/codegen.json';

Map<String, String> generate(Directory repoRoot) {
  final samples = [...projectSamples(repoRoot), ...defaultSamples()];
  final cases = <Object?>[];
  for (final sample in samples) {
    final document = sample.document;
    final errors = ProjectValidator.validate(document.config)
        .where((issue) => issue.severity == IssueSeverity.error)
        .toList();
    final payload = <String, Object?>{
      'name': sample.name,
      'kind': document.kind.name,
      if (sample.relativePath != null) 'source': sample.relativePath,
      'sourceFormatVersion': document.sourceFormatVersion,
      // 当前格式 23 的文档 JSON（2 空格缩进、无末尾换行）。
      'documentJson': prettyDocument(document),
    };
    if (errors.isNotEmpty) {
      // 与 Dart CodeGenerator.generate 抛出的 StateError 文案完全一致。
      payload['expectedError'] = '配置尚未完成，不能生成代码：${errors.first.message}';
    } else {
      final program = CodeGenerator.generateProgram(document.config);
      payload['expectedMainC'] = program.source;
      payload['lineMap'] = {
        for (final entry in program.expressionLineFields.entries)
          entry.key.toString(): entry.value,
      };
    }
    cases.add(payload);
  }

  return {
    outputPath: encodeGolden({
      'description': 'Flutter/Dart C 代码生成行为基准：main.c 全文与表达式行号映射。',
      'formatVersion': 23,
      'source': 'pieblock-compose/tools/golden/bin/export_codegen.dart',
      'cases': cases,
    }),
  };
}

/// 断言文件型用例的 expectedMainC 与 Dart CLI 的 stdout 逐字节一致。
///
/// 这是“Dart 实现 = 唯一行为基准”的锚点：只要本机 Dart 实现改变，
/// `dart run bin/refresh_all.dart --check` 会在这里失败，提醒刷新 golden。
void verifyAgainstCli(Directory repoRoot, Map<String, String> golden) {
  final cases = (jsonDecodeMap(golden[outputPath]!)['cases'] as List)
      .cast<Map<String, Object?>>();
  for (final item in cases) {
    final relative = item['source'] as String?;
    if (relative == null) continue;
    final result = Process.runSync(
      Platform.resolvedExecutable,
      ['run', 'packages/pieblock_core/bin/pieblock.dart', 'codegen', relative],
      workingDirectory: repoRoot.path,
      stdoutEncoding: utf8,
      stderrEncoding: utf8,
    );
    if (result.exitCode != 0) {
      throw StateError(
        '${item['name']}: Dart CLI codegen 退出码 ${result.exitCode}\n'
        '${result.stderr}',
      );
    }
    final expected = item['expectedMainC'] as String?;
    if (expected == null || result.stdout != expected) {
      throw StateError(
        '${item['name']}: golden 的 expectedMainC 与 Dart CLI 输出不一致，'
        '请运行 dart run bin/refresh_all.dart 刷新。',
      );
    }
    stdout.writeln('codegen CLI 对拍通过：${item['name']}');
  }
}

void main() {
  final repoRoot = resolveRepoRoot();
  writeGoldens(repoRoot, generate(repoRoot));
}
