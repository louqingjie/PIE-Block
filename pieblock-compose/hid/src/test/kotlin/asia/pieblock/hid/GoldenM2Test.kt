package asia.pieblock.hid

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * m2 golden 对拍（`hid/src/test/resources/golden/m2.json`）：
 *
 * - `hexParse` / `hexValidate`：内置 Intel HEX 解析器逐字对齐 Dart（附带覆盖，
 *   正式的 HEX golden 归 `toolchain` 模块）；
 * - `packets`：帧编码 + 报告拆分逐字节对齐；
 * - `blocks`：HEX→ISP 写块映射的命令/地址/128 字节数据逐字节对齐；
 * - `flasher`：脚本化假设备下 9 个烧录场景的事件序列、结果、写报告字节流、
 *   关闭状态逐项对齐。
 *
 * golden 来源：`pieblock-compose/tools/golden/bin/export_m2.dart`（Dart 基准导出，
 * 覆盖 `tui/parity/golden/m2/m2.json` 的旧快照；上游冻结快照里 `flasher` 为空，
 * 本模块 golden 的 9 个场景由该工具重新导出，`m2.json` 的 `description`/`source`
 * 字段记录了出处）。
 */
class GoldenM2Test {
    private val golden: Map<String, Any?> get() = GoldenM2.load()

    @Test
    fun hexParseMatchesDartGolden() = withHexFixtures { files ->
        val cases = TestJson.asList(golden["hexParse"])
        assertTrue(cases.isNotEmpty(), "golden hexParse 为空")
        for (case in cases) {
            val map = TestJson.asMap(case)
            val name = TestJson.asString(map["name"])
            val result = IntelHexValidator.parse(files.getValue(name))
            assertEquals(TestJson.asBoolean(map["ok"]), result.ok, "hexParse[$name].ok")
            assertEquals(TestJson.asString(map["message"]), result.message, "hexParse[$name].message")
            map["bytes"]?.let { bytes ->
                assertEquals(
                    pairsOf(bytes),
                    result.image!!.bytes.map { it.key to it.value },
                    "hexParse[$name].bytes",
                )
            }
        }
    }

    @Test
    fun hexValidateMatchesDartGolden() = withHexFixtures { files ->
        val cases = TestJson.asList(golden["hexValidate"])
        assertTrue(cases.isNotEmpty(), "golden hexValidate 为空")
        for (case in cases) {
            val map = TestJson.asMap(case)
            val name = TestJson.asString(map["name"])
            val result = IntelHexValidator.validateApplication(files.getValue(name))
            assertEquals(TestJson.asBoolean(map["ok"]), result.ok, "hexValidate[$name].ok")
            assertEquals(TestJson.asString(map["message"]), result.message, "hexValidate[$name].message")
        }
    }

    @Test
    fun packetsAndReportsMatchDartGolden() {
        val cases = TestJson.asList(golden["packets"])
        assertTrue(cases.isNotEmpty(), "golden packets 为空")
        for (case in cases) {
            val map = TestJson.asMap(case)
            val payload = TestJson.asList(map["payload"])
                .map { TestJson.asInt(it).toByte() }
                .toByteArray()
            val packet = HidProtocol.buildPacket(payload)
            assertEquals(
                TestJson.asString(map["packet"]),
                TestJson.encodeHex(packet),
                "packet 逐字节不一致：$payload",
            )
            val expectedReports = TestJson.asList(map["reports"]).map { TestJson.asString(it) }
            assertEquals(
                expectedReports,
                HidProtocol.splitReports(packet).map { TestJson.encodeHex(it) },
                "reports 逐字节不一致：$payload",
            )
        }
    }

    @Test
    fun blockPlansMatchDartGolden() {
        val cases = TestJson.asList(golden["blocks"])
        assertTrue(cases.isNotEmpty(), "golden blocks 为空")
        for (case in cases) {
            val map = TestJson.asMap(case)
            val blocks = HidProtocol.buildWriteBlocks(hexImageOf(map["bytes"]))
            val actual = blocks.map { block ->
                mapOf(
                    "address" to block.address.toLong(),
                    "command" to block.command.toLong(),
                    "data" to TestJson.encodeHex(block.data),
                )
            }
            val expected = TestJson.asList(map["blocks"]).map { item ->
                val entry = TestJson.asMap(item)
                mapOf(
                    "address" to TestJson.asLong(entry["address"]),
                    "command" to TestJson.asLong(entry["command"]),
                    "data" to TestJson.asString(entry["data"]),
                )
            }
            assertEquals(expected, actual, "block plan 不一致：${pairsOf(map["bytes"])}")
        }
    }

