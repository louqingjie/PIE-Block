package asia.pieblock.core.validation

import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.IssueSeverity
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asObjectOrNull
import asia.pieblock.core.model.jsonArray
import asia.pieblock.core.model.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 语义用例：模型直接构造（绕开 `fromJson` 的宽松修正，例如调试序列缺引脚会被
 * `DebugConfig.fromJson` 补齐十引脚），以及 `MusicTimeline` / `ValidationResult`
 * 的行为锁定。
 *
 * 期望值以内嵌 JSON 保存：由 Dart oracle（`ProjectValidator.validate(config)` 与
 * `pieblock_core/lib/src/music.dart` 的 `MusicTimeline`）在开发期生成。golden 资源
 * 目录由 task-1 的 exporter 统一维护，本任务写入范围只到 `src/test/kotlin`。
 */
class ValidationSemanticsTest {
    @Test
    fun modelConstructedCasesMatchDartOracle() {
        val cases = listOf(
            ModelCase(
                name = "debug_empty_sequence",
                note = "空调试序列：required + 固定十引脚",
                config = { DebugConfig(emptyList()) },
                expectedIssues = """[{"severity":"error","kind":"required","fieldPath":"tests","message":"至少启用一个调试项目","stepId":"tests"},{"severity":"error","kind":"invalid","fieldPath":"tests","message":"调试序列必须包含全部十个固定引脚","stepId":"tests"}]""",
            ),
            ModelCase(
                name = "debug_missing_last_pin",
                note = "缺最后一个引脚的调试序列",
                config = { DebugConfig(debugItems(includeLast = false)) },
                expectedIssues = """[{"severity":"error","kind":"invalid","fieldPath":"tests","message":"调试序列必须包含全部十个固定引脚","stepId":"tests"}]""",
            ),
            ModelCase(
                name = "debug_all_valid_model",
                note = "模型构造的完整合法调试序列",
                config = { DebugConfig(debugItems(includeLast = true)) },
                expectedIssues = """[]""",
            ),
            ModelCase(
                name = "infantry_empty_actuators",
                note = "云台执行器列表为空",
                config = { InfantryConfig(yawActuators = emptyList(), pitchActuators = emptyList()) },
                expectedIssues = """[{"severity":"error","kind":"required","fieldPath":"remote.channel","message":"遥控器通道号尚未填写","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"remote.deadzone","message":"摇杆死区尚未填写","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.normal_speed","message":"普通速度尚未填写","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.left_front.pin","message":"左前轮 IO尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.left_front.direction","message":"左前轮方向尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.left_rear.pin","message":"左后轮 IO尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.left_rear.direction","message":"左后轮方向尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.right_front.pin","message":"右前轮 IO尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.right_front.direction","message":"右前轮方向尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.right_rear.pin","message":"右后轮 IO尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"chassis.right_rear.direction","message":"右后轮方向尚未选择","stepId":"remote"},{"severity":"error","kind":"required","fieldPath":"mechanism.feeder_pin","message":"拨弹电机 IO尚未选择","stepId":"mechanism"},{"severity":"error","kind":"required","fieldPath":"mechanism.feeder_direction","message":"拨弹电机方向尚未选择","stepId":"mechanism"},{"severity":"error","kind":"required","fieldPath":"controls.arrow_behavior","message":"方向键用途尚未选择","stepId":"controls"},{"severity":"error","kind":"required","fieldPath":"controls.feed_mode","message":"拨弹模式尚未选择","stepId":"controls"},{"severity":"error","kind":"required","fieldPath":"controls.trigger_key","message":"扳机键尚未选择","stepId":"controls"},{"severity":"error","kind":"required","fieldPath":"controls.trigger_speed","message":"拨弹速度尚未填写","stepId":"controls"},{"severity":"error","kind":"required","fieldPath":"controls.friction_mode","message":"摩擦轮类型尚未选择","stepId":"controls"}]""",
            ),
            ModelCase(
                name = "debug_invalid_pin_model",
                note = "模型构造的非法调试引脚",
                config = { DebugConfig(debugItems(includeLast = true) + DebugTestItem(pin = "P99", enabled = true, driveType = DebugDriveType.Motor, value = 0)) },
                expectedIssues = """[{"severity":"error","kind":"invalid","fieldPath":"tests.10.pin","message":"调试引脚无效","stepId":"tests"}]""",
            ),
            ModelCase(
                name = "music_overlap_nearest_chord",
                note = "三音和弦按取最近音阶裁决",
                config = { MusicConfig(notes = chordNotes()) },
                expectedIssues = """[{"severity":"warning","kind":"invalid","fieldPath":"music.notes","message":"检测到 1 处音符重叠，将按「取最近音阶」只发声一个；可在钢琴卷帘工具栏调整重叠处理","stepId":"music"}]""",
            ),
        )
        for (case in cases) {
            val result = ProjectValidator.validate(case.config())
            val actual = result.issues.map { it.toJsonValue() }
            val expected = expectedIssues(case.expectedIssues, case.name)
            assertEquals(expected, actual, "${case.name}（${case.note}）: 与 Dart oracle 不一致")
        }
    }

