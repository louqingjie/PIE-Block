package asia.pieblock.toolchain

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * HEX/MAP golden 逐字对拍。
 *
 * 向量来源：模块内 `src/test/resources/golden/m2.json`（golden-oracle 从 Dart 实现导出）。
 * 资源缺失时回退仓库快照 `tui/parity/golden/m2/m2.json`，保证离线/部分检出的仓库也能跑。
 */
class HexGoldenTest {
    private val golden: Map<String, Any?> by lazy { loadGolden() }

    private fun loadGolden(): Map<String, Any?> {
        val resource = HexGoldenTest::class.java.getResource("/golden/m2.json")
        if (resource != null) {
            return Json.parse(resource.readText()).jsonObject("golden m2.json")
        }
        // 正常路径是上面的模块资源；这里只是资源缺失时的兜底快照。
        val fallback = File(TestSupport.repoRoot(), "tui/parity/golden/m2/m2.json")
        assertTrue(fallback.isFile, "缺少 golden：既没有模块资源也没有 ${fallback.path}")
        return Json.parse(fallback.readText()).jsonObject("golden m2.json")
    }

    private fun <T> cases(key: String, transform: (Map<String, Any?>) -> T): List<T> =
        golden[key].jsonList("golden $key").map { it.jsonObject("golden $key 用例").let(transform) }

    @Test
    fun hexParseMatchesDartGolden() {
        val directory = TestSupport.tempDirectory("pieblock-hex-parse-")
        try {
            for (case in cases("hexParse") { it }) {
                val name = case.requiredString("name", "hexParse 用例")
                val path = File(directory, "$name.hex")
                TestSupport.writeText(path, case.requiredString("content", name))
                val result = IntelHexValidator.parse(path.path)
                assertEquals(
                    case["ok"] as Boolean,
                    result.ok,
                    "$name: ok",
                )
                assertEquals(
                    case.requiredString("message", name),
                    result.message,
                    "$name: message",
                )
                if (result.ok) {
                    val image = assertNotNull(result.image, "$name: 应带回镜像")
                    val expected = case.requiredList("bytes", name).map { entry ->
                        val pair = entry.jsonList("$name.bytes")
                        (pair[0] as Number).toLong() to (pair[1] as Number).toInt()
                    }.sortedBy { it.first }
                    val actual = image.bytes.entries
                        .map { it.key to it.value }
                        .sortedBy { it.first }
                    assertEquals(expected, actual, "$name: bytes")
                }
            }
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun hexApplicationValidationMatchesDartGolden() {
        val directory = TestSupport.tempDirectory("pieblock-hex-validate-")
        try {
            val parseCases = golden["hexParse"].jsonList("hexParse")
            for (case in cases("hexValidate") { it }) {
                val name = case.requiredString("name", "hexValidate 用例")
                val content = parseCases
                    .map { it.jsonObject("hexParse 用例") }
                    .firstOrNull { it["name"] == name }
                    ?.optionalString("content")
                    ?: ""
                val path = File(directory, "$name.hex")
                TestSupport.writeText(path, content)
                val result = IntelHexValidator.validateApplication(path.path)
                assertEquals(case["ok"] as Boolean, result.ok, "$name: ok")
                assertEquals(
                    case.requiredString("message", name),
                    result.message,
                    "$name: message",
                )
            }
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun sdccMapValidationMatchesDartGolden() {
        val directory = TestSupport.tempDirectory("pieblock-map-validate-")
        try {
            val validHex = golden["hexParse"].jsonList("hexParse")
                .map { it.jsonObject("hexParse 用例") }
                .first { it["name"] == "valid_application" }
                .requiredString("content", "valid_application")
            for (case in cases("mapValidate") { it }) {
                val name = case.requiredString("name", "mapValidate 用例")
                val hex = case.optionalString("hex") ?: validHex
                val hexPath = File(directory, "$name.hex")
                TestSupport.writeText(hexPath, hex)
                val mapPath = File(directory, "$name.map")
                val map = case.optionalString("map")
                if (map != null) {
                    TestSupport.writeText(mapPath, map)
                } else if (mapPath.exists()) {
                    mapPath.delete()
                }
                val result = IntelHexValidator.validateSdccLayout(
                    hexPath = hexPath.path,
                    mapPath = mapPath.path,
                )
                assertEquals(case["ok"] as Boolean, result.ok, "$name: ok")
                assertEquals(
                    case.requiredString("message", name),
                    result.message,
                    "$name: message",
                )
            }
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun missingHexFileIsReported() {
        val directory = TestSupport.tempDirectory("pieblock-hex-missing-")
        try {
            val result = IntelHexValidator.parse(File(directory, "missing.hex").path)
            assertEquals(false, result.ok)
            assertEquals("HEX 文件不存在", result.message)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }
}
