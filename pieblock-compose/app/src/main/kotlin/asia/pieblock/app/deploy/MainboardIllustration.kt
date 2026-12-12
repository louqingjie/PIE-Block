package asia.pieblock.app.deploy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import asia.pieblock.ui.theme.MonoFontFamily
import asia.pieblock.ui.theme.StatusTone
import asia.pieblock.ui.theme.statusToneColors

/**
 * 主控板插画（纯 Compose Canvas，不依赖位图资源）。
 *
 * 画出 STC32G 主控板的关键特征：板框、MCU 芯片与引脚、USB-ISP 口、电源 LED 与
 * 四路供电开关。检测到设备时电源 LED 变绿；多块设备时变红；演示模式用第三色标记。
 * 没有设备时 LED 为弱灰，配合下方的文字说明「请关闭四个开关、断电重新上电」。
 *
 * @param deviceCount 处于 ISP 模式的主控板数量（来自 HID 检测）。
 * @param demo 是否演示模式（假设备）。
 */
@Composable
fun MainboardIllustration(
    deviceCount: Int,
    demo: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val successColors = statusToneColors(StatusTone.Success, scheme)
    val errorColors = statusToneColors(StatusTone.Error, scheme)
    val ledColor = when {
        demo -> scheme.tertiary
        deviceCount == 1 -> successColors.content
        deviceCount > 1 -> errorColors.content
        else -> scheme.onSurfaceVariant.copy(alpha = 0.35f)
    }
    val boardColor = scheme.surfaceContainerHigh
    val chipColor = scheme.primaryContainer
    val chipContent = scheme.onPrimaryContainer
    val labelColor = scheme.onSurfaceVariant
    val titleStyle = TextStyle(
        color = scheme.onSurface,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val monoStyle = TextStyle(
        color = chipContent,
        fontSize = 11.sp,
        fontFamily = MonoFontFamily,
    )
    val captionStyle = TextStyle(color = labelColor, fontSize = 9.sp)

    Column(modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .semantics {
                    contentDescription = if (demo) {
                        "主控板示意图：演示用假设备，VID 34BF PID 1001"
                    } else {
                        "主控板示意图：STC32G12K128，USB-ISP 接口，当前检测到 $deviceCount 块"
                    }
                },
        ) {
            val boardLeft = 10.dp.toPx()
            val boardTop = 8.dp.toPx()
            val boardWidth = size.width - 20.dp.toPx()
            val boardHeight = size.height - 16.dp.toPx()
            drawRoundRect(
                color = boardColor,
                topLeft = Offset(boardLeft, boardTop),
                size = Size(boardWidth, boardHeight),
                cornerRadius = CornerRadius(18.dp.toPx()),
            )
            drawRoundRect(
                color = scheme.outlineVariant,
                topLeft = Offset(boardLeft, boardTop),
                size = Size(boardWidth, boardHeight),
                cornerRadius = CornerRadius(18.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )

            // 芯片 + 引脚
            val chipWidth = 128.dp.toPx()
            val chipHeight = 66.dp.toPx()
            val chipLeft = boardLeft + boardWidth * 0.32f
            val chipTop = boardTop + boardHeight * 0.24f
            drawRoundRect(
                color = chipColor,
                topLeft = Offset(chipLeft, chipTop),
                size = Size(chipWidth, chipHeight),
                cornerRadius = CornerRadius(8.dp.toPx()),
            )
            val pinLength = 7.dp.toPx()
            val pinThickness = 2.5.dp.toPx()
            for (index in 0 until 6) {
                val offsetX = chipLeft + 12.dp.toPx() + index * 20.dp.toPx()
                drawRoundRect(
                    color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    topLeft = Offset(offsetX, chipTop - pinLength),
                    size = Size(pinThickness, pinLength),
                )
                drawRoundRect(
                    color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    topLeft = Offset(offsetX, chipTop + chipHeight),
                    size = Size(pinThickness, pinLength),
                )
            }

            // USB-ISP 口
            val usbWidth = 34.dp.toPx()
            val usbHeight = 22.dp.toPx()
            drawRoundRect(
                color = scheme.secondaryContainer,
                topLeft = Offset(boardLeft + boardWidth - usbWidth - 12.dp.toPx(), chipTop + 8.dp.toPx()),
                size = Size(usbWidth, usbHeight),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )

            // 电源 LED（3 颗）
            val ledRadius = 4.dp.toPx()
            for (index in 0 until 3) {
                val center = Offset(
                    x = boardLeft + 22.dp.toPx() + index * 14.dp.toPx(),
                    y = boardTop + boardHeight - 20.dp.toPx(),
                )
                drawCircle(
                    color = if (index == 0) ledColor else scheme.onSurfaceVariant.copy(alpha = 0.25f),
                    radius = ledRadius,
                    center = center,
                )
            }

            // 四路供电开关（烧录前必须关闭）
            val switchSize = 12.dp.toPx()
            for (index in 0 until 4) {
                drawRoundRect(
                    color = errorColors.container,
                    topLeft = Offset(
                        x = boardLeft + boardWidth - 150.dp.toPx() + index * 30.dp.toPx(),
                        y = boardTop + boardHeight - 32.dp.toPx(),
                    ),
                    size = Size(switchSize, switchSize),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
            }

            drawText(
                textMeasurer = textMeasurer,
                text = "STC32G 主控板 · USB-ISP",
                topLeft = Offset(boardLeft + 14.dp.toPx(), boardTop + 10.dp.toPx()),
                style = titleStyle,
            )
            val chipLabel = textMeasurer.measure("STC32G12K128", monoStyle)
            drawText(
                textMeasurer = textMeasurer,
                text = "STC32G12K128",
                topLeft = Offset(
                    chipLeft + (chipWidth - chipLabel.size.width) / 2f,
                    chipTop + (chipHeight - chipLabel.size.height) / 2f,
                ),
                style = monoStyle,
            )
            val usbLabel = textMeasurer.measure("USB", captionStyle)
            drawText(
                textMeasurer = textMeasurer,
                text = "USB",
                topLeft = Offset(
                    boardLeft + boardWidth - usbWidth - 12.dp.toPx() +
                        (usbWidth - usbLabel.size.width) / 2f,
                    chipTop + 8.dp.toPx() + usbHeight + 4.dp.toPx(),
                ),
                style = captionStyle,
            )
            val switchLabel = textMeasurer.measure("供电开关 ×4（烧录前关闭）", captionStyle)
            drawText(
                textMeasurer = textMeasurer,
                text = "供电开关 ×4（烧录前关闭）",
                topLeft = Offset(
                    boardLeft + boardWidth - switchLabel.size.width - 12.dp.toPx(),
                    boardTop + boardHeight - 16.dp.toPx(),
                ),
                style = captionStyle.copy(
                    color = errorColors.onContainer,
                    fontSize = 9.sp,
                ),
            )
        }
        Text(
            text = when {
                demo -> "演示模式：使用内置假 HID 设备，不会访问真实 USB 硬件。"
                deviceCount == 1 -> "已检测到 1 块 ISP 主控板（VID 34BF / PID 1001）"
                deviceCount > 1 -> "检测到 $deviceCount 块主控板，请只保留需要烧录的一块"
                else -> "未检测到 ISP 主控板：关闭四个供电开关，给主控板断电后重新上电/插 USB。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
