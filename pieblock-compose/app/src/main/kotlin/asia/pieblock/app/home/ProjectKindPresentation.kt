@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package asia.pieblock.app.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PrecisionManufacturing
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.ui.graphics.vector.ImageVector
import asia.pieblock.core.model.ProjectKind

/**
 * 工程类型在首页/对话框里的统一呈现（对齐 Flutter `project_kind_ui.dart`）：
 * 「新建工程」的分段按钮和「最近工程」卡片共用同一套图标与短名，
 * 同一类型在两处换图标会让用户误以为是两种工程。
 */
val ProjectKind.displayIcon: ImageVector
    get() = when (this) {
        ProjectKind.Infantry -> Icons.Default.SportsEsports
        ProjectKind.Engineer -> Icons.Default.PrecisionManufacturing
        ProjectKind.Debug -> Icons.Default.Science
        ProjectKind.Music -> Icons.Default.MusicNote
    }

/** 分段按钮/卡片里的短名称（完整名称见 [ProjectKind.label]）。 */
val ProjectKind.shortLabel: String
    get() = when (this) {
        ProjectKind.Infantry -> "步兵"
        ProjectKind.Engineer -> "工程"
        ProjectKind.Debug -> "调试"
        ProjectKind.Music -> "音乐"
    }

/** 新建工程对话框的说明文案（按类型区分，帮助用户选对）。 */
val ProjectKind.createHint: String
    get() = when (this) {
        ProjectKind.Infantry -> "步兵底盘、云台、拨弹与摩擦轮配置"
        ProjectKind.Engineer -> "工程机器人 PWM、模式切换与动作映射"
        ProjectKind.Debug -> "主控测试序列与调试提示音"
        ProjectKind.Music -> "钢琴卷帘、音轨与 OLED 谱面"
    }
