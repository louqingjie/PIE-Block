// core-model golden：9 份旧格式 fixture + 4 份模板 + 四类默认文档的
// {name, kind, sourceFormatVersion, sourceJson, migratedFormat23Json}。
//
// 运行：cd pieblock-compose/tools/golden && dart run bin/export_projects.dart
//       （或 dart run bin/refresh_all.dart 一次刷新全部模块）
//
// Kotlin core-model 侧的用法：
//   val document = ProjectDocument.fromJson(case.sourceJson)
//   assertEquals(case.sourceFormatVersion, document.sourceFormatVersion)
//   assertEquals(case.migratedFormat23Json, document.toJson())  // 2 空格缩进、
//   UTF-8、无末尾换行（与 ProjectRepository.save 去掉尾部换行后的文本一致）。
import 'dart:io';

import 'golden_common.dart';

const String outputPath =
    'pieblock-compose/core-model/src/test/resources/golden/projects.json';

Map<String, String> generate(Directory repoRoot) {
  final samples = [...projectSamples(repoRoot), ...defaultSamples()];
  final cases = <Object?>[
    for (final sample in samples)
      {
        'name': sample.name,
        'kind': sample.document.kind.name,
        if (sample.relativePath != null) 'source': sample.relativePath,
        'sourceFormatVersion': sample.document.sourceFormatVersion,
        // 源 JSON：fixture/模板是文件原文（保留旧格式字段与格式），
        // 默认文档是 ProjectDocument.create 后钉住时间戳的规范保存文本。
        'sourceJson': sample.rawText,
        // Dart 读入（自动迁移旧格式）后写出的当前格式 23 JSON。
        'migratedFormat23Json': prettyDocument(sample.document),
      },
  ];

  return {
    outputPath: encodeGolden({
      'description': 'Flutter/Dart 工程模型行为基准：读取、17→23 迁移、写出。',
      'formatVersion': 23,
      'oldestSupportedFormatVersion': 17,
      'source': 'pieblock-compose/tools/golden/bin/export_projects.dart',
      'cases': cases,
    }),
  };
}

void main() {
  final repoRoot = resolveRepoRoot();
  writeGoldens(repoRoot, generate(repoRoot));
}
