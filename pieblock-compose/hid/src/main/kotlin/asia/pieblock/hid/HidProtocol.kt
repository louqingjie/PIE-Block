package asia.pieblock.hid

/**
 * STC32G ROM USB-HID ISP 烧录协议（与 `packages/pieblock_hid/lib/src/protocol.dart`
 * 逐字节对齐）。
 *
 * 帧格式：
 * ```
 * 主机→设备: 46 B9 6A <len_hi> <len_lo> <payload...> <csum_hi> <csum_lo> 16
 * 设备→主机: 46 B9 68 ...
 * ```
 * 大帧拆成多份 HID 报告（首字节为 report ID 槽 `0x00`），报告之间保留
 * [HID_REPORT_GAP_MILLIS] 的间隔；设备按帧长度字段跨报告重组。
 */

/** STC32G 主控板 USB ISP 的厂商 ID（Dart `hidVid`）。 */
const val HID_VID = 0x34bf

/** STC32G 主控板 USB ISP 的产品 ID（Dart `hidPid`）。 */
const val HID_PID = 0x1001

/** 固件分块大小（字节）。 */
const val FLASH_BLOCK_SIZE = 128

/** 用户代码区基址：ISP 写地址 = hex 地址 - [CODE_BASE]。 */
const val CODE_BASE = 0xfe0000

/** 向量/关键数据区基址：ISP 写地址 = hex 地址 - [VECTOR_BASE]。 */
const val VECTOR_BASE = 0xff0000

/**
 * 同一帧拆出的相邻 HID 报告之间的间隔（毫秒）。
 *
 * 已验证的参考实现（`stc32g/toolchain/stcflash/pie_block_hid.py`）在每个报告之间
 * 留 1ms：设备固件按帧长度字段跨报告重组，报告贴得太紧时会丢帧（实测首块正常、
 * 紧接的下一块完全无响应）。Dart 移植时漏掉过这一间隔，这里与 Dart 一致。
 */
const val HID_REPORT_GAP_MILLIS = 1L

/** 单份 HID 报告本体长度（不含 report ID 槽，Dart `splitReports` 的 64 字节步长）。 */
const val HID_REPORT_PAYLOAD = 64

/** 读取响应时原生层的缓冲区容量（与 Dart `NativeHidTransport.read` 的 256 一致）。 */
const val HID_READ_CAPACITY = 256

/** 设备在超时时间内没有返回任何报告（Dart `HidNoResponseException`）。 */
class HidNoResponseException(val label: String) : Exception("$label：设备无响应") {
    override fun toString(): String = "$label：设备无响应"
}

/**
 * 与 Dart `StateError(message)` 对应。
 *
 * 界面文案只取 [text]，避免状态栏出现 `Bad state: ` 这类运行时前缀。
 */
class HidStateException(val text: String) : Exception(text) {
    override fun toString(): String = text
}

/**
 * 与 Dart `FormatException(message)` 对应（HEX 地址无法映射到 ISP 时抛出），
 * `toString()` 保留 Dart 侧的 `FormatException: ` 前缀以保持错误文案一致。
 */
class HidFormatException(message: String) : Exception(message) {
    override fun toString(): String = "FormatException: $message"
}

/** 一个待写入的 flash 块（Dart `FlashBlock`）。 */
class FlashBlock(
    /** ISP 写地址（128 字节块粒度）。 */
    val address: Int,
    /** 写命令：用户区首块 `0x32`、用户区后续 `0x12`、向量区 `0x02`。 */
    val command: Int,
    /** 128 字节块内容（同块空白补零）。 */
    val data: ByteArray,
) {
    override fun toString(): String =
        "FlashBlock(address=0x${address.toString(16)}, command=0x${command.toString(16)}, data=${data.size}B)"
}

/** 帧编码、报告拆分、HEX→写块映射与 ACK 交互（Dart `HidProtocol`）。 */
object HidProtocol {
    /** `info` 命令 payload：探测 ISP 状态（只读）。 */
    val INFO_PAYLOAD: ByteArray = byteArrayOf(0x01, 0, 0, 0, 0, 0, 0, 0x80.toByte(), 0)

    /** `unlock` 命令 payload。 */
    val UNLOCK_PAYLOAD: ByteArray = byteArrayOf(0x05, 0, 0, 0x5a, 0xa5.toByte())

    /** `erase` 命令 payload。 */
    val ERASE_PAYLOAD: ByteArray = byteArrayOf(0x03, 0, 0, 0x5a, 0xa5.toByte())

    /** `reset` 命令 payload：写完固件后复位运行（无响应）。 */
    val RESET_PAYLOAD: ByteArray = byteArrayOf(0xff.toByte())

    /**
     * 构造完整帧：`46 B9 6A` + 2 字节大端长度 + payload + 2 字节大端校验和 + `16`。
     *
     * 长度 = payload + 6（含方向字节、长度、校验与帧尾），校验和 = 从方向字节
     * (`0x6A`) 到 payload 末尾的和（`sum & 0xFFFF`）。
     */
    fun buildPacket(payload: ByteArray): ByteArray {
        val totalLength = payload.size + 6
        val packet = ArrayList<Int>(payload.size + 8)
        packet.add(0x46)
        packet.add(0xb9)
        packet.add(0x6a)
        packet.add((totalLength shr 8) and 0xff)
        packet.add(totalLength and 0xff)
        for (value in payload) packet.add(value.toInt() and 0xff)
        var checksum = 0
        for (index in 2 until packet.size) {
            checksum = (checksum + packet[index]) and 0xffff
        }
        packet.add((checksum shr 8) and 0xff)
        packet.add(checksum and 0xff)
        packet.add(0x16)
        return ByteArray(packet.size) { index -> packet[index].toByte() }
    }

