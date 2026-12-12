package asia.pieblock.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 与 Dart 实现的差分用例（期望值由 `pieblock_core` 实际运行导出后固化，开发期一次性生成）。
 *
 * 覆盖 golden `projects.json` 未覆盖的边角：浮点参数形态（`2.5`/`5.0`/`-0.25`）、
 * 中文/emoji/引号/反斜杠字符串、时间戳微秒与偏移归一化、未知字段丢弃、
 * 格式 19 的方向保留（执行器 direction）、格式 21 动作表 wrap 缺省与 null 值。
 */
class DartDifferentialTest {
    private fun assertDartCase(source: String, expected: String, sourceFormatVersion: Int) {
        val document = ProjectDocument.fromJson(source)
        assertEquals(sourceFormatVersion, document.sourceFormatVersion)
        assertEquals(expected, document.toJson())
        // 写回后再读一遍应保持不变。
        assertEquals(expected, ProjectDocument.fromJson(document.toFileText()).toJson())
    }


private val FLOAT_PARAMS_SOURCE: String = """{
  "format_version": 23,
  "project_kind": "engineer",
  "created_at": "2026-01-01T00:00:00.123456Z",
  "updated_at": "2026-01-01T08:00:00+08:00",
  "config": {
    "modes": [
      {
        "id": "m1",
        "actions": [
          {
            "id": "a1",
            "key": "A",
            "pin": "P60",
            "mode": "single",
            "parameter": 2.5
          },
          {
            "id": "a2",
            "key": "B",
            "pin": "P62",
            "mode": "single",
            "parameter": 5.0
          },
          {
            "id": "a3",
            "key": "C",
            "mode": "frictionAxis",
            "parameter": 0.5
          },
          {
            "id": "a4",
            "key": "D",
            "mode": "single",
            "parameter": -0.25
          }
        ]
      }
    ]
  }
}"""

private val FLOAT_PARAMS_EXPECTED: String = """{
  "format_version": 23,
  "project_kind": "engineer",
  "created_at": "2026-01-01T00:00:00.123456Z",
  "updated_at": "2026-01-01T00:00:00.000Z",
  "guide_progress": {
    "current_step_id": "remote",
    "visited_step_ids": [
      "remote"
    ]
  },
  "config": {
    "remote": {
      "channel": null,
      "deadzone": null
    },
    "chassis": {
      "enabled": true,
      "left_front": {
        "pin": null,
        "direction": null
      },
      "left_rear": {
        "pin": null,
        "direction": null
      },
      "right_front": {
        "pin": null,
        "direction": null
      },
      "right_rear": {
        "pin": null,
        "direction": null
      },
      "normal_speed": null,
      "sprint_speed": null,
      "sprint_enabled": false,
      "turn_reversed": false,
      "turn_sensitivity": 100
    },
    "pwm": {
      "pwma": null,
      "pwmb": null,
      "buzzer_disabled": false,
      "pin_roles": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "servo_mids": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "servo_min_limits": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "servo_max_limits": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "friction_max_duties": {
        "P64": null,
        "P66": null
      }
    },
    "mode_count": null,
    "switch_strategy": null,
    "mode_switch_key": null,
    "mode_keys": [
      null,
      null,
      null,
      null
    ],
    "modes": [
      {
        "id": "m1",
        "preserve_chassis": false,
        "actions": [
          {
            "id": "a1",
            "input_kind": "remote",
            "key": "A",
            "output_kind": "pin",
            "pin": "P60",
            "variable": null,
            "expression": null,
            "mode": "single",
            "parameter": 2.5
          },
          {
            "id": "a2",
            "input_kind": "remote",
            "key": "B",
            "output_kind": "pin",
            "pin": "P62",
            "variable": null,
            "expression": null,
            "mode": "single",
            "parameter": 5.0
          },
          {
            "id": "a3",
            "input_kind": "remote",
            "key": "C",
            "output_kind": "pin",
            "pin": null,
            "variable": null,
            "expression": null,
            "mode": "frictionAxis",
            "parameter": 0.5
          },
          {
            "id": "a4",
            "input_kind": "remote",
            "key": "D",
            "output_kind": "pin",
            "pin": null,
            "variable": null,
            "expression": null,
            "mode": "single",
            "parameter": -0.25
          }
        ]
      }
    ]
  }
}"""

    @Test
    fun dartCaseFloatParams() {
        assertDartCase(FLOAT_PARAMS_SOURCE, FLOAT_PARAMS_EXPECTED, 23)
    }


private val UNICODE_SOURCE: String = """{
  "format_version": 23,
  "project_kind": "music",
  "created_at": "2026-01-01T00:00:00Z",
  "updated_at": "2026-01-01T00:00:00Z",
  "config": {
    "track_name": "小星星 🌟 \"引号\" \\ 反斜杠",
    "source_name": "曲目\tA"
  }
}"""

private val UNICODE_EXPECTED: String = """{
  "format_version": 23,
  "project_kind": "music",
  "created_at": "2026-01-01T00:00:00.000Z",
  "updated_at": "2026-01-01T00:00:00.000Z",
  "guide_progress": {
    "current_step_id": "music",
    "visited_step_ids": [
      "music"
    ]
  },
  "config": {
    "ticks_per_quarter": 480,
    "source_name": "曲目\tA",
    "track_name": "小星星 🌟 \"引号\" \\ 反斜杠",
    "notes": [],
    "overlap_mode": "nearest",
    "new_note_interrupts": true,
    "key_signature_fifths": 0,
    "tempo_events": [],
    "time_signature_events": []
  }
}"""

