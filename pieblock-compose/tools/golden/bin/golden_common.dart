// golden 生成工具的共享设施：仓库根定位、确定性时间戳、工程样本枚举、
// JSON 编码与写盘/校验。仅开发期使用，不参与任何发布产物。
//
// 运行方式见 pieblock-compose/tools/golden/README.md。
import 'dart:convert';
import 'dart:io';

import 'package:pieblock_core/pieblock_core.dart';

/// 默认文档固定时间戳。
///
/// Dart 的 `ProjectDocument.create()` 用 `DateTime.now()`，直接导出会让每次
/// 生成的 golden 都不同。golden 里默认文档统一钉在 2026-01-01T00:00:00Z
/// （与仓库内旧格式 fixture 的时间戳一致），保证脚本可重复运行。
final DateTime fixedTimestamp = DateTime.utc(2026, 1, 1);

const JsonEncoder prettyJsonEncoder = JsonEncoder.withIndent('  ');

/// 生成工具所在目录相对仓库根的位置：pieblock-compose/tools/golden。
const String toolsRelativeDir = 'pieblock-compose/tools/golden';

/// 解析仓库根目录。
///
/// 推荐在工具目录内运行（`cd pieblock-compose/tools/golden && dart run bin/...`）；
/// 也允许在仓库根运行（`dart run pieblock-compose/tools/golden/bin/...`），
/// 两种方式都不触碰 `packages/**/.dart_tool`。
Directory resolveRepoRoot() {
  var dir = Directory.current.absolute;
  for (var depth = 0; depth < 6; depth++) {
    if (_looksLikeRepoRoot(dir)) return dir;
    if (dir.path == dir.parent.path) break;
    dir = dir.parent;
  }
  throw StateError(
    '无法定位仓库根：当前目录 ${Directory.current.absolute.path}。'
    '请在仓库根或 $toolsRelativeDir 下运行生成脚本。',
  );
}

bool _looksLikeRepoRoot(Directory dir) {
  final pubspec = File(_join(dir.path, 'pubspec.yaml'));
  final corePubspec = File(
    _join(dir.path, 'packages/pieblock_core/pubspec.yaml'),
  );
  return pubspec.existsSync() && corePubspec.existsSync();
}

/// 工程样本：9 份旧格式 fixture + 4 份当前格式模板。
///
/// 命名沿用 `tui/parity/golden/codegen/codegen.json` 的用例名
/// （`format17_engineer_fixture` / `debug_template`），方便 Kotlin 侧与
/// 既有 Rust 对拍用例互相引用。
List<ProjectSample> projectSamples(Directory repoRoot) {
  final samples = <ProjectSample>[
    for (final file in _sortedFiles(
      repoRoot,
      'packages/pieblock_core/test/fixtures',
      '.pieproj',
    ))
      _sampleFromFile(
        repoRoot,
        file,
        '${_basename(file.path).replaceAll('.pieproj', '')}_fixture',
      ),
    for (final file in _sortedFiles(repoRoot, 'assets/templates', '.pieproj'))
      _sampleFromFile(
        repoRoot,
        file,
        '${_basename(file.path).split('.').first}_template',
      ),
  ];
  return samples;
}

/// 四类工程的默认文档（固定时间戳，保证可重复）。
List<ProjectSample> defaultSamples() => [
      for (final kind in ProjectKind.values) _sampleFromDocument(kind),
    ];

ProjectSample _sampleFromDocument(ProjectKind kind) {
  final document = defaultDocument(kind);
  final normalized = normalizeRuntimeIds(document.toJson());
  return ProjectSample(
    name: '${kind.name}_default',
    relativePath: null,
    rawText: '${prettyJsonEncoder.convert(normalized)}\n',
    json: normalized,
    document: ProjectDocument.fromJson(normalized),
  );
}

ProjectSample _sampleFromFile(
  Directory repoRoot,
  File file,
  String name,
) {
  final rawText = file.readAsStringSync();
  final json = Map<String, Object?>.from(jsonDecode(rawText) as Map);
  return ProjectSample(
    name: name,
    relativePath: _relative(repoRoot, file.path),
    rawText: rawText,
    json: json,
    document: ProjectDocument.fromJson(json),
  );
}

/// 运行时生成的 id（Dart 用 `DateTime.now().microsecondsSinceEpoch`）会随
/// 生成时间变化。golden 里统一替换为 `fixed-id-1`、`fixed-id-2`……
/// 只影响 id 字段：配置内容与校验结果不受影响。
final RegExp _generatedIdPattern = RegExp(r'^\d{10,}$');

Map<String, Object?> normalizeRuntimeIds(Map<String, Object?> json) {
  var serial = 0;
  Object? walk(Object? value) {
    if (value is Map) {
      final result = <String, Object?>{};
      for (final entry in value.entries) {
        final item = entry.value;
        final key = entry.key.toString();
        if (key == 'id' && item is String && _generatedIdPattern.hasMatch(item)) {
          result[key] = 'fixed-id-${++serial}';
        } else {
          result[key] = walk(item);
        }
      }
      return result;
    }
    if (value is List) {
      return <Object?>[for (final item in value) walk(item)];
    }
    return value;
  }

  return Map<String, Object?>.from(walk(json) as Map);
}

