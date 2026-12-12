package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** `file_ops_test.dart` 的 Kotlin 对拍：瞬时占用重试与目录递归复制。 */
class FileOpsTest {
    @Test
    fun transientFileLockRetriesAndSucceeds() {
        var calls = 0
        val result = retryFileSystem(
            initialDelay = Duration.ZERO,
            maxDelay = Duration.ZERO,
        ) {
            calls++
            if (calls < 3) throw IOException("locked")
            calls
        }
        assertEquals(3, result)
        assertEquals(3, calls)
    }

    @Test
    fun persistentFailureThrowsAfterAttemptsExhausted() {
        var calls = 0
        assertFailsWith<IOException> {
            retryFileSystem<Unit>(
                attempts = 3,
                initialDelay = Duration.ZERO,
                maxDelay = Duration.ZERO,
            ) {
                calls++
                throw IOException("locked")
            }
        }
        assertEquals(3, calls)
    }

    @Test
    fun copyDirectoryCopiesNestedFiles() {
        val directory = TestSupport.tempDirectory("pieblock-copy-")
        try {
            val source = File(directory, "source")
            TestSupport.writeText(File(source, "a.txt"), "a")
            TestSupport.writeText(File(source, "nested/b.txt"), "b")
            val destination = File(directory, "destination")
            copyDirectory(source, destination)
            assertEquals("a", File(destination, "a.txt").readText())
            assertEquals("b", File(destination, "nested/b.txt").readText())
            assertEquals("b", File(source, "nested/b.txt").readText())
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }
}
