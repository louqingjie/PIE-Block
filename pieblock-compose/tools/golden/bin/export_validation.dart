// core-validation golden：24 个校验用例的 {name, kind, document, issues}
// （机器人工程额外给 remoteIssues 子集），文档为迁移后的格式 23 JSON。
//
// 运行：cd pieblock-compose/tools/golden && dart run bin/export_validation.dart
//
// Kotlin core-validation 侧的用法：
//   val document = ProjectDocument.fromJson(case.document)
//   val issues = ProjectValidator.validate(document.config).issues
//   assertEquals(case.issues, issues.map { it.toGoldenJson() })
import 'dart:convert';
import 'dart:io';

import 'package:pieblock_core/pieblock_core.dart';

import 'golden_common.dart';

const String outputPath =
    'pieblock-compose/core-validation/src/test/resources/golden/validation.json';

Map<String, String> generate(Directory repoRoot) {
  final cases = <_Case>[
    _Case('debug_default', _defaultDocument(ProjectKind.debug)),
    _Case('debug_template', loadProject(repoRoot, 'assets/templates/debug.pieproj')),
    _Case(
      'debug_format18_fixture',
      loadProject(repoRoot, 'packages/pieblock_core/test/fixtures/format18_debug.pieproj'),
    ),
    _Case('debug_bad_motor_value', _mutateDebug(_defaultDocument(ProjectKind.debug), (config) {
      final tests = config['tests']! as List<Object?>;
      (tests[0]! as Map<String, Object?>)
        ..['enabled'] = true
        ..['drive_type'] = 'motor'
        ..['value'] = 20000
        ..['duration_ms'] = 500;
    })),
    _Case('debug_special_pins', _mutateDebug(_defaultDocument(ProjectKind.debug), (config) {
      final tests = config['tests']! as List<Object?>;
      (tests[8]! as Map<String, Object?>) // MP03
        ..['enabled'] = true
        ..['drive_type'] = 'motor'
        ..['value'] = 10;
      (tests[9]! as Map<String, Object?>) // MP74
        ..['enabled'] = true
        ..['drive_type'] = 'friction'
        ..['value'] = 600;
      (tests[2]! as Map<String, Object?>) // P64
        ..['enabled'] = true
        ..['drive_type'] = 'friction'
        ..['value'] = 400;
    })),
    _Case('debug_missing_pin', _mutateDebug(_defaultDocument(ProjectKind.debug), (config) {
      (config['tests']! as List<Object?>).removeAt(0); // 去掉 P60
      final tests = config['tests']! as List<Object?>;
      (tests[0]! as Map<String, Object?>)
        ..['enabled'] = true
        ..['drive_type'] = 'motor'
        ..['value'] = 100;
    })),
    _Case('debug_unknown_pin', _mutateDebug(_defaultDocument(ProjectKind.debug), (config) {
      (config['tests']! as List<Object?>).add({
        'pin': 'P99',
        'enabled': true,
        'drive_type': 'servo',
        'value': 0,
        'duration_ms': 3000,
      });
    })),
    _Case('debug_invalid_drive', _mutateDebug(_defaultDocument(ProjectKind.debug), (config) {
      final tests = config['tests']! as List<Object?>;
      (tests[0]! as Map<String, Object?>)
        ..['enabled'] = true
        ..remove('drive_type');
    })),
    _Case('infantry_default', _defaultDocument(ProjectKind.infantry)),
    _Case('infantry_template', loadProject(repoRoot, 'assets/templates/infantry.pieproj')),
    _Case(
      'infantry_format22_fixture',
      loadProject(repoRoot, 'packages/pieblock_core/test/fixtures/format22_infantry.pieproj'),
    ),
    _Case('infantry_bad_fields', _mutateRobot(_defaultDocument(ProjectKind.infantry), (config) {
      (config['remote']! as Map<String, Object?>)
        ..['channel'] = 200
        ..['deadzone'] = 3000;
      final chassis = config['chassis']! as Map<String, Object?>;
      chassis['normal_speed'] = 3000;
      chassis['sprint_speed'] = 2000;
      chassis['sprint_enabled'] = true;
      chassis['turn_sensitivity'] = 250;
    })),
    _Case('infantry_chassis_conflicts', _mutateRobot(_defaultDocument(ProjectKind.infantry), (config) {
      final chassis = config['chassis']! as Map<String, Object?>;
      (chassis['left_front']! as Map<String, Object?>)
        ..['pin'] = 'P60 P61'
        ..['direction'] = 'forward';
      (chassis['left_rear']! as Map<String, Object?>)
        ..['pin'] = 'P60 P61'
        ..['direction'] = 'reverse';
      (chassis['right_front']! as Map<String, Object?>)
        ..['pin'] = 'P60 P61'
        ..['direction'] = 'forward';
    })),
    _Case('engineer_default', _defaultDocument(ProjectKind.engineer)),
    _Case('engineer_template', loadProject(repoRoot, 'assets/templates/engineer.pieproj')),
    _Case('engineer_chassis_disabled',
        _mutateRobot(_defaultDocument(ProjectKind.engineer), (config) {
      (config['chassis']! as Map<String, Object?>)['enabled'] = false;
    })),
    _Case('engineer_bad_pwm',
        _mutateRobot(loadProject(repoRoot, 'assets/templates/engineer.pieproj').toJson(), (config) {
      final pwm = config['pwm']! as Map<String, Object?>;
      (pwm['pin_roles']! as Map<String, Object?>)['P60'] = 'motor';
      (pwm['pin_roles']! as Map<String, Object?>)['MP03'] = 'motor';
      (pwm['servo_mids']! as Map<String, Object?>)['P62'] = 200;
      config['mode_switch_key'] = 'ZZ';
      (config['chassis']! as Map<String, Object?>)
        ..['sprint_enabled'] = true
        ..['sprint_speed'] = 9000;
    })),
    _Case('engineer_bad_modes',
        _mutateRobot(loadProject(repoRoot, 'assets/templates/engineer.pieproj').toJson(), (config) {
      config['switch_strategy'] = 'direct';
      config['mode_keys'] = ['E', 'LC'];
      (config['chassis']! as Map<String, Object?>)
        ..['sprint_enabled'] = true
        ..['sprint_speed'] = 9000;
      final mode = ((config['modes']! as List<Object?>)[1]!)
          as Map<String, Object?>;
      final actions = mode['actions']! as List<Object?>;
      actions.addAll([
        {
          'input_kind': 'remote',
          'key': 'ZZ',
          'output_kind': 'pin',
          'pin': 'P99',
          'mode': 'direct',
          'parameter': 500,
        },
        {
          'input_kind': 'remote',
          'key': 'D',
          'output_kind': 'pin',
          'pin': 'P60',
          'mode': 'direct',
          'parameter': 10,
        },
        {
          'input_kind': 'unspecified',
          'key': 'B',
          'output_kind': 'pin',
          'pin': 'P60',
          'expression': '1+',
          'mode': 'direct',
          'parameter': 1,
        },
        {
          'input_kind': 'unspecified',
          'output_kind': 'integer',
          'variable': 'bad name',
          'expression': '1.5',
        },
        {
          'input_kind': 'unspecified',
          'output_kind': 'integer',
          'variable': 'dup',
          'expression': '1',
        },
        {
          'input_kind': 'unspecified',
          'output_kind': 'integer',
          'variable': 'dup',
          'expression': '2',
        },
      ]);
      mode['action_tables'] = [
        {
          'key': 'E',
          'prev_key': 'E',
          'steps': 3,
          'wrap': false,
          'rows': [
            {
              'pin': 'P62',
              'values': [10, 20],
            },
          ],
        },
      ];
    })),
    _Case('engineer_variable_types',
        _mutateRobot(loadProject(repoRoot, 'assets/templates/engineer.pieproj').toJson(), (config) {
      final modes = config['modes']! as List<Object?>;
      (modes[0]! as Map<String, Object?>)['actions'] = [
        ...(modes[0]! as Map<String, Object?>)['actions']! as List<Object?>,
        {
          'input_kind': 'unspecified',
          'output_kind': 'integer',
          'variable': 'shared',
          'expression': '1',
        },
      ];
      (modes[1]! as Map<String, Object?>)['actions'] = [
        ...(modes[1]! as Map<String, Object?>)['actions']! as List<Object?>,
        {
          'input_kind': 'unspecified',
          'output_kind': 'rational',
          'variable': 'shared',
          'expression': '1.5',
        },
      ];
    })),
    _Case('music_default', _defaultDocument(ProjectKind.music)),
    _Case('music_template', loadProject(repoRoot, 'assets/templates/music.pieproj')),
    _Case('music_bad_notes', _mutateRobot(_defaultDocument(ProjectKind.music), (config) {
      config['notes'] = [
        {'id': '', 'pitch': 300, 'start_tick': -1, 'duration_ticks': 0},
        {'id': 'a', 'pitch': 60, 'start_tick': 0, 'duration_ticks': 100},
        {'id': 'a', 'pitch': 61, 'start_tick': 50, 'duration_ticks': 100},
      ];
    })),
    _Case('music_bad_events', _mutateRobot(_defaultDocument(ProjectKind.music), (config) {
      config['key_signature_fifths'] = 8;
      config['ticks_per_quarter'] = 0;
      config['tempo_events'] = [
        {'tick': 10, 'microseconds_per_quarter': 0},
      ];
      config['time_signature_events'] = [
        {'tick': 0, 'numerator': 0, 'denominator': 3},
      ];
    })),
    _Case('music_long', _mutateRobot(_defaultDocument(ProjectKind.music), (config) {
      config['notes'] = [
        {
          'id': 'long',
          'pitch': 60,
          'start_tick': 0,
          'duration_ticks': 2000000,
        },
      ];
    })),
  ];

  final payloads = <Object?>[];
  for (final item in cases) {
    final document = ProjectDocument.fromJson(item.document);
    final issues = ProjectValidator.validate(document.config);
    final payload = <String, Object?>{
      'name': item.name,
      'kind': document.kind.name,
      'sourceFormatVersion': document.sourceFormatVersion,
      // 运行时生成的 id（工程模式/动作 id）归一化，保证 golden 可重复；
      // 校验结果 issues 与 id 无关。
      'document': normalizeRuntimeIds(document.toJson()),
      'issues': [for (final issue in issues) _issueJson(issue)],
      if (document.kind != ProjectKind.debug)
        'remoteIssues': [
          for (final issue in issues.where((issue) => issue.stepId == 'remote'))
            _issueJson(issue),
        ],
    };
    payloads.add(payload);
  }

  return {
    outputPath: encodeGolden({
      'description': 'Flutter/Dart 校验器行为基准：issues 列表与远程问题子集。',
      'source': 'pieblock-compose/tools/golden/bin/export_validation.dart',
      'cases': payloads,
    }),
  };
}

