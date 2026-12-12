package asia.pieblock.hid

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * 脚本化假设备（对应 Dart `packages/pieblock_hid/test/hid_protocol_test.dart`
 * 的 `_FakeTransport` 与 `tui/parity/tools` 的 `_FakeTransport`）。
 *
 * - [script] 队列里的 `null` 表示设备这次没有回包；队列耗尽同样返回空；
 * - [failWriteFrom] 从第 N 份报告之后让 `write` 返回失败（模拟 Linux hidraw 的
 *   OUT URB 忙）；
 * - [frames]/[writeTimes] 是给帧序列与报告间隔断言用的观测点。
 */
internal class ScriptedHidTransport(
    var devices: Int = 1,
    private val openResult: Boolean = true,
) : HidTransport {
    val script: ArrayDeque<ByteArray?> = ArrayDeque()
    val writes: MutableList<ByteArray> = ArrayList()
    val writeTimes: MutableList<Long> = ArrayList()

    var failWriteFrom: Int? = null
    var openCalled: Boolean = false
    var opened: Boolean = false
    var closed: Boolean = false
    var closeCount: Int = 0
    var cancelCount: Int = 0

    private val clock = System.nanoTime()

    /** 已发出的帧数：每帧首个报告以 `00 46 B9 6A` 开头（wire[0] 是 report ID）。 */
    val frames: Int
        get() = writes.count { report ->
            report.size > 3 &&
                report[1] == 0x46.toByte() &&
                report[2] == 0xb9.toByte() &&
                report[3] == 0x6a.toByte()
        }

    override fun countDevices(): Int = devices

    override fun open(): Boolean {
        openCalled = true
        opened = openResult
        return openResult
    }

    override fun write(report: ByteArray): Boolean {
        writes.add(report.copyOf())
        writeTimes.add((System.nanoTime() - clock) / 1_000_000)
        val limit = failWriteFrom
        return !(limit != null && writes.size > limit)
    }

    override fun read(timeoutMilliseconds: Int): ByteArray {
        if (script.isEmpty()) return ByteArray(0)
        return script.removeFirst() ?: ByteArray(0)
    }

    override fun cancel() {
        cancelCount++
    }

    override fun close() {
        closeCount++
        closed = true
    }
}

/**
 * 会阻塞在 `read` 上的假设备：用于覆盖取消/超时路径。[cancel] 会释放阻塞。
 */
internal class BlockingHidTransport : HidTransport {
    private val gate = CountDownLatch(1)
    val readStarted = CountDownLatch(1)
    val cancelCount = AtomicInteger()

    @Volatile
    var closed: Boolean = false

    override fun countDevices(): Int = 1

    override fun open(): Boolean = true

    override fun write(report: ByteArray): Boolean = true

    override fun read(timeoutMilliseconds: Int): ByteArray {
        readStarted.countDown()
        gate.await()
        return ByteArray(0)
    }

    override fun cancel() {
        cancelCount.incrementAndGet()
        gate.countDown()
    }

    override fun close() {
        closed = true
    }
}

/**
 * 构造一条最小设备响应帧，字节布局与 Dart golden 生成脚本里的 `ack()` 完全一致：
 * `[46, b9, 68, 0, rest.size+3, command, ...rest, 0, 0]`。
 *
 * 状态机只读前 7 字节（帧头 / 命令 / `0x54`），尾部校验字节不参与判定，与 Dart
 * 测试假设备保持同一份脚本即可逐字节对拍写报告与事件。
 */
internal fun deviceAck(command: Int, rest: ByteArray = ByteArray(0)): ByteArray {
    val frame = ByteArray(8 + rest.size)
    frame[0] = 0x46
    frame[1] = 0xb9.toByte()
    frame[2] = 0x68
    frame[3] = 0
    frame[4] = (rest.size + 3).toByte()
    frame[5] = command.toByte()
    rest.copyInto(frame, destinationOffset = 6)
    return frame
}

/**
 * golden 加载器：优先读模块资源 `golden/m2.json`（由
 * `pieblock-compose/tools/golden/bin/export_m2.dart` 生成）；资源缺失时回退上游
 * 快照 `tui/parity/golden/m2/m2.json`（TODO：该快照的 flasher 为空）。
 */
internal object GoldenM2 {
    private const val RESOURCE = "golden/m2.json"
    private const val REPO_SNAPSHOT = "tui/parity/golden/m2/m2.json"

    fun load(): Map<String, Any?> {
        val stream = GoldenM2.javaClass.classLoader.getResourceAsStream(RESOURCE)
        if (stream != null) {
            stream.use {
                return TestJson.asMap(
                    TestJson.parse(it.readBytes().toString(StandardCharsets.UTF_8)),
                )
            }
        }
        // TODO(golden): 模块 golden 资源缺失时回退上游仓库快照（其 flasher 为空）。
        val repoRoot = findRepoRoot()
            ?: error("找不到 golden/m2.json 资源，也找不到仓库根目录（$REPO_SNAPSHOT）")
        val path = repoRoot.resolve(REPO_SNAPSHOT)
        check(Files.exists(path)) { "仓库快照不存在：$path" }
        println("TODO(golden): 使用仓库快照 $path（模块资源 golden/m2.json 缺失）")
        return TestJson.asMap(TestJson.parse(Files.readString(path, StandardCharsets.UTF_8)))
    }

    private fun findRepoRoot(): Path? {
        var candidate = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        repeat(4) {
            if (Files.exists(candidate.resolve(REPO_SNAPSHOT))) return candidate
            candidate = candidate.parent ?: return null
        }
        return null
    }
}

/** 测试用合法应用区 HEX（取自 m2 golden 的 `extended_address` 用例）。 */
internal const val VALID_APPLICATION_HEX =
    ":0200000400fefc\n" +
        ":0400000001020304f2\n" +
        ":0200000400fffb\n" +
        ":050000000200001020c9\n" +
        ":00000001ff"

/** 在临时目录里写一份文件并执行 [block]，结束后删除临时目录。 */
internal inline fun <T> withTempHexFile(content: String, block: (Path) -> T): T {
    val directory = Files.createTempDirectory("pieblock-hid-test")
    try {
        val path = directory.resolve("main.hex")
        Files.writeString(path, content, StandardCharsets.UTF_8)
        return block(path)
    } finally {
        directory.toFile().deleteRecursively()
    }
}
