package asia.pieblock.cli

import java.nio.file.Files
import java.nio.file.Path

/**
 * CLI 依赖的仓库内资源位置（资产/模板目录）。
 *
 * 当前命令的机器可读输出全部来自 core 模块（不读取 `assets/`、`assets/templates/`），
 * 这里仍把「仓库根 → assets → templates」的探测集中起来，供桌面端/工具链复用与
 * 后续命令扩展；路径可以通过环境变量 `PIEBLOCK_REPO_ROOT` 或
 * [asia.pieblock.cli.runCli] 的 `runtimePaths` 参数注入。
 *
 * 默认探测顺序：
 * 1. 环境变量 `PIEBLOCK_REPO_ROOT`（显式注入，优先）；
 * 2. 从工作目录向上最多 6 层查找「同时含 `pubspec.yaml` 与
 *    `packages/pieblock_core/pubspec.yaml`」的目录（与 Dart golden 工具的
 *    `resolveRepoRoot` 同一判据）；
 * 3. 找不到时为 `null`（不报错：CLI 命令本身不需要资产）。
 */
data class RuntimePaths(
    val repoRoot: Path?,
    val assetsDir: Path?,
    val templatesDir: Path?,
) {
    companion object {
        /** 向上探测的最大层数（与 `tools/golden/bin/golden_common.dart` 一致）。 */
        private const val MAX_DEPTH = 6

        /** 按工作目录与环境变量探测资源路径（`PIEBLOCK_REPO_ROOT` 可显式注入）。 */
        fun detect(workingDirectory: Path, env: Map<String, String>): RuntimePaths {
            val explicit = env["PIEBLOCK_REPO_ROOT"]?.takeIf { it.isNotBlank() }
            val repoRoot = if (explicit != null) Path.of(explicit) else detectRepoRoot(workingDirectory)
            val assetsDir = repoRoot?.resolve("assets")
            return RuntimePaths(
                repoRoot = repoRoot,
                assetsDir = assetsDir,
                templatesDir = assetsDir?.resolve("templates"),
            )
        }

        /** 从工作目录向上查找仓库根；找不到返回 `null`。 */
        fun detectRepoRoot(workingDirectory: Path): Path? {
            var directory: Path? = workingDirectory.toAbsolutePath().normalize()
            repeat(MAX_DEPTH) {
                val current = directory ?: return null
                if (looksLikeRepoRoot(current)) return current
                if (current.parent == null || current.parent == current) return null
                directory = current.parent
            }
            return null
        }

        private fun looksLikeRepoRoot(directory: Path): Boolean =
            Files.isRegularFile(directory.resolve("pubspec.yaml")) &&
                Files.isRegularFile(directory.resolve("packages").resolve("pieblock_core").resolve("pubspec.yaml"))
    }
}
