@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package asia.pieblock.app.wizard.infantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import asia.pieblock.app.shell.AppController
import asia.pieblock.app.shell.AppState
import asia.pieblock.app.wizard.common.WizardFieldPair
import asia.pieblock.app.wizard.common.WizardFieldTriple
import asia.pieblock.app.wizard.common.WizardInfoNote
import asia.pieblock.app.wizard.common.WizardIssueHint
import asia.pieblock.app.wizard.common.WizardNumberField
import asia.pieblock.app.wizard.common.WizardSection
import asia.pieblock.app.wizard.common.WizardSelectField
import asia.pieblock.app.wizard.common.WizardSliderField
import asia.pieblock.app.wizard.common.WizardSubHeading
import asia.pieblock.app.wizard.common.WizardGroupDivider
import asia.pieblock.app.wizard.common.WizardWarningNote
import asia.pieblock.app.wizard.common.directionLabel
import asia.pieblock.app.wizard.common.driveLabel
import asia.pieblock.app.wizard.common.LocalWizardHost
import asia.pieblock.core.model.AxisActuator
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.DriveType
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.InfantryPinPlanner
import asia.pieblock.ui.kit.ExpressiveButton
import asia.pieblock.ui.kit.ExpressiveButtonVariant
import asia.pieblock.ui.kit.IconActionButton
import asia.pieblock.ui.kit.PillTag
import asia.pieblock.ui.kit.VGap
import asia.pieblock.ui.theme.AppSpacing

/**
 * 步骤 2「云台与拨弹」：拨弹电机 IO/方向 + Yaw/Pitch 轴的执行器列表（驱动类型、IO、方向、
 * 归中偏移、两侧限幅）与轴灵敏度。
 *
 * - 舵机执行器比电机多出「归中偏移 / 逆时针限幅 / 顺时针限幅」三个字段：
 *   存档里逆时针存非负的 `max_limit`、顺时针存非正的 `min_limit`（与 Dart 一致），
 *   界面上的「顺时针限幅」显示为非负数，写回时取负。
 * - 主控板 MP03/MP74 只能接舵机；舵机可用引脚受 PWMA 50Hz 限制，选项由
 *   [InfantryPinPlanner.SERVO_PINS] / [InfantryPinPlanner.MOTOR_PINS] 给出。
 * - 轴可以留空（执行器列表为空时该轴不参与生成）；添加/删除执行器直接改列表。
 *
 * @param state 应用状态快照（读当前步兵配置）。
 * @param controller 应用控制器（编辑写回工程）。
 */
@Composable
fun InfantryMechanismPage(state: AppState, controller: AppController) {
    val config = state.infantryConfig ?: return
    fun update(next: InfantryConfig) = controller.updateConfig(next)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.Lg)) {
        WizardSection(
            title = "拨弹电机",
            subtitle = "拨弹电机固定在扩展板电机引脚上；方向用于纠正反向装配。",
        ) {
            WizardFieldPair(
                first = {
                    InfantryPinField(
                        label = "扩展板 IO",
                        fieldPath = "mechanism.feeder_pin",
                        config = config,
                        value = config.feederPin,
                        allowedPins = InfantryEditor.pinChoices(config, "mechanism.feeder_pin"),
                        onApply = ::update,
                    )
                },
                second = {
                    WizardSelectField(
                        label = "方向",
                        value = config.feederDirection,
                        options = Direction.entries.map { it to directionLabel(it).orEmpty() },
                        onValueChange = { update(InfantryEditor.withFeederDirection(config, it)) },
                        fieldPath = "mechanism.feeder_direction",
                    )
                },
            )
        }

        AxisSection(config = config, yaw = true, onUpdate = ::update)
        AxisSection(config = config, yaw = false, onUpdate = ::update)
    }
}