Map<String, Object?> _issueJson(ValidationIssue issue) => {
      'severity': issue.severity.name,
      'kind': issue.kind.name,
      'fieldPath': issue.fieldPath,
      'message': issue.message,
      'stepId': issue.stepId,
    };

Map<String, Object?> _defaultDocument(ProjectKind kind) =>
    normalizedDefaultJson(kind);

Map<String, Object?> _mutateDebug(
  Map<String, Object?> document,
  void Function(Map<String, Object?> config) mutate,
) {
  final copy = _clone(document);
  mutate(copy['config']! as Map<String, Object?>);
  return ProjectDocument.fromJson(copy).toJson();
}

Map<String, Object?> _mutateRobot(
  Map<String, Object?> document,
  void Function(Map<String, Object?> config) mutate,
) {
  final copy = _clone(document);
  mutate(copy['config']! as Map<String, Object?>);
  return ProjectDocument.fromJson(copy).toJson();
}

Map<String, Object?> _clone(Map<String, Object?> value) =>
    Map<String, Object?>.from(jsonDecode(jsonEncode(value)) as Map);

class _Case {
  _Case(this.name, Object raw) : document = _normalize(raw);
  final String name;
  final Map<String, Object?> document;

  static Map<String, Object?> _normalize(Object raw) {
    final json = raw is ProjectDocument ? raw.toJson() : raw as Map;
    return Map<String, Object?>.from(jsonDecode(jsonEncode(json)) as Map);
  }
}

