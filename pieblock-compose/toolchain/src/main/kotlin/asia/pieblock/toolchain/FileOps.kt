package asia.pieblock.toolchain

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Duration

/**
 * 对可能被杀毒软件、索引器或其它进程短暂占用的文件操作做有限重试。
 *
 * Windows 上刚写出的目录/可执行文件句柄可能被扫描进程短暂持有，复制、重命名、
 * 删除会抛 [IOException]。这里只重试这类异常，编码错误等其它异常立即抛出。
 */
fun <T> retryFileSystem(
    attempts: Int = 4,
    initialDelay: Duration = Duration.ofMillis(120),
    maxDelay: Duration = Duration.ofSeconds(2),
    sleep: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
    action: () -> T,
): T {
    var delay = initialDelay
    var lastError: IOException? = null
    for (attempt in 1..maxOf(attempts, 1)) {
        try {
            return action()
        } catch (error: IOException) {
            lastError = error
            if (attempt >= maxOf(attempts, 1)) throw error
            if (!delay.isZero) sleep(delay)
            val next = delay.toMillis() * 2
            val capped = next.coerceAtMost(maxDelay.toMillis())
            delay = Duration.ofMillis(capped)
        }
    }
    throw lastError ?: IllegalStateException("retryFileSystem 未执行任何操作")
}

/** 递归复制目录，逐文件重试瞬时占用。 */
fun copyDirectory(
    source: File,
    destination: File,
    sleep: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
) {
    retryFileSystem(sleep = sleep) { destination.mkdirs() || destination.isDirectory }
    val children = source.listFiles()
        ?: throw IOException("无法列出目录：${source.path}")
    for (child in children) {
        val target = File(destination, child.name)
        when {
            child.isDirectory -> copyDirectory(child, target, sleep)
            child.isFile -> retryFileSystem(sleep = sleep) {
                copyFilePreservingPermissions(child, target)
                target
            }
        }
    }
}

/**
 * 复制文件并保留 POSIX 权限位。
 *
 * 部署内置 SDCC 时 `bin/sdcc` 等可执行文件必须保留 `+x`，否则 JVM 起子进程会得到
 * `Exec failed, error: 13 (权限不够)`。Windows 不支持 POSIX 权限，直接跳过。
 */
private fun copyFilePreservingPermissions(source: File, target: File) {
    source.copyTo(target, overwrite = true)
    try {
        val permissions = Files.getPosixFilePermissions(source.toPath())
        Files.setPosixFilePermissions(target.toPath(), permissions)
    } catch (_: UnsupportedOperationException) {
        // Windows 等非 POSIX 文件系统。
    } catch (_: IOException) {
        // 权限复制失败不影响文件内容（非可执行文件场景）。
    }
}
