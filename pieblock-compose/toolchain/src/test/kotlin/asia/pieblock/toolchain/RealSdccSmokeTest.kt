package asia.pieblock.toolchain

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 可选的**真实 SDCC 最小构建冒烟**。
 *
 * 仓库里已有开发构建产物（`build/linux/x64/**/bundle/data/pieblock_runtime`）或
 * `vendor/sdcc-toolchain` 时才执行；工具链缺失时直接跳过（不失败），因此离线 CI 与
 * 其它平台不受影响。所有路径都是测试内检测后注入，不写死进发布代码。
 */
class RealSdccSmokeTest {
    private fun realAssetsRoot(repo: File): File? {
        val candidates = listOf(
            File(repo, "build/linux/x64/profile/bundle/data/pieblock_runtime"),
            File(repo, "build/linux/x64/release/bundle/data/pieblock_runtime"),
            repo,
        )
        return candidates.firstOrNull { root ->
            val toolchain = if (File(root, "sdcc-toolchain").isDirectory) {
                File(root, "sdcc-toolchain")
            } else {
                File(File(root, "vendor"), "sdcc-toolchain")
            }
            File(toolchain, "bin/sdcc").isFile &&
                File(root, "stc32g_sdcc/build_manifest.json").isFile &&
                File(root, "stc32g").isDirectory
        }
    }

    @Test
    fun realSdccBuildsInfantryFirmwareWhenToolchainAvailable() {
        if (System.getenv("PIEBLOCK_SKIP_SDCC_SMOKE") == "1") {
            println("跳过真实 SDCC 冒烟：PIEBLOCK_SKIP_SDCC_SMOKE=1")
            return
        }
        val repo = TestSupport.repoRoot()
        val assetsRoot = realAssetsRoot(repo)
        if (assetsRoot == null) {
            println("跳过真实 SDCC 冒烟：未找到 build/linux/x64/**/pieblock_runtime 或 vendor/sdcc-toolchain")
            return
        }
        val projectMain = File(
            File(assetsRoot, "stc32g_sdcc/projects/ROBOMASTER_INFANTRY/src"),
            "main.c",
        )
        if (!projectMain.isFile) {
            println("跳过真实 SDCC 冒烟：缺少 ${projectMain.path}")
            return
        }
        val root = TestSupport.tempDirectory("pieblock-real-sdcc-")
        try {
            val builder = FirmwareBuilder(
                artifacts = BuildArtifactRepository(File(root, "artifacts").path),
                runtimeRoot = File(root, "runtime").path,
                workRoot = File(root, "work").path,
                assetsRoot = assetsRoot.path,
            )
            val fingerprint = builder.resolveCompilerFingerprint(CompilerKind.Sdcc)
            assertEquals(64, fingerprint.length)
            println("真实 SDCC 指纹：$fingerprint（资源根 ${assetsRoot.path}）")
            val request = BuildRequest(
                projectKind = ProjectKind.Infantry,
                sourceCode = projectMain.readText(Charsets.UTF_8),
                compiler = CompilerKind.Sdcc,
                compilerFingerprint = fingerprint,
            )
            val operation = builder.start(request)
            val result = operation.await(240_000)
                ?: run {
                    builder.cancel()
                    fail("真实 SDCC 构建超时（240 秒）")
                }
            val tail = result.log.lines().takeLast(12).joinToString("\n")
            assertTrue(result.success, "真实 SDCC 构建失败，日志末尾：\n$tail")
            val artifact = assertNotNull(result.artifact)
            assertTrue(artifact.byteCount > 0)
            println(
                "真实 SDCC 冒烟通过：bytes=${artifact.byteCount} " +
                    "warningCount=${artifact.warningCount} sha256=${artifact.hexSha256}",
            )
            println("LISTING_BYTES=${result.listing?.length ?: 0}")
            println("HEX_PATH=${artifact.hexPath}")

            // 同一请求第二次构建应命中产物缓存，且 HEX 哈希一致（内容哈希复用）。
            val second = builder.build(request)
            assertTrue(second.success, second.log)
            assertEquals(artifact.hexSha256, second.artifact!!.hexSha256)
            assertTrue(second.log.contains("复用已有构建产物"), second.log)
        } finally {
            TestSupport.deleteQuietly(root)
        }
    }
}
