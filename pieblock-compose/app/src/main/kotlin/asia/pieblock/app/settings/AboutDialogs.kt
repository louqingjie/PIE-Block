@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import asia.pieblock.ui.kit.AppDialog
import asia.pieblock.ui.kit.CnuWordmark
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.WpieWordmark
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/** 「关于 PIE-Block」：版本、技术栈、存档兼容策略。 */
@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = "关于 PIE-Block",
        actions = {
            ExpressiveButton(
                text = "关闭",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            WpieWordmark(height = 40.dp)
            VGap(AppSpacing.Lg)
            Text(
                "PIE-Block Compose 0.1.0",
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            VGap(AppSpacing.Xs)
            Text(
                "首都师范大学 RoboMaster 机甲大师赛机器人图形化配置集成开发环境" +
                    "（Kotlin + Compose Desktop 迁移版）。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Md)
            Text(
                "• 工程格式：23，兼容读取 17–23；旧存档打开时自动升级并写回。\n" +
                    "• 界面：Material 3 Expressive（asia.pieblock.ui-kit）。\n" +
                    "• 构建：Gradle 独立工程，桌面端离线运行。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Lg)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AppSpacing.Md),
            ) {
                CnuWordmark(height = 22.dp)
                Column {
                    Text(
                        "首都师范大学",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                    Text(
                        "学生创新实验室 · W.PIE",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 「第三方声明与许可证」摘要（完整文本见仓库 docs/legal/THIRD_PARTY_NOTICES.md）。 */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = "第三方声明与许可证",
        actions = {
            ExpressiveButton(
                text = "关闭",
                onClick = onDismiss,
                variant = ExpressiveButtonVariant.Filled,
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            LicenseEntry(
                name = "SDCC MCS-251 / C251 工具链",
                license = "GNU GPL 及工具链目录内各组件许可证",
                note = "Windows/Linux 发布版随应用内嵌；发布物同时携带 COPYING / COPYING3。" +
                    "准确源码版本见 vendor/sdcc-toolchain/bundle_manifest.json。",
            )
            VGap(AppSpacing.Md)
            LicenseEntry(
                name = "OpenCode CLI",
                license = "MIT",
                note = "Windows 发布版内嵌 OpenCode 1.18.14 官方二进制，应用已禁用其自动更新。",
            )
            VGap(AppSpacing.Md)
            LicenseEntry(
                name = "JetBrains Mono",
                license = "SIL Open Font License 1.1",
                note = "代码与日志面板的等宽字体。",
            )
            VGap(AppSpacing.Lg)
            Text(
                "完整声明与许可证原文位于仓库 docs/legal/ 目录；" +
                    "Kotlin/Compose 侧第三方依赖（JetBrains Compose、Material3 等）随 Gradle 依赖分发。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LicenseEntry(name: String, license: String, note: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(name, style = MaterialTheme.typography.titleSmallEmphasized)
        Text(
            "许可证：$license",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        VGap(AppSpacing.Xxs)
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