    @Test
    fun dartCaseUnicode() {
        assertDartCase(UNICODE_SOURCE, UNICODE_EXPECTED, 23)
    }


private val MIXED_SOURCE: String = """{
  "format_version": 19,
  "project_kind": "infantry",
  "created_at": "2020-05-06T07:08:09.010Z",
  "updated_at": "2020-05-06T07:08:10.010Z",
  "config": {
    "remote": {
      "channel": 12.9,
      "deadzone": null
    },
    "yaw": [
      {
        "drive": "servo",
        "pin": "MP74",
        "direction": "reverse",
        "mid_offset": 0
      }
    ],
    "friction_mode": "brushlessEsc",
    "zero_enabled": true
  }
}"""

private val MIXED_EXPECTED: String = """{
  "format_version": 23,
  "project_kind": "infantry",
  "created_at": "2020-05-06T07:08:09.010Z",
  "updated_at": "2020-05-06T07:08:10.010Z",
  "guide_progress": {
    "current_step_id": "remote",
    "visited_step_ids": [
      "remote"
    ]
  },
  "config": {
    "remote": {
      "channel": 12,
      "deadzone": null
    },
    "chassis": {
      "enabled": true,
      "left_front": {
        "pin": null,
        "direction": null
      },
      "left_rear": {
        "pin": null,
        "direction": null
      },
      "right_front": {
        "pin": null,
        "direction": null
      },
      "right_rear": {
        "pin": null,
        "direction": null
      },
      "normal_speed": null,
      "sprint_speed": null,
      "sprint_enabled": false,
      "turn_reversed": false,
      "turn_sensitivity": 100
    },
    "feeder_pin": null,
    "feeder_direction": null,
    "yaw": [
      {
        "drive": "servo",
        "pin": "MP74",
        "direction": "reverse",
        "mid_offset": 0,
        "min_limit": null,
        "max_limit": null
      }
    ],
    "pitch": [],
    "yaw_sensitivity": 100,
    "pitch_sensitivity": 100,
    "arrow_behavior": null,
    "feed_mode": null,
    "trigger_key": null,
    "reverse_feed_key": null,
    "trigger_speed": null,
    "trigger_time_ms": null,
    "friction_mode": "brushlessEsc",
    "friction_key": null,
    "friction_up_key": null,
    "friction_down_key": null,
    "friction_p64_max_duty": null,
    "friction_p66_max_duty": null,
    "friction_level_step": null,
    "zero_enabled": true,
    "buzzer_disabled": false
  }
}"""

    @Test
    fun dartCaseMixed() {
        assertDartCase(MIXED_SOURCE, MIXED_EXPECTED, 19)
    }


private val ENGINEER_TABLES_SOURCE: String = """{
  "format_version": 21,
  "project_kind": "engineer",
  "created_at": "2026-01-01T00:00:00.000Z",
  "updated_at": "2026-01-01T00:00:00.000Z",
  "config": {
    "pwm": {
      "pin_notes": null,
      "pin_roles": {
        "MP03": "unused"
      }
    },
    "modes": [
      {
        "id": "m1",
        "action_tables": [
          {
            "id": "t1",
            "key": "A",
            "steps": 3,
            "rows": [
              {
                "pin": "P60",
                "values": [
                  0,
                  10,
                  null
                ]
              }
            ]
          }
        ]
      }
    ]
  }
}"""

private val ENGINEER_TABLES_EXPECTED: String = """{
  "format_version": 23,
  "project_kind": "engineer",
  "created_at": "2026-01-01T00:00:00.000Z",
  "updated_at": "2026-01-01T00:00:00.000Z",
  "guide_progress": {
    "current_step_id": "remote",
    "visited_step_ids": [
      "remote"
    ]
  },
  "config": {
    "remote": {
      "channel": null,
      "deadzone": null
    },
    "chassis": {
      "enabled": true,
      "left_front": {
        "pin": null,
        "direction": null
      },
      "left_rear": {
        "pin": null,
        "direction": null
      },
      "right_front": {
        "pin": null,
        "direction": null
      },
      "right_rear": {
        "pin": null,
        "direction": null
      },
      "normal_speed": null,
      "sprint_speed": null,
      "sprint_enabled": false,
      "turn_reversed": false,
      "turn_sensitivity": 100
    },
    "pwm": {
      "pwma": null,
      "pwmb": null,
      "buzzer_disabled": false,
      "pin_roles": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": "unused",
        "MP74": null
      },
      "servo_mids": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "servo_min_limits": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "servo_max_limits": {
        "P60": null,
        "P62": null,
        "P64": null,
        "P66": null,
        "P74": null,
        "P75": null,
        "P76": null,
        "P77": null,
        "MP03": null,
        "MP74": null
      },
      "friction_max_duties": {
        "P64": null,
        "P66": null
      }
    },
    "mode_count": null,
    "switch_strategy": null,
    "mode_switch_key": null,
    "mode_keys": [
      null,
      null,
      null,
      null
    ],
    "modes": [
      {
        "id": "m1",
        "preserve_chassis": false,
        "actions": [],
        "action_tables": [
          {
            "id": "t1",
            "key": "A",
            "prev_key": null,
            "steps": 3,
            "rows": [
              {
                "pin": "P60",
                "values": [
                  0,
                  10,
                  null
                ]
              }
            ],
            "wrap": true
          }
        ]
      }
    ]
  }
}"""

    @Test
    fun dartCaseEngineerTables() {
        assertDartCase(ENGINEER_TABLES_SOURCE, ENGINEER_TABLES_EXPECTED, 21)
    }


}
