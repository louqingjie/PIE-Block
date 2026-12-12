package asia.pieblock.toolchain

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `sdcc_object_cache_test.dart` 的 Kotlin 对拍。 */
class SdccObjectCacheTest {
    private fun cache(root: File, fingerprint: String = "fp-current"): SdccObjectCache =
        SdccObjectCache(
            runtimeRoot = root.path,
            compilerFingerprint = fingerprint,
            project = "ROBOMASTER_INFANTRY",
        )

    private fun writeObject(root: File, bytes: ByteArray): File {
        val file = File(File(root, "work"), "sample.rel")
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        File(file.parentFile, "sample.lst").writeText("sample listing", Charsets.UTF_8)
        return file
    }

    @Test
    fun cacheHitCopiesObjectAndKeepsWarningCount() {
        val directory = TestSupport.tempDirectory("pieblock-object-cache-")
        try {
            val objectCache = cache(directory)
            val source = writeObject(directory, byteArrayOf(1, 2, 3, 4))
            objectCache.store(
                "libraries/boards/src/remote_control.c",
                source.path,
                warningCount = 2,
            )

            val destination = File(File(directory, "output"), "remote_control_5.rel").path
            val hit = assertNotNull(
                objectCache.lookup("libraries/boards/src/remote_control.c", destination),
            )
            assertEquals(2, hit.warningCount)
            assertEquals(
                listOf(1, 2, 3, 4),
                File(destination).readBytes().map { it.toInt() },
            )
            assertEquals(
                "sample listing",
                File(objectCache.listingCachePath("libraries/boards/src/remote_control.c"))
                    .readText(),
            )
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun corruptedObjectOrMetadataCountsAsMiss() {
        val directory = TestSupport.tempDirectory("pieblock-object-cache-corrupt-")
        try {
            val objectCache = cache(directory)
            val source = writeObject(directory, byteArrayOf(5, 6, 7))
            objectCache.store("a.c", source.path, warningCount = 0)
            val destination = File(File(directory, "output"), "a.rel").path

            File(objectCache.cachePath("a.c")).writeBytes(byteArrayOf(9, 9))
            assertNull(objectCache.lookup("a.c", destination))

            objectCache.store("a.c", source.path, warningCount = 0)
            File(objectCache.listingCachePath("a.c")).delete()
            assertNull(objectCache.lookup("a.c", destination))

            objectCache.store("a.c", source.path, warningCount = 0)
            File(objectCache.metadataPath(objectCache.cachePath("a.c")))
                .writeText("{not-json", Charsets.UTF_8)
            assertNull(objectCache.lookup("a.c", destination))
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun pruneKeepsCurrentFingerprintAndRemovesOthers() {
        val directory = TestSupport.tempDirectory("pieblock-object-prune-")
        try {
            val objectCache = cache(directory)
            val source = writeObject(directory, byteArrayOf(8, 9))
            objectCache.store("b.c", source.path, warningCount = 0)
            File(File(objectCache.root, "fp-old"), "ROBOMASTER_ENGINEER").mkdirs()
            assertTrue(File(objectCache.projectRoot).isDirectory)

            objectCache.pruneOtherFingerprints()
            assertTrue(File(objectCache.projectRoot).isDirectory)
            assertTrue(!File(objectCache.root, "fp-old").exists())
            assertTrue(File(objectCache.projectRoot).listFiles()!!.isNotEmpty())
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }
}
