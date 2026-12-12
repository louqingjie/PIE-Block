package asia.pieblock.hid

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * JNA 传输层骨架测试：只验证「库路径不硬编码 + 平台解析 + 环境变量注入」这些纯逻辑。
 *
 * 仓库当前没有为本机编译的原生库，也不要求本任务构建原生库，因此不测试真实
 * ` pb_hid_*` 调用；真机烧录属于外部阻塞项（见 README）。
 */
class JnaHidTransportTest {
    @Test
    fun defaultLibraryNamesFollowPlatform() {
        assertEquals(
            "pieblock_hid.dll",
            JnaHidTransport.resolveLibraryPath(explicit = null, envValue = null, osName = "Windows 11"),
        )
        assertEquals(
            "libpieblock_hid.so",
            JnaHidTransport.resolveLibraryPath(explicit = null, envValue = null, osName = "Linux"),
        )
        val mac = assertFailsWith<UnsupportedOperationException> {
            JnaHidTransport.resolveLibraryPath(explicit = null, envValue = null, osName = "Mac OS X")
        }
        assertEquals("USB-HID 烧录不支持当前平台（macos）", mac.message)
        val unknown = assertFailsWith<UnsupportedOperationException> {
            JnaHidTransport.resolveLibraryPath(explicit = null, envValue = null, osName = "FreeBSD")
        }
        assertEquals("USB-HID 烧录不支持当前平台（freebsd）", unknown.message)
    }

    @Test
    fun explicitPathAndEnvironmentOverrideDefaults() {
        assertEquals(
            "/opt/native/libpieblock_hid.so",
            JnaHidTransport.resolveLibraryPath(
                explicit = "/opt/native/libpieblock_hid.so",
                envValue = "ignored.so",
                osName = "Linux",
            ),
        )
        assertEquals(
            "custom.dll",
            JnaHidTransport.resolveLibraryPath(
                explicit = null,
                envValue = "custom.dll",
                osName = "Windows 11",
            ),
        )
        // 空字符串/纯空白不覆盖默认名（对应 Dart 的 `${override}.isEmpty` 判断）。
        assertEquals(
            "libpieblock_hid.so",
            JnaHidTransport.resolveLibraryPath(explicit = null, envValue = "", osName = "Linux"),
        )
        assertEquals(
            "libpieblock_hid.so",
            JnaHidTransport.resolveLibraryPath(explicit = "  ", envValue = null, osName = "Linux"),
        )
    }

    @Test
    fun platformNamesMirrorDartOperatingSystem() {
        assertEquals("windows", JnaHidTransport.platformName("Windows 10"))
        assertEquals("linux", JnaHidTransport.platformName("Linux"))
        assertEquals("macos", JnaHidTransport.platformName("Mac OS X"))
        assertEquals("macos", JnaHidTransport.platformName("Darwin"))
        assertEquals("freebsd", JnaHidTransport.platformName("FreeBSD"))
        assertEquals("unknown", JnaHidTransport.platformName(null))
    }

    @Test
    fun abiContractMatchesCHeader() {
        assertEquals("PIEBLOCK_HID_DLL", JnaHidTransport.ENV_LIBRARY_PATH)
        assertEquals(256, JnaHidTransport.READ_CAPACITY)
        assertEquals(HID_READ_CAPACITY, JnaHidTransport.READ_CAPACITY)
    }

    @Test
    fun loadMissingLibraryFailsLoudlyInsteadOfHanging() {
        val error = assertFailsWith<UnsatisfiedLinkError> {
            JnaHidTransport.load("/nonexistent-pieblock-hid/libpieblock_hid.so")
        }
        assertEquals(true, error.message?.contains("libpieblock_hid") == true)
    }
}
