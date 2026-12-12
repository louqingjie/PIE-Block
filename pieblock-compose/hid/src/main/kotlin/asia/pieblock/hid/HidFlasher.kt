package asia.pieblock.hid

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 烧录阶段（与 Dart `FlashStage` 一一对应；[wireName] 是 Dart 枚举名/日志字段）。
 */
enum class FlashStage(val wireName: String) {
    PREPARING("preparing"),
    CONNECTING("connecting"),
    ERASING("erasing"),
    PROGRAMMING("programming"),
    RESETTING("resetting"),
    DONE("done"),
    CANCELED("canceled"),
    ;

    companion object {
        /** 按 Dart 枚举名（`"preparing"` 等）解析，供 golden 对拍与日志回放。 */
        fun fromWireName(wireName: String): FlashStage =
            entries.firstOrNull { it.wireName == wireName }
                ?: throw IllegalArgumentException("未知烧录阶段：$wireName")
    }
}

/** 一条烧录进度事件（Dart `FlashEvent`）。[current]/[total] 仅在写块进度时非空。 */
data class FlashEvent(
    val stage: FlashStage,
    val message: String,
    val current: Int? = null,
    val total: Int? = null,
)

/** 烧录结果（Dart `FlashResult`）。 */
data class FlashResult(
    val success: Boolean,
    val stage: FlashStage,
    val message: String,
    val canceled: Boolean = false,
)

/**
 * 后台烧录任务（Dart `FlashOperation`）。
 *
 * Dart 侧用 `Stream<FlashEvent>` 广播事件；JVM 侧改为调用 [HidFlasher.start] 时
 * 传入回调（事件在后台线程按顺序触发），结果用 [result] 等待。
 */
class FlashOperation internal constructor(
    /** 最终结果；取消/超时后立即完成（后台线程随后退出）。 */
    val result: CompletableFuture<FlashResult>,
    private val cancelAction: () -> Unit,
    private val worker: Thread,
) {
    /** 请求取消烧录；传输层会被打断并关闭。 */
    fun cancel() {
        cancelAction()
    }

    /** 阻塞等待结果（默认最多 120 秒；超时抛 [java.util.concurrent.TimeoutException]）。 */
    fun awaitResult(timeout: Duration = Duration.ofSeconds(120)): FlashResult =
        result.get(timeout.toMillis(), TimeUnit.MILLISECONDS)

    /** 等待后台线程退出（测试/退出清理用）。 */
    internal fun joinWorker(milliseconds: Long = 5_000) {
        worker.join(milliseconds)
    }
}

/**
 * HID 烧录器：连接 → 擦除 → 128 字节分块写入（含无响应重试）→ 复位，
 * 失败时探活并给出可操作的指引（与 Dart `HidFlasher` / `flasher.dart` 对齐）。
 *
 * 两个入口：
 * - [flashWithTransport]（静态）：在给定传输层上跑完整状态机，供 CLI/测试直接
 *   对拍 golden；不创建线程、不做 90 秒超时；
 * - [start]（实例）：`HidFlasher.start(hexPath, expectedSha256, onEvent)` 先校验
 *   HEX 文件哈希与应用区布局，再在后台线程跑状态机，支持取消与 90 秒硬超时
 *   （对应 Dart 的 isolate/`FlashOperation` 封装）。
 */
