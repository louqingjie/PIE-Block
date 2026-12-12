package asia.pieblock.app.code

import asia.pieblock.core.codegen.CodegenException
import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.codegen.GeneratedProgram
import asia.pieblock.core.model.ProjectConfig
import asia.pieblock.core.model.ProjectDocument

/**
 * 「生成代码」页的代码生成结果。
 *
 * 只包含纯数据与生成动作，不涉及任何 Compose/文件系统状态，便于单元测试：
 * 配置不完整时 [error] 是 [CodegenException] 的原文（与 core-codegen 校验器一致），
 * 此时 [source] 为空、[available] 为 false。
 *
 * @property source 生成的 main.c 全文（UTF-8 文本，末尾换行）。
 * @property expressionLineFields 表达式所在行号（1 起）→ 字段路径。
 * @property error 生成失败原因；`null` 表示生成成功。
 */
data class CodePreview(
    val source: String = "",
    val expressionLineFields: Map<Int, String> = emptyMap(),
    val error: String? = null,
) {
    /** 是否可以展示/复制/导出代码。 */
    val available: Boolean
        get() = error == null && source.isNotEmpty()

    /** 源码行数（用于行号栏与显现动画）。 */
    val lineCount: Int
        get() = if (source.isEmpty()) 0 else source.count { it == '\n' } + 1

    companion object {
        /** 生成失败的结果：保存可读的错误文案。 */
        fun failed(message: String): CodePreview = CodePreview(error = message)

        /** 从一个已生成程序构造结果。 */
        fun of(program: GeneratedProgram): CodePreview = CodePreview(
            source = program.source,
            expressionLineFields = program.expressionLineFields,
        )
    }
}

/**
 * main.c 预览的纯逻辑入口。
 *
 * 与 Dart `CodeGenerator.generate(config)` 的调用方式一致：页面只在工程已打开时调用，
 * 生成异常（配置未完成等）折叠成 [CodePreview.error]，不向 Compose 抛异常。
 */
object CodegenPreview {
    /** 生成当前工程的 main.c；[document] 为 `null` 时返回未打开工程的错误。 */
    fun generate(document: ProjectDocument?): CodePreview {
        if (document == null) return CodePreview.failed("尚未打开工程，无法生成代码")
        return generate(document.config)
    }

    /** 生成指定配置的 main.c，并把生成异常转成可展示文案。 */
    fun generate(config: ProjectConfig): CodePreview = try {
        CodePreview.of(CodeGenerator.generateProgram(config))
    } catch (error: CodegenException) {
        CodePreview.failed(error.message ?: "配置尚未完成，不能生成代码")
    } catch (error: Throwable) {
        CodePreview.failed(error.message ?: error.toString())
    }
}
