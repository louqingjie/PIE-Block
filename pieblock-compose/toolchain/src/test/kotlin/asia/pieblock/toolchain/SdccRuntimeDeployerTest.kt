package asia.pieblock.toolchain

import java.io.File
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** `sdcc_runtime_deployer_test.dart` 的 Kotlin 对拍。 */
class SdccRuntimeDeployerTest {
    private fun sdccDirectoryNames(sdccRoot: File): List<String> =
        sdccRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

    private class Fixture {
        val root: File = TestSupport.tempDirectory("pieblock-deploy-")
        val runtimeRoot: String = File(root, "runtime").path
        val sdccRoot: File = File(File(runtimeRoot), "sdcc")
        val toolchainAssets: String
        val firmwareAssets: String

        init {
            val assets = File(root, "assets")
            val toolchain = File(assets, "toolchain")
            val executableName = if (TestSupport.isWindows) "sdcc.exe" else "sdcc"
            TestSupport.writeText(File(File(toolchain, "bin"), executableName), "fake-sdcc")
            firmwareAssets = File(assets, "firmware").path
            TestSupport.writeText(File(File(assets, "firmware"), "build_manifest.json"), "{}")
            TestSupport.writeText(
                File(toolchain, "bundle_manifest.json"),
                Json.stringify(
                    mapOf(
                        "files" to mapOf(
                            "bin/$executableName" to TestSupport.sha256Hex("fake-sdcc"),
                        ),
                    ),
                ),
            )
            toolchainAssets = toolchain.path
        }

        fun deploy(
            deployer: SdccRuntimeDeployer = SdccRuntimeDeployer(runtimeRoot),
        ): SdccRuntimeDeployment = deployer.ensure(
            toolchainAssets = toolchainAssets,
            firmwareAssets = firmwareAssets,
            fingerprint = FINGERPRINT,
            emit = NoopBuildEventSink,
        )

        fun cleanup() = TestSupport.deleteQuietly(root)
    }

    private companion object {
        val FINGERPRINT =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    }

    private fun deploymentExecutable(deployment: SdccRuntimeDeployment): File =
        File(File(deployment.toolchain, "bin"), if (TestSupport.isWindows) "sdcc.exe" else "sdcc")

    @Test
    fun firstDeploymentCopiesToolchainAndWritesReadyMarker() {
        val fixture = Fixture()
        try {
            val deployment = fixture.deploy()
            assertTrue(deploymentExecutable(deployment).isFile)
            assertTrue(File(deployment.firmware, "build_manifest.json").isFile)
            val destination = File(fixture.sdccRoot, FINGERPRINT)
            assertEquals(
                FINGERPRINT,
                File(destination, ".ready").readText(Charsets.UTF_8),
            )
            assertEquals(listOf(FINGERPRINT), sdccDirectoryNames(fixture.sdccRoot))
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun readyDeploymentIsReusedInsteadOfRecopied() {
        val fixture = Fixture()
        try {
            val first = fixture.deploy()
            TestSupport.writeText(File(first.firmware, "sentinel.txt"), "keep")
            val second = fixture.deploy()
            assertEquals(first.toolchain, second.toolchain)
            assertTrue(
                File(first.firmware, "sentinel.txt").isFile,
                "复用不应重建目标目录",
            )
            assertEquals(listOf(FINGERPRINT), sdccDirectoryNames(fixture.sdccRoot))
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun incompleteDestinationWithoutReadyMarkerIsRebuilt() {
        val fixture = Fixture()
        try {
            val destination = File(fixture.sdccRoot, FINGERPRINT)
            TestSupport.writeText(File(destination, "junk.txt"), "junk")
            val deployment = fixture.deploy()
            assertTrue(!File(destination, "junk.txt").exists())
            assertTrue(deploymentExecutable(deployment).isFile)
            assertEquals(listOf(FINGERPRINT), sdccDirectoryNames(fixture.sdccRoot))
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun crashedStagingDirectoriesAreCleanedUp() {
        val fixture = Fixture()
        try {
            File(fixture.sdccRoot, "$FINGERPRINT.pending").mkdirs()
            File(fixture.sdccRoot, "$FINGERPRINT.staging-123-456").mkdirs()
            fixture.deploy(
                SdccRuntimeDeployer(
                    runtimeRoot = fixture.runtimeRoot,
                    staleStagingAge = Duration.ZERO,
                ),
            )
            assertEquals(listOf(FINGERPRINT), sdccDirectoryNames(fixture.sdccRoot))
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun concurrentDeploymentsConvergeToSameRuntime() {
        val fixture = Fixture()
        try {
            val pool = Executors.newFixedThreadPool(2)
            try {
                val futures = (1..2).map {
                    pool.submit<SdccRuntimeDeployment> { fixture.deploy() }
                }
                val results = futures.map { it.get(120, TimeUnit.SECONDS) }
                assertEquals(results[0].toolchain, results[1].toolchain)
                assertTrue(
                    File(File(fixture.sdccRoot, FINGERPRINT), ".ready").isFile,
                )
                assertEquals(listOf(FINGERPRINT), sdccDirectoryNames(fixture.sdccRoot))
            } finally {
                pool.shutdownNow()
            }
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun missingManifestThrowsActionableExceptionAndCleansStaging() {
        val fixture = Fixture()
        try {
            File(fixture.toolchainAssets, "bundle_manifest.json").delete()
            val error = assertFailsWith<SdccDeploymentException> { fixture.deploy() }
            assertTrue(error.hint.orEmpty().contains("白名单"), error.hint)
            assertTrue(
                fixture.sdccRoot.exists() && sdccDirectoryNames(fixture.sdccRoot).isEmpty(),
            )
        } finally {
            fixture.cleanup()
        }
    }
}