class HidFlasher(
    /** 传输层工厂（测试注入假设备；生产默认加载 JNA 原生库）。 */
    private val transportFactory: () -> HidTransport = { desktopTransport() },
    /** HEX 校验器（默认内置 [IntelHexValidator]；接线 toolchain 后可注入其实现）。 */
    private val hexValidator: (Path) -> HexValidationResult = {
        IntelHexValidator.validateApplication(it)
    },
    /** 后台烧录硬超时（Dart 固定 90 秒；测试可缩短）。 */
    private val timeout: Duration = DEFAULT_TIMEOUT,
) {
    /**
     * 枚举处于 ISP 模式的主控板数量；任何异常（库缺失、权限不足等）都按 0 返回
     * （Dart `detectDeviceCount` 语义）。
     */
    fun detectDeviceCount(): Int =
        try {
            transportFactory().countDevices()
        } catch (_: Throwable) {
            0
        }

    /**
     * 校验 HEX 并启动后台烧录（Dart `start` 的 JVM 版本）。
     *
     * 事件序列与 Dart 完全一致：`正在校验待烧录固件…` → 需要时 `HEX 已丢失或内容
     * 发生变化，请重新编译` / 布局校验文案 → 连接/擦除/写块/复位/完成事件。
     * 取消为 `FlashStage.CANCELED` + `已取消烧录`，超时为 `烧录超过 90 秒，已自动取消`。
     */
    fun start(
        hexPath: Path,
        expectedSha256: String,
        onEvent: (FlashEvent) -> Unit = {},
    ): FlashOperation {
        // 与 Dart 一样在调用线程创建传输层：库缺失等错误直接抛给调用方。
        val transport = transportFactory()
        val completed = java.util.concurrent.atomic.AtomicBoolean(false)
        val lock = Any()
        val result = CompletableFuture<FlashResult>()

        fun emit(event: FlashEvent) {
            synchronized(lock) {
                if (completed.get()) return
                onEvent(event)
            }
        }

        fun finishCanceled(message: String) {
            synchronized(lock) {
                if (completed.get()) return
                completed.set(true)
            }
            cancelActive(transport)
            result.complete(
                FlashResult(
                    success = false,
                    stage = FlashStage.CANCELED,
                    message = message,
                    canceled = true,
                ),
            )
        }

        val worker = Thread(
            {
                var value: FlashResult
                try {
                    value = runFlash(hexPath, expectedSha256, transport, hexValidator, ::emit)
                } catch (error: Throwable) {
                    value = FlashResult(
                        success = false,
                        stage = FlashStage.PREPARING,
                        message = errorText(error),
                    )
                } finally {
                    transport.close()
                }
                val shouldComplete = synchronized(lock) {
                    if (completed.get()) {
                        false
                    } else {
                        completed.set(true)
                        true
                    }
                }
                if (shouldComplete) {
                    result.complete(value)
                }
            },
            "pieblock-hid-flash",
        ).apply { isDaemon = true }
        worker.start()

        val timer = ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "pieblock-hid-timeout").apply { isDaemon = true }
        }
        timer.schedule(
            {
                finishCanceled("烧录超过 ${timeoutText(timeout)}，已自动取消")
            },
            timeout.toMillis(),
            TimeUnit.MILLISECONDS,
        )
        result.whenComplete { _, _ -> timer.shutdownNow() }

        return FlashOperation(
            result = result,
            cancelAction = { finishCanceled("已取消烧录") },
            worker = worker,
        )
    }

    /** 取消当前传输层（打断阻塞读）并关闭句柄；与 Dart `_cancelActive` 等价。 */
    private fun cancelActive(transport: HidTransport?) {
        if (transport == null) return
        try {
            transport.cancel()
        } catch (_: Throwable) {
        }
        try {
            transport.close()
        } catch (_: Throwable) {
        }
    }

    companion object {
        /** 写块无响应时的最大尝试次数（Dart `defaultWriteAttempts`）。 */
        const val DEFAULT_WRITE_ATTEMPTS = 3

        /** 重发前的退避：给设备留出完成 flash 编程的时间（Dart 50ms）。 */
        val DEFAULT_RETRY_BACKOFF: Duration = Duration.ofMillis(50)

        /** 失败后探活（`info`）的超时（Dart 800ms）。 */
        val DEFAULT_PROBE_TIMEOUT: Duration = Duration.ofMillis(800)

        /** 帧内相邻报告之间的间隔（Dart `hidReportGap`，1ms）。 */
        val DEFAULT_REPORT_GAP: Duration = Duration.ofMillis(HID_REPORT_GAP_MILLIS)

        /** 后台烧录硬超时（Dart 90 秒）。 */
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(90)

        /** 生产传输层：加载平台原生库（Windows/Linux）。 */
        fun desktopTransport(): HidTransport = JnaHidTransport.load()

        /**
         * 在给定传输层上执行完整烧录状态机（Dart `flashWithTransport`）。
         *
         * 与 Dart 的差异仅在于：JVM 侧同步执行、用 [sleeper] 代替 `Future.delayed`。
         * 传入 [reportGap]=[Duration.ZERO]、[retryBackoff]=[Duration.ZERO] 并使用
         * 不真正休眠的 [sleeper] 时，可用脚本化假设备逐事件/逐字节对拍 golden。
         *
         * @param onEvent 事件回调（在调用线程同步触发）。
         * @param sleeper 休眠函数（毫秒）；测试可注入记录/空实现。
         */
        fun flashWithTransport(
            image: HexImage,
            transport: HidTransport,
            onEvent: (FlashEvent) -> Unit = {},
            reportGap: Duration = DEFAULT_REPORT_GAP,
            writeAttempts: Int = DEFAULT_WRITE_ATTEMPTS,
            retryBackoff: Duration = DEFAULT_RETRY_BACKOFF,
            probeTimeout: Duration = DEFAULT_PROBE_TIMEOUT,
            sleeper: (Long) -> Unit = ::sleepMillis,
        ): FlashResult {
            val gapMillis = reportGap.toMillis()
            val deviceCount = transport.countDevices()
            if (deviceCount != 1) {
                return FlashResult(
                    success = false,
                    stage = FlashStage.CONNECTING,
                    message = if (deviceCount == 0) {
                        "未找到处于 ISP 模式的主控板"
                    } else {
                        "检测到多块主控板，请只连接一块"
                    },
                )
            }
            if (!transport.open()) {
                // 与 Dart 一致：打开失败直接返回，try/finally 之外不关闭句柄。
                return FlashResult(
                    success = false,
                    stage = FlashStage.CONNECTING,
                    message = "无法打开 USB-HID 设备",
                )
            }
            var activeStage = FlashStage.CONNECTING
            var blockIndex = -1
            var blockTotal = 0
            try {
                onEvent(FlashEvent(FlashStage.CONNECTING, "正在连接主控板引导程序…"))
                // 把生效的节奏写进日志：排查时一眼就能看出跑的是不是带节流修复的构建。
                onEvent(FlashEvent(FlashStage.CONNECTING, "帧内报告间隔 ${gapMillis}ms"))
                HidProtocol.expectAck(
                    transport,
                    HidProtocol.INFO_PAYLOAD,
                    "info",
                    command = 0x01,
                    reportGapMillis = gapMillis,
                    sleeper = sleeper,
                )
                HidProtocol.expectAck(
                    transport,
                    HidProtocol.UNLOCK_PAYLOAD,
                    "unlock",
                    command = 0x05,
                    reportGapMillis = gapMillis,
                    sleeper = sleeper,
                )
                activeStage = FlashStage.ERASING
                onEvent(FlashEvent(activeStage, "正在擦除主控板程序区…"))
                HidProtocol.expectAck(
                    transport,
                    HidProtocol.ERASE_PAYLOAD,
                    "erase",
                    command = 0x03,
                    reportGapMillis = gapMillis,
                    sleeper = sleeper,
                )
                val blocks = HidProtocol.buildWriteBlocks(image)
                blockTotal = blocks.size
                activeStage = FlashStage.PROGRAMMING
                for ((index, block) in blocks.withIndex()) {
                    blockIndex = index
                    val label = "写入 0x" + block.address.toString(16).padStart(4, '0')
                    val payload = ByteArray(5 + block.data.size)
                    payload[0] = block.command.toByte()
                    payload[1] = ((block.address shr 8) and 0xff).toByte()
                    payload[2] = (block.address and 0xff).toByte()
                    payload[3] = 0x5a.toByte()
                    payload[4] = 0xa5.toByte()
                    block.data.copyInto(payload, destinationOffset = 5)
                    var response: ByteArray? = null
                    var attempt = 1
                    while (response == null) {
                        try {
                            response = HidProtocol.expectAck(
                                transport,
                                payload,
                                label,
                                command = 0x02,
                                reportGapMillis = gapMillis,
                                sleeper = sleeper,
                            )
                        } catch (noResponse: HidNoResponseException) {
                            if (attempt >= writeAttempts) throw noResponse
                            onEvent(
                                FlashEvent(
                                    activeStage,
                                    "$label 无响应，正在重发（第 ${attempt + 1}/$writeAttempts 次）",
                                ),
                            )
                            sleeper(retryBackoff.toMillis())
                            attempt++
                        }
                    }
                    if (response.size < 7 || response[6] != 0x54.toByte()) {
                        throw HidStateException("$label 未确认成功")
                    }
                    onEvent(
                        FlashEvent(
                            activeStage,
                            "正在写入固件 ${index + 1}/${blocks.size}",
                            current = index + 1,
                            total = blocks.size,
                        ),
                    )
                }
                activeStage = FlashStage.RESETTING
                onEvent(FlashEvent(activeStage, "写入完成，正在复位主控板…"))
                for (report in HidProtocol.splitReports(
                    HidProtocol.buildPacket(HidProtocol.RESET_PAYLOAD),
                )) {
                    transport.write(report)
                }
                sleeper(200)
                onEvent(FlashEvent(FlashStage.DONE, "烧录完成，主控板已运行新程序"))
                return FlashResult(
                    success = true,
                    stage = FlashStage.DONE,
                    message = "烧录完成",
                )
            } catch (error: Throwable) {
                // 写块阶段（以及连接/擦除阶段的设备静默）统一走探活 + 操作指引：
                // 在 Linux 上写报告本身也可能失败（hidraw 的 OUT URB 忙），只报
                // 「写入报告失败」用户看不懂下一步该做什么。
                return if (error is HidNoResponseException || blockIndex >= 0) {
                    reportInterruption(
                        error = error,
                        transport = transport,
                        stage = activeStage,
                        blockIndex = blockIndex,
                        blockTotal = blockTotal,
                        writeAttempts = writeAttempts,
                        probeTimeout = probeTimeout,
                        onEvent = onEvent,
                        sleeper = sleeper,
                    )
                } else {
                    val message = errorText(error)
                    onEvent(FlashEvent(activeStage, message))
                    FlashResult(success = false, stage = activeStage, message = message)
                }
            } finally {
                transport.close()
            }
        }

        /** `_runFlash`：校验 HEX 哈希与应用区布局，再进入状态机。 */
        internal fun runFlash(
            hexPath: Path,
            expectedSha256: String,
            transport: HidTransport,
            hexValidator: (Path) -> HexValidationResult,
            emit: (FlashEvent) -> Unit,
        ): FlashResult {
            emit(FlashEvent(FlashStage.PREPARING, "正在校验待烧录固件…"))
            if (!Files.exists(hexPath) || normalizedHexSha256(hexPath) != expectedSha256) {
                val message = "HEX 已丢失或内容发生变化，请重新编译"
                emit(FlashEvent(FlashStage.PREPARING, message))
                throw HidStateException(message)
            }
            val validation = hexValidator(hexPath)
            if (!validation.ok) {
                emit(FlashEvent(FlashStage.PREPARING, validation.message))
                throw HidStateException(validation.message)
            }
            return flashWithTransport(validation.image!!, transport, emit)
        }

        /**
         * 黄金哈希采用 LF 规范化内容（与 Dart `_normalizedHexSha` 一致）：Windows
         * 以 CRLF 写出、Linux 以 LF 写出，统一去除 CRLF 后再算 SHA-256。
         */
        internal fun normalizedHexSha256(path: Path): String {
            val text = String(Files.readAllBytes(path), StandardCharsets.UTF_8)
            val normalized = text.replace("\r\n", "\n")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(normalized.toByteArray(StandardCharsets.UTF_8))
            val builder = StringBuilder(digest.size * 2)
            for (value in digest) {
                builder.append((value.toInt() and 0xff).toString(16).padStart(2, '0'))
            }
            return builder.toString()
        }

        /** 界面可见的失败文案：只取 StateError 等价异常的 message（Dart `_errorText`）。 */
        internal fun errorText(error: Throwable): String =
            if (error is HidStateException) error.text else error.toString()

        /** 阶段中文名（Dart `_stageText`），用于中断提示。 */
        internal fun stageText(stage: FlashStage): String = when (stage) {
            FlashStage.CONNECTING -> "连接引导程序"
            FlashStage.ERASING -> "擦除程序区"
            FlashStage.PROGRAMMING -> "写入固件"
            FlashStage.RESETTING -> "复位主控板"
            FlashStage.PREPARING -> "校验固件"
            FlashStage.DONE, FlashStage.CANCELED -> "烧录"
        }

        /**
         * 烧录中断的收尾（Dart `_reportInterruption`）：先用只读的 `info` 探活，
         * 再按「仍在 ISP 模式」与「已退出/掉线」两种情况给出不同的操作指引。
         */
        private fun reportInterruption(
            error: Throwable,
            transport: HidTransport,
            stage: FlashStage,
            blockIndex: Int,
            blockTotal: Int,
            writeAttempts: Int,
            probeTimeout: Duration,
            onEvent: (FlashEvent) -> Unit,
            sleeper: (Long) -> Unit,
        ): FlashResult {
            val noResponse = error is HidNoResponseException
            val label = if (error is HidNoResponseException) {
                error.label
            } else {
                errorText(error)
            }
            val where = if (blockIndex < 0) {
                "${stageText(stage)}（$label）"
            } else {
                "第 ${blockIndex + 1}/$blockTotal 块（$label）"
            }
            onEvent(
                FlashEvent(
                    stage,
                    "$where：${if (noResponse) "连续 $writeAttempts 次无响应" else "写入中断"}，烧录中断",
                ),
            )
            val alive = probeAlive(transport, probeTimeout, sleeper)
            val reason = if (noResponse) "无响应" else ""
            return if (alive) {
                onEvent(
                    FlashEvent(
                        stage,
                        "主控板仍在 ISP 模式：直接点「烧录当前固件」重试即可，无需重新编译。",
                    ),
                )
                FlashResult(
                    success = false,
                    stage = stage,
                    message = "烧录中断：$where$reason，设备仍在 ISP 模式，可直接重试",
                )
            } else {
                onEvent(
                    FlashEvent(
                        stage,
                        "主控板已无响应：请关闭四个开关，给主控板断电几秒后重新上电，" +
                            "再点「烧录当前固件」用同一份固件重试，无需重新编译。",
                    ),
                )
                FlashResult(
                    success = false,
                    stage = stage,
                    message = "烧录中断：$where$reason，请断电重新上电后重试",
                )
            }
        }

        /** 写块失败后的探活：`info` 是只读命令，不改变设备状态（Dart `_probeAlive`）。 */
        private fun probeAlive(
            transport: HidTransport,
            timeout: Duration,
            sleeper: (Long) -> Unit,
        ): Boolean =
            try {
                HidProtocol.expectAck(
                    transport,
                    HidProtocol.INFO_PAYLOAD,
                    "info",
                    command = 0x01,
                    timeoutMilliseconds = timeout.toMillis().toInt(),
                    reportGapMillis = HID_REPORT_GAP_MILLIS,
                    sleeper = sleeper,
                )
                true
            } catch (_: Throwable) {
                false
            }

        /** 超时文案：默认 90 秒与 Dart 完全一致；测试注入的毫秒级超时按毫秒显示。 */
        internal fun timeoutText(timeout: Duration): String {
            val millis = timeout.toMillis()
            return if (millis > 0 && millis % 1000 == 0L) {
                "${timeout.seconds} 秒"
            } else {
                "$millis 毫秒"
            }
        }
    }
}