    @Test
    fun musicOverlapWarningUsesConfiguredModeLabel() {
        val lowest = ProjectValidator.validate(chordNotesConfig(MusicOverlapMode.Lowest))
        assertEquals(1, lowest.issues.size, "和弦取低音应只有 1 条重叠提醒")
        assertEquals(
            "检测到 1 处音符重叠，将按「取低音」只发声一个；可在钢琴卷帘工具栏调整重叠处理",
            lowest.issues.single().message,
        )
        assertEquals(IssueSeverity.Warning, lowest.issues.single().severity)
        assertEquals("music.notes", lowest.issues.single().fieldPath)
    }

    @Test
    fun validationResultExposesCountsAndJson() {
        // 合法调试序列：没有任何问题。
        val clean = ProjectValidator.validate(DebugConfig(debugItems(includeLast = true)))
        assertTrue(clean.ok, "合法调试序列应无问题")
        assertEquals(0, clean.errorCount)
        assertEquals(0, clean.warningCount)
        assertFalse(clean.hasErrors)
        assertEquals(emptyList(), clean.remoteIssues, "调试工程没有 remote 步骤问题")
        val cleanJson = clean.toJson()
        assertEquals(listOf("issues", "remoteIssues"), cleanJson.keys(), "结果 JSON 键")
        assertEquals(0, cleanJson["issues"].asArrayOrNull()?.items?.size)
        assertEquals(0, cleanJson["remoteIssues"].asArrayOrNull()?.items?.size)

        // 默认步兵工程：有 required 错误；remoteIssues 是 stepId == remote 的子集。
        val infantry = ProjectValidator.validate(ProjectDocument.create(ProjectKind.Infantry))
        assertTrue(infantry.hasErrors, "默认步兵工程应有错误")
        assertEquals(infantry.issues.size, infantry.errorCount + infantry.warningCount)
        assertEquals(
            infantry.issues.filter { it.stepId == "remote" },
            infantry.remoteIssues,
            "remoteIssues 应是 stepId == remote 的子集",
        )
        val infantryJson = infantry.toJson()
        assertEquals(
            infantry.issues.map { it.toJsonValue() },
            infantryJson["issues"].asArrayOrNull()!!.items.map { it.asObjectOrNull()!! },
        )
        assertEquals(
            infantry.remoteIssues.map { it.toJsonValue() },
            infantryJson["remoteIssues"].asArrayOrNull()!!.items.map { it.asObjectOrNull()!! },
        )
    }

    @Test
    fun validateDocumentOverloadDelegatesToConfig() {
        val document = ProjectDocument.create(ProjectKind.Engineer)
        assertEquals(ProjectValidator.validate(document.config), ProjectValidator.validate(document))
        assertEquals(
            ProjectValidator.validate(document).toJson(),
            ProjectValidator.validateToJson(document),
        )
    }