/// 默认文档的规范 JSON（固定时间戳 + 归一化运行时 id）。
Map<String, Object?> normalizedDefaultJson(ProjectKind kind) =>
    normalizeRuntimeIds(defaultDocument(kind).toJson());

/// 构造固定时间戳的默认文档。
ProjectDocument defaultDocument(ProjectKind kind) {
  final created = ProjectDocument.create(kind);
  return ProjectDocument(
    kind: kind,
    createdAt: fixedTimestamp,
    updatedAt: fixedTimestamp,
    config: created.config,
    guideProgress: created.guideProgress,
  );
}

/// `ProjectDocument.toJson()` 的 2 空格缩进序列化（与 `ProjectRepository.save`
/// 写出内容一致，但**不含**末尾换行）。
String prettyDocument(ProjectDocument document) =>
    prettyJsonEncoder.convert(document.toJson());

/// 项目文件的规范文本（2 空格缩进 + 末尾换行），模拟 `ProjectRepository.save`。
String projectFileText(ProjectDocument document) =>
    '${prettyDocument(document)}\n';

/// 加载仓库内 `.pieproj` 文件。
ProjectDocument loadProject(Directory repoRoot, String relativePath) {
  final file = File(_join(repoRoot.path, relativePath));
  return ProjectDocument.fromJson(
    Map<String, Object?>.from(jsonDecode(file.readAsStringSync()) as Map),
  );
}

/// 读取 `.pieproj` 文件原文（保留字节内容，用于 `sourceJson` 与 CLI 哈希对拍）。
String readProjectFileText(Directory repoRoot, String relativePath) =>
    File(_join(repoRoot.path, relativePath)).readAsStringSync();

/// 生成 golden 文本：2 空格缩进 JSON + 末尾换行。
String encodeGolden(Object? value) => '${prettyJsonEncoder.convert(value)}\n';

/// 写出全部 golden：key 为相对仓库根的路径，value 为完整文件内容。
void writeGoldens(Directory repoRoot, Map<String, String> golden) {
  for (final entry in golden.entries) {
    final file = File(_join(repoRoot.path, entry.key));
    file.parent.createSync(recursive: true);
    file.writeAsStringSync(entry.value);
    final lines = '\n'.allMatches(entry.value).length;
    final bytes = utf8.encode(entry.value).length;
    stdout.writeln('golden: ${entry.key} ($lines 行, $bytes 字节)');
  }
}

/// `--check` 模式：只比对已有的 golden，不一致时返回 false（不写盘）。
bool checkGoldens(Directory repoRoot, Map<String, String> golden) {
  var ok = true;
  for (final entry in golden.entries) {
    final file = File(_join(repoRoot.path, entry.key));
    final actual = file.existsSync()
        ? _normalizeNewlines(file.readAsStringSync())
        : null;
    final expected = _normalizeNewlines(entry.value);
    if (actual == null) {
      stderr.writeln('缺失：${entry.key}');
      ok = false;
    } else if (actual != expected) {
      stderr.writeln('不一致：${entry.key}（仓库内 ${utf8.encode(actual).length} 字节，'
          '重新生成 ${utf8.encode(expected).length} 字节）');
      ok = false;
    }
  }
  if (ok) {
    stdout.writeln('全部 ${golden.length} 份 golden 与当前 Dart 实现一致，无需刷新。');
  }
  return ok;
}

/// 把文件内容归一化（仅处理换行），用于跨平台比对。
String _normalizeNewlines(String text) => text.replaceAll('\r\n', '\n');

/// 解析 golden JSON 文本（供生成脚本自查）。
Map<String, Object?> jsonDecodeMap(String text) =>
    Map<String, Object?>.from(jsonDecode(text) as Map);

List<File> _sortedFiles(Directory repoRoot, String relativeDir, String suffix) {
  final dir = Directory(_join(repoRoot.path, relativeDir));
  return dir
      .listSync()
      .whereType<File>()
      .where((file) => file.path.endsWith(suffix))
      .toList()
    ..sort((a, b) => a.path.compareTo(b.path));
}

String _relative(Directory repoRoot, String path) =>
    path.substring(repoRoot.path.length + 1).replaceAll('\\', '/');

String _basename(String path) => path.split(Platform.pathSeparator).last;

String _join(String a, String b) =>
    '$a${Platform.pathSeparator}${b.replaceAll('/', Platform.pathSeparator)}';

/// 一个工程样本：用例名、来源路径（默认文档为 null）、源文本、源 JSON、文档。
class ProjectSample {
  ProjectSample({
    required this.name,
    required this.relativePath,
    required this.rawText,
    required this.json,
    required this.document,
  });

  /// 用例名，如 `format17_engineer_fixture` / `engineer_default`。
  final String name;

  /// 仓库内相对路径；默认文档为 null（由 Dart 侧生成）。
  final String? relativePath;

  /// 源文本：fixture/模板为文件原文；默认文档为固定时间戳的规范保存文本。
  final String rawText;

  /// 源 JSON（解析后的对象）。
  final Map<String, Object?> json;

  /// Dart 读取/迁移后的文档（`fromJson` 后即当前格式 23）。
  final ProjectDocument document;
}
