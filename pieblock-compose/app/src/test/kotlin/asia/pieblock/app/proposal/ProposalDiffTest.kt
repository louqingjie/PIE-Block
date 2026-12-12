package asia.pieblock.app.proposal

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonNull
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.jsonArray
import asia.pieblock.core.model.jsonObject
import asia.pieblock.core.proposal.diffConfigs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 差异展示的纯逻辑测试：单行 JSON 形态、截断规则、按改动类型（新增/删除/修改）分组。
 *
 * 这些规则对齐 Flutter `ProposalDiffDialog._format` 与 `diffConfigs`：
 * 对话框只负责展示，真正应用时服务会用同一套 diff 重新计算。
 */
class ProposalDiffTest {
    @Test
    fun `null renders as empty marker and strings are quoted`() {
        assertEquals("（空）", formatProposalValue(JsonNull))
        assertEquals("\"abc\"", formatProposalValue(JsonString("abc")))
        // 对齐 Dart：对话框里字符串只包一层引号，不做二次转义。
        assertEquals("\"含 \"引号\"\"", formatProposalValue(JsonString("含 \"引号\"")))
    }

    @Test
    fun `numbers keep dart double form`() {
        assertEquals("7", formatProposalValue(JsonInteger(7)))
        assertEquals("2.5", formatProposalValue(JsonDecimal(2.5)))
        assertEquals("1.0", formatProposalValue(JsonDecimal(1.0)), "整数值的 double 应写成 1.0")
        assertEquals("-0.5", formatProposalValue(JsonDecimal(-0.5)))
    }

    @Test
    fun `containers render as single line compact json`() {
        val obj = jsonObject {
            put("a", JsonInteger(1))
            put("b", JsonString("x"))
            put("c", JsonBoolean(true))
        }
        assertEquals("""{"a":1,"b":"x","c":true}""", formatProposalValue(obj))
        assertEquals("[1,true]", formatProposalValue(jsonArray(JsonInteger(1), JsonBoolean(true))))
        assertEquals("[]", formatProposalValue(JsonArray(emptyList())))
        assertEquals(
            """{"inner":{"n":-1}}""",
            formatProposalValue(jsonObject { putObject("inner") { put("n", JsonInteger(-1)) } }),
        )
    }

    @Test
    fun `long values are truncated like flutter dialog`() {
        assertEquals(160, formatProposalValue(JsonString("x".repeat(158))).length, "恰好 160 字符不截断")
        val long = formatProposalValue(JsonString("x".repeat(200)))
        assertEquals(158, long.length, "超过 160 字符时截断成 157 + …")
        assertTrue(long.endsWith("…"), long)
        assertEquals("\"" + "x".repeat(156) + "…", long)
    }

    @Test
    fun `changes classify as added removed modified`() {
        val changes = diffConfigs(
            JsonParser.parseObject("""{"a":1,"b":2,"gone":true}"""),
            JsonParser.parseObject("""{"a":2,"b":2,"fresh":5}"""),
        )
        assertEquals(listOf("a", "gone", "fresh"), changes.map { it.path })
        assertEquals(ProposalChangeKind.Modified, classifyChange(changes[0]))
        assertEquals(ProposalChangeKind.Removed, classifyChange(changes[1]))
        assertEquals(ProposalChangeKind.Added, classifyChange(changes[2]))
    }

    @Test
    fun `grouping keeps first encounter order and chinese labels`() {
        val changes = diffConfigs(
            JsonParser.parseObject("""{"value":1,"gone":true}"""),
            JsonParser.parseObject("""{"value":2,"fresh":5}"""),
        )
        val groups = groupChanges(changes)
        assertEquals(
            listOf(ProposalChangeKind.Modified, ProposalChangeKind.Removed, ProposalChangeKind.Added),
            groups.map { it.kind },
        )
        assertEquals(listOf("修改", "删除", "新增"), groups.map { it.kind.label })
        assertEquals(listOf("value"), groups[0].changes.map { it.path })
        assertEquals(listOf("gone"), groups[1].changes.map { it.path })
        assertEquals(listOf("fresh"), groups[2].changes.map { it.path })
    }

    @Test
    fun `proposal changes compare current config against proposal document`() {
        val current = infantryDocument()
        val candidate = infantryDocument(channel = 42)
        assertEquals(
            listOf("remote.channel"),
            proposalChanges(current.config, candidate).map { it.path },
        )
        assertEquals(
            JsonNull,
            proposalChanges(current.config, candidate).single().before,
        )
        assertEquals(JsonInteger(42), proposalChanges(current.config, candidate).single().after)
    }
}
