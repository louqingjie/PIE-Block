package asia.pieblock.core.validation

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonValue
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ProjectTemplates
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asObjectOrNull
import asia.pieblock.core.model.asStringOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * core-validation 边界场景的 Dart oracle 对拍。
 *
 * 为什么是内嵌 JSON 而不是测试资源：golden 资源目录由 task-1 的 exporter
 *（`tools/golden/bin/export_validation.dart`）统一维护，本任务写入范围只到
 * `src/test/kotlin`。因此这些边界用例的「输入 patch + 期望 issues」由一个 Dart
 * oracle 脚本（同一份 patch 定义分别喂给 Dart `ProjectDocument.fromJson` 与
 * `ProjectValidator`）生成后内嵌在此，保证期望值不靠手写猜测。
 *
 * 场景构造：
 *   1. `base = template` → 读 `assets/templates/<kind>.pieproj`；
 *      `base = default` → `ProjectDocument.create(kind)` 的默认文档；
 *   2. 按 [BoundaryScenario.patch]（JSON ops：set/append/remove，数组下标与 `-`）
 *      修改文档 JSON；
 *   3. `ProjectDocument.fromJson` 读回后交给 [ProjectValidator]，与 Dart 结果逐字段比较。
 */
class ValidationBoundaryOracleTest {
    @Test
    fun boundaryScenariosMatchDartOracle() {
        assertEquals(131, BOUNDARY_SCENARIOS.size, "边界场景数量")
        assertEquals(
            BOUNDARY_SCENARIOS.size,
            BOUNDARY_SCENARIOS.map { it.name }.toSet().size,
            "边界场景名不能重复",
        )
        for (scenario in BOUNDARY_SCENARIOS) {
            val label = "${scenario.name}（${scenario.note}）"
            val kind = ProjectKind.fromWire(scenario.kind) ?: error("$label: 未知工程类型 ${scenario.kind}")
            val baseJson = baseDocumentJson(kind, scenario.base)
            val patchOps = JsonParser.parse(scenario.patch).asArrayOrNull()
                ?: error("$label: patch 不是数组")
            val patched = applyPatchOps(baseJson, patchOps.items) as? JsonObject
                ?: error("$label: patch 后根节点不是对象")
            val document = ProjectDocument.fromJson(patched)
            assertEquals(kind, document.kind, "$label: 工程类型")
            val result = ProjectValidator.validate(document)
            val expectedIssues = jsonArrayOf(scenario.issues, "$label.issues")
            val actualIssues = result.issues.map { it.toJsonValue() }
            assertEquals(expectedIssues, actualIssues, "$label: issues 与 Dart oracle 不一致")
            val expectedRemote = jsonArrayOf(scenario.remoteIssues, "$label.remoteIssues")
            val actualRemote = result.remoteIssues.map { it.toJsonValue() }
            assertEquals(expectedRemote, actualRemote, "$label: remoteIssues 与 Dart oracle 不一致")
        }
    }

    @Test
    fun boundaryScenariosCoverEveryProjectKind() {
        val kinds = BOUNDARY_SCENARIOS.map { it.kind }.toSet()
        assertEquals(setOf("infantry", "engineer", "debug", "music"), kinds, "四类工程都要有边界用例")
        assertTrue(BOUNDARY_SCENARIOS.size >= 60, "边界场景数量不足：${BOUNDARY_SCENARIOS.size}")
    }

    // ------------------------------------------------------------------

    private fun baseDocumentJson(kind: ProjectKind, base: String): JsonObject = when (base) {
        "template" -> JsonParser.parseObject(ProjectTemplates().loadText(kind))
        "default" -> JsonParser.parseObject(ProjectDocument.create(kind, DEFAULT_TIMESTAMP).toJson())
        else -> error("未知 base：$base")
    }

    private fun jsonArrayOf(source: String, label: String): List<JsonObject> {
        val array = JsonParser.parse(source).asArrayOrNull() ?: error("$label: 不是数组")
        return array.items.mapIndexed { index, item ->
            item.asObjectOrNull() ?: error("$label[$index]: 不是对象")
        }
    }

    private fun applyPatchOps(root: JsonObject, ops: List<JsonValue>): JsonValue {
        var node: JsonValue = root
        for ((index, raw) in ops.withIndex()) {
            val op = raw.asObjectOrNull() ?: error("patch[$index]: 不是对象")
            val path = op["path"].asStringOrNull() ?: error("patch[$index]: 缺少 path")
            val segments = path.split("/")
            val value = op["value"]
            node = when (op["op"].asStringOrNull()) {
                "set" -> setPath(node, segments, value ?: error("patch[$index]: set 缺少 value"))
                "append" -> appendPath(node, segments, value ?: error("patch[$index]: append 缺少 value"))
                "remove" -> removePath(node, segments) ?: error("patch[$index]: 不能删除根节点")
                else -> error("patch[$index]: 未知 op ${op["op"]}")
            }
        }
        return node
    }

    private fun setPath(node: JsonValue?, segments: List<String>, value: JsonValue): JsonValue {
        if (segments.isEmpty()) return value
        val head = segments.first()
        val rest = segments.drop(1)
        return when (node) {
            is JsonObject -> {
                val builder = JsonObject.builder()
                var replaced = false
                for ((key, child) in node.entries()) {
                    if (key == head) {
                        builder.put(key, setPath(child, rest, value))
                        replaced = true
                    } else {
                        builder.put(key, child)
                    }
                }
                if (!replaced) builder.put(head, setPath(null, rest, value))
                builder.build()
            }
            is JsonArray -> {
                val items = node.items.toMutableList()
                val index = head.toIntOrNull() ?: error("数组下标非法：$head")
                items[index] = setPath(items[index], rest, value)
                JsonArray(items)
            }
            else -> error("setPath 无法进入节点：$node / $segments")
        }
    }

