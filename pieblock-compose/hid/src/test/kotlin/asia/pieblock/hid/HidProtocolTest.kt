package asia.pieblock.hid

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 协议层单元测试：常量、帧/报告、HEX→块映射、ACK 交互与错误文案。 */
class HidProtocolTest {
    @Test
    fun deviceIdentityConstantsMatchDart() {
        assertEquals(0x34bf, HID_VID)
        assertEquals(0x1001, HID_PID)
        assertEquals(128, FLASH_BLOCK_SIZE)
        assertEquals(0xfe0000, CODE_BASE)
        assertEquals(0xff0000, VECTOR_BASE)
        assertEquals(0x10000, VECTOR_BASE - CODE_BASE)
        assertEquals(64, HID_REPORT_PAYLOAD)
        assertEquals(2 * HID_REPORT_PAYLOAD, FLASH_BLOCK_SIZE)
        assertEquals(1L, HID_REPORT_GAP_MILLIS)
    }

    @Test
    fun protocolPacketsMatchFrozenVectors() {
        // 与 Dart 测试冻结的 Godot/Python 向量一致（golden packets[0]/[1]）。
        assertEquals(
            "46b96a000f01000000000000800000fa16",
            TestJson.encodeHex(HidProtocol.buildPacket(HidProtocol.INFO_PAYLOAD)),
        )
        assertEquals(
            "46b96a0007ff017016",
            TestJson.encodeHex(HidProtocol.buildPacket(HidProtocol.RESET_PAYLOAD)),
        )
    }

    @Test
    fun writeFrameSplitsInto65_65_64Reports() {
        val payload = byteArrayOf(0x32) +
            byteArrayOf(0, 0, 0x5a, 0xa5.toByte()) +
            ByteArray(128) { it.toByte() }
        val reports = HidProtocol.splitReports(HidProtocol.buildPacket(payload))
        assertEquals(listOf(65, 65, 64), reports.map { it.size })
        assertEquals(
            listOf(0, 0x46, 0xb9, 0x6a, 0, 0x8b, 0x32, 0, 0, 0x5a),
            reports.first().copyOfRange(0, 10).map { it.toInt() and 0xff },
        )
        // 每份报告首字节恒为 report ID 槽 0x00（Windows pb_hid_write 与 Linux hidraw 的契约）。
        reports.forEach { report -> assertEquals(0, report[0].toInt()) }
        assertTrue(reports.all { it.size == 64 || it.size == 65 })
        // 最后一份报告在真实帧内容之后补零。
        assertTrue(reports.last().copyOfRange(14, 64).all { it.toInt() == 0 })
    }

    @Test
    fun blockPlanUses32Then12ForUserAnd02ForVector() {
        val image = HexImage(mapOf(0xfe0000 to 1, 0xfe0200 to 2, 0xff0000 to 3))
        val blocks = HidProtocol.buildWriteBlocks(image)
        assertEquals(listOf(0x32, 0x12, 0x02), blocks.map { it.command })
        assertEquals(listOf(0, 0x200, 0), blocks.map { it.address })
        assertEquals(FLASH_BLOCK_SIZE, blocks[0].data.size)
        assertEquals(listOf(1, 0, 0), blocks[0].data.copyOfRange(0, 3).map { it.toInt() })
        assertEquals(listOf(2, 0, 0), blocks[1].data.copyOfRange(0, 3).map { it.toInt() })
        assertEquals(listOf(3, 0, 0), blocks[2].data.copyOfRange(0, 3).map { it.toInt() })
    }

    @Test
    fun sameBlockBytesAreMergedAndZeroFilled() {
        val blocks = HidProtocol.buildWriteBlocks(
            HexImage(mapOf(0xfe0000 to 1, 0xfe0001 to 2)),
        )
        assertEquals(1, blocks.size)
        assertEquals(0x32, blocks[0].command)
        assertEquals(1, blocks[0].data[0].toInt())
        assertEquals(2, blocks[0].data[1].toInt())
        assertTrue(blocks[0].data.copyOfRange(2, FLASH_BLOCK_SIZE).all { it.toInt() == 0 })
    }

    @Test
    fun vectorsWithoutUserBlocksGet02Only() {
        val blocks = HidProtocol.buildWriteBlocks(HexImage(mapOf(0xff0000 to 0x02)))
        assertEquals(1, blocks.size)
        assertEquals(0x02, blocks[0].command)
        assertEquals(0, blocks[0].address)
    }