    /**
     * 把完整帧拆成 HID 报告：
     *
     * - 每份报告首字节是 report ID 槽 `0x00`（Windows 的 `pb_hid_write` 要求
     *   `length ≤ OutputReportByteLength`，Linux hidraw 则原样交给设备）；
     * - 报告载荷按 [HID_REPORT_PAYLOAD] 步长切分，不足补零；
     * - 切到整 64 字节时该报告为 65 字节，最后一份补齐到 64 字节。
     */
    fun splitReports(packet: ByteArray): List<ByteArray> {
        val reports = ArrayList<ByteArray>()
        var offset = 0
        while (offset < packet.size) {
            val end = minOf(offset + HID_REPORT_PAYLOAD, packet.size)
            val wireLength = maxOf(HID_REPORT_PAYLOAD, 1 + (end - offset))
            val wire = ByteArray(wireLength)
            packet.copyInto(wire, destinationOffset = 1, startIndex = offset, endIndex = end)
            reports.add(wire)
            offset += HID_REPORT_PAYLOAD
        }
        return reports
    }

    /**
     * 把 HEX 镜像映射为 ISP 写块计划（Dart `buildWriteBlocks`）：
     *
     * - `0xFE0000–0xFEFFFF` 用户区：首块命令 `0x32`、其后 `0x12`，地址 = hex - 0xFE0000；
     * - `0xFF0000` 起向量/关键数据区：命令 `0x02`，地址 = hex - 0xFF0000；
     * - 每块 128 字节，同块空白补零；用户区在前、向量区在后，各自按地址升序。
     *
     * @throws HidFormatException HEX 地址无法映射到 ISP（越界）
     */
    fun buildWriteBlocks(image: HexImage): List<FlashBlock> {
        val user = sortedMapOf<Int, ByteArray>()
        val high = sortedMapOf<Int, ByteArray>()
        for ((address, value) in image.bytes) {
            val target: java.util.SortedMap<Int, ByteArray>
            val base: Int
            if (address < VECTOR_BASE) {
                base = CODE_BASE
                target = user
            } else {
                base = VECTOR_BASE
                target = high
            }
            val relative = address - base
            if (relative < 0 || relative >= 0x10000) {
                throw HidFormatException("HEX 地址 0x${address.toString(16)} 无法映射到 ISP")
            }
            val block = relative / FLASH_BLOCK_SIZE
            val offsetInBlock = relative % FLASH_BLOCK_SIZE
            val data = target.getOrPut(block) { ByteArray(FLASH_BLOCK_SIZE) }
            data[offsetInBlock] = value.toByte()
        }
        val blocks = ArrayList<FlashBlock>(user.size + high.size)
        user.entries.forEachIndexed { index, entry ->
            blocks.add(
                FlashBlock(
                    address = entry.key * FLASH_BLOCK_SIZE,
                    command = if (index == 0) 0x32 else 0x12,
                    data = entry.value,
                ),
            )
        }
        for ((key, data) in high) {
            blocks.add(FlashBlock(address = key * FLASH_BLOCK_SIZE, command = 0x02, data = data))
        }
        return blocks
    }

    /**
     * 发送 payload 并等待命令 ACK（Dart `expectAck`）。
     *
     * @param commandOffset 响应 payload 内命令字节相对 `response[5]` 的偏移（Dart
     *   默认 0，烧录流程全部为 0）。
     * @param command 期望的响应命令字节（info=0x01、unlock=0x05、erase=0x03、写块=0x02）。
     * @param sleeper 报告间隔的休眠函数（测试可注入；生产用 `Thread.sleep`）。
     * @throws HidNoResponseException 设备在超时内没有返回任何报告（可原样重发）。
     * @throws HidStateException 写报告失败 / 响应帧头异常 / 响应命令异常。
     */
    fun expectAck(
        transport: HidTransport,
        payload: ByteArray,
        label: String,
        command: Int,
        commandOffset: Int = 0,
        timeoutMilliseconds: Int = 3000,
        reportGapMillis: Long = HID_REPORT_GAP_MILLIS,
        sleeper: (Long) -> Unit = ::sleepMillis,
    ): ByteArray {
        val packet = buildPacket(payload)
        var firstReport = true
        for (report in splitReports(packet)) {
            if (!firstReport && reportGapMillis > 0) {
                sleeper(reportGapMillis)
            }
            firstReport = false
            if (!transport.write(report)) {
                throw HidStateException("$label：写入报告失败")
            }
        }
        val response = transport.read(timeoutMilliseconds)
        if (response.isEmpty()) {
            throw HidNoResponseException(label)
        }
        if (response.size < 6 ||
            response[0] != 0x46.toByte() ||
            response[1] != 0xb9.toByte() ||
            response[2] != 0x68.toByte()
        ) {
            throw HidStateException("$label：响应帧头异常")
        }
        val commandIndex = 5 + commandOffset
        if (commandIndex >= response.size ||
            (response[commandIndex].toInt() and 0xff) != command
        ) {
            throw HidStateException("$label：响应命令异常")
        }
        return response
    }
}

/** 生产环境的报告间隔休眠；`<= 0` 时不做任何事（等价 Dart 的 `Duration.zero`）。 */
internal fun sleepMillis(milliseconds: Long) {
    if (milliseconds > 0) {
        Thread.sleep(milliseconds)
    }
}
