@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.shell.WizardSteps
import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.codegen.GeneratedProgram
import asia.pieblock.ui.kit.CodePanel
import asia.pieblock.ui.kit.CodeText
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.EmptyState
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.theme.AppSpacing

/**
 * 生成代码步骤（四类工程通用）：只读展示 core-codegen 生成的 main.c。
 *
 * - 生成走 [CodeGenerator.generateProgram]（返回源码 + 表达式行号映射），按配置
 *   `remember(document.config)` 缓存：拖动字段不会重复生成，点「重新生成」才强制重算。
 * - 生成失败（[asia.pieblock.core.codegen.CodegenException]，例如遥控器通道未填）时
 *   展示错误文案与「前往检查页」入口，不显示半成品代码。
 * - 校验器仍有 error 时提示「仅供预览」，并提供跳回检查页的动作。
 *
 * 页面本身是可滚动的代码面板：`WizardPageSpec(scrollable = false)` 由外壳保证
 * [CodePanel] 拿到有界高度（内部自带横向/纵向滚动）。
 *
 * @param state 应用状态快照（读取当前工程配置）。
 * @param controller 应用控制器（页面动作统一走 [LocalWizardHost]，保留参数以便后续扩展）。
 * @param modifier 修饰符。
 */
@Composable
fun WizardCodePage(
    state: AppState,
    controller: AppController,
    modifier: Modifier = Modifier,
) {
    val host = LocalWizardHost.current
    val document = state.document
    if (document == null) {
        WizardErrorNote("尚未打开工程，无法生成代码。")
        return
    }
    var generationVersion by remember { mutableIntStateOf(0) }
    val generated: Result<GeneratedProgram> = remember(document.config, generationVersion) {
        runCatching { CodeGenerator.generateProgram(document) }
    }
    val kind = document.kind
    val program = generated.getOrNull()
    val lines = program?.code?.let(CodeText::splitLines)
    val validation = host.validation

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Md)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
        ) {
            if (program != null) {
                PillTag(text = "main.c · ${lines?.size ?: 0} 行")
                if (program.lineMap.isNotEmpty()) {
                    PillTag(text = "表达式行 ${program.lineMap.size}")
                }
            } else {
                PillTag(text = "生成失败")
            }
            Box(Modifier.weight(1f))
            ExpressiveButton(
                text = "重新生成",
                onClick = { generationVersion += 1 },
                variant = ExpressiveButtonVariant.Outlined,
                leadingIcon = Icons.Default.Refresh,
            )
            ExpressiveButton(
                text = "前往检查页",
                onClick = { host.requestStep(WizardSteps.reviewIndex(kind)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.Code,
            )
        }

        val failure = generated.exceptionOrNull()
        if (failure != null || program == null) {
            WizardErrorNote(
                text = "代码生成失败：" + (failure?.message ?: "未知错误"),
            )
            Text(
                text = "codegen 在配置未通过最小阻断校验时会拒绝生成；" +
                    "请回到检查页按错误列表逐项修正。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EmptyState(
                    title = "配置未完成，暂无代码",
                    message = if (validation.hasErrors) {
                        "还有 ${validation.errorCount} 个错误需要修正。"
                    } else {
                        "修正阻断项后 main.c 会自动生成。"
                    },
                    icon = Icons.Default.Warning,
                    action = {
                        ExpressiveButton(
                            text = "前往检查页",
                            onClick = { host.requestStep(WizardSteps.reviewIndex(kind)) },
                            variant = ExpressiveButtonVariant.Filled,
                        )
                    },
                )
            }
        } else {
            if (validation.hasErrors) {
                WizardWarningNote(
                    "检查未通过（${validation.errorCount} 个错误）：下方代码仅为预览，修正前不建议烧录。",
                )
            }
            CodePanel(
                lines = lines ?: emptyList(),
                modifier = Modifier.fillMaxSize(),
                revealProgress = 1f,
            )
        }
    }
}
