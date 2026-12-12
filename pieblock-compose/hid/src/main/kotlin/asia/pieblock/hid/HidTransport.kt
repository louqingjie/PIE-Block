package asia.pieblock.hid

/**
 * HID 传输层抽象（Dart `HidTransport` 的同步等价版本）。
 *
 * 协议与烧录状态机只依赖本接口；测试用脚本化假设备，生产用
 * [JnaHidTransport]（Windows `pieblock_hid.dll` / Linux `libpieblock_hid.so`）。
 * JVM 侧没有 Dart 的事件循环，方法改为同步阻塞调用（与 TUI 的 Rust 移植一致）。
 */
interface HidTransport {
    /** 枚举处于 ISP 模式（VID/PID 匹配）的主控板数量。 */
    fun countDevices(): Int

    /** 打开唯一一块匹配设备；0 或多块都拒绝。 */
    fun open(): Boolean

    /**
     * 写一份报告（含首字节 report ID 槽 `0x00`）。
     *
     * 返回设备层是否完整发出；失败时调用方需按协议重试或报错。
     */
    fun write(report: ByteArray): Boolean

    /** 阻塞读一份响应报告，最多等待 [timeoutMilliseconds]；超时/失败返回空数组。 */
    fun read(timeoutMilliseconds: Int): ByteArray

    /** 打断当前阻塞中的 [read]；句柄保持打开。无挂起 I/O 时为空操作。 */
    fun cancel()

    /** 关闭会话；幂等，未打开时安全。 */
    fun close()
}
