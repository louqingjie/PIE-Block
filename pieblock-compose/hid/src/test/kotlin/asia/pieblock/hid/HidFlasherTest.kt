package asia.pieblock.hid

import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 烧录状态机测试：与 `packages/pieblock_hid/test/hid_protocol_test.dart` 的场景
 * 一一对应（golden `flasher` 已覆盖 9 个主场景，这里补充 Dart 测试里的重试/
 * 探活/报告字节序列断言，以及 `start()` 的后台线程、取消与超时路径）。
 */
class HidFlasherTest {
    private val smallImage = HexImage(mapOf(0xfe0000 to 1, 0xff0000 to 2))
    private val twoUserBlocks = HexImage(mapOf(0xfe0000 to 1, 0xfe0080 to 2))

    private fun ack(command: Int, rest: ByteArray = ByteArray(0)) = deviceAck(command, rest)

    private fun programmingAcks(count: Int): List<ByteArray> =
        List(count) { ack(0x02, byteArrayOf(0x54.toByte())) }

    @Test
    fun defaultsMatchDart() {
        assertEquals(3, HidFlasher.DEFAULT_WRITE_ATTEMPTS)
        assertEquals(Duration.ofMillis(50), HidFlasher.DEFAULT_RETRY_BACKOFF)
        assertEquals(Duration.ofMillis(800), HidFlasher.DEFAULT_PROBE_TIMEOUT)
        assertEquals(Duration.ofMillis(HID_REPORT_GAP_MILLIS), HidFlasher.DEFAULT_REPORT_GAP)
        assertEquals(Duration.ofSeconds(90), HidFlasher.DEFAULT_TIMEOUT)
        // 默认超时文案与 Dart 完全一致。
        assertEquals("90 秒", HidFlasher.timeoutText(HidFlasher.DEFAULT_TIMEOUT))
    }