/** 一个云台轴的分组：执行器列表 + 轴灵敏度。 */
@Composable
private fun AxisSection(
    config: InfantryConfig,
    yaw: Boolean,
    onUpdate: (InfantryConfig) -> Unit,
) {
    val name = if (yaw) "Yaw" else "Pitch"
    val axisKey = if (yaw) "yaw" else "pitch"
    val sensitivity = if (yaw) config.yawSensitivity else config.pitchSensitivity
    val actuators = config.actuators(yaw)

    WizardSection(
        title = "$name 轴",
        subtitle = "固定执行机构；主控板 MP03/MP74 只能连接舵机。",
        trailing = { PillTag(text = InfantryEditor.actuatorSummary(config, yaw)) },
    ) {
        if (actuators.isEmpty()) {
            Text(
                text = "未配置执行器；该轴可以留空（不参与生成代码）。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VGap(AppSpacing.Sm)
        }
        actuators.forEachIndexed { index, actuator ->
            if (actuators.size > 1) {
                WizardSubHeading("执行器 ${index + 1}")
                VGap(AppSpacing.Xs)
            }
            ActuatorRow(
                config = config,
                yaw = yaw,
                index = index,
                actuator = actuator,
                onUpdate = onUpdate,
            )
            if (index != actuators.lastIndex) {
                WizardGroupDivider()
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveButton(
                text = "添加执行器",
                onClick = { onUpdate(InfantryEditor.addActuator(config, yaw)) },
                variant = ExpressiveButtonVariant.Text,
                leadingIcon = Icons.Default.Add,
            )
        }
        VGap(AppSpacing.Md)
        WizardSliderField(
            title = "$name 灵敏度",
            value = sensitivity,
            range = 10..200,
            onValueChange = { onUpdate(InfantryEditor.withAxisSensitivity(config, yaw, it)) },
            fieldPath = "gimbal.$axisKey.sensitivity",
            supporting = "满杆时每周期角度 = 2° × 灵敏度；高于 150% 时角度变化可能过快。",
        )
    }
}

/**
 * 单个执行器的编辑行：驱动类型 + IO + 方向（+ 舵机的归中偏移/两侧限幅）+ 删除按钮。
 */
@Composable
private fun ActuatorRow(
    config: InfantryConfig,
    yaw: Boolean,
    index: Int,
    actuator: AxisActuator,
    onUpdate: (InfantryConfig) -> Unit,
) {
    val drivePath = InfantryPinPlanner.axisPath(yaw, index, "drive")
    val pinPath = InfantryPinPlanner.axisPath(yaw, index, "pin")
    val directionPath = InfantryPinPlanner.axisPath(yaw, index, "direction")
    val midPath = InfantryPinPlanner.axisPath(yaw, index, "mid_offset")
    val ccwPath = InfantryPinPlanner.axisPath(yaw, index, "max_limit")
    val cwPath = InfantryPinPlanner.axisPath(yaw, index, "min_limit")
    val drive = actuator.drive
    fun updateAt(transform: (AxisActuator) -> AxisActuator) =
        onUpdate(InfantryEditor.withActuator(config, yaw, index, transform))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
    ) {
        Column(Modifier.weight(1f)) {
            WizardFieldTriple(
                first = {
                    WizardSelectField(
                        label = "驱动类型",
                        value = drive,
                        options = DriveType.entries.map { it to driveLabel(it).orEmpty() },
                        onValueChange = { next ->
                            if (next != null) updateAt { it.copy(drive = next) }
                        },
                        fieldPath = drivePath,
                        allowNull = true,
                        nullLabel = "未选择",
                    )
                },
                second = {
                    InfantryPinField(
                        label = "IO",
                        fieldPath = pinPath,
                        config = config,
                        value = actuator.pin,
                        allowedPins = InfantryEditor.pinChoices(config, pinPath, drive),
                        onApply = onUpdate,
                        enabled = drive != null,
                    )
                },
                third = {
                    WizardSelectField(
                        label = "方向",
                        value = actuator.direction,
                        options = Direction.entries.map { it to directionLabel(it).orEmpty() },
                        onValueChange = { next -> updateAt { it.copy(direction = next) } },
                        fieldPath = directionPath,
                    )
                },
            )
            if (drive == DriveType.Servo) {
                VGap(AppSpacing.Md)
                WizardFieldTriple(
                    first = {
                        WizardNumberField(
                            label = "归中偏移",
                            value = actuator.midOffset,
                            onValueChange = { next -> updateAt { it.copy(midOffset = next) } },
                            fieldPath = midPath,
                            suffix = "°",
                            supporting = "−90–90°",
                            signed = true,
                        )
                    },
                    second = {
                        WizardNumberField(
                            label = "逆时针限幅",
                            value = actuator.maxLimit,
                            onValueChange = { next -> updateAt { it.copy(maxLimit = next) } },
                            fieldPath = ccwPath,
                            suffix = "°",
                            supporting = "相对归中，非负",
                        )
                    },
                    third = {
                        WizardNumberField(
                            label = "顺时针限幅",
                            value = actuator.minLimit?.let { -it },
                            onValueChange = { next ->
                                updateAt { it.copy(minLimit = next?.let { value -> -value }) }
                            },
                            fieldPath = cwPath,
                            suffix = "°",
                            supporting = "相对归中，填非负",
                        )
                    },
                )
                WizardIssueHint(LocalWizardHost.current.issueFor(midPath))
            }
            if (drive == null) {
                VGap(AppSpacing.Xs)
                WizardWarningNote("先选择驱动类型，才会列出可选 IO。")
            }
            if (drive == DriveType.Motor && actuator.pin in listOf("MP03", "MP74")) {
                VGap(AppSpacing.Xs)
                WizardWarningNote("MP03/MP74 是主控板舵机口，不能驱动电机。")
            }
        }
        IconActionButton(
            icon = Icons.Default.Delete,
            contentDescription = "删除执行器",
            onClick = { onUpdate(InfantryEditor.removeActuator(config, yaw, index)) },
        )
    }
}
