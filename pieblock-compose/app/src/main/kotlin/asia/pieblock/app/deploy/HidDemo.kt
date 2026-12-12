package asia.pieblock.app.deploy

import asia.pieblock.hid.HidProtocol
import asia.pieblock.hid.HidTransport
import asia.pieblock.hid.JnaHidTransport
import asia.pieblock.toolchain.BuildArtifact as ToolchainArtifact
import asia.pieblock.toolchain.CompilerKind
import asia.pieblock.toolchain.IntelHexValidator
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant

/**
 * 开发/演示模式开关。
 *
 * 设置环境变量 `PIEBLOCK_DEMO_HID=1`（或 JVM 属性 `-Dpieblock.demoHid=true`）后，
 * 烧录页会使用 [FakeHidTransport] 与 [DemoFirmware] 的内置示例固件，演示检测/进度/
 * 成功/失败全流程，不需要真实主控板。生产环境不设置时没有任何副作用。
 */
object DemoMode {
    /** 环境变量名。 */
    const val ENV_VAR: String = "PIEBLOCK_DEMO_HID"

    /** JVM 系统属性名（与 Dart/Flutter 端保持同名习惯）。 */
    const val SYSTEM_PROPERTY: String = "pieblock.demoHid"

    /** 解析是否启用演示（[env] / [property] 可注入，便于纯逻辑测试）。 */
    fun enabled(
        env: String? = System.getenv(ENV_VAR),
        property: String? = System.getProperty(SYSTEM_PROPERTY),
    ): Boolean = isTruthy(property) || isTruthy(env)

    private fun isTruthy(raw: String?): Boolean {
        val text = raw?.trim()?.lowercase() ?: return false
        return text == "1" || text == "true" || text == "yes" || text == "on"
    }
}

/**
 * HID 传输层工厂：生产加载 JNA 原生库，演示模式返回内置假设备。
 *
 * 页面/控制器永远经本对象取传输层，因此「可注入」在测试里只需传入自己的
 * `transportFactory`（`HidFlasher` 构造参数）而不用改动页面。
 */
object HidTransportProvider {
    /** 按平台/演示开关创建传输层；库缺失时抛 `UnsatisfiedLinkError`（由调用方处理）。 */
    fun create(demo: Boolean = DemoMode.enabled()): HidTransport =
        if (demo) FakeHidTransport() else JnaHidTransport.load()
}

/**
 * 脚本化假 HID 设备（演示与单元测试用）。
 *
 * 按 `HidProtocol` 的帧格式解析主机报告流，对 `info / unlock / erase / 写块` 返回
 * ACK 帧（`46 B9 68` + 命令字节；写块额外带 `0x54` 成功字节），`reset` 不返回响应。
 * 与真实设备行为一致的部分只到协议层：不做任何时钟模拟，[read] 立即返回队列里的
 * 响应（`HidFlasher.flashWithTransport` 在 `reportGap=ZERO`、`sleeper={}` 下即可跑完）。
 *
 * @param devices 枚举到的设备数量；0 或大于 1 时打开失败/状态机按「找不到/多块」拒绝。
 * @param respondToWrites 为 false 时模拟「写块无响应」，用于演示失败重试与探活提示。
 */
class FakeHidTransport(
    private val devices: Int = 1,
    private val respondToWrites: Boolean = true,
) : HidTransport {
    private var opened: Boolean = false
    private val incoming = ArrayList<Byte>(256)
    private val responses = ArrayDeque<ByteArray>()

    /** 已接收的主机帧数（测试可断言主循环确实把数据写到了设备）。 */
    var receivedFrames: Int = 0
        private set

    override fun countDevices(): Int = devices

    override fun open(): Boolean {
        if (devices != 1) return false
        opened = true
        return true
    }

    override fun write(report: ByteArray): Boolean {
        if (!opened || devices != 1) return false
        // 每份报告首字节是 report ID 槽 0x00；其余是帧字节（末份会补零）。
        for (index in 1 until report.size) incoming.add(report[index])
        drainFrames()
        return true
    }

    override fun read(timeoutMilliseconds: Int): ByteArray =
        responses.removeFirstOrNull() ?: ByteArray(0)

    override fun cancel() {
        incoming.clear()
        responses.clear()
    }

    override fun close() {
        opened = false
    }

    private fun drainFrames() {
        while (true) {
            if (incoming.size < 5) return
            if (incoming[0] != 0x46.toByte() || incoming[1] != 0xb9.toByte()) {
                // 帧尾补零/坏数据：丢弃到下一个帧头，避免死循环。
                incoming.clear()
                return
            }
            val totalLength = ((incoming[3].toInt() and 0xff) shl 8) or (incoming[4].toInt() and 0xff)
            val frameSize = 3 + totalLength
            if (totalLength < 6 || frameSize > HID_FRAME_LIMIT) {
                incoming.clear()
                return
            }
            if (incoming.size < frameSize) return
            val frame = ByteArray(frameSize) { incoming[it] }
            repeat(frameSize) { incoming.removeAt(0) }
            handleFrame(frame)
        }
    }

    private fun handleFrame(frame: ByteArray) {
        if (frame.size < 6 || frame[2] != 0x6a.toByte()) return
        receivedFrames += 1
        val command = frame[5].toInt() and 0xff
        // reset（0xFF）没有响应；写块无响应模式用于演示重试与探活。
        if (command == 0xff || (command == 0x02 && !respondToWrites)) return
        // 写块命令有 0x32（用户区首块）/0x12（后续）/0x02（向量区）三种，设备统一回 ACK 命令 0x02；
        // 其它命令（info/unlock/erase）原样回显。
        val responseCommand = when (command) {
            0x12, 0x32, 0x02 -> 0x02
            else -> command
        }
        // 设备响应：帧头改为 68，payload[0]=命令、payload[1]=0x54（写块成功标志）。
        val payload = byteArrayOf(responseCommand.toByte(), 0x54, 0x00, 0x00, 0x00, 0x00, 0x00)
        val packet = HidProtocol.buildPacket(payload)
        packet[2] = 0x68.toByte()
        responses.addLast(packet)
    }

    private companion object {
        /** 单帧上限（含重新组装的 1ms 间隔报告），防止坏数据把内存撑爆。 */
        const val HID_FRAME_LIMIT: Int = 4096
    }
}

