package asia.pieblock.core.proposal

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.ProjectDocument
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 消费 `src/test/resources/golden/proposal.json` 的全部 Dart 行为基准：
 * - `cases`：9 个提案构建用例（3 个成功 + 6 个拒绝），成功用例逐字节比对 `encoded`，
 *   失败用例逐字比对 `code` / `message` / `fields`；
 * - `roundtrip`：5 个 fromJson/encode 往返用例（1 个合法往返 + 4 个结构错误）。
 *
 * golden 由 Flutter/Dart 实现导出（`pieblock-compose/tools/golden`），是行为唯一事实来源。
 */
class ProposalGoldenTest {
    @Test
    fun createCasesMatchGolden() {
        for (case in cases()) {
            val name = case.string("name")
            val base = ProjectDocument.fromJson(case.objectAt("base"))
            val candidateJson = case.objectAt("candidate")
            val ok = case.boolean("ok")
            val result = runCatching {
                ProjectProposal.create(
                    base = base,
                    candidateJson = candidateJson,
                    baseSha256 = FIXED_BASE_SHA256,
                    tool = FIXED_TOOL,
                    now = FIXED_NOW,
                )
            }
            if (ok) {
                val proposal = result.getOrElse { fail("用例 $name 应成功，实际失败：$it") }
                val encoded = case.string("encoded")
                assertEquals(
                    encoded,
                    encodeProposal(proposal),
                    "用例 $name 的提案编码文本应逐字节一致",
                )
                // 应用展示差异时会用同一套 diff 重新计算，结果必须与摘要 changedPaths 一致。
                assertEquals(
                    proposal.changedPaths,
                    diffConfigs(base.config.toJson(), proposal.document.config.toJson()).map { it.path },
                    "用例 $name 的 diff 字段路径应与 changedPaths 一致",
                )
            } else {
                val error = assertIs<ProposalException>(
                    result.exceptionOrNull(),
                    "用例 $name 应抛出 ProposalException，实际：${result.exceptionOrNull()}",
                )
                assertEquals(case.string("code"), error.code, "用例 $name 的错误码")
                assertEquals(case.string("message"), error.message, "用例 $name 的错误文案应逐字一致")
                assertEquals(case.stringList("fields"), error.fields, "用例 $name 的字段路径")
            }
        }
    }

    @Test
    fun roundtripCasesMatchGolden() {
        val roundtrip = golden.array("roundtrip").items.map { assertIs<JsonObject>(it) }
        for (case in roundtrip) {
            val name = case.string("name")
            val json = case.objectAt("json")
            if (case.boolean("isValid")) {
                val proposal = ProjectProposal.fromJson(json)
                val encoded = case.string("encoded")
                assertEquals(encoded, encodeProposal(proposal), "用例 $name 往返编码文本应逐字节一致")
                assertEquals(proposal.toJson(), JsonParser.parseObject(encoded), "用例 $name 往返 JSON 结构")
                assertTrue(isValidProposalJson(json), "用例 $name 应被判定为合法提案")
            } else {
                val error = assertIs<ProposalException>(
                    runCatching { ProjectProposal.fromJson(json) }.exceptionOrNull(),
                    "用例 $name 应抛出 ProposalException",
                )
                assertEquals(case.string("code"), error.code, "用例 $name 的错误码")
                assertEquals(case.string("message"), error.message, "用例 $name 的错误文案应逐字一致")
                assertFalse(isValidProposalJson(json), "用例 $name 应被判定为非法提案")
            }
        }
    }

    @Test
    fun goldenHasExpectedCaseCounts() {
        // 报告用：2 个断言固定基准规模（9 编码/异常 + 5 往返），防止 golden 被悄悄裁剪。
        assertEquals(9, golden.array("cases").items.size, "golden cases 数量")
        assertEquals(5, golden.array("roundtrip").items.size, "golden roundtrip 数量")
    }

    @Test
    fun createAllowsCandidateThatOnlyFixesExistingErrors() {
        // 工程可能本来就没配完：基线已有 error（invalid_config 的候选 channel=999），
        // 候选把它改好（valid_change 的候选 channel=12）只减少错误，应允许生成提案。
        val invalidBaseJson = caseByName("invalid_config").objectAt("candidate")
        val fixedJson = caseByName("valid_change").objectAt("candidate")
        val base = ProjectDocument.fromJson(invalidBaseJson)
        val proposal = ProjectProposal.create(
            base = base,
            candidateJson = fixedJson,
            baseSha256 = FIXED_BASE_SHA256,
            tool = FIXED_TOOL,
            now = FIXED_NOW,
        )
        assertEquals(listOf("remote.channel"), proposal.changedPaths)
    }

    private fun cases(): List<JsonObject> = golden.array("cases").items.map { assertIs<JsonObject>(it) }

    private fun caseByName(name: String): JsonObject =
        cases().single { it.string("name") == name }

    private fun JsonObject.string(key: String): String = assertIs<JsonString>(this[key]).value

    private fun JsonObject.boolean(key: String): Boolean = assertIs<JsonBoolean>(this[key]).value

    private fun JsonObject.objectAt(key: String): JsonObject = assertIs<JsonObject>(this[key])

    private fun JsonObject.array(key: String): JsonArray = assertIs<JsonArray>(this[key])

    private fun JsonObject.stringList(key: String): List<String> =
        array(key).items.map { assertIs<JsonString>(it).value }

    private companion object {
        const val FIXED_BASE_SHA256 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val FIXED_TOOL = "pieblock-cli/1.0.0"
        val FIXED_NOW: Instant = Instant.parse("2026-01-01T00:00:00Z")
        val golden: JsonObject by lazy { loadGolden() }

        fun loadGolden(): JsonObject {
            val stream = ProposalGoldenTest::class.java.getResourceAsStream("/golden/proposal.json")
                ?: fail("缺少测试资源 /golden/proposal.json")
            val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            return JsonParser.parseObject(text)
        }
    }
}
