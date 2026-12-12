package asia.pieblock.core.validation

import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ValidationIssue
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asObjectOrNull
import asia.pieblock.core.model.asStringOrNull
import asia.pieblock.core.model.intOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 消费 task-1 导出的 Dart golden（24 个场景）逐条对拍。
 *
 * golden 由 `pieblock-compose/tools/golden/bin/export_validation.dart` 用 Dart 实现
 * 生成：每个场景的 `issues` 是 Dart `ProjectValidator.validate(document.config)` 的
 * 全量结果，机器人工程额外给 `remoteIssues`（`stepId == "remote"` 子集）。
 * 这里把 golden 文档喂给 [ProjectDocument.fromJson]，再与 Dart 结果逐字段比较，
 * 用来保证 Kotlin 移植与 Dart 行为逐字一致（顺序也一致）。
 */
class ValidationGoldenTest {
    private val golden: JsonObject = loadGolden()

    @Test
    fun goldenContainsAllScenarios() {
        val cases = cases()
        assertEquals(24, cases.size, "golden 场景数应为 24")
        val names = cases.map { it.string("name") }
        assertEquals(names.size, names.toSet().size, "场景名不能重复：$names")
        assertTrue(
            names.containsAll(
                listOf(
                    "debug_default",
                    "debug_template",
                    "debug_format18_fixture",
                    "debug_bad_motor_value",
                    "debug_special_pins",
                    "debug_missing_pin",
                    "debug_unknown_pin",
                    "debug_invalid_drive",
                    "infantry_default",
                    "infantry_template",
                    "infantry_format22_fixture",
                    "infantry_bad_fields",
                    "infantry_chassis_conflicts",
                    "engineer_default",
                    "engineer_template",
                    "engineer_chassis_disabled",
                    "engineer_bad_pwm",
                    "engineer_bad_modes",
                    "engineer_variable_types",
                    "music_default",
                    "music_template",
                    "music_bad_notes",
                    "music_bad_events",
                    "music_long",
                ),
            ),
            "golden 场景集合与 exporter 不一致：$names",
        )
    }

    @Test
    fun issuesMatchDartGoldenExactly() {
        val cases = cases()
        var checkedIssues = 0
        var checkedRemoteIssues = 0
        for (case in cases) {
            val name = case.string("name")
            val documentJson = case["document"].asObjectOrNull()
            assertNotNull(documentJson, "$name: golden 缺少 document")
            val document = ProjectDocument.fromJson(documentJson)
            assertEquals(case.string("kind"), document.kind.wireName, "$name: 工程类型")
            assertEquals(case.intOrNull("sourceFormatVersion"), document.sourceFormatVersion, "$name: 源格式版本")

            val result = ProjectValidator.validate(document)
            val expectedIssues = issueList(case, "issues", name)
            assertEquals(expectedIssues.size, result.issues.size, "$name: issues 数量")
            for ((index, expected) in expectedIssues.withIndex()) {
                val actual = result.issues[index]
                assertEquals(expected, actual.toJsonValue(), "$name: issues[$index] 与 Dart 不一致（实际 $actual）")
                checkedIssues++
            }

            // remoteIssues 只在非调试工程里出现；其余场景按空列表比较。
            if (case.containsKey("remoteIssues")) {
                val expectedRemote = issueList(case, "remoteIssues", name)
                assertEquals(expectedRemote.size, result.remoteIssues.size, "$name: remoteIssues 数量")
                for ((index, expected) in expectedRemote.withIndex()) {
                    val actual = result.remoteIssues[index]
                    assertEquals(expected, actual.toJsonValue(), "$name: remoteIssues[$index] 与 Dart 不一致（实际 $actual）")
                    checkedRemoteIssues++
                }
            }
            assertEquals(
                result.issues.filter { it.stepId == "remote" }.size,
                result.remoteIssues.size,
                "$name: remoteIssues 应为 issues 中 stepId == remote 的子集",
            )
        }
        assertTrue(checkedIssues > 150, "对拍的问题条数过少：$checkedIssues")
        assertTrue(checkedRemoteIssues > 20, "对拍的 remoteIssues 条数过少：$checkedRemoteIssues")
    }

    @Test
    fun issueFieldsAreCompleteAndWellFormed() {
        for (case in cases()) {
            val document = ProjectDocument.fromJson(case["document"].asObjectOrNull()!!)
            val result = ProjectValidator.validate(document)
            for (issue in result.issues) {
                assertTrue(issue.fieldPath.isNotEmpty(), "${case.string("name")}: fieldPath 不能为空（$issue）")
                assertTrue(issue.message.isNotEmpty(), "${case.string("name")}: message 不能为空（$issue）")
                assertTrue(issue.stepId.isNotEmpty(), "${case.string("name")}: stepId 不能为空（$issue）")
                assertValidStep(issue, document.kind.steps.map { it.id }, case.string("name"))
            }
            assertEquals(
                result.issues.size,
                result.errorCount + result.warningCount,
                "${case.string("name")}: severity 只能取 error/warning",
            )
            assertEquals(result.hasErrors, result.errorCount > 0, "${case.string("name")}: hasErrors")
        }
    }

    private fun assertValidStep(issue: ValidationIssue, steps: List<String>, caseName: String) {
        assertTrue(
            steps.contains(issue.stepId),
            "$caseName: stepId ${issue.stepId} 不在该工程的向导步骤 $steps 中（问题 $issue）",
        )
    }

    // -----------------------------------------------------------------------

    private fun loadGolden(): JsonObject {
        val stream = javaClass.getResourceAsStream("/golden/validation.json")
            ?: error("缺少 golden：core-validation/src/test/resources/golden/validation.json")
        val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        val parsed = JsonParser.parseObject(text)
        assertEquals(
            "Flutter/Dart 校验器行为基准：issues 列表与远程问题子集。",
            parsed["description"].asStringOrNull(),
            "golden 说明与 exporter 不一致",
        )
        return parsed
    }

    private fun cases(): List<JsonObject> =
        golden["cases"].asArrayOrNull()?.items?.mapNotNull { it.asObjectOrNull() }
            ?: error("golden 缺少 cases 数组")

    private fun issueList(case: JsonObject, key: String, name: String): List<JsonObject> {
        val array = case[key].asArrayOrNull() ?: error("$name: golden 缺少 $key")
        return array.items.mapIndexed { index, item ->
            item.asObjectOrNull() ?: error("$name: $key[$index] 不是对象")
        }
    }

    private fun JsonObject.string(key: String): String =
        this[key].asStringOrNull() ?: error("golden 缺少字符串字段 $key")
}