/** 演示固件：合法的 STC32G 应用区 HEX + 与内容匹配的 SHA-256 产物元数据。 */
class DemoFirmwareArtifact(
    val artifact: ToolchainArtifact,
    val hexPath: Path,
)

/**
 * 演示模式的内置固件。
 *
 * 生成一份只有几个字节、但布局完全合法的 HEX（用户区 0xFE0000 一个字节 +
 * 0xFF0000 起的完整 LJMP 复位向量），并通过 toolchain 的校验器确认有效。
 * 让「没有真实工程/没有工具链」的开发机也能演示 HID 检测、烧录进度与取消。
 */
object DemoFirmware {
    /** 演示 HEX 文件名。 */
    const val FILE_NAME: String = "pieblock-demo-firmware.hex"

    /** 默认演示目录：`<应用数据目录>/demo`。 */
    fun defaultDirectory(): Path =
        asia.pieblock.app.platform.AppPaths.appDataDirectory().resolve("demo")

    /**
     * 生成合法 HEX 文本（末尾换行）。
     *
     * 记录：扩展线性地址 `0x00FE` → 用户区一字节；扩展线性地址 `0x00FF` →
     * 复位向量 `02 00 00`；最后 EOF。所有校验和由 [record] 计算。
     */
    fun hexText(): String {
        val builder = StringBuilder(256)
        builder.append(record(address = 0x0000, type = 4, data = byteArrayOf(0x00, 0xfe.toByte())))
        builder.append('\n')
        builder.append(record(address = 0x0000, type = 0, data = byteArrayOf(0x00)))
        builder.append('\n')
        builder.append(record(address = 0x0000, type = 4, data = byteArrayOf(0x00, 0xff.toByte())))
        builder.append('\n')
        builder.append(record(address = 0x0000, type = 0, data = byteArrayOf(0x02)))
        builder.append('\n')
        builder.append(record(address = 0x0001, type = 0, data = byteArrayOf(0x00)))
        builder.append('\n')
        builder.append(record(address = 0x0002, type = 0, data = byteArrayOf(0x00)))
        builder.append('\n')
        builder.append(record(address = 0x0000, type = 1, data = ByteArray(0)))
        builder.append('\n')
        return builder.toString()
    }

    /**
     * 创建（覆盖写出）演示固件并返回产物元数据。
     *
     * @param directory 演示目录；默认 [defaultDirectory]。
     * @throws IllegalStateException 生成的 HEX 未通过应用区校验（不应发生）。
     */
    fun ensure(directory: Path = defaultDirectory()): DemoFirmwareArtifact {
        Files.createDirectories(directory)
        val hexPath = directory.resolve(FILE_NAME)
        val text = hexText()
        Files.writeString(hexPath, text, StandardCharsets.UTF_8)
        val check = IntelHexValidator.validateApplication(hexPath.toString())
        if (!check.ok) throw IllegalStateException("演示 HEX 布局无效：${check.message}")
        val byteCount = check.image?.bytes?.size ?: 0
        val contentHash = sha256Hex(text)
        val artifact = ToolchainArtifact(
            hexPath = hexPath.toString(),
            hexSha256 = contentHash,
            fingerprint = sha256Hex("$DEMO_FINGERPRINT_SEED|$contentHash"),
            sourceSha256 = sha256Hex(DEMO_SOURCE_CODE),
            compiler = CompilerKind.Sdcc,
            compilerFingerprint = "pieblock-demo",
            templateVersion = DEMO_TEMPLATE_VERSION,
            builtAt = Instant.now(),
            byteCount = byteCount,
            warningCount = 0,
            lastFlashedAt = null,
        )
        return DemoFirmwareArtifact(artifact = artifact, hexPath = hexPath)
    }

    /** LF 规范化后的 SHA-256（与 hid `normalizedHexSha256`、toolchain `shaFile` 同一口径）。 */
    fun sha256Hex(text: String): String {
        val normalized = text.replace("\r\n", "\n")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun record(address: Int, type: Int, data: ByteArray): String {
        val values = ArrayList<Int>(data.size + 5)
        values.add(data.size)
        values.add((address shr 8) and 0xff)
        values.add(address and 0xff)
        values.add(type)
        for (byte in data) values.add(byte.toInt() and 0xff)
        val checksum = (0x100 - (values.sum() and 0xff)) and 0xff
        return buildString {
            append(':')
            for (value in values) append("%02X".format(value))
            append("%02X".format(checksum))
        }
    }

    private const val DEMO_FINGERPRINT_SEED = "pieblock-compose-demo-firmware-v1"
    private const val DEMO_SOURCE_CODE = "/* PIE-Block 演示固件：仅用于演示 HID 烧录流程 */\n"
    private const val DEMO_TEMPLATE_VERSION = "demo_v1"

}