    @Test
    fun blockMapperRejectsAddressesOutsideIspWindows() {
        val low = assertFailsWith<HidFormatException> {
            HidProtocol.buildWriteBlocks(HexImage(mapOf(0x010000 to 1)))
        }
        assertEquals("HEX 地址 0x10000 无法映射到 ISP", low.message)
        assertEquals("FormatException: HEX 地址 0x10000 无法映射到 ISP", low.toString())

        val high = assertFailsWith<HidFormatException> {
            HidProtocol.buildWriteBlocks(HexImage(mapOf(0x1000000 to 1)))
        }
        assertEquals("HEX 地址 0x1000000 无法映射到 ISP", high.message)
    }

    @Test
    fun hexImageBoundsTrackAddresses() {
        val image = HexImage(mapOf(0xfe0000 to 1, 0xff0010 to 2))
        assertEquals(0xfe0000, image.minAddress)
        assertEquals(0xff0010, image.maxAddress)
    }

    @Test
    fun reportGapSleeperOnlyBetweenReports() {
        val transport = ScriptedHidTransport()
        transport.script.add(deviceAck(0x02, byteArrayOf(0x54.toByte())))
        val sleeps = ArrayList<Long>()
        val payload = byteArrayOf(0x12) +
            byteArrayOf(0, 0, 0x5a, 0xa5.toByte()) +
            ByteArray(128) { it.toByte() }
        HidProtocol.expectAck(
            transport,
            payload,
            "写入 0x0000",
            command = 0x02,
            reportGapMillis = 25,
            sleeper = { sleeps.add(it) },
        )
        assertEquals(listOf(25L, 25L), sleeps)
        assertEquals(3, transport.writes.size)
    }

    @Test
    fun zeroReportGapNeverSleeps() {
        val transport = ScriptedHidTransport()
        transport.script.add(deviceAck(0x01))
        val sleeps = ArrayList<Long>()
        HidProtocol.expectAck(
            transport,
            HidProtocol.INFO_PAYLOAD,
            "info",
            command = 0x01,
            reportGapMillis = 0,
            sleeper = { sleeps.add(it) },
        )
        assertTrue(sleeps.isEmpty())
        assertEquals(1, transport.writes.size)
    }

    @Test
    fun expectAckErrorsMirrorDartMessages() {
        // 写入报告失败：Dart StateError('$label：写入报告失败')
        val writeFail = ScriptedHidTransport().apply { failWriteFrom = 0 }
        val writeError = assertFailsWith<HidStateException> {
            HidProtocol.expectAck(
                writeFail,
                HidProtocol.INFO_PAYLOAD,
                "info",
                command = 0x01,
                reportGapMillis = 0,
                sleeper = {},
            )
        }
        assertEquals("info：写入报告失败", writeError.text)
        assertEquals("info：写入报告失败", writeError.toString())

        // 设备无响应：可重发类型，toString 与 Dart Exception 一致。
        val noResponse = assertFailsWith<HidNoResponseException> {
            HidProtocol.expectAck(
                ScriptedHidTransport(),
                HidProtocol.INFO_PAYLOAD,
                "写入 0x0080",
                command = 0x02,
                reportGapMillis = 0,
                sleeper = {},
            )
        }
        assertEquals("写入 0x0080", noResponse.label)
        assertEquals("写入 0x0080：设备无响应", noResponse.toString())

        // 响应帧头异常。
        val shortFrame = ScriptedHidTransport()
        shortFrame.script.add(byteArrayOf(0x46, 0xb9.toByte()))
        val headerError = assertFailsWith<HidStateException> {
            HidProtocol.expectAck(
                shortFrame,
                HidProtocol.INFO_PAYLOAD,
                "info",
                command = 0x01,
                reportGapMillis = 0,
                sleeper = {},
            )
        }
        assertEquals("info：响应帧头异常", headerError.text)

        // 响应命令异常。
        val wrongCommand = ScriptedHidTransport()
        wrongCommand.script.add(deviceAck(0x05))
        val commandError = assertFailsWith<HidStateException> {
            HidProtocol.expectAck(
                wrongCommand,
                HidProtocol.INFO_PAYLOAD,
                "info",
                command = 0x01,
                reportGapMillis = 0,
                sleeper = {},
            )
        }
        assertEquals("info：响应命令异常", commandError.text)
    }
}
