// 一次刷新全部 Kotlin 迁移 golden。
//
//   cd pieblock-compose/tools/golden && dart pub get
//   dart run bin/refresh_all.dart          # 重新生成并写盘
//   dart run bin/refresh_all.dart --check  # 只校验仓库内 golden 是否与当前 Dart 实现一致
//
// 生成结果提交到 git；Kotlin 测试只读 golden，不需要安装 Dart。
import 'dart:io';

import 'package:pieblock_core/pieblock_core.dart';

import 'export_cli.dart' as cli;
import 'export_cli_propose.dart' as cli_propose;
import 'export_codegen.dart' as codegen;
import 'export_expression.dart' as expression;
import 'export_m2.dart' as m2;
import 'export_midi.dart' as midi;
import 'export_projects.dart' as projects;
import 'export_proposal.dart' as proposal;
import 'export_validation.dart' as validation;
import 'golden_common.dart';

Future<void> main(List<String> args) async {
  final checkOnly = args.contains('--check');
  final repoRoot = resolveRepoRoot();
  final scratch =
      Directory.systemTemp.createTempSync('pieblock-golden-all-');
  try {
    final golden = <String, String>{};

    void merge(Map<String, String> outputs) => golden.addAll(outputs);

    stdout.writeln('== 生成 core-model / core-codegen golden');
    merge(projects.generate(repoRoot));
    merge(codegen.generate(repoRoot));

    stdout.writeln('== 生成 core-validation / core-expression / core-music / '
        'core-proposal golden');
    merge(validation.generate(repoRoot));
    merge(expression.generate(repoRoot));
    merge(midi.generate(repoRoot));
    merge(proposal.generate(repoRoot));

    stdout.writeln('== 生成 hid / toolchain m2 golden');
    merge(await m2.generate(repoRoot, scratch));

    stdout.writeln('== 生成 cli golden');
    merge(await cli.generate(repoRoot, scratch));
    merge(await cli_propose.generate(repoRoot, scratch));

    stdout.writeln('== 校验 golden JSON 可解析');
    for (final entry in golden.entries) {
      jsonDecodeMap(entry.value);
    }
    stdout.writeln('全部 ${golden.length} 份 golden 均为合法 JSON');

    stdout.writeln('== 校验 golden 内部自洽（sourceJson/documentJson 可往返）');
    _verifyProjectsRoundTrip(golden);
    _verifyCodegenDocuments(golden);

    stdout.writeln('== 校验 main.c 与 Dart CLI 输出逐字节一致');
    codegen.verifyAgainstCli(repoRoot, golden);
    cli.verifyCodegenCrossCheck(repoRoot, golden, golden);

    stdout.writeln('== 用例数统计');
    _printCaseCounts(golden);

    if (checkOnly) {
      if (!checkGoldens(repoRoot, golden)) exitCode = 1;
    } else {
      writeGoldens(repoRoot, golden);
    }
  } finally {
    scratch.deleteSync(recursive: true);
  }
}

/// projects.json：fromJson(sourceJson).toJson() 必须逐字节等于 migratedFormat23Json。
void _verifyProjectsRoundTrip(Map<String, String> golden) {
  final data = jsonDecodeMap(golden[
          'pieblock-compose/core-model/src/test/resources/golden/projects.json']!);
  final cases = (data['cases'] as List).cast<Map<String, Object?>>();
  for (final item in cases) {
    final name = item['name']! as String;
    final document = ProjectDocument.fromJson(
      jsonDecodeMap(item['sourceJson']! as String),
    );
    if (document.kind.name != item['kind']) {
      throw StateError('$name: kind 不一致');
    }
    if (document.sourceFormatVersion != item['sourceFormatVersion']) {
      throw StateError('$name: sourceFormatVersion 不一致');
    }
    final migrated = prettyDocument(document);
    if (migrated != item['migratedFormat23Json']) {
      throw StateError('$name: fromJson(sourceJson).toJson() 与 golden 不一致');
    }
  }
  stdout.writeln('projects.json：${cases.length} 个用例往返一致');
}

/// codegen.json：documentJson 必须能读入并按同样缩进写回（Kotlin 侧逐字对拍口径）。
void _verifyCodegenDocuments(Map<String, String> golden) {
  final data = jsonDecodeMap(golden[
          'pieblock-compose/core-codegen/src/test/resources/golden/codegen.json']!);
  final cases = (data['cases'] as List).cast<Map<String, Object?>>();
  for (final item in cases) {
    final name = item['name']! as String;
    final document = ProjectDocument.fromJson(
      jsonDecodeMap(item['documentJson']! as String),
    );
    if (prettyDocument(document) != item['documentJson']) {
      throw StateError('$name: documentJson 与 Dart 写出不一致');
    }
  }
  stdout.writeln('codegen.json：${cases.length} 个文档可往返');
}

void _printCaseCounts(Map<String, String> golden) {
  for (final entry in golden.entries) {
    final data = jsonDecodeMap(entry.value);
    final counts = <String, int>{};
    for (final key in const [
      'cases',
      'hexParse',
      'hexValidate',
      'mapValidate',
      'packets',
      'blocks',
      'flasher',
      'writeCases',
      'parseCases',
      'runtime',
      'variableNames',
      'engineerPreview',
      'roundtrip',
      'projects',
    ]) {
      final value = data[key];
      if (value is List) counts[key] = value.length;
    }
    stdout.writeln('${entry.key}: ${counts.entries.join(', ')}');
  }
}
