package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertNotNull as kotlinAssertNotNull
import kotlin.test.assertTrue

/**
 * 固件构建器（SDCC/Keil 路径）行为测试：注入假编译器 + 真文件系统。
 *
 * 与 Dart 版 `builder_test` / Rust 版 `builder_test.rs` 对齐。
 */
class FirmwareBuilderTest {
    private fun builder(
        root: File,
        assets: File,
        runner: ProcessRunner,
        artifactsRoot: String = File(root, "artifacts").path,
    ): FirmwareBuilder = FirmwareBuilder(
        artifacts = BuildArtifactRepository(artifactsRoot),
        runtimeRoot = File(root, "runtime").path,
        workRoot = File(root, "work").path,
        assetsRoot = assets.path,
        runner = runner,
    )

    private fun request(fingerprint: String): BuildRequest = BuildRequest(
        projectKind = ProjectKind.Infantry,
        sourceCode = "int main(void) { return 0; }\n",
        compiler = CompilerKind.Sdcc,
        compilerFingerprint = fingerprint,
    )

    @Test
    fun buildsSdccWithFakeCompilerAndReusesObjectCache() {
        val root = TestSupport.tempDirectory("pieblock-builder-sdcc-")
        try {
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val fake = FakeSdccRunner()
            val firstBuilder = builder(root, assets, fake)
            val fingerprint = firstBuilder.resolveCompilerFingerprint(CompilerKind.Sdcc)
            assertEquals(64, fingerprint.length)
            val buildRequest = request(fingerprint)
            val events = ArrayList<BuildEvent>()
            val result = firstBuilder.build(buildRequest) { stage, message, level, current, total ->
                events.add(BuildEvent(stage, message, level, current, total))
            }
            assertTrue(result.success, result.log)
            val artifact = assertNotNull(result.artifact)
            assertEquals(CompilerKind.Sdcc, artifact.compiler)
            assertTrue(File(artifact.hexPath).isFile)
            assertEquals(firstBuilder.fingerprint(buildRequest).sourceHash, artifact.sourceSha256)
            assertEquals("listing from fake", result.listing)
            assertTrue(events.any { it.message.contains("链接") }, result.log)
            assertTrue(events.any { it.message.contains("HEX 布局有效") }, result.log)
            val firstCalls = fake.invocations.size
            assertTrue(firstCalls >= 4, "calls: $firstCalls")

            // 第二次构建：换一个产物仓库根（强制仓库未命中），验证对象缓存复用。
            val secondBuilder = builder(
                root,
                assets,
                fake,
                artifactsRoot = File(root, "artifacts2").path,
            )
            val before = fake.invocations.size
            val second = secondBuilder.build(buildRequest)
            assertTrue(second.success, second.log)
            val after = fake.invocations.size
            assertEquals(
                2,
                after - before,
                "只应重新编译 main 并链接一次（实际 ${after - before} 次调用）",
            )
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }

    @Test
    fun rejectsInvalidHexAfterLink() {
        val root = TestSupport.tempDirectory("pieblock-builder-invalid-")
        try {
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val fake = FakeSdccRunner(hexContent = ":00000001FF\n")
            val firmwareBuilder = builder(root, assets, fake)
            val fingerprint = firmwareBuilder.resolveCompilerFingerprint(CompilerKind.Sdcc)
            val result = firmwareBuilder.build(request(fingerprint))
            assertTrue(!result.success, result.log)
            assertNull(result.artifact)
            assertTrue(result.log.contains("HEX 中没有数据"), result.log)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }

    @Test
    fun reusesFreshArtifactBeforeCallingCompiler() {
        val root = TestSupport.tempDirectory("pieblock-builder-cache-")
        try {
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val fake = FakeSdccRunner()
            val firmwareBuilder = builder(root, assets, fake)
            val fingerprint = firmwareBuilder.resolveCompilerFingerprint(CompilerKind.Sdcc)
            val buildRequest = request(fingerprint)
            val first = firmwareBuilder.build(buildRequest)
            assertTrue(first.success, first.log)
            val callsAfterFirst = fake.invocations.size
            val second = firmwareBuilder.build(buildRequest)
            assertTrue(second.success, second.log)
            assertEquals(callsAfterFirst, fake.invocations.size, "命中产物缓存时不应再调用编译器")
            assertEquals(first.artifact!!.hexSha256, second.artifact!!.hexSha256)
            assertTrue(second.log.contains("复用已有构建产物"), second.log)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }

    @Test
    fun explicitToolchainRootsAreInjectable() {
        val root = TestSupport.tempDirectory("pieblock-builder-roots-")
        try {
            // 资源树放在 /tmp 下：不在默认的“当前目录向上 8 层”搜索路径里，
            // 只有显式注入工具链根/固件根/Keil 资源根才能找到。
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val firmwareBuilder = FirmwareBuilder(
                artifacts = BuildArtifactRepository(File(root, "artifacts").path),
                runtimeRoot = File(root, "runtime").path,
                workRoot = File(root, "work").path,
                sdccToolchainRoot = File(assets, "sdcc-toolchain").path,
                sdccFirmwareRoot = File(assets, "stc32g_sdcc").path,
                keilAssetsRoot = File(assets, "stc32g").path,
                runner = FakeSdccRunner(),
            )
            val fingerprint = firmwareBuilder.resolveCompilerFingerprint(CompilerKind.Sdcc)
            assertEquals(64, fingerprint.length)
            val result = firmwareBuilder.build(request(fingerprint))
            assertTrue(result.success, result.log)
            assertNotNull(result.artifact)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }

    @Test
    fun missingExecutableSurfacesAsIOExceptionFromJvmRunner() {
        val runner = JvmProcessRunner()
        assertFailsWith<IOException> {
            runner.run("definitely-missing-pieblock-tool", emptyList(), null, {})
        }
    }

    @Test
    fun cancelDuringCompileReturnsCanceledResult() {
        val root = TestSupport.tempDirectory("pieblock-builder-cancel-")
        try {
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val runner = BlockingRunner()
            val firmwareBuilder = builder(root, assets, runner)
            val operation = firmwareBuilder.start(
                BuildRequest(
                    projectKind = ProjectKind.Infantry,
                    sourceCode = "int main(void) { return 0; }\n",
                    compiler = CompilerKind.Sdcc,
                    compilerFingerprint = "cancel-test",
                ),
            )
            assertTrue(runner.entered.await(60, TimeUnit.SECONDS), "假编译器应被调用")
            firmwareBuilder.cancel()
            val result = operation.await(60_000)
            assertNotNull(result, "取消后构建应结束")
            assertTrue(result.canceled, result.log)
            assertTrue(!result.success)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }

    @Test
    fun keilBuildUsesInjectedUv4AndReadsBuildLog() {
        val root = TestSupport.tempDirectory("pieblock-builder-keil-")
        try {
            val assets = TestSupport.prepareAssets(File(root, "assets"))
            val project = "ROBOMASTER_INFANTRY"
            val projectDir = File(File(assets, "stc32g/Projects"), project)
            TestSupport.writeText(File(assets, "stc32g/Libraries/.keep"), "")
            TestSupport.writeText(File(projectDir, "MDK/Project_Template.uvproj"), "<project/>")
            TestSupport.writeText(File(projectDir, "USER/src/.keep"), "")
            // Keil 安装目录结构：UV4/uVision.com + C251/BIN/C251.EXE。
            val keilRoot = File(root, "keil")
            TestSupport.writeText(File(keilRoot, "UV4/uVision.com"), "uv4")
            TestSupport.writeText(File(keilRoot, "C251/BIN/C251.EXE"), "c251")
            val firmwareBuilder = builder(root, assets, FakeKeilRunner(), artifactsRoot = File(root, "artifacts").path)
            val fingerprint = firmwareBuilder.resolveCompilerFingerprint(
                CompilerKind.Keil,
                keilRoot.path,
            )
            assertEquals(64, fingerprint.length)
            val events = ArrayList<BuildEvent>()
            val result = firmwareBuilder.build(
                BuildRequest(
                    projectKind = ProjectKind.Infantry,
                    sourceCode = "int main(void) { return 0; }\n",
                    compiler = CompilerKind.Keil,
                    compilerFingerprint = fingerprint,
                    keilRoot = keilRoot.path,
                ),
            ) { stage, message, level, current, total ->
                events.add(BuildEvent(stage, message, level, current, total))
            }
            assertTrue(result.success, result.log)
            val artifact = kotlinAssertNotNull(result.artifact)
            assertTrue(artifact.byteCount > 0)
            assertTrue(events.any { it.message.contains("0 Error(s)") }, result.log)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }
}

/** 阻塞到取消为止的假执行器，用于验证取消语义。 */
private class BlockingRunner : ProcessRunner {
    val entered: CountDownLatch = CountDownLatch(1)
    private val released: CountDownLatch = CountDownLatch(1)

    override fun run(
        executable: String,
        arguments: List<String>,
        workingDirectory: String?,
        onLine: (String) -> Unit,
    ): ProcessOutput {
        entered.countDown()
        released.await(60, TimeUnit.SECONDS)
        return ProcessOutput(exitCode = 1, output = "")
    }

    override fun cancel() {
        released.countDown()
    }
}

/** 假 Keil UV4：把构建日志写到 `-o` 指定文件，并把 HEX 放到 MDK/Objects。 */
private class FakeKeilRunner : ProcessRunner {
    override fun run(
        executable: String,
        arguments: List<String>,
        workingDirectory: String?,
        onLine: (String) -> Unit,
    ): ProcessOutput {
        val projectFile = File(arguments[1])
        val logPath = arguments.getOrNull(3) ?: return ProcessOutput(exitCode = 1, output = "")
        File(logPath).writeText(
            "Rebuild target 'Project_Template'\n" +
                "compiling main.c...\n" +
                "0 Error(s), 0 Warning(s).\n",
            Charsets.UTF_8,
        )
        val hex = File(File(projectFile.parentFile, "Objects"), "Project_Template.hex")
        hex.parentFile?.mkdirs()
        hex.writeText(TestSupport.validApplicationHex(), Charsets.UTF_8)
        return ProcessOutput(exitCode = 0, output = "")
    }

    override fun cancel() = Unit
}