    private fun removePath(node: JsonValue, segments: List<String>): JsonValue? {
        val head = segments.first()
        val rest = segments.drop(1)
        return when (node) {
            is JsonObject -> {
                val builder = JsonObject.builder()
                for ((key, child) in node.entries()) {
                    if (key == head) {
                        if (rest.isNotEmpty()) builder.put(key, removePath(child, rest)!!)
                    } else {
                        builder.put(key, child)
                    }
                }
                builder.build()
            }
            is JsonArray -> {
                val items = node.items.toMutableList()
                val index = head.toIntOrNull() ?: error("数组下标非法：$head")
                if (rest.isEmpty()) items.removeAt(index) else items[index] = removePath(items[index], rest)!!
                JsonArray(items)
            }
            else -> error("removePath 无法进入节点：$node / $segments")
        }
    }

    private fun appendPath(node: JsonValue?, segments: List<String>, value: JsonValue): JsonValue {
        if (segments.isEmpty()) {
            if (node == null) return JsonArray(listOf(value))
            require(node is JsonArray) { "append 目标不是数组：$node" }
            return JsonArray(node.items + value)
        }
        val head = segments.first()
        val rest = segments.drop(1)
        return when (node) {
            is JsonObject -> {
                val builder = JsonObject.builder()
                var replaced = false
                for ((key, child) in node.entries()) {
                    if (key == head) {
                        builder.put(key, appendPath(child, rest, value))
                        replaced = true
                    } else {
                        builder.put(key, child)
                    }
                }
                if (!replaced) builder.put(head, appendPath(null, rest, value))
                builder.build()
            }
            is JsonArray -> {
                val items = node.items.toMutableList()
                val index = head.toIntOrNull() ?: error("数组下标非法：$head")
                items[index] = appendPath(items[index], rest, value)
                JsonArray(items)
            }
            else -> error("appendPath 无法进入节点：$node / $segments")
        }
    }

    private data class BoundaryScenario(
        val name: String,
        val note: String,
        val kind: String,
        val base: String,
        val patch: String,
        val issues: String,
        val remoteIssues: String,
    ) {
        companion object {
            const val DEFAULT_TIMESTAMP = "2026-01-01T00:00:00.000Z"
        }
    }