    @Test
    fun musicTimelineMatchesDartOracle() {
        val cases = listOf(
            TimelineCase(
                name = "chord_nearest",
                note = "和弦取最高音（nearest 无参照）",
                config = { MusicConfig(notes = chordNotes()) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"c","pitch":70,"startTick":0,"endTick":480}],"segments":[{"pitch":70,"durationMs":500}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "adjacent_same_pitch",
                note = "相邻同音高片段合并",
                config = { MusicConfig(notes = listOf(note("a", 60, 0, 480), note("b", 60, 480, 480))) },
                expected = """{"overlapCount":0,"spans":[{"noteId":"a","pitch":60,"startTick":0,"endTick":480},{"noteId":"b","pitch":60,"startTick":480,"endTick":960}],"segments":[{"pitch":60,"durationMs":1000}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "chained_overlap",
                note = "连续重叠算一处",
                config = { MusicConfig(notes = listOf(note("a", 60, 0, 960), note("b", 65, 480, 240), note("c", 70, 720, 240))) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"a","pitch":60,"startTick":0,"endTick":480},{"noteId":"b","pitch":65,"startTick":480,"endTick":720},{"noteId":"c","pitch":70,"startTick":720,"endTick":960}],"segments":[{"pitch":60,"durationMs":500},{"pitch":65,"durationMs":250},{"pitch":70,"durationMs":250}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "lowest_no_interrupt",
                note = "取低音且不打断时后来者接管",
                config = { MusicConfig(notes = listOf(note("a", 72, 0, 480), note("b", 60, 240, 480)), overlapMode = MusicOverlapMode.Lowest, newNoteInterrupts = false) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"a","pitch":72,"startTick":0,"endTick":240},{"noteId":"b","pitch":60,"startTick":240,"endTick":720}],"segments":[{"pitch":72,"durationMs":250},{"pitch":60,"durationMs":500}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "nearest_no_interrupt_keeps",
                note = "取最近音阶且不打断时保持发声",
                config = { MusicConfig(notes = listOf(note("a", 60, 0, 480), note("b", 72, 240, 480)), overlapMode = MusicOverlapMode.Nearest, newNoteInterrupts = false) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"a","pitch":60,"startTick":0,"endTick":480}],"segments":[{"pitch":60,"durationMs":500}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "chord_highest",
                note = "和弦取最高音",
                config = { MusicConfig(notes = chordNotes(), overlapMode = MusicOverlapMode.Highest) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"c","pitch":70,"startTick":0,"endTick":480}],"segments":[{"pitch":70,"durationMs":500}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "chord_lowest",
                note = "和弦取最低音",
                config = { MusicConfig(notes = chordNotes(), overlapMode = MusicOverlapMode.Lowest) },
                expected = """{"overlapCount":1,"spans":[{"noteId":"a","pitch":60,"startTick":0,"endTick":480}],"segments":[{"pitch":60,"durationMs":500}],"micros":[0,250000,500000,1000000]}""",
            ),
            TimelineCase(
                name = "tempo_change",
                note = "速度事件改变片段时长",
                config = { MusicConfig(notes = listOf(note("a", 60, 480, 480)), tempoEvents = listOf(TempoEvent(0, 500000), TempoEvent(480, 250000))) },
                expected = """{"overlapCount":0,"spans":[{"noteId":"a","pitch":60,"startTick":480,"endTick":960}],"segments":[{"pitch":null,"durationMs":500},{"pitch":60,"durationMs":250}],"micros":[0,250000,500000,750000]}""",
            ),
        )
        for (case in cases) {
            val actual = timelineDump(case.config())
            val expected = JsonParser.parse(case.expected).asObjectOrNull()!!
            assertEquals(expected, actual, "${case.name}（${case.note}）: MusicTimeline 与 Dart 不一致")
        }
    }

    @Test
    fun staffNotationBudgetWarningIsKnownGap() {
        // Dart 在 `_music` 末尾还有五线谱固件预算提醒（依赖 staff_notation.buildStaffSong）：
        // 32769 个音符时 Dart 会多一条 warning：
        // "曲目较长：五线谱固件预计约占 754KB，接近 STC32G 低 64KB 应用区上限，建议缩短曲目或减少音符"。
        // core-music 尚未落地，本移植暂缺该提醒（与 Rust/TUI 移植的 TODO 一致）。
        val config = MusicConfig(
            notes = List(32769) { index -> MusicNote("n$index", 60, index * 2, 1) },
        )
        val result = ProjectValidator.validate(config)
        assertEquals(2, result.issues.size, "目前只有音符总数与片段数两条错误（预算提醒尚未移植）")
        assertEquals("MIDI 音符总数不能超过 32768", result.issues[0].message)
        assertEquals("生成片段不能超过 8192 个", result.issues[1].message)
    }

    // ------------------------------------------------------------------

    private fun chordNotes() = listOf(
        MusicNote("a", 60, 0, 480),
        MusicNote("b", 65, 0, 480),
        MusicNote("c", 70, 0, 480),
    )

    private fun chordNotesConfig(mode: MusicOverlapMode): MusicConfig =
        MusicConfig(notes = chordNotes(), overlapMode = mode)

    private fun note(id: String, pitch: Int, startTick: Int, durationTicks: Int) =
        MusicNote(id, pitch, startTick, durationTicks)

    private fun debugItems(includeLast: Boolean): List<DebugTestItem> {
        val items = mutableListOf<DebugTestItem>()
        for (pin in listOf("P60", "P62", "P64", "P66", "P74", "P75", "P76", "P77")) {
            items.add(DebugTestItem(pin = pin, enabled = true, driveType = DebugDriveType.Motor, value = 1000))
        }
        items.add(DebugTestItem(pin = "MP03", enabled = true, driveType = DebugDriveType.Servo, value = 0))
        if (includeLast) items.add(DebugTestItem(pin = "MP74", enabled = true, driveType = DebugDriveType.Servo, value = 0))
        return items
    }

    private fun expectedIssues(source: String, label: String): List<JsonObject> =
        JsonParser.parse(source).asArrayOrNull()
            ?.items
            ?.mapIndexed { index, item ->
                item.asObjectOrNull() ?: error("$label[$index]: 不是对象")
            }
            ?: error("$label: 不是数组")

    private fun timelineDump(config: MusicConfig): JsonObject {
        val spans = ValidationMusicTimeline.soundingSpans(config)
        val segments = ValidationMusicTimeline.segments(config)
        return jsonObject {
            put("overlapCount", ValidationMusicTimeline.overlapCount(config).toLong())
            putArray(
                "spans",
                spans.map { span ->
                    jsonObject {
                        put("noteId", span.noteId)
                        put("pitch", span.pitch.toLong())
                        put("startTick", span.startTick.toLong())
                        put("endTick", span.endTick.toLong())
                    }
                },
            )
            putArray(
                "segments",
                segments.map { segment ->
                    jsonObject {
                        putNullable("pitch", segment.pitch?.let { asia.pieblock.core.model.JsonInteger(it.toLong()) })
                        put("durationMs", segment.durationMs)
                    }
                },
            )
            putArray(
                "micros",
                listOf(0, 240, 480, 960).map { tick ->
                    asia.pieblock.core.model.JsonInteger(ValidationMusicTimeline.microsecondsAtTick(config, tick))
                },
            )
        }
    }

    private data class ModelCase(
        val name: String,
        val note: String,
        val config: () -> asia.pieblock.core.model.ProjectConfig,
        val expectedIssues: String,
    )

    private data class TimelineCase(
        val name: String,
        val note: String,
        val config: () -> MusicConfig,
        val expected: String,
    )
}
