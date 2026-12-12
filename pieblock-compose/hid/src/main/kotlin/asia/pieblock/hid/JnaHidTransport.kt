package asia.pieblock.hid

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native

/**
 * JNA 传输层骨架：调用仓库内 C ABI（`packages/pieblock_hid/src/pieblock_hid.h`）。
 *
 * 六个导出符号：
 * ```
 * int32_t pb_hid_count(void);
 * int32_t pb_hid_open(void);
 * int32_t pb_hid_write(const uint8_t* data, int32_t length);
 * int32_t pb_hid_read(uint8_t* destination, int32_t capacity, int32_t timeout_ms);
 * void    pb_hid_cancel(void);
 * void    pb_hid_close(void);
 * ```
 *
 * 库路径解析顺序：
 * 1. 调用方显式传入的 [load] `libraryPath`；
 * 2. 环境变量 `PIEBLOCK_HID_DLL`（与 Dart `NativeHidTransport` 一致）；
 * 3. 平台默认名：Windows `pieblock_hid.dll`、Linux `libpieblock_hid.so`。
 *
 * 不硬编码任何用户目录；库文件由构建脚本/C 工程按平台产出，本模块不负责构建。
 * 本仓库当前没有为本机编译的原生库，因此 [load] 在库缺失时抛出
 * `UnsatisfiedLinkError`（由 `HidFlasher.detectDeviceCount` 吞掉并返回 0）。
 */
class JnaHidTransport private constructor(
    private val library: PbHidLibrary,
) : HidTransport {
    override fun countDevices(): Int = library.pb_hid_count()

    override fun open(): Boolean = library.pb_hid_open() == 1

    override fun write(report: ByteArray): Boolean =
        library.pb_hid_write(report, report.size) == 1

    override fun read(timeoutMilliseconds: Int): ByteArray {
        val buffer = Memory(READ_CAPACITY.toLong())
        val length = library.pb_hid_read(buffer, READ_CAPACITY, timeoutMilliseconds)
        return if (length <= 0) ByteArray(0) else buffer.getByteArray(0, length)
    }

    override fun cancel() = library.pb_hid_cancel()

    override fun close() = library.pb_hid_close()

    companion object {
        const val ENV_LIBRARY_PATH = "PIEBLOCK_HID_DLL"

        /** 读取缓冲区容量（与 Dart 的 256 字节一致）。 */
        const val READ_CAPACITY = HID_READ_CAPACITY

        /** 按平台/环境变量加载原生库；库缺失时抛出 `UnsatisfiedLinkError`。 */
        fun load(libraryPath: String? = null): JnaHidTransport {
            val resolved = resolveLibraryPath(
                explicit = libraryPath,
                envValue = System.getenv(ENV_LIBRARY_PATH),
                osName = System.getProperty("os.name"),
            )
            return JnaHidTransport(Native.load(resolved, PbHidLibrary::class.java))
        }

        /**
         * 纯函数形式的库路径解析（不实际加载，便于单元测试）：
         * 显式路径 > 环境变量 > 平台默认名；不支持的平台抛出
         * [UnsupportedOperationException]（文案与 Dart 一致）。
         */
        internal fun resolveLibraryPath(
            explicit: String?,
            envValue: String?,
            osName: String?,
        ): String {
            if (!explicit.isNullOrBlank()) return explicit
            if (!envValue.isNullOrBlank()) return envValue
            return when (platformName(osName)) {
                "windows" -> "pieblock_hid.dll"
                "linux" -> "libpieblock_hid.so"
                else -> throw UnsupportedOperationException(
                    "USB-HID 烧录不支持当前平台（${platformName(osName)}）",
                )
            }
        }

        /** 把 `os.name` 映射成 Dart `Platform.operatingSystem` 的取值（windows/linux/macos）。 */
        internal fun platformName(osName: String?): String = when {
            osName == null -> "unknown"
            osName.startsWith("Windows", ignoreCase = true) -> "windows"
            osName.startsWith("Linux", ignoreCase = true) -> "linux"
            osName.startsWith("Mac", ignoreCase = true) ||
                osName.startsWith("Darwin", ignoreCase = true) -> "macos"

            else -> osName.lowercase()
        }
    }
}

/** JNA 映射的 C ABI 函数表（仅供 [JnaHidTransport] 使用）。 */
internal interface PbHidLibrary : Library {
    fun pb_hid_count(): Int

    fun pb_hid_open(): Int

    fun pb_hid_write(data: ByteArray, length: Int): Int

    fun pb_hid_read(destination: Memory, capacity: Int, timeoutMs: Int): Int

    fun pb_hid_cancel()

    fun pb_hid_close()
}
