package asia.pieblock.app.wizard.engineer

import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ActionTable
import asia.pieblock.core.model.ActionTableRow
import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.DEBUG_PINS
import asia.pieblock.core.model.DebugConfig
import asia.pieblock.core.model.DebugDriveType
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DebugTestItem
import asia.pieblock.core.model.Direction
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.PwmFrequency
import asia.pieblock.core.model.PwmGroupConfig
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.core.model.WheelConfig

/**
 * 工程/调试向导测试与渲染冒烟共用的合法配置夹具。
 *
 * 这些配置不读取 `assets/templates`（测试可以在没有仓库根的临时目录里跑），
 * 但字段取值与正式模板等价：引脚不冲突、频率与角色匹配、必填字段齐全。
 */
object WizardTestFixtures {
    /** 固定时间戳，避免快照测试因「当前时间」漂移。 */
    const val TIMESTAMP: String = "2026-01-01T00:00:00.000Z"

    /** 一份字段齐全、能通过完整校验并生成代码的工程配置。 */
    fun validEngineerConfig(): EngineerConfig = EngineerConfig(
        remote = RemoteConfig(channel = 36, deadzone = 100),
        chassis = ChassisConfig(
            enabled = true,
            leftFront = WheelConfig(pin = "P74 P24", direction = Direction.Forward),
            leftRear = WheelConfig(pin = "P75 P25", direction = Direction.Forward),
            rightFront = WheelConfig(pin = "P76 P26", direction = Direction.Reverse),
            rightRear = WheelConfig(pin = "P77 P27", direction = Direction.Reverse),
            normalSpeed = 5000,
            sprintSpeed = null,
            sprintEnabled = false,
            turnReversed = false,
            turnSensitivity = 100,
        ),
        pwm = PwmGroupConfig(
            pwma = PwmFrequency.Hz50,
            pwmb = PwmFrequency.Hz10000,
            buzzerDisabled = false,
            pinRoles = mapOf(
                "P60" to PinRole.Servo,
                "P62" to PinRole.Unused,
                "P64" to PinRole.Unused,
                "P66" to PinRole.Unused,
                "P74" to PinRole.Motor,
                "P75" to PinRole.Motor,
                "P76" to PinRole.Motor,
                "P77" to PinRole.Motor,
            ),
            servoMids = mapOf("P60" to 0, "MP03" to 0, "MP74" to 0),
        ),
        modeCount = 1,
        switchStrategy = null,
        modeSwitchKey = null,
        modeKeys = listOf(null, null, null, null),
        modes = listOf(EngineerModeConfig(preserveChassis = true)),
    )

