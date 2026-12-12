// cli propose golden：Dart CLI `propose` 的退出码、stdout/stderr、`.proposed`
// 文件内容（createdAt 归一化为 `<iso>`）。
//
// 运行：cd pieblock-compose/tools/golden && dart run bin/export_cli_propose.dart
//
// 自包含设计同 cli.json：内嵌 base/candidate 工程文件的完整内容，Kotlin CLI
// 测试把内容原样写进临时目录后以该目录为工作目录重放，才能得到相同的
// baseSha256 与路径文案。
import 'dart:convert';
import 'dart:io';


import 'golden_common.dart';

const String outputPath =
    'pieblock-compose/cli/src/test/resources/golden/cli_propose.json';

const String cliScriptRelative = 'packages/pieblock_core/bin/pieblock.dart';

Future<Map<String, String>> generate(
  Directory repoRoot,
  Directory scratch,
) async {
  final infantryTemplate =
      readProjectFileText(repoRoot, 'assets/templates/infantry.pieproj');
  final engineerTemplate =
      readProjectFileText(repoRoot, 'assets/templates/engineer.pieproj');
  final baseJson = Map<String, Object?>.from(
    jsonDecode(infantryTemplate) as Map,
  );

  Map<String, Object?> mutate(void Function(Map<String, Object?> config) action) {
    final copy = Map<String, Object?>.from(
      jsonDecode(jsonEncode(baseJson)) as Map,
    );
    action(copy['config']! as Map<String, Object?>);
    return copy;
  }

  final channel = mutate((config) {
    (config['remote']! as Map<String, Object?>)['channel'] = 12;
  });
  final bad = mutate((config) {
    (config['remote']! as Map<String, Object?>)['channel'] = 999;
  });
  final same = Map<String, Object?>.from(
    jsonDecode(jsonEncode(baseJson)) as Map,
  );

  final projects = <Map<String, Object?>>[
    {
      'name': 'infantry_template',
      'kind': 'infantry',
      'path': 'projects/infantry_template.pieproj',
      'content': infantryTemplate,
    },
    {
      'name': 'engineer_template',
      'kind': 'engineer',
      'path': 'projects/engineer_template.pieproj',
      'content': engineerTemplate,
    },
    {
      'name': 'infantry_channel',
      'kind': 'infantry',
      'path': 'propose/infantry_channel.pieproj',
      'content': encodeGolden(channel),
    },
    {
      'name': 'infantry_bad',
      'kind': 'infantry',
      'path': 'propose/infantry_bad.pieproj',
      'content': encodeGolden(bad),
    },
    {
      'name': 'infantry_same',
      'kind': 'infantry',
      'path': 'propose/infantry_same.pieproj',
      'content': encodeGolden(same),
    },
  ];

  final workDir = Directory(
    '${scratch.path}${Platform.pathSeparator}propose-cli',
  )..createSync(recursive: true);
  for (final project in projects) {
    _writeScratch(
      workDir,
      project['path']! as String,
      project['content']! as String,
    );
  }

  final cliScript = File(
    '${repoRoot.path}${Platform.pathSeparator}'
    '${cliScriptRelative.replaceAll('/', Platform.pathSeparator)}',
  ).absolute.path;

  final basePath = 'projects/infantry_template.pieproj';
  final proposalFile = File(
    '${workDir.path}${Platform.pathSeparator}'
    '${'projects/infantry_template.pieproj.proposed'.replaceAll('/', Platform.pathSeparator)}',
  );

  final cases = <Object?>[];
  void runCase(String name, List<String> args, {bool preCreate = false}) {
    if (proposalFile.existsSync()) proposalFile.deleteSync();
    if (preCreate) proposalFile.writeAsStringSync('stale\n');
    final result = Process.runSync(
      Platform.resolvedExecutable,
      ['run', cliScript, ...args],
      workingDirectory: workDir.path,
      stdoutEncoding: utf8,
      stderrEncoding: utf8,
    );
    final rawProposal = proposalFile.existsSync()
        ? proposalFile.readAsStringSync()
        : null;
    if (proposalFile.existsSync()) proposalFile.deleteSync();
    cases.add({
      'name': name,
      'args': args,
      'preCreateProposal': preCreate,
      'exitCode': result.exitCode,
      'stdout': _normalize(_toLf(result.stdout as String)),
      'stderr': _toLf(result.stderr as String),
      'proposal':
          rawProposal == null ? null : _normalize(_toLf(rawProposal)),
    });
  }

  final candidateChannel = 'propose/infantry_channel.pieproj';
  runCase('success_channel', [
    'propose',
    basePath,
    '--config',
    candidateChannel,
  ]);
  runCase(
    'success_force',
    ['propose', basePath, '--config', candidateChannel, '--force'],
    preCreate: true,
  );
  runCase(
    'conflict_existing',
    ['propose', basePath, '--config', candidateChannel],
    preCreate: true,
  );
  runCase('invalid_config', [
    'propose',
    basePath,
    '--config',
    'propose/infantry_bad.pieproj',
  ]);
  runCase('kind_mismatch', [
    'propose',
    basePath,
    '--config',
    'projects/engineer_template.pieproj',
  ]);
  runCase('empty_changes', [
    'propose',
    basePath,
    '--config',
    'propose/infantry_same.pieproj',
  ]);
  runCase('missing_candidate', [
    'propose',
    basePath,
    '--config',
    'propose/no-such.pieproj',
  ]);

  return {
    outputPath: encodeGolden({
      'description': 'pieblock-cli propose 行为基准（退出码、逐字节输出、提案文件）。',
      'source': 'pieblock-compose/tools/golden/bin/export_cli_propose.dart',
      'cliScript': cliScriptRelative,
      'replay': {
        'workingDirectory': '临时目录（把 projects[].content 写入 projects[].path）',
        'command': 'dart run packages/pieblock_core/bin/pieblock.dart <args>',
        'note': 'proposal 中的 createdAt 已归一化为 <iso>；baseSha256 依赖 base '
            '工程文件的原始字节，工程内容必须原样写入。',
      },
      'projects': projects,
      'cases': cases,
    }),
  };
}

String _normalize(String text) {
  final pattern = RegExp(r'("createdAt"\s*:\s*")[^"]+(")');
  return text.replaceAllMapped(pattern, (match) => '${match[1]}<iso>${match[2]}');
}

String _toLf(String text) => text.replaceAll('\r\n', '\n');

void _writeScratch(Directory root, String relative, String content) {
  final file = File(
    '${root.path}${Platform.pathSeparator}'
    '${relative.replaceAll('/', Platform.pathSeparator)}',
  );
  file.parent.createSync(recursive: true);
  file.writeAsStringSync(content);
}

Future<void> main() async {
  final repoRoot = resolveRepoRoot();
  final scratch =
      Directory.systemTemp.createTempSync('pieblock-golden-propose-');
  try {
    writeGoldens(repoRoot, await generate(repoRoot, scratch));
  } finally {
    scratch.deleteSync(recursive: true);
  }
}
