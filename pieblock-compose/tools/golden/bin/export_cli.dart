// cli golden：把 Dart CLI（pieblock-cli）对 19 份工程快照的
// validate/codegen 输出（退出码 + stdout + stderr 逐字节）落成自包含 golden。
//
// 运行：cd pieblock-compose/tools/golden && dart run bin/export_cli.dart
//
// 自包含设计：golden 内嵌每个工程文件的**完整内容**（`projects[].content`），
// Kotlin CLI 集成测试把它们原样写进临时目录（`projects/<name>.pieproj`），
// 以该临时目录为工作目录调用 Kotlin CLI，即可复现同样的相对路径与输出。
// 不得改写工程内容：`propose` 的 baseSha256 是对文件字节的 SHA-256。
//
// 覆盖：9 份旧格式 fixture + 4 份模板 + 4 类默认文档 + 2 份版本不兼容样本，
// 各跑 validate 与 codegen，共 38 个用例。
import 'dart:convert';
import 'dart:io';


import 'golden_common.dart';

const String outputPath =
    'pieblock-compose/cli/src/test/resources/golden/cli.json';

/// CLI 源码相对仓库根的路径（用 `dart run <绝对路径>` 调用，避免污染
/// `packages/**/.dart_tool`）。
const String cliScriptRelative = 'packages/pieblock_core/bin/pieblock.dart';

Future<Map<String, String>> generate(
  Directory repoRoot,
  Directory scratch,
) async {
  final fixtures = projectSamples(repoRoot);
  final defaults = defaultSamples();
  final versionBase = fixtures.firstWhere(
    (sample) => sample.name == 'format17_engineer_fixture',
  );

  final projects = <Map<String, Object?>>[
    for (final sample in fixtures)
      {
        'name': sample.name,
        'kind': sample.document.kind.name,
        // 相对临时工作目录的规范路径。
        'path': 'projects/${sample.name}.pieproj',
        'content': sample.rawText,
      },
    for (final sample in defaults)
      {
        'name': sample.name,
        'kind': sample.document.kind.name,
        'path': 'projects/${sample.name}.pieproj',
        'content': sample.rawText,
      },
    // 版本不兼容样本：格式 16（过旧）与 24（过新）。
    for (final (name, version) in [('version_too_old', 16), ('version_too_new', 24)])
      {
        'name': name,
        'kind': versionBase.document.kind.name,
        'path': 'projects/$name.pieproj',
        'content': encodeGolden({
          ...versionBase.json,
          'format_version': version,
        }),
      },
  ];

  // 1) 把工程快照写进临时工作目录。
  final workDir = Directory(
    '${scratch.path}${Platform.pathSeparator}cli',
  )..createSync(recursive: true);
  for (final project in projects) {
    _writeScratch(workDir, project['path']! as String, project['content']! as String);
  }

  // 2) 逐项目运行 Dart CLI 的 validate / codegen，记录逐字节输出。
  final cliScript = File(
    '${repoRoot.path}${Platform.pathSeparator}'
    '${cliScriptRelative.replaceAll('/', Platform.pathSeparator)}',
  ).absolute.path;
  final cases = <Object?>[];
  for (final project in projects) {
    final name = project['name']! as String;
    final relative = project['path']! as String;
    for (final command in ['validate', 'codegen']) {
      final result = _runCli(workDir, cliScript, [command, relative]);
      cases.add({
        'name': '${name}_$command',
        'kind': project['kind'],
        'command': command,
        'args': [command, relative],
        'exitCode': result.exitCode,
        'stdout': _toLf(result.stdout as String),
        'stderr': _toLf(result.stderr as String),
      });
    }
  }

  return {
    outputPath: encodeGolden({
      'description': 'pieblock-cli 行为基准（validate/codegen 的退出码与逐字节输出）。',
      'source': 'pieblock-compose/tools/golden/bin/export_cli.dart',
      'cliScript': cliScriptRelative,
      'replay': {
        'workingDirectory': '临时目录（把 projects[].content 写入 projects[].path）',
        'command': 'dart run packages/pieblock_core/bin/pieblock.dart <args>',
        'note': 'stdout/stderr 逐字节比较；工程内容必须原样写入，propose 的 '
            'baseSha256 依赖文件字节。',
      },
      'projects': projects,
      'cases': cases,
    }),
  };
}

/// 断言 codegen 用例的 stdout 与 core-codegen golden 的 expectedMainC 一致
/// （两份 golden 互相印证：CLI 只是 CodeGenerator 的薄包装）。
void verifyCodegenCrossCheck(
  Directory repoRoot,
  Map<String, String> cliGolden,
  Map<String, String> codegenGolden,
) {
  final cliCases = (jsonDecodeMap(cliGolden[outputPath]!)['cases'] as List)
      .cast<Map<String, Object?>>();
  final codegenCases =
      (jsonDecodeMap(codegenGolden[
              'pieblock-compose/core-codegen/src/test/resources/golden/codegen.json']!)
          as Map)['cases'] as List;
  final byName = {
    for (final item in codegenCases.cast<Map<String, Object?>>())
      item['name'] as String: item,
  };
  var checked = 0;
  for (final item in cliCases) {
    if (item['command'] != 'codegen') continue;
    final projectName = (item['name'] as String).replaceAll('_codegen', '');
    final expected = byName[projectName]?['expectedMainC'] as String?;
    if (expected == null) continue;
    if (item['stdout'] != expected) {
      throw StateError(
        '${item['name']}: CLI codegen 输出与 core-codegen golden 不一致；'
        '请运行 dart run bin/refresh_all.dart。',
      );
    }
    checked++;
  }
  stdout.writeln('CLI/codegen golden 交叉校验通过：$checked 个用例');
}

ProcessResult _runCli(Directory workDir, String cliScript, List<String> args) =>
    Process.runSync(
      Platform.resolvedExecutable,
      ['run', cliScript, ...args],
      workingDirectory: workDir.path,
      stdoutEncoding: utf8,
      stderrEncoding: utf8,
    );

void _writeScratch(Directory root, String relative, String content) {
  final file = File(
    '${root.path}${Platform.pathSeparator}'
    '${relative.replaceAll('/', Platform.pathSeparator)}',
  );
  file.parent.createSync(recursive: true);
  file.writeAsStringSync(content);
}

String _toLf(String text) => text.replaceAll('\r\n', '\n');

Future<void> main() async {
  final repoRoot = resolveRepoRoot();
  final scratch =
      Directory.systemTemp.createTempSync('pieblock-golden-cli-');
  try {
    writeGoldens(repoRoot, await generate(repoRoot, scratch));
  } finally {
    scratch.deleteSync(recursive: true);
  }
}
