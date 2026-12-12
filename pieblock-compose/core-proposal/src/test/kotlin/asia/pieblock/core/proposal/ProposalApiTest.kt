package asia.pieblock.core.proposal

import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonNull
import asia.pieblock.core.model.JsonParser
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** 提案 API 的边界行为：路径、哈希、diff 路径格式、往返宽容解析与编码形态。 */
class ProposalApiTest {
    @Test
    fun sha256HexMatchesKnownDigest() {
        // 与 Dart `crypto` 包同值（sha256("abc")）。
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".toByteArray()),
        )
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex(ByteArray(0)),
        )
    }

    @Test
    fun proposalPathsFollowDartConvention() {
        assertEquals("robot.pieproj.proposed", proposalPathFor("robot.pieproj"))
        assertEquals("robot.pieproj.proposed.result", proposalResultPathFor("robot.pieproj"))
        assertEquals("/tmp/robot.pieproj.proposed", proposalPathFor("/tmp/robot.pieproj"))
    }

    @Test
    fun encodeProposalUsesTwoSpaceIndentAndTrailingNewline() {
        val proposal = proposal(tool = null, changedPaths = emptyList())
        val encoded = encodeProposal(proposal)
        assertTrue(encoded.startsWith("{\n  \"schema\": 1,\n  \"kind\": \"pieblock-proposal\",\n"), encoded)
        assertTrue(encoded.endsWith("}\n"), "提案文本末尾应有换行：${encoded.takeLast(10)}")
        assertEquals(proposal.toJson(), JsonParser.parseObject(encoded))
    }

    @Test
    fun proposalJsonOmitsNullToolAndPreservesKeyOrder() {
        val proposal = proposal(tool = null)
        assertEquals(
            listOf("schema", "kind", "baseSha256", "createdAt", "changedPaths", "document"),
            proposal.toJson().keys(),
        )
        assertEquals(
            listOf("schema", "kind", "baseSha256", "createdAt", "tool", "changedPaths", "document"),
            proposal(tool = "pieblock-cli/1.0.0").toJson().keys(),
        )
    }

    @Test
    fun createdAtIsWrittenInDartUtcIso8601Form() {
        assertEquals(
            "2026-01-01T00:00:00.000Z",
            assertIsJsonString(proposal(createdAt = Instant.parse("2026-01-01T00:00:00Z")).toJson()["createdAt"]),
        )
        assertEquals(
            "2026-01-01T00:00:00.000Z",
            proposal(createdAt = Instant.parse("2026-01-01T00:00:00Z")).createdAtIso8601,
        )
        assertEquals(
            "2026-01-01T00:00:00.123Z",
            assertIsJsonString(proposal(createdAt = Instant.parse("2026-01-01T00:00:00.123Z")).toJson()["createdAt"]),
        )
        assertEquals(
            "2026-01-01T00:00:00.123456Z",
            assertIsJsonString(proposal(createdAt = Instant.parse("2026-01-01T00:00:00.123456Z")).toJson()["createdAt"]),
        )
    }

    @Test
    fun diffReportsAddedModifiedRemovedFieldPaths() {
        val before = JsonParser.parseObject(
            """{"a":1,"b":[1,2],"gone":true,"nested":{"x":1}}""",
        )
        val after = JsonParser.parseObject(
            """{"a":2,"b":[1,3,4],"nested":{"x":1,"y":2},"fresh":5}""",
        )
        val changes = diffConfigs(before, after)
        assertEquals(listOf("a", "b[1]", "b[2]", "gone", "nested.y", "fresh"), changes.map { it.path })
        assertEquals(JsonInteger(1), changes[0].before)
        assertEquals(JsonInteger(2), changes[0].after)
        assertEquals(JsonInteger(3), changes[1].after)
        // 删除的键：before 有值，after 缺失（Dart 里是 null）。
        assertEquals(JsonNull, changes[3].after)
    }

    @Test
    fun diffTreatsMissingKeyAndJsonNullAsEqual() {
        // Dart `_deepEquals(null, null)`：新增一个值为 null 的键不算改动。
        val before = JsonParser.parseObject("""{"a":1}""")
        val after = JsonParser.parseObject("""{"a":1,"b":null}""")
        assertEquals(emptyList(), diffConfigs(before, after))
    }

    @Test
    fun diffTreatsIntegerAndDecimalAsNumericEqual() {
        // Dart `num ==`：JSON 1 与 1.0 数值相等，不算改动。
        val before = JsonParser.parseObject("""{"v":1,"w":2}""")
        val after = JsonParser.parseObject("""{"v":1.0,"w":2.5}""")
        assertEquals(listOf("w"), diffConfigs(before, after).map { it.path })
    }

    @Test
    fun diffFallsBackToWholeValueWhenContainerKindChanges() {
        val before = JsonParser.parseObject("""{"v":{"x":1}}""")
        val after = JsonParser.parseObject("""{"v":2}""")
        val changes = diffConfigs(before, after)
        assertEquals("v", changes.single().path)
    }

    @Test
    fun findUnroundtrippedFieldsReportsUnknownKeys() {
        val raw = JsonParser.parseObject("""{"known":1,"unknown":2,"nested":{"bad":1}}""")
        val parsed = JsonParser.parseObject("""{"known":1,"nested":{}}""")
        assertEquals(listOf("unknown", "nested.bad"), findUnroundtrippedFields(raw, parsed))
    }

    @Test
    fun findUnroundtrippedFieldsReportsContainerMismatch() {
        val raw = JsonParser.parseObject("""{"nested":{}}""")
        val parsed = JsonParser.parseObject("""{"nested":[]}""")
        assertEquals(listOf("nested"), findUnroundtrippedFields(raw, parsed))
    }

    @Test
    fun fromJsonAcceptsNumericSchemaAndFiltersChangedPaths() {
        val json = jsonObject {
            // Dart `num ==`：schema 1.0 与 1 数值相等，按合法提案解析。
            put("schema", JsonDecimal(1.0))
            put("kind", PROPOSAL_KIND)
            put("baseSha256", "a".repeat(64))
            putArray(
                "changedPaths",
                listOf(JsonString("remote.channel"), JsonInteger(1), JsonString("b"), JsonNull),
            )
            put("document", ProjectDocument.create(ProjectKind.Infantry, FIXED_TIMESTAMP).toJsonValue())
        }
        val proposal = ProjectProposal.fromJson(json)
        assertEquals(listOf("remote.channel", "b"), proposal.changedPaths)
        assertNull(proposal.tool)
        // createdAt 缺失 → 回退到当前时间（Dart `DateTime.now().toUtc()`）。
        assertTrue(proposal.createdAt.isAfter(Instant.now().minusSeconds(600)), "createdAt 应回退到当前时间")
    }

    @Test
    fun fromJsonRejectsNonNumericSchemaWithDartMessage() {
        val error = assertFailsWithProposal {
            ProjectProposal.fromJson(
                JsonParser.parseObject(
                    """{"schema":"1","kind":"pieblock-proposal"}""",
                ),
            )
        }
        assertEquals("unsupported_schema", error.code)
        assertEquals("提案格式版本 1 不受支持（本版本支持 1）", error.message)
    }

    @Test
    fun fromJsonRejectsMissingBaseShaAndBadKind() {
        val badKind = assertFailsWithProposal {
            ProjectProposal.fromJson(
                JsonParser.parseObject("""{"schema":1,"kind":"other"}"""),
            )
        }
        assertEquals("invalid_document", badKind.code)
        assertEquals("不是 PIE-Block 改动提案文件", badKind.message)

        val badBase = assertFailsWithProposal {
            ProjectProposal.fromJson(
                JsonParser.parseObject("""{"schema":1,"kind":"pieblock-proposal","baseSha256":"XYZ"}"""),
            )
        }
        assertEquals("invalid_document", badBase.code)
        assertEquals("提案缺少合法的 baseSha256", badBase.message)
    }

    @Test
    fun newValidationErrorsOnlyCountsNewFieldPathAndMessage() {
        // 基线没填通道号（required 错误），候选填了非法通道：同字段不同文案，算新增。
        val newChannelError = newValidationErrors(
            InfantryConfig(),
            InfantryConfig(remote = RemoteConfig(channel = 999)),
        )
        assertEquals(listOf("remote.channel"), newChannelError.map { it.fieldPath })

        // 基线本来就是非法通道号，候选换成另一个非法值：同字段同文案，不算新增
        // （Dart 以「字段路径 + 错误文案」比较，既有的错误原样保留不算候选引入）。
        assertEquals(
            emptyList(),
            newValidationErrors(
                InfantryConfig(remote = RemoteConfig(channel = 999)),
                InfantryConfig(remote = RemoteConfig(channel = 126)),
            ),
        )

        // 候选关掉底盘控制 → 新增 chassis.enabled 错误。
        val chassisErrors = newValidationErrors(
            InfantryConfig(),
            InfantryConfig(chassis = ChassisConfig(enabled = false)),
        )
        assertTrue(chassisErrors.any { it.fieldPath == "chassis.enabled" }, "应包含 chassis.enabled")
    }

    @Test
    fun proposalChangeSerialisesBeforeAndAfter() {
        val change = ProposalChange(path = "remote.channel", before = JsonInteger(36), after = JsonNull)
        // 与 core-model 的 `JsonWriter` 一致：2 空格缩进、键序 path/before/after。
        assertEquals(
            "{\n  \"path\": \"remote.channel\",\n  \"before\": 36,\n  \"after\": null\n}",
            change.toJson().toString(),
        )
        assertEquals(listOf("path", "before", "after"), change.toJson().keys())
    }

    @Test
    fun changeObjectRoundTripsThroughJsonBuilder() {
        val built = jsonObject {
            put("k", JsonString("v"))
        }
        val roundTripped = JsonParser.parseObject(built.toString())
        assertEquals(built, roundTripped)
    }

    private fun proposal(
        createdAt: Instant = Instant.parse(FIXED_TIMESTAMP),
        tool: String? = null,
        changedPaths: List<String> = emptyList(),
    ): ProjectProposal = ProjectProposal(
        baseSha256 = "a".repeat(64),
        createdAt = createdAt,
        tool = tool,
        changedPaths = changedPaths,
        document = ProjectDocument.create(ProjectKind.Infantry, FIXED_TIMESTAMP),
    )

    private fun assertIsJsonString(value: Any?): String =
        when (value) {
            is JsonString -> value.value
            else -> fail("应为 JSON 字符串，实际：$value")
        }

    private fun assertFailsWithProposal(block: () -> Unit): ProposalException =
        try {
            block()
            fail("应抛出 ProposalException")
        } catch (error: ProposalException) {
            error
        }

    private companion object {
        const val FIXED_TIMESTAMP = "2026-01-01T00:00:00.000Z"
    }
}