    @Test
    fun flasherScenariosMatchDartGolden() {
        val cases = TestJson.asList(golden["flasher"])
        if (cases.isEmpty()) {
            // TODO(golden): 上游快照 flasher 为空时跳过事件对拍（模块资源应带 9 场景）。
            println("TODO(golden): golden flasher 场景为空，跳过烧录事件对拍")
            return
        }
        for (case in cases) {
            val map = TestJson.asMap(case)
            val name = TestJson.asString(map["name"])
            val transport = ScriptedHidTransport(devices = TestJson.asInt(map["devices"]))
            map["failWriteFrom"]?.let { transport.failWriteFrom = TestJson.asInt(it) }
            // 新 golden 用 `inputScript` 记录喂给假设备的完整脚本；`responses` 是
            // 运行后剩下的脚本（全部为空），不能回放。旧快照没有 `inputScript` 时
            // 回退到镜像导出工具 `_flasherCases()` 的输入脚本表。
            val script = inputScriptOf(map) ?: flasherInputScripts(name)
            for (response in script) transport.script.add(response)
            val events = ArrayList<FlashEvent>()
            val result = HidFlasher.flashWithTransport(
                image = hexImageOf(map["image"]),
                transport = transport,
                onEvent = { events.add(it) },
                reportGap = Duration.ZERO,
                retryBackoff = Duration.ZERO,
                probeTimeout = Duration.ofMillis(10),
                sleeper = {},
            )
            assertEquals(
                TestJson.asList(map["events"]).map { flashEventOf(it) },
                events,
                "$name：事件序列不一致",
            )
            assertEquals(flashResultOf(map["result"]), result, "$name：结果不一致")
            assertEquals(
                TestJson.asList(map["writes"]).map { TestJson.asString(it) },
                transport.writes.map { TestJson.encodeHex(it) },
                "$name：写报告字节流不一致",
            )
            assertEquals(TestJson.asBoolean(map["closed"]), transport.closed, "$name：关闭状态不一致")
            if (TestJson.asInt(map["devices"]) != 1) {
                assertFalse(transport.openCalled, "$name：设备数不为 1 时不应调用 open")
            }
        }
    }

    private fun hexImageOf(value: Any?): HexImage {
        val bytes = LinkedHashMap<Int, Int>()
        for (pair in TestJson.asList(value)) {
            val list = TestJson.asList(pair)
            bytes[TestJson.asInt(list[0])] = TestJson.asInt(list[1])
        }
        return HexImage(bytes)
    }

    private fun pairsOf(value: Any?): List<Pair<Int, Int>> =
        TestJson.asList(value).map { pair ->
            val list = TestJson.asList(pair)
            TestJson.asInt(list[0]) to TestJson.asInt(list[1])
        }

    private fun flashEventOf(value: Any?): FlashEvent {
        val map = TestJson.asMap(value)
        return FlashEvent(
            stage = FlashStage.fromWireName(TestJson.asString(map["stage"])),
            message = TestJson.asString(map["message"]),
            current = TestJson.asLongOrNull(map["current"])?.toInt(),
            total = TestJson.asLongOrNull(map["total"])?.toInt(),
        )
    }

    private fun flashResultOf(value: Any?): FlashResult {
        val map = TestJson.asMap(value)
        return FlashResult(
            success = TestJson.asBoolean(map["success"]),
            stage = FlashStage.fromWireName(TestJson.asString(map["stage"])),
            message = TestJson.asString(map["message"]),
            canceled = TestJson.asBoolean(map["canceled"]),
        )
    }

    /** 读取 golden 的 `inputScript`（新格式）；旧快照无该字段时返回 null。 */
    private fun inputScriptOf(map: Map<String, Any?>): List<ByteArray?>? {
        val value = map["inputScript"] ?: return null
        return TestJson.asList(value).map { entry ->
            TestJson.asStringOrNull(entry)?.let { TestJson.decodeHex(it) }
        }
    }

    /**
     * 旧 golden（没有 `inputScript` 字段）的 9 个烧录场景输入脚本，镜像
     * `pieblock-compose/tools/golden/bin/export_m2.dart` 的 `_flasherCases()`：
     * `null` 表示设备这次不回包，空列表表示尚未连接设备。
     * TODO(golden): 仓库内 golden 已带 `inputScript`，此表只用于兼容旧快照。
     */
    private fun flasherInputScripts(name: String): List<ByteArray?> {
        val writeAck = deviceAck(0x02, byteArrayOf(0x54.toByte()))
        return when (name) {
            "success" -> listOf(
                deviceAck(0x01), deviceAck(0x05), deviceAck(0x03), writeAck, writeAck,
            )

            "zero_devices", "two_devices" -> emptyList()
            "retry_block" -> listOf(
                deviceAck(0x01), deviceAck(0x05), deviceAck(0x03),
                null, writeAck, writeAck,
            )

            "interrupted_dead" -> listOf(
                deviceAck(0x01), deviceAck(0x05), deviceAck(0x03),
                null, null, null, null,
            )

            "interrupted_alive" -> listOf(
                deviceAck(0x01), deviceAck(0x05), deviceAck(0x03),
                null, null, null, deviceAck(0x01),
            )

            "write_failure" -> listOf(deviceAck(0x01))
            "bad_ack_command" -> listOf(deviceAck(0x05))
            "short_frame" -> listOf(byteArrayOf(0x46, 0xb9.toByte()))
            else -> error("未知 golden flasher 场景「$name」：请同步更新输入脚本镜像表")
        }
    }

    private fun withHexFixtures(block: (Map<String, Path>) -> Unit) {
        val directory = Files.createTempDirectory("pieblock-hid-m2")
        try {
            val files = LinkedHashMap<String, Path>()
            for (case in TestJson.asList(golden["hexParse"])) {
                val map = TestJson.asMap(case)
                val name = TestJson.asString(map["name"])
                val path = directory.resolve("$name.hex")
                Files.writeString(path, TestJson.asString(map["content"]), StandardCharsets.UTF_8)
                files[name] = path
            }
            block(files)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
