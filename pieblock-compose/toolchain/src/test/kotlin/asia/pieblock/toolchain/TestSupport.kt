package asia.pieblock.toolchain

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest

/** 测试共用工具：仓库定位、临时目录、Intel HEX 构造与假工具链资源树。 */
internal object TestSupport {
    /** 从测试工作目录向上找到 PIE-Block 仓库根（用 Dart 包目录做标记）。 */
    fun repoRoot(): File {
        var cursor: File? = File(System.getProperty("user.dir")).absoluteFile
        while (cursor != null) {
            if (File(cursor, "packages/pieblock_toolchain/pubspec.yaml").isFile) return cursor
            cursor = cursor.parentFile
        }
        throw IllegalStateException("无法定位仓库根目录（缺少 packages/pieblock_toolchain）")
    }

    fun tempDirectory(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    fun deleteQuietly(file: File) {
        try {
            if (file.exists()) file.deleteRecursively()
        } catch (_: Exception) {
            // 测试清理失败不掩盖真正的断言结果。
        }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(StandardCharsets.UTF_8))

    /** 生成一条带正确校验和的 Intel HEX 记录。 */
    fun record(type: Int, address: Int, data: ByteArray): String {
        val values = ArrayList<Int>()
        values.add(data.size)
        values.add((address shr 8) and 0xFF)
        values.add(address and 0xFF)
        values.add(type)
        data.forEach { values.add(it.toInt() and 0xFF) }
        val checksum = (0x100 - (values.sum() and 0xFF)) and 0xFF
        return ":" + (values + checksum).joinToString("") { String.format("%02X", it) }
    }

    /** 通过应用区校验的最小 HEX：0xFE0000 用户区 + 0xFF0000 LJMP 复位向量。 */
    fun validApplicationHex(): String = listOf(
        record(4, 0x0000, byteArrayOf(0x00, 0xFE.toByte())),
        record(0, 0x0000, byteArrayOf(0x01)),
        record(4, 0x0000, byteArrayOf(0x00, 0xFF.toByte())),
        record(0, 0x0000, byteArrayOf(0x02, 0x00, 0x00)),
        record(1, 0x0000, byteArrayOf()),
    ).joinToString("\n") + "\n"

    /** 与上述 HEX 匹配、能通过 SDCC 布局校验的 MAP。 */
    fun validMap(): String =
        " HOME     00FF0000 00000003 =\n" +
            " CSEG     00FE0000 00000001 =\n" +
            " XSEG     00010000 00000010 =\n" +
            " DSEG     00000000 00000010 =\n" +
            "__sdcc_mcs251_reset_trampoline\n" +
            "__sdcc_gsinit_symbol_extra\n" +
            "__sdcc_gsinit_startup\n" +
            "_Default_Isr\n"

    fun writeText(file: File, content: String) {
        file.parentFile?.mkdirs()
        file.writeText(content, StandardCharsets.UTF_8)
    }

    /**
     * 最小 SDCC 发布资源树：`root/{sdcc-toolchain,stc32g_sdcc,stc32g}`。
     *
     * 供 [FirmwareBuilder] 测试注入为 `assetsRoot`；工具链可执行文件是假文件，真正
     * 的构建由注入的假 [ProcessRunner] 完成。
     */
    fun prepareAssets(root: File): File {
        val toolchain = File(root, "sdcc-toolchain")
        File(toolchain, "bin").mkdirs()
        File(File(toolchain, "include"), "mcs51").mkdirs()
        File(File(toolchain, "lib"), "mcs251-large-stack-auto").mkdirs()
        val executableName = if (isWindows) "sdcc.exe" else "sdcc"
        writeText(File(File(toolchain, "bin"), executableName), "fake-sdcc")
        val files = LinkedHashMap<String, Any?>()
        files["bin/$executableName"] = sha256Hex("fake-sdcc")
        val bundle = LinkedHashMap<String, Any?>()
        bundle["version"] = "test"
        bundle["files"] = files
        writeText(File(toolchain, "bundle_manifest.json"), Json.stringify(bundle))

        val firmware = File(root, "stc32g_sdcc")
        File(firmware, "common").mkdirs()
        val project = "ROBOMASTER_INFANTRY"
        val projectSrc = File(File(firmware, "projects"), "$project/src")
        projectSrc.mkdirs()
        File(File(firmware, "projects"), "$project/inc").mkdirs()
        writeText(File(File(firmware, "common"), "board.c"), "void board_init(void) {}\n")
        writeText(
            File(projectSrc, "isr.c"),
            "static void timer_isr(void) __interrupt (1) {}\n",
        )
        val manifest = LinkedHashMap<String, Any?>()
        manifest["source_groups"] = mapOf(
            "common" to listOf("common/board.c"),
            "runtime" to listOf("common/board.c"),
        )
        manifest["projects"] = mapOf(
            project to mapOf("library_groups" to listOf("runtime")),
        )
        manifest["include_dirs"] = listOf("common")
        manifest["compile_flags"] = listOf("--model-large")
        manifest["link_flags"] = listOf("--model-large")
        manifest["runtime_libraries"] = listOf("libc251.lib")
        writeText(File(firmware, "build_manifest.json"), Json.stringify(manifest))

        File(root, "stc32g").mkdirs()
        return root
    }

    val isWindows: Boolean =
        System.getProperty("os.name", "").lowercase().contains("windows")
}

/**
 * 假 SDCC 进程执行器：按参数写出目标文件/HEX/MAP/列表文件，足以驱动
 * [FirmwareBuilder] 的完整 SDCC 流程，且不需要真实工具链。
 */
internal class FakeSdccRunner(
    private val hexContent: String = TestSupport.validApplicationHex(),
    private val mapContent: String = TestSupport.validMap(),
    private val listingContent: String? = "listing from fake",
) : ProcessRunner {
    val invocations: MutableList<List<String>> = java.util.Collections.synchronizedList(ArrayList())

    var canceled: Boolean = false
        private set

    override fun run(
        executable: String,
        arguments: List<String>,
        workingDirectory: String?,
        onLine: (String) -> Unit,
    ): ProcessOutput {
        invocations.add(ArrayList(arguments))
        onLine("fake compiler line")
        val outputIndex = arguments.indexOf("-o")
        val output = arguments.getOrNull(outputIndex + 1)
            ?: return ProcessOutput(exitCode = 1, output = "")
        if (output.endsWith(".hex")) {
            File(output).parentFile?.mkdirs()
            File(output).writeText(hexContent, Charsets.UTF_8)
            File(output).toPath().resolveSibling(
                File(output).name.substringBeforeLast('.') + ".map",
            ).toFile().writeText(mapContent, Charsets.UTF_8)
            val directory = workingDirectory?.let(::File) ?: File(".")
            listingContent?.let { File(directory, "main_0.rst").writeText(it, Charsets.UTF_8) }
        } else {
            File(output).parentFile?.mkdirs()
            File(output).writeText("object", Charsets.UTF_8)
            File(
                File(output).parentFile,
                File(output).name.substringBeforeLast('.') + ".lst",
            ).writeText("listing", Charsets.UTF_8)
        }
        return ProcessOutput(exitCode = 0, output = "warning: fake visible warning\n")
    }

    override fun cancel() {
        canceled = true
    }
}