    /**
     * 覆盖动作行/动作表/表达式/摩擦轮/多模式等页面分支的工程配置。
     *
     * 这份配置刻意包含若干校验问题（模式切换键与动作键冲突、同名变量类型等），
     * 用于渲染「检查页问题列表 + 字段标红」状态；它不是可生成代码的合法配置。
     */
    fun richEngineerConfig(): EngineerConfig = EngineerConfig(
        remote = RemoteConfig(channel = 36, deadzone = 100),
        chassis = ChassisConfig(
            enabled = true,
            leftFront = WheelConfig(pin = "P74 P24", direction = Direction.Forward),
            leftRear = WheelConfig(pin = "P75 P25", direction = Direction.Forward),
            rightFront = WheelConfig(pin = "P76 P26", direction = Direction.Reverse),
            rightRear = WheelConfig(pin = "P77 P27", direction = Direction.Reverse),
            normalSpeed = 5000,
            sprintEnabled = false,
            turnSensitivity = 100,
        ),
        pwm = PwmGroupConfig(
            pwma = PwmFrequency.Hz50,
            pwmb = PwmFrequency.Hz10000,
            pinRoles = mapOf(
                "P60" to PinRole.Servo,
                "P62" to PinRole.Motor,
                "P64" to PinRole.Friction,
                "P66" to PinRole.Friction,
                "P74" to PinRole.Motor,
                "P75" to PinRole.Motor,
                "P76" to PinRole.Motor,
                "P77" to PinRole.Motor,
            ),
            servoMids = mapOf("P60" to -10, "MP03" to 0, "MP74" to 0),
            servoMaxLimits = mapOf("P60" to 45),
            servoMinLimits = mapOf("P60" to -30),
            frictionMaxDuties = mapOf("P64" to 700, "P66" to 800),
            pinNotes = mapOf("P60" to "抬升舵机", "MP03" to "工程一级舵机"),
        ),
        modeCount = 2,
        switchStrategy = SwitchStrategy.Cycle,
        modeSwitchKey = "E",
        modeKeys = listOf(null, null, null, null),
        modes = listOf(
            EngineerModeConfig(
                preserveChassis = true,
                actions = listOf(
                    ActionMapping(
                        id = "rich-a1",
                        key = "A",
                        pin = "P60",
                        mode = ControlMode.Direct,
                        parameter = NumberValue.of(30),
                    ),
                    ActionMapping(
                        id = "rich-a2",
                        key = "RX",
                        pin = "P62",
                        mode = ControlMode.Speed,
                        parameter = NumberValue.of(4000),
                    ),
                    ActionMapping(
                        id = "rich-a3",
                        key = "B",
                        pin = "P64",
                        mode = ControlMode.FrictionToggle,
                        parameter = NumberValue.of(80),
                    ),
                    ActionMapping(
                        id = "rich-a4",
                        inputKind = ActionInputKind.Unspecified,
                        outputKind = ActionOutputKind.Integer,
                        variableName = "count",
                        expression = "LX + 1",
                    ),
                    ActionMapping(
                        id = "rich-a5",
                        inputKind = ActionInputKind.Unspecified,
                        pin = "P62",
                        expression = "min(LY, 2047) * 4",
                    ),
                ),
                actionTables = listOf(
                    // key 为 null 的动作表默认展开，覆盖档位表格子的渲染。
                    ActionTable(
                        key = null,
                        steps = 3,
                        rows = listOf(ActionTableRow(pin = "P60", values = listOf(-30, 0, 45))),
                    ),
                    ActionTable(
                        key = "C",
                        previousKey = "D",
                        steps = 2,
                        wrap = false,
                        rows = listOf(ActionTableRow(pin = "P62", values = listOf(3000, 5000))),
                    ),
                ),
            ),
            EngineerModeConfig(
                preserveChassis = false,
                actions = listOf(
                    ActionMapping(
                        id = "rich-b1",
                        key = "E",
                        pin = "P74",
                        mode = ControlMode.Speed,
                        parameter = NumberValue.of(3000),
                    ),
                ),
            ),
        ),
    )

    /** 一份能通过完整校验并生成代码的调试配置（十路引脚各一项，摩擦轮用 P64/P66）。 */
    fun validDebugConfig(): DebugConfig = DebugConfig(
        tests = DEBUG_PINS.map { pin ->
            when (pin) {
                "P64", "P66" -> DebugTestItem(
                    pin = pin,
                    enabled = true,
                    driveType = DebugDriveType.Friction,
                    value = 700,
                )
                "MP03", "MP74" -> DebugTestItem(
                    pin = pin,
                    enabled = true,
                    driveType = DebugDriveType.Servo,
                    value = 45,
                    durationMs = 3000,
                )
                else -> DebugTestItem(
                    pin = pin,
                    enabled = true,
                    driveType = DebugDriveType.Motor,
                    value = 5000,
                    durationMs = 3000,
                )
            }
        },
    )

    /** 用合法工程配置构造工程文档。 */
    fun engineerDocument(config: EngineerConfig): ProjectDocument =
        ProjectDocument.create(ProjectKind.Engineer, TIMESTAMP).copy(config = config)

    /** 用默认棒配置构造工程文档（用于渲染「大量必填问题」的页面状态）。 */
    fun defaultEngineerDocument(): ProjectDocument =
        ProjectDocument.create(ProjectKind.Engineer, TIMESTAMP)

    /** 用合法调试配置构造调试文档。 */
    fun debugDocument(config: DebugConfig): ProjectDocument =
        ProjectDocument.create(ProjectKind.Debug, TIMESTAMP).copy(config = config)

    /** 默认调试文档：十项全部未启用。 */
    fun defaultDebugDocument(): ProjectDocument =
        ProjectDocument.create(ProjectKind.Debug, TIMESTAMP)
}
