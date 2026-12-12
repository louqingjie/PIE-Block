package asia.pieblock.core.codegen

import asia.pieblock.core.model.ProjectDocument
import java.io.File
import kotlin.test.Test

/**
 * Dart CLI 差分探针：把指定目录下的 `.pieproj` 逐个生成 `<name>.kotlin.c`。
 *
 * 用途：golden 的 17 例只覆盖模板/默认工程的主路径，配置分支（视觉闭环拨弹、
 * 工程表达式动作、主控舵机摩擦轮、动作表、音乐休止/低音谱号/调号等）用本探针
 * 与 `dart run packages/pieblock_core/bin/pieblock.dart codegen` 的 stdout 对拍。
 *
 * 运行方式（不会在普通 `gradlew test` 里做任何事）：
 * ```
 * PIEBLOCK_CODEGEN_DIFF_DIR=/tmp/codegen-diff/projs \
 *   ./gradlew --no-daemon :core-codegen:test --tests '*CodegenDifferentialProbeTest*'
 * ```
 * 目录里同时需要 Dart CLI 生成的 `<name>.dart.c` 做逐字节 diff。
 */
class CodegenDifferentialProbeTest {
    @Test
    fun generateCorpusForDartDifferential() {
        val dirPath = System.getenv("PIEBLOCK_CODEGEN_DIFF_DIR") ?: return
        val dir = File(dirPath)
        if (!dir.isDirectory) return
        val inputs = dir.listFiles { file -> file.isFile && file.name.endsWith(".pieproj") }
            ?.sortedBy { it.name }
            .orEmpty()
        for (input in inputs) {
            val name = input.name.removeSuffix(".pieproj")
            val output = try {
                val document = ProjectDocument.fromJson(input.readText(Charsets.UTF_8), 17)
                CodeGenerator.generateProgram(document.config).source
            } catch (error: Exception) {
                "ERROR: ${error.message}\n"
            }
            File(dir, "$name.kotlin.c").writeText(output, Charsets.UTF_8)
        }
    }
}