    @Test
    fun zeroAndMultipleDevicesAreRejectedWithoutOpenOrClose() {
        val zero = ScriptedHidTransport(devices = 0)
        val zeroResult = HidFlasher.flashWithTransport(
            smallImage,
            zero,
            reportGap = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(zeroResult.success)
        assertEquals(FlashStage.CONNECTING, zeroResult.stage)
        assertEquals("未找到处于 ISP 模式的主控板", zeroResult.message)
        assertTrue(zero.writes.isEmpty())
        assertFalse(zero.openCalled)
        assertFalse(zero.closed)

        val multiple = ScriptedHidTransport(devices = 2)
        val multipleResult = HidFlasher.flashWithTransport(
            smallImage,
            multiple,
            reportGap = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(multipleResult.success)
        assertEquals(FlashStage.CONNECTING, multipleResult.stage)
        assertEquals("检测到多块主控板，请只连接一块", multipleResult.message)
        assertTrue(multiple.writes.isEmpty())
        assertFalse(multiple.openCalled)
        assertFalse(multiple.closed)
    }

    @Test
    fun openFailureReportsWithoutClosingLikeDart() {
        val transport = ScriptedHidTransport(openResult = false)
        val result = HidFlasher.flashWithTransport(
            smallImage,
            transport,
            reportGap = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertEquals(FlashStage.CONNECTING, result.stage)
        assertEquals("无法打开 USB-HID 设备", result.message)
        assertTrue(transport.openCalled)
        assertTrue(transport.writes.isEmpty())
        // 与 Dart 一致：open 失败在 try/finally 之前返回，不关闭句柄。
        assertFalse(transport.closed)
        assertFalse(result.canceled)
    }

    @Test
    fun retryResendsSameBlockAndContinues() {
        val transport = ScriptedHidTransport()
        listOf(
            ack(0x01),
            ack(0x05),
            ack(0x03),
            ack(0x02, byteArrayOf(0x54.toByte())),
            null,
            ack(0x02, byteArrayOf(0x54.toByte())),
        ).forEach { transport.script.add(it) }
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            twoUserBlocks,
            transport,
            onEvent = { messages.add(it.message) },
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            sleeper = {},
        )
        assertTrue(result.success, messages.toString())
        assertTrue(
            "写入 0x0080 无响应，正在重发（第 2/3 次）" in messages,
            messages.toString(),
        )
        // info + unlock + erase + 块0 + 块1 两次 + 复位 = 7 帧
        assertEquals(7, transport.frames)
        assertTrue(transport.closed)
    }

    @Test
    fun consecutiveNoResponseGivesActionableFailureWithoutBadStatePrefix() {
        val transport = ScriptedHidTransport()
        listOf(
            ack(0x01),
            ack(0x05),
            ack(0x03),
            ack(0x02, byteArrayOf(0x54.toByte())),
        ).forEach { transport.script.add(it) }
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            twoUserBlocks,
            transport,
            onEvent = { messages.add(it.message) },
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertEquals(FlashStage.PROGRAMMING, result.stage)
        assertFalse(result.message.contains("Bad state"), result.message)
        assertTrue(result.message.contains("第 2/2 块"), result.message)
        assertTrue(result.message.contains("0x0080"), result.message)
        assertTrue(result.message.contains("断电重新上电"), result.message)
        assertTrue(
            messages.contains("第 2/2 块（写入 0x0080）：连续 3 次无响应，烧录中断"),
            messages.toString(),
        )
        assertTrue(
            messages.joinToString("\n").contains("断电几秒后重新上电"),
            messages.toString(),
        )
        // info + unlock + erase + 块0 + 块1 三次重发 + 探活 info = 8 帧
        assertEquals(8, transport.frames)
        assertTrue(transport.closed)
    }

    @Test
    fun probeAliveDuringInterruptionSuggestsDirectRetry() {
        val transport = ScriptedHidTransport()
        listOf(
            ack(0x01),
            ack(0x05),
            ack(0x03),
            ack(0x02, byteArrayOf(0x54.toByte())),
            null,
            null,
            null,
            ack(0x01),
        ).forEach { transport.script.add(it) }
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            twoUserBlocks,
            transport,
            onEvent = { messages.add(it.message) },
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertTrue(result.message.contains("仍在 ISP 模式"), result.message)
        assertTrue(
            messages.joinToString("\n").contains("直接点「烧录当前固件」重试即可"),
            messages.toString(),
        )
        assertTrue(transport.closed)
    }

    @Test
    fun eraseSilenceReportsStageNameInsteadOfBareError() {
        val transport = ScriptedHidTransport()
        listOf(ack(0x01), ack(0x05)).forEach { transport.script.add(it) }
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            smallImage,
            transport,
            onEvent = { messages.add(it.message) },
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertEquals(FlashStage.ERASING, result.stage)
        assertEquals(
            "烧录中断：擦除程序区（erase）无响应，请断电重新上电后重试",
            result.message,
        )
        assertTrue(messages.contains("擦除程序区（erase）：连续 3 次无响应，烧录中断"), messages.toString())
        assertTrue(transport.closed)
    }

    @Test
    fun writeFailureDuringBlockGivesBlockNumberAndGuidance() {
        val transport = ScriptedHidTransport()
        listOf(
            ack(0x01),
            ack(0x05),
            ack(0x03),
            ack(0x02, byteArrayOf(0x54.toByte())),
        ).forEach { transport.script.add(it) }
        // info(1)+unlock(1)+erase(1)+块0(3)=6 份报告成功后，第二块的报告写不进去
        // （等价 Linux hidraw 设备忙时 ::write 返回 -EBUSY）。
        transport.failWriteFrom = 6
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            twoUserBlocks,
            transport,
            onEvent = { messages.add(it.message) },
            reportGap = Duration.ZERO,
            retryBackoff = Duration.ZERO,
            probeTimeout = Duration.ZERO,
            sleeper = {},
        )
        assertFalse(result.success)
        assertEquals(FlashStage.PROGRAMMING, result.stage)
        assertTrue(result.message.contains("第 2/2 块"), result.message)
        assertTrue(result.message.contains("写入 0x0080：写入报告失败"), result.message)
        assertTrue(result.message.contains("断电重新上电"), result.message)
        assertTrue(
            messages.joinToString("\n").contains("写入中断，烧录中断"),
            messages.toString(),
        )
        assertTrue(transport.closed)
    }

    @Test
    fun gapIsLoggedInEvents() {
        val transport = ScriptedHidTransport()
        (listOf(ack(0x01), ack(0x05), ack(0x03)) + programmingAcks(2)).forEach {
            transport.script.add(it)
        }
        val messages = ArrayList<String>()
        val result = HidFlasher.flashWithTransport(
            smallImage,
            transport,
            onEvent = { messages.add(it.message) },
            sleeper = {},
        )
        assertTrue(result.success)
        assertTrue(messages.contains("帧内报告间隔 ${HID_REPORT_GAP_MILLIS}ms"), messages.toString())
    }

    @Test
    fun fullFrameSequenceMatchesDartTest() {
        val image = HexImage(
            mapOf(0xfe0000 to 1, 0xfe0080 to 2, 0xff0000 to 3, 0xff0100 to 4),
        )
        val transport = ScriptedHidTransport()
        (listOf(ack(0x01), ack(0x05), ack(0x03)) + programmingAcks(4)).forEach {
            transport.script.add(it)
        }
        val result = HidFlasher.flashWithTransport(
            image,
            transport,
            reportGap = Duration.ZERO,
            sleeper = {},
        )
        assertTrue(result.success)
        // 每帧的首个报告：[reportID, 46, b9, 6a, len_hi, len_lo, payload0, ...]，
        // 因此命令在 report[6]，两字节地址在 report[7..8]。
        val heads = transport.writes
            .filter { report ->
                report.size > 9 &&
                    report[1] == 0x46.toByte() &&
                    report[2] == 0xb9.toByte() &&
                    report[3] == 0x6a.toByte()
            }
            .map { report ->
                (report[6].toInt() and 0xff) to
                    (((report[7].toInt() and 0xff) shl 8) or (report[8].toInt() and 0xff))
            }
        assertEquals(
            listOf(0x01, 0x05, 0x03, 0x32, 0x12, 0x02, 0x02, 0xff),
            heads.map { it.first },
        )
        assertEquals(
            listOf(0x0000, 0x0080, 0x0000, 0x0100),
            heads.filter { it.first in setOf(0x32, 0x12, 0x02) }.map { it.second },
        )
        // 报告契约：首字节恒为 report ID 槽 0x00；长度只可能是 64 或 65。
        assertTrue(transport.writes.all { it[0].toInt() == 0 })
        assertEquals(setOf(64, 65), transport.writes.map { it.size }.toSet())
        assertEquals(8, transport.frames)
        assertTrue(transport.closed)
    }

    @Test
    fun detectDeviceCountSwallowsTransportErrors() {
        assertEquals(
            0,
            HidFlasher(transportFactory = { throw UnsatisfiedLinkError("缺少原生库") })
                .detectDeviceCount(),
        )
        assertEquals(
            1,
            HidFlasher(transportFactory = { ScriptedHidTransport() }).detectDeviceCount(),
        )
    }

    @Test
    fun startValidatesHashThenRunsToDone() = withTempHexFile(VALID_APPLICATION_HEX) { path ->
        val sha256 = HidFlasher.normalizedHexSha256(path)
        val transport = ScriptedHidTransport()
        (listOf(ack(0x01), ack(0x05), ack(0x03)) + programmingAcks(2)).forEach {
            transport.script.add(it)
        }
        val events = ArrayList<FlashEvent>()
        val operation = HidFlasher(transportFactory = { transport })
            .start(path, sha256, onEvent = { events.add(it) })
        val result = operation.awaitResult(Duration.ofSeconds(10))
        operation.joinWorker()

        assertTrue(result.success)
        assertEquals(FlashStage.DONE, result.stage)
        assertEquals("烧录完成", result.message)
        assertEquals(FlashStage.PREPARING, events.first().stage)
        assertEquals("正在校验待烧录固件…", events.first().message)
        assertTrue(events.any { it.message == "烧录完成，主控板已运行新程序" })
        // 布局校验成功时不再额外发射事件（与 Dart `_runFlash` 一致）。
        assertFalse(events.any { it.message == "HEX 布局有效，共 9 字节" }, events.toString())
        assertTrue(transport.closed)
        assertEquals(0, transport.cancelCount)
    }

    @Test
    fun startRejectsChangedHexAndClosesTransport() =
        withTempHexFile(VALID_APPLICATION_HEX) { path ->
            val transport = ScriptedHidTransport()
            val events = ArrayList<FlashEvent>()
            val operation = HidFlasher(transportFactory = { transport })
                .start(path, "0".repeat(64), onEvent = { events.add(it) })
            val result = operation.awaitResult(Duration.ofSeconds(10))
            operation.joinWorker()

            assertFalse(result.success)
            assertEquals(FlashStage.PREPARING, result.stage)
            assertEquals("HEX 已丢失或内容发生变化，请重新编译", result.message)
            assertEquals(
                listOf("正在校验待烧录固件…", "HEX 已丢失或内容发生变化，请重新编译"),
                events.map { it.message },
            )
            assertTrue(events.all { it.stage == FlashStage.PREPARING })
            assertTrue(transport.writes.isEmpty())
            assertTrue(transport.closed)
        }

    @Test
    fun startRejectsInvalidLayoutWithValidationMessage() =
        withTempHexFile(":0400000001020304f2\n:00000001ff") { path ->
            val sha256 = HidFlasher.normalizedHexSha256(path)
            val transport = ScriptedHidTransport()
            val events = ArrayList<FlashEvent>()
            val operation = HidFlasher(transportFactory = { transport })
                .start(path, sha256, onEvent = { events.add(it) })
            val result = operation.awaitResult(Duration.ofSeconds(10))
            operation.joinWorker()

            assertFalse(result.success)
            assertEquals(FlashStage.PREPARING, result.stage)
            assertEquals("HEX 地址超出主控板应用区：0x0–0x3", result.message)
            assertTrue(
                events.any { it.message == "HEX 地址超出主控板应用区：0x0–0x3" },
                events.toString(),
            )
            assertTrue(transport.writes.isEmpty())
            assertTrue(transport.closed)
        }

    @Test
    fun startCancelInterruptsTransportAndReportsCanceled() =
        withTempHexFile(VALID_APPLICATION_HEX) { path ->
            val sha256 = HidFlasher.normalizedHexSha256(path)
            val transport = BlockingHidTransport()
            val events = ArrayList<FlashEvent>()
            val operation = HidFlasher(transportFactory = { transport })
                .start(path, sha256, onEvent = { events.add(it) })
            assertTrue(
                transport.readStarted.await(5, TimeUnit.SECONDS),
                "后台烧录没有进入阻塞读",
            )
            operation.cancel()
            val result = operation.awaitResult(Duration.ofSeconds(5))
            operation.joinWorker()

            assertFalse(result.success)
            assertTrue(result.canceled)
            assertEquals(FlashStage.CANCELED, result.stage)
            assertEquals("已取消烧录", result.message)
            assertTrue(transport.cancelCount.get() >= 1)
            assertTrue(transport.closed)
            assertEquals(FlashStage.PREPARING, events.first().stage)
        }

    @Test
    fun startTimesOutAndAutoCancels() = withTempHexFile(VALID_APPLICATION_HEX) { path ->
        val sha256 = HidFlasher.normalizedHexSha256(path)
        val transport = BlockingHidTransport()
        val operation = HidFlasher(
            transportFactory = { transport },
            timeout = Duration.ofMillis(200),
        ).start(path, sha256)
        val result = operation.awaitResult(Duration.ofSeconds(10))
        operation.joinWorker()

        assertFalse(result.success)
        assertTrue(result.canceled)
        assertEquals(FlashStage.CANCELED, result.stage)
        assertEquals("烧录超过 200 毫秒，已自动取消", result.message)
        assertTrue(transport.cancelCount.get() >= 1)
        assertTrue(transport.closed)
    }
}
