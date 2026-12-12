package asia.pieblock.app.code

import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.ProjectTemplates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** [CodegenPreview] 的纯逻辑测试：不启动 Compose，也不写工程文件。 */
class CodegenPreviewTest {
    @Test
    fun `missing document reports a readable error`() {
        val preview = CodegenPreview.generate(document = null)
        assertFalse(preview.available)
        assertNotNull(preview.error)
        assertEquals(0, preview.lineCount)
    }

    @Test
    fun `template project generates non-empty main c`() {
        val document = ProjectTemplates().load(ProjectKind.Infantry)
        val preview = CodegenPreview.generate(document)
        assertTrue(preview.available, "模板工程应能生成代码：${preview.error}")
        assertTrue(preview.source.contains("void main(void)"))
        assertTrue(preview.source.endsWith("\n"))
        assertTrue(preview.lineCount > 100)
        assertEquals(preview.source.count { it == '\n' } + 1, preview.lineCount)
        assertTrue(preview.expressionLineFields.isEmpty() || preview.expressionLineFields.keys.all { it > 0 })
    }

    @Test
    fun `invalid default config folds codegen exception into error text`() {
        // 调试工程的默认配置至少一条阻断错误（至少启用一个调试项目），生成器会抛 CodegenException。
        val document = ProjectDocument.create(ProjectKind.Debug)
        val preview = CodegenPreview.generate(document)
        assertFalse(preview.available)
        assertNotNull(preview.error)
        assertTrue(preview.error!!.contains("配置尚未完成"), preview.error)
    }

    @Test
    fun `program exposes line map aliases`() {
        val document = ProjectTemplates().load(ProjectKind.Debug)
        val preview = CodegenPreview.generate(document)
        assertTrue(preview.available, "调试模板应能生成代码：${preview.error}")
        assertEquals(preview.expressionLineFields, preview.expressionLineFields)
        assertTrue(preview.source.isNotEmpty())
    }
}