    companion object {
        private const val DEFAULT_TIMESTAMP = "2026-01-01T00:00:00.000Z"

        /** 由 Dart oracle 生成的边界场景表（见类注释）。 */
        private val BOUNDARY_SCENARIOS: List<BoundaryScenario> = listOf(
            BoundaryScenario(
                name = "inf_deadzone_501_warning",
                note = "死区 >500 的 warning 边界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/remote/deadzone","value":501}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"remote.deadzone","message":"摇杆死区大于 500，可能影响操控灵敏度","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"remote.deadzone","message":"摇杆死区大于 500，可能影响操控灵敏度","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_deadzone_500_ok",
                note = "死区 500 不告警",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/remote/deadzone","value":500}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_turn_sensitivity_151_warning",
                note = "转向灵敏度 >150 warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/turn_sensitivity","value":151}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.turn_sensitivity","message":"转向灵敏度高于 150%，与前后移动叠加后轮速可能超出 duty 上限","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.turn_sensitivity","message":"转向灵敏度高于 150%，与前后移动叠加后轮速可能超出 duty 上限","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_sprint_speed_boundary",
                note = "冲刺速度 8999 warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/sprint_enabled","value":true},{"op":"set","path":"config/chassis/sprint_speed","value":8999}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于 9000，底盘移动速度可能变慢","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于 9000，底盘移动速度可能变慢","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_sprint_below_normal",
                note = "冲刺速度低于普通速度 warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/sprint_enabled","value":true},{"op":"set","path":"config/chassis/sprint_speed","value":5000}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于 9000，底盘移动速度可能变慢","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于普通速度，冲刺将无法生效","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于 9000，底盘移动速度可能变慢","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.sprint_speed","message":"冲刺速度低于普通速度，冲刺将无法生效","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_chassis_disabled",
                note = "步兵必须启用底盘控制",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/enabled","value":false}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.enabled","message":"步兵项目必须启用底盘控制","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.enabled","message":"步兵项目必须启用底盘控制","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_servo_travel_limit",
                note = "中位 60 时逆时针限幅 0–30",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw/0/mid_offset","value":60},{"op":"set","path":"config/yaw/0/max_limit","value":40},{"op":"set","path":"config/yaw/0/min_limit","value":-120}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.max_limit","message":"Yaw 逆时针限幅必须在 0–30 之间","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_motor_on_main_servo",
                note = "主控板舵机口不能驱动电机",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/pitch/0/drive","value":"motor"},{"op":"set","path":"config/pitch/0/pin","value":"MP03"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.pitch.0.pin","message":"Pitch 不能使用 MP03","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.pitch.0.pin","message":"MP03 是主控板舵机口，不能驱动电机","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_key_conflicts",
                note = "按键重复 + 方向键 + RC 归中冲突",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_down_key","value":"A"},{"op":"set","path":"config/trigger_key","value":"↑"},{"op":"set","path":"config/reverse_feed_key","value":"RC"},{"op":"set","path":"config/zero_enabled","value":true}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.friction_key","message":"摩擦轮开关键、摩擦轮减速键 不能使用同一按键","stepId":"controls"},{"severity":"error","kind":"invalid","fieldPath":"controls.friction_down_key","message":"摩擦轮开关键、摩擦轮减速键 不能使用同一按键","stepId":"controls"},{"severity":"error","kind":"invalid","fieldPath":"controls.trigger_key","message":"方向键已用于底盘，不能同时作为扳机键","stepId":"controls"},{"severity":"error","kind":"invalid","fieldPath":"controls.reverse_feed_key","message":"RC 已用于云台归中，不能同时作为反向拨弹键","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_lc_reserved",
                note = "LC 被底盘冲刺占用",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/sprint_enabled","value":true},{"op":"set","path":"config/chassis/sprint_speed","value":9000},{"op":"set","path":"config/trigger_key","value":"LC"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.trigger_key","message":"LC 已用于底盘冲刺，不能同时作为扳机键","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_feeder_occupancy",
                note = "拨弹电机与底盘左前轮共用 IO",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/feeder_pin","value":"P74 P24"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"P74 同时被 左前轮、拨弹电机 占用","stepId":"remote"},{"severity":"error","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"P74 同时被 左前轮、拨弹电机 占用","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"P74 同时被 左前轮、拨弹电机 占用","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_friction_disabled",
                note = "关闭摩擦轮后不再校验摩擦轮按键",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_mode","value":"disabled"}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_axis_sensitivity_range",
                note = "轴灵敏度上下界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw_sensitivity","value":201},{"op":"set","path":"config/pitch_sensitivity","value":9}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.sensitivity","message":"Yaw 灵敏度必须在 10–200 之间","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.pitch.sensitivity","message":"Pitch 灵敏度必须在 10–200 之间","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_trigger_time_long",
                note = "拨弹时间过长 warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/trigger_time_ms","value":1001}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"controls.trigger_time_ms","message":"拨弹时间过长，单发期间底盘和云台会失去响应","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_friction_duty_range",
                note = "摩擦轮满油占空比越界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_p64_max_duty","value":900}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.friction_p64_max_duty","message":"P64 摩擦轮最大转速必须在 500–800 之间","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_dual_actuator",
                note = "多执行器文案与 IO 校验",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw","value":[{"drive":"servo","pin":"MP74","direction":"forward","mid_offset":0,"min_limit":-60,"max_limit":60},{"drive":"motor","pin":"P62","direction":"forward","mid_offset":null,"min_limit":null,"max_limit":null}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"gimbal.yaw.1.pin","message":"Yaw 轴 2位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_arrow_sprint_no_speed",
                note = "方向键冲刺但冲刺速度未填",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/arrow_behavior","value":"sprint"}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"chassis.sprint_speed","message":"方向键用作冲刺时必须填写冲刺速度","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"required","fieldPath":"chassis.sprint_speed","message":"方向键用作冲刺时必须填写冲刺速度","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "debug_bad_duration",
                note = "测试时长下限",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/0/duration_ms","value":999}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"tests.0.duration_ms","message":"P60 测试时长必须在 1000–30000 之间","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_servo_angle",
                note = "舵机角度下限",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/8/value","value":-91}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"tests.8.value","message":"MP03 舵机角度必须在 -90–90 之间","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_friction_low",
                note = "摩擦轮目标转速低于 650 warning",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/2/value","value":600}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"tests.2.value","message":"P64 摩擦轮目标转速低于 650，可能带不动摩擦轮，观察不到有效结论","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_missing_drive",
                note = "启用项缺驱动类型",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/0/drive_type","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"tests.0.drive_type","message":"P60 驱动类型尚未选择","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_friction_on_p60",
                note = "只有 P64/P66 支持摩擦轮",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/0/drive_type","value":"friction"},{"op":"set","path":"config/tests/0/value","value":600}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"tests.0.drive_type","message":"只有 P64/P66 支持摩擦轮","stepId":"tests"},{"severity":"warning","kind":"invalid","fieldPath":"tests.0.value","message":"P60 摩擦轮目标转速低于 650，可能带不动摩擦轮，观察不到有效结论","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_motor_value_boundary",
                note = "电机速度下界合法",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/0/value","value":-10000}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_ppq_max",
                note = "PPQ 上界合法",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/ticks_per_quarter","value":32767}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_overlap_highest",
                note = "重叠按「取高音」裁决 warning",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/overlap_mode","value":"highest"},{"op":"set","path":"config/notes","value":[{"id":"a","pitch":60,"start_tick":0,"duration_ticks":960},{"id":"b","pitch":72,"start_tick":480,"duration_ticks":960}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"music.notes","message":"检测到 1 处音符重叠，将按「取高音」只发声一个；可在钢琴卷帘工具栏调整重叠处理","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_overlap_lowest_no_interrupt",
                note = "重叠按「取低音」且不打断",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/overlap_mode","value":"lowest"},{"op":"set","path":"config/new_note_interrupts","value":false},{"op":"set","path":"config/notes","value":[{"id":"a","pitch":72,"start_tick":0,"duration_ticks":480},{"id":"b","pitch":60,"start_tick":240,"duration_ticks":480},{"id":"c","pitch":65,"start_tick":300,"duration_ticks":120}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"music.notes","message":"检测到 1 处音符重叠，将按「取低音」只发声一个；可在钢琴卷帘工具栏调整重叠处理","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_tempo_order",
                note = "速度事件重复 tick",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/tempo_events","value":[{"tick":0,"microseconds_per_quarter":500000},{"tick":0,"microseconds_per_quarter":400000}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.tempo_events","message":"速度事件必须按 tick 严格递增且不能重复","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_time_signature_bad",
                note = "拍号分母非二次幂",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/time_signature_events","value":[{"tick":0,"numerator":4,"denominator":3}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.time_signature_events.0","message":"拍号必须使用正分子和 1–64 的二次幂分母","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_time_signature_ok",
                note = "拍号分母 64 合法",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/time_signature_events","value":[{"tick":0,"numerator":4,"denominator":64}]}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_duration_exact_20min",
                note = "总时长正好 20 分钟（允许）",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/notes","value":[{"id":"a","pitch":60,"start_tick":0,"duration_ticks":1152000}]}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_duration_over_20min",
                note = "总时长超过 20 分钟",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/notes","value":[{"id":"a","pitch":60,"start_tick":0,"duration_ticks":1152001}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.notes","message":"音乐总时长不能超过 20 分钟","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_tempo_max_micros",
                note = "速度事件微秒上界合法",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/tempo_events","value":[{"tick":0,"microseconds_per_quarter":16777215}]}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_pitch_127",
                note = "音高上界合法",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/notes","value":[{"id":"a","pitch":127,"start_tick":0,"duration_ticks":1}]}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_mode_count_5",
                note = "模式数量越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/mode_count","value":5}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.count","message":"模式数量必须在 1–4 之间","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_modes_insufficient",
                note = "模式配置数量不足",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/mode_count","value":3}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes","message":"模式配置数量不足","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_switch_missing",
                note = "循环切换缺按键",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/mode_switch_key","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.switch_key","message":"模式切换按键尚未选择","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_switch_dup_direct",
                note = "直接切换按键重复",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/switch_strategy","value":"direct"},{"op":"set","path":"config/mode_keys","value":["E","E"]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.keys.1","message":"模式切换按键不能重复","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_switch_non_digital",
                note = "直接切换只能用数字按键",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/switch_strategy","value":"direct"},{"op":"set","path":"config/mode_keys","value":["E","X"]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.keys.1","message":"模式切换只能使用数字按键","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_switch_lc_sprint",
                note = "LC 被底盘冲刺占用",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/switch_strategy","value":"direct"},{"op":"set","path":"config/mode_keys","value":["E","LC"]},{"op":"set","path":"config/chassis/sprint_enabled","value":true},{"op":"set","path":"config/chassis/sprint_speed","value":9000}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.keys.1","message":"LC 已用于底盘冲刺，不能同时作为模式切换按键","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_preserve_chassis_disabled",
                note = "未启用底盘时不能保留底盘控制",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/enabled","value":false}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.preserve_chassis","message":"未启用底盘控制时不能保留底盘控制","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_sensitivity_range",
                note = "舵机灵敏度绝对值上限",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/parameter","value":30}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.parameter","message":"舵机灵敏度绝对值必须大于 0 且不超过 20，正负表示方向","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_sensitivity_decimals",
                note = "舵机灵敏度最多两位小数",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/parameter","value":2.555}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.parameter","message":"舵机灵敏度最多保留两位小数","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_bad_mode",
                note = "控制方式与输入类型/角色不匹配",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/1/mode","value":"incremental"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.1.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_mp03_friction",
                note = "主控板摩擦轮安全栈要求满油转速",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/MP03","value":"friction"},{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"MP03","mode":"frictionToggle","parameter":50}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.friction_max_duties.MP03","message":"MP03 摩擦轮满油转速尚未填写","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_old_friction_mixed",
                note = "同一配置混用旧摩擦轮控制",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/2/mode","value":"direct"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.mode","message":"同一配置中摩擦轮脚不能混用旧控制方式","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_old_friction_only",
                note = "无摩擦轮安全栈时旧控制方式只 warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions","value":[{"input_kind":"remote","key":"A","output_kind":"pin","pin":"P64","mode":"direct","parameter":500}]},{"op":"set","path":"config/modes/1/actions","value":[{"input_kind":"remote","key":"LX","output_kind":"pin","pin":"P60","mode":"incremental","parameter":20},{"input_kind":"remote","key":"D","output_kind":"pin","pin":"P62","mode":"direct","parameter":-45}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.0.mode","message":"摩擦轮脚上的旧控制方式直接写转速，不受安全斜坡保护","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_servo_angle_widened",
                note = "中位 60 时舵机动作角度放宽到 -150–90",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/servo_mids/P60","value":60},{"op":"set","path":"config/modes/0/actions/0","value":{"input_kind":"remote","key":"A","output_kind":"pin","pin":"P60","mode":"direct","parameter":-151}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.parameter","message":"舵机角度必须在 -150–90 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_preserve_lx",
                note = "保留底盘控制时 LX 不能用于动作",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"LX","output_kind":"pin","pin":"P60","mode":"incremental","parameter":20}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"当前模式保留底盘控制，LX/LY 不能用于动作","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"P60 在本模式被多行输出，摇杆行/表达式行每周期都会覆盖其他行的结果","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_servo_clobber_warning",
                note = "舵机多行输出 clobber warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"LX","output_kind":"pin","pin":"P60","mode":"direct","parameter":0}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"当前模式保留底盘控制，LX/LY 不能用于动作","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"P60 在本模式被多行输出，摇杆行/表达式行每周期都会覆盖其他行的结果","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_motor_clobber_warning",
                note = "电机多行输出 clobber warning（含未启用底盘保留警告）",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/enabled","value":false},{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"A","output_kind":"pin","pin":"P77","mode":"direct","parameter":100}},{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"LX","output_kind":"pin","pin":"P77","mode":"speed","parameter":100}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.preserve_chassis","message":"未启用底盘控制时不能保留底盘控制","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"该按键已被本模式第 1 行使用，两行动作会同时生效","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.5.key","message":"当前模式保留底盘控制，LX/LY 不能用于动作","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.5.pin","message":"P77 在本模式被多行输出，行序在后的赋值会覆盖前面的结果","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_duty_range",
                note = "动作表档位 duty 越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":3,"wrap":true,"rows":[{"pin":"P74","values":[10,20,30000]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.values.2","message":"第 3 档 duty必须在 -10000–10000 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_wrap_false",
                note = "只有下一档键时必须开启越界重复",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","prev_key":null,"steps":2,"wrap":false,"rows":[{"pin":"P74","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.wrap","message":"只有下一档键时必须开启越界重复","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_unknown_pin",
                note = "动作表未知引脚",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P99","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.pin","message":"未知引脚 P99","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_friction_pin",
                note = "摩擦轮脚不能放进动作表",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P66","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.pin","message":"P66 是摩擦轮引脚，必须用摩擦轮控制方式，不能放进动作表","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.pin","message":"引脚 P66 已被本模式动作行使用，不能再放进动作表","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_unused_pin",
                note = "未启用引脚不能放动作表",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P77","value":"unused"},{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P77","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.pin_roles.P77","message":"P77 已用于底盘，输出角色必须是电机","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.pin","message":"P77 未启用，不能用于动作表","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_servo_travel_limit",
                note = "舵机逆时针限幅超出行程",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/servo_mids/P60","value":60},{"op":"set","path":"config/pwm/servo_max_limits/P60","value":40}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.servo_max_limits.P60","message":"P60 舵机逆时针限幅必须在 0–30 之间","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_duty_range",
                note = "摩擦轮满油转速越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/friction_max_duties/P64","value":900}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.friction_max_duties.P64","message":"P64 摩擦轮满油转速必须在 500–800 之间","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_main_servo_unused",
                note = "主控板显式未使用",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/MP03","value":"unused"}]""",
                issues = """[]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_pwmb_mismatch",
                note = "PWMB 上摩擦轮需 50Hz + 角色频率不匹配 warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P74","value":"friction"},{"op":"set","path":"config/pwm/friction_max_duties/P74","value":700},{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P74","mode":"frictionToggle","parameter":50}}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P74","message":"P74 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"pwm.pwmb","message":"使用摩擦轮控制时 PWMB 必须为 50Hz","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"P74 已被底盘电机占用","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_chassis_pin_role_not_motor",
                note = "底盘脚角色必须是电机",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P74","value":"servo"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.pin_roles.P74","message":"P74 已用于底盘，输出角色必须是电机","stepId":"pwm"},{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P74","message":"P74 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"error","kind":"required","fieldPath":"pwm.servo_mids.P74","message":"P74 舵机中位偏移尚未填写","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_variable_space",
                note = "变量名首尾空格",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":" v2","expression":"1"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.variable","message":"变量名首尾不能有空格","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_variable_empty",
                note = "变量名空",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":"","expression":"1"}}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.1.actions.3.variable","message":"变量名尚未选择","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_expression_undefined",
                note = "表达式引用未定义变量",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":"x","expression":"y + 1"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.expression","message":"未定义变量 \"y\"","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_chassis_occupied",
                note = "底盘占用引脚不能做动作输出",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P74","mode":"direct","parameter":100}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"P74 已被底盘电机占用","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_sprint_required_null",
                note = "启用冲刺但冲刺速度未填",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/sprint_enabled","value":true}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"chassis.sprint_speed","message":"冲刺速度尚未填写","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"required","fieldPath":"chassis.sprint_speed","message":"冲刺速度尚未填写","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_chassis_illegal_io",
                note = "底盘轮子使用非法 IO 组合",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/left_front/pin","value":"P99 P98"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"左前轮使用了非法 IO","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"左前轮使用了非法 IO","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_chassis_same_side_shared_dir_diff",
                note = "同侧共用 IO 但方向不同 warning + PWMA warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/left_front/pin","value":"P62 P63"},{"op":"set","path":"config/chassis/left_front/direction","value":"forward"},{"op":"set","path":"config/chassis/left_rear/pin","value":"P62 P63"},{"op":"set","path":"config/chassis/left_rear/direction","value":"reverse"}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_front.direction","message":"左侧两轮共用 IO 但方向不同，实际只有最后写入的方向生效","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_rear.direction","message":"左侧两轮共用 IO 但方向不同，实际只有最后写入的方向生效","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"左前轮位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_rear.pin","message":"左后轮位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_front.direction","message":"左侧两轮共用 IO 但方向不同，实际只有最后写入的方向生效","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_rear.direction","message":"左侧两轮共用 IO 但方向不同，实际只有最后写入的方向生效","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"左前轮位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"remote"},{"severity":"warning","kind":"invalid","fieldPath":"chassis.left_rear.pin","message":"左后轮位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "inf_servo_mid_out_of_range",
                note = "舵机归中偏移越界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw/0/mid_offset","value":91}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.mid_offset","message":"Yaw 归中偏移必须在 -90–90 之间","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_servo_cw_limit",
                note = "顺时针限幅超出行程",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw/0/mid_offset","value":60},{"op":"set","path":"config/yaw/0/min_limit","value":-151}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.max_limit","message":"Yaw 逆时针限幅必须在 0–30 之间","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.min_limit","message":"Yaw 顺时针限幅必须在 0–150 之间","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_friction_level_step",
                note = "摩擦轮油门步长下界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_level_step","value":0}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.friction_level_step","message":"摩擦轮油门步长必须在 1–100 之间","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_reverse_key_axis",
                note = "反向拨弹键不能是摇杆轴",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/reverse_feed_key","value":"LX"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.reverse_feed_key","message":"反向拨弹键必须使用数字按键，不能使用摇杆轴","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_friction_key_missing",
                note = "摩擦轮开关键未选",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_key","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"controls.friction_key","message":"摩擦轮开关键尚未选择","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_pitch_yaw_share_pin",
                note = "Yaw 与 Pitch 共用 MP03",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw/0/pin","value":"MP03"}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.pin","message":"MP03 同时被 Yaw 轴、Pitch 轴 占用","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.pitch.0.pin","message":"MP03 同时被 Yaw 轴、Pitch 轴 占用","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_trigger_time_upper",
                note = "拨弹时长上界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/trigger_time_ms","value":65536}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.trigger_time_ms","message":"拨弹时长必须在 0–65535 之间","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"controls.trigger_time_ms","message":"拨弹时间过长，单发期间底盘和云台会失去响应","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_dual_actuator_servo2",
                note = "双舵机执行器路径与限幅",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw","value":[{"drive":"servo","pin":"MP74","direction":"forward","mid_offset":0,"min_limit":-60,"max_limit":60},{"drive":"servo","pin":"P62","direction":"forward","mid_offset":30,"min_limit":-30,"max_limit":60}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_value_missing",
                note = "电机项速度未填",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/0/value","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"tests.0.value","message":"P60 电机速度尚未填写","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_friction_range",
                note = "摩擦轮目标转速越界",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/2/value","value":900}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"tests.2.value","message":"P64 摩擦轮目标转速必须在 500–800 之间","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "debug_servo_value_missing",
                note = "舵机项角度未填",
                kind = "debug",
                base = "template",
                patch = """[{"op":"set","path":"config/tests/8/value","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"tests.8.value","message":"MP03 舵机角度尚未填写","stepId":"tests"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_time_sig_order",
                note = "拍号事件 tick 不递增",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/time_signature_events","value":[{"tick":0,"numerator":4,"denominator":4},{"tick":0,"numerator":3,"denominator":4}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.time_signature_events","message":"拍号事件必须按 tick 严格递增且不能重复","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_tempo_negative_tick",
                note = "速度事件 tick 为负",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/tempo_events","value":[{"tick":-1,"microseconds_per_quarter":500000}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.tempo_events","message":"速度事件必须从 tick 0 开始","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_denominator_128",
                note = "拍号分母超过 64",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/time_signature_events","value":[{"tick":0,"numerator":4,"denominator":128}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.time_signature_events.0","message":"拍号必须使用正分子和 1–64 的二次幂分母","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_tempo_micros_zero",
                note = "速度事件微秒下界",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/tempo_events","value":[{"tick":0,"microseconds_per_quarter":0}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.tempo_events.0","message":"速度事件超出标准 MIDI 范围","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_note_id_empty",
                note = "音符 ID 为空",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/notes","value":[{"id":"","pitch":60,"start_tick":0,"duration_ticks":480}]}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"music.notes.0.id","message":"音符 ID 不能为空或重复","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "music_overlap_two_regions",
                note = "两处离散重叠",
                kind = "music",
                base = "template",
                patch = """[{"op":"set","path":"config/notes","value":[{"id":"a","pitch":60,"start_tick":0,"duration_ticks":480},{"id":"b","pitch":64,"start_tick":240,"duration_ticks":480},{"id":"c","pitch":67,"start_tick":960,"duration_ticks":480},{"id":"d","pitch":72,"start_tick":1200,"duration_ticks":480}]}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"music.notes","message":"检测到 2 处音符重叠，将按「取最近音阶」只发声一个；可在钢琴卷帘工具栏调整重叠处理","stepId":"music"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_switch_strategy_missing",
                note = "多模式未选切换策略",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/switch_strategy","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.switch_strategy","message":"模式切换策略尚未选择","stepId":"strategy"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_servo_min_limit",
                note = "舵机顺时针限幅越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/servo_min_limits/P60","value":-91}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.servo_min_limits.P60","message":"P60 舵机顺时针限幅必须在 0–90 之间","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_pin_role_motor_on_p64",
                note = "P64 不支持电机角色 + 摩擦轮动作失效",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P64","value":"motor"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.pin_roles.P64","message":"P64 不支持平滑电机","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.pin","message":"摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.1.pin","message":"摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.1.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_pwma_friction_hz",
                note = "PWMA 上摩擦轮需 50Hz + 角色频率不匹配",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pwma","value":"hz10000"}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P60","message":"P60 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P62","message":"P62 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P64","message":"P64 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P66","message":"P66 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"pwm.pwma","message":"使用摩擦轮控制时 PWMA 必须为 50Hz","stepId":"pwm"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_toggle_zero",
                note = "摩擦轮目标油门越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/2/parameter","value":0}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.parameter","message":"目标油门 %必须在 1–100 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_step_zero",
                note = "摩擦轮单次油门不能为 0",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/3/parameter","value":0}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.3.parameter","message":"单次油门不能为 0，用正负表示加/减","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_incremental_zero_warning",
                note = "舵机增量为 0 warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/1/actions/0/parameter","value":0}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"modes.1.actions.0.parameter","message":"舵机增量为 0，该动作不会产生变化","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_incremental_big_warning",
                note = "单次增量偏大 warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/1/actions/0/parameter","value":40}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"modes.1.actions.0.parameter","message":"单次增量偏大，建议使用 −30–30°","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_single_parameter_null",
                note = "舵机灵敏度未填",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/parameter","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.actions.0.parameter","message":"舵机灵敏度尚未填写","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_mode_null",
                note = "控制方式未选",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/mode","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.actions.0.mode","message":"控制方式尚未选择","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_pin_output_variable",
                note = "引脚输出不能填变量名",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/variable","value":"v"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.variable","message":"引脚输出不能填写变量名","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_pin_output_expression",
                note = "遥控行不能填表达式",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/expression","value":"1"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.expression","message":"只有输入为未指定时才能填写表达式","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_variable_output_with_pin",
                note = "变量输出不能同时选引脚",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":"v","pin":"P60","expression":"1"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.pin","message":"变量输出不能同时选择引脚","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_expression_row_mode",
                note = "表达式行不使用控制方式",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":"v","expression":"1","mode":"direct"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.mode","message":"表达式行不使用控制方式","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_expression_row_parameter",
                note = "表达式行不使用参数",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"integer","variable":"v","expression":"1","parameter":1}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.parameter","message":"表达式行不使用参数","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_expression_on_friction_pin",
                note = "摩擦轮脚不能用表达式",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"pin","pin":"P64","expression":"1"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.pin","message":"摩擦轮脚不能使用表达式，请使用摩擦轮专用控制方式","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.1.actions.3.pin","message":"P64 在本模式被多行输出，行序在后的赋值会覆盖前面的结果","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_expression_invalid_pin",
                note = "表达式行动作输出无效",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"unspecified","output_kind":"pin","pin":"P99","expression":"1"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.pin","message":"动作输出无效","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_switch_key_conflict",
                note = "动作输入与模式切换按键冲突",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"E","output_kind":"pin","pin":"P60","mode":"direct","parameter":100}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"动作输入与模式切换按键冲突","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"舵机角度必须在 -90–90 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_unused_pin",
                note = "未使用引脚不能作为动作输出",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P60","value":"unused"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.0.pin","message":"P60 已标记为未使用，不能作为动作输出","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.0.pin","message":"P60 已标记为未使用，不能作为动作输出","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_axis_button",
                note = "摇杆油门只能使用摇杆轴输入",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P64","mode":"frictionAxis","parameter":50}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"摇杆油门只能使用摇杆轴输入","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_toggle_axis",
                note = "启停/单次/持续只能使用数字按键",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"RY","output_kind":"pin","pin":"P64","mode":"frictionToggle","parameter":50}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"启停/单次/持续只能使用数字按键输入","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_on_servo",
                note = "摩擦轮专用方式只能用于摩擦轮角色",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P60","mode":"frictionToggle","parameter":50}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_steps_range",
                note = "档位数越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":9,"wrap":true,"rows":[{"pin":"P74","values":[1,2,3,4,5,6,7,8,9]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.steps","message":"档位数必须在 2–8 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_key_missing",
                note = "动作表下一档键未选",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":null,"steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.action_tables.0.key","message":"下一档键尚未选择","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_rows_empty",
                note = "动作表没有输出行",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[]}}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.action_tables.0.rows","message":"动作表至少需要一行输出","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_value_null",
                note = "动作表档位值未填",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,null]}]}}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.action_tables.0.rows.0.values.1","message":"第 2 档尚未填写","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_duplicate_key_tables",
                note = "按键被本模式其他动作表使用",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,20]}]}},{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P75","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.1.key","message":"按键 ↑ 已被本模式其他动作表使用","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_servo_angle",
                note = "动作表舵机档位按两侧行程校验",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P74","value":"servo"},{"op":"set","path":"config/pwm/servo_mids/P74","value":60},{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[-151,10]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.pin_roles.P74","message":"P74 已用于底盘，输出角色必须是电机","stepId":"pwm"},{"severity":"warning","kind":"invalid","fieldPath":"pwm.pin_roles.P74","message":"P74 的输出角色与所在 PWM 组频率不匹配","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.0.values.0","message":"第 1 档角度必须在 -150–90 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_action_motor_param_range",
                note = "电机控制参数越界（含未启用底盘保留警告）",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/enabled","value":false},{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"remote","key":"LX","output_kind":"pin","pin":"P77","mode":"speed","parameter":10001}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.preserve_chassis","message":"未启用底盘控制时不能保留底盘控制","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.parameter","message":"电机控制参数必须在 0–10000 之间","stepId":"mappings"},{"severity":"warning","kind":"invalid","fieldPath":"modes.1.actions.3.key","message":"该按键已被本模式第 1 行使用，两行动作会同时生效","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_variable_row_with_remote_mode",
                note = "遥控输入的变量输出行不使用控制方式",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"remote","key":"A","output_kind":"integer","variable":"v","mode":"direct"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.mode","message":"变量赋值行不使用控制方式","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_variable_row_with_remote_parameter",
                note = "遥控输入的变量输出行不使用参数",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/1/actions","value":{"input_kind":"remote","key":"A","output_kind":"integer","variable":"v","parameter":1}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.3.parameter","message":"变量赋值行不使用参数","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_pin_output_variable",
                note = "摩擦轮专用控制方式必须输出到引脚",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P64","mode":"frictionToggle","parameter":50,"variable":"v"}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.variable","message":"引脚输出不能填写变量名","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.pin","message":"摩擦轮专用控制方式必须输出到引脚","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_sensitivity_fast_warning",
                note = "舵机角度变化速度过快 warning",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/parameter","value":15}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"modes.0.actions.0.parameter","message":"舵机角度变化速度可能过快","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_key_used_by_action",
                note = "动作表按键与本模式动作行冲突",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P60","mode":"direct","parameter":100}},{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"舵机角度必须在 -90–90 之间","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.key","message":"按键 ↑ 已被本模式动作行使用，不能同时作为下一档键","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_duplicate_row_pin",
                note = "同一动作表内引脚重复",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,20]},{"pin":"P74","values":[30,40]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.rows.1.pin","message":"引脚 P74 在本模式动作表里重复出现","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_table_prev_key_non_digital",
                note = "上一档键不能是摇杆轴",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/action_tables","value":{"key":"↑","prev_key":"RY","steps":2,"wrap":true,"rows":[{"pin":"P74","values":[10,20]}]}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.action_tables.0.prev_key","message":"上一档键必须是数字按键","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_friction_key_labels",
                note = "摩擦轮增速/减速键未选文案",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_up_key","value":null},{"op":"set","path":"config/friction_down_key","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"controls.friction_up_key","message":"摩擦轮增速键尚未选择","stepId":"controls"},{"severity":"error","kind":"required","fieldPath":"controls.friction_down_key","message":"摩擦轮减速键尚未选择","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_pin_role_jitter_on_p64",
                note = "P64 不支持抖动电机 + 摩擦轮动作失效",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/pwm/pin_roles/P64","value":"jitterMotor"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"pwm.pin_roles.P64","message":"P64 不支持抖动电机","stepId":"pwm"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.pin","message":"摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.2.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.1.pin","message":"摩擦轮专用控制方式只能用于角色为摩擦轮的输出引脚","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.1.actions.1.mode","message":"控制方式与输入类型或 IO 输出角色不匹配","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_step_non_integer",
                note = "动作参数必须为整数",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/3/parameter","value":2.5}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.3.parameter","message":"单次油门 %必须为整数","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_continuous_zero",
                note = "持续油门不能为 0",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P66","mode":"frictionContinuous","parameter":0}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"持续油门不能为 0，用正负表示加/减","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_axis_param0",
                note = "摇杆油门 %/秒 下界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"RY","output_kind":"pin","pin":"P64","mode":"frictionAxis","parameter":0}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"摇杆油门 %/秒必须在 1–100 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_mode_and_parameter_null",
                note = "控制方式与动作参数都未填",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/modes/0/actions/0/mode","value":null},{"op":"set","path":"config/modes/0/actions/0/parameter","value":null}]""",
                issues = """[{"severity":"error","kind":"required","fieldPath":"modes.0.actions.0.mode","message":"控制方式尚未选择","stepId":"mappings"},{"severity":"error","kind":"required","fieldPath":"modes.0.actions.0.parameter","message":"动作参数尚未选择","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_yaw_sensitivity_151",
                note = "云台灵敏度 >150 warning",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw_sensitivity","value":151}]""",
                issues = """[{"severity":"warning","kind":"invalid","fieldPath":"gimbal.yaw.sensitivity","message":"Yaw 灵敏度高于 150%，满杆时角度变化可能过快","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_servo_pin_hint",
                note = "舵机选了电机专用引脚（含提示文案）",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/yaw/0/pin","value":"P74"}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.pin","message":"Yaw 不能使用 P74：P74~P77 固定 10000Hz 仅供电机，舵机请选 P60/P62/P64/P66/MP03/MP74","stepId":"mechanism"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"},{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"P74 同时被 左前轮、Yaw 轴 占用","stepId":"remote"},{"severity":"error","kind":"invalid","fieldPath":"gimbal.yaw.0.pin","message":"P74 同时被 左前轮、Yaw 轴 占用","stepId":"mechanism"}]""",
                remoteIssues = """[{"severity":"error","kind":"invalid","fieldPath":"chassis.left_front.pin","message":"P74 同时被 左前轮、Yaw 轴 占用","stepId":"remote"}]""",
            ),
            BoundaryScenario(
                name = "eng_action_lc_sprint",
                note = "LC 已用于底盘冲刺，不能同时作为动作输入",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"set","path":"config/chassis/sprint_enabled","value":true},{"op":"set","path":"config/chassis/sprint_speed","value":9000},{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"LC","output_kind":"pin","pin":"P60","mode":"direct","parameter":100}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"舵机角度必须在 -90–90 之间","stepId":"mappings"},{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.key","message":"LC 已用于底盘冲刺，不能同时作为动作输入","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "inf_friction_p66_duty",
                note = "P66 摩擦轮最大转速越界",
                kind = "infantry",
                base = "template",
                patch = """[{"op":"set","path":"config/friction_p66_max_duty","value":900}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"controls.friction_p66_max_duty","message":"P66 摩擦轮最大转速必须在 500–800 之间","stepId":"controls"},{"severity":"warning","kind":"invalid","fieldPath":"mechanism.feeder_pin","message":"拨弹电机位于固定 50Hz 的 PWMA，电机可能一卡一卡","stepId":"mechanism"}]""",
                remoteIssues = """[]""",
            ),
            BoundaryScenario(
                name = "eng_friction_continuous_range",
                note = "持续油门 %/秒 越界",
                kind = "engineer",
                base = "template",
                patch = """[{"op":"append","path":"config/modes/0/actions","value":{"input_kind":"remote","key":"↑","output_kind":"pin","pin":"P66","mode":"frictionContinuous","parameter":200}}]""",
                issues = """[{"severity":"error","kind":"invalid","fieldPath":"modes.0.actions.4.parameter","message":"持续油门 %/秒必须在 -100–100 之间","stepId":"mappings"}]""",
                remoteIssues = """[]""",
            ),
        )
    }
}
