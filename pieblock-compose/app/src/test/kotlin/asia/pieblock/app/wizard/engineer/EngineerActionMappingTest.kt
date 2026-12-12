package asia.pieblock.app.wizard.engineer

import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ActionTable
import asia.pieblock.core.model.ActionTableRow
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerModeConfig
import asia.pieblock.core.model.NumberValue
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.PwmGroupConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 工程动作行/动作表的纯逻辑测试：控制方式候选与文案、带符号参数、表达式与变量输出语义、
 * 动作表档位编辑与越界重复规则、引脚候选与占用摘要。
 *
 * 这些语义与 Flutter `wizard_pages_engineer.dart` 的 `_ActionRow`/`_ActionTableCard`
 * 逐项对齐；不启动 Compose、不写文件。
 */
class EngineerActionMappingTest {
    private fun configWithMode(mode: EngineerModeConfig, pwm: PwmGroupConfig = PwmGroupConfig()): EngineerConfig =
        EngineerConfig(
            pwm = pwm,
            modeCount = 1,
            modes = listOf(mode),
        )

    private fun actions(vararg actions: ActionMapping): EngineerConfig =
        configWithMode(EngineerModeConfig(actions = actions.toList()))

    // ------------------------------------------------------------- 控制方式候选

    @Test
    fun `control modes follow output role and input type`() {
        assertEquals(
            listOf(ControlMode.Direct, ControlMode.Single, ControlMode.Continuous),
            EngineerEditor.controlModes(PinRole.Servo, "A"),
        )
        assertEquals(
            listOf(ControlMode.Direct, ControlMode.Incremental),
            EngineerEditor.controlModes(PinRole.Servo, "RX"),
        )
        assertEquals(
            listOf(ControlMode.FrictionToggle, ControlMode.FrictionStep, ControlMode.FrictionContinuous),
            EngineerEditor.controlModes(PinRole.Friction, "A"),
        )
        assertEquals(
            listOf(ControlMode.FrictionAxis),
            EngineerEditor.controlModes(PinRole.Friction, "LY"),
        )
        assertEquals(
            listOf(ControlMode.Speed, ControlMode.Accelerate),
            EngineerEditor.controlModes(PinRole.Motor, "LX"),
        )
        assertEquals(listOf(ControlMode.Direct), EngineerEditor.controlModes(PinRole.Motor, "A"))
        assertEquals(listOf(ControlMode.Direct), EngineerEditor.controlModes(PinRole.JitterMotor, "B"))
        assertTrue(EngineerEditor.controlModes(null, "A").isEmpty())
        assertTrue(EngineerEditor.controlModes(PinRole.Servo, null).isEmpty())
    }

    @Test
    fun `unsupported current control mode stays visible at the top`() {
        val action = ActionMapping(key = "A", pin = "P60", mode = ControlMode.Speed)
        val modes = EngineerEditor.visibleControlModes(action, PinRole.Servo)
        assertEquals(ControlMode.Speed, modes.first())
        assertFalse(EngineerEditor.isControlModeSupported(ControlMode.Speed, PinRole.Servo, "A"))
        assertTrue(EngineerEditor.isControlModeSupported(ControlMode.Direct, PinRole.Servo, "A"))
    }

    @Test
    fun `control mode labels carry trigger semantics`() {
        assertEquals(
            "直接（按下）",
            EngineerEditor.controlModeLabel(ControlMode.Direct, PinRole.Servo, "A"),
        )
        assertEquals(
            "直接（跟随）",
            EngineerEditor.controlModeLabel(ControlMode.Direct, PinRole.Servo, "RX"),
        )
        assertEquals(
            "直接（按住）",
            EngineerEditor.controlModeLabel(ControlMode.Direct, PinRole.Motor, "A"),
        )
        assertEquals(
            "速度（跟随）",
            EngineerEditor.controlModeLabel(ControlMode.Speed, PinRole.Motor, "RX"),
        )
        assertEquals(
            "启停（按下）",
            EngineerEditor.controlModeLabel(ControlMode.FrictionToggle, PinRole.Friction, "A"),
        )
        assertEquals(
            "摇杆油门（跟随）",
            EngineerEditor.controlModeLabel(ControlMode.FrictionAxis, PinRole.Friction, "LY"),
        )
        assertEquals(
            "油门持续（按住）",
            EngineerEditor.controlModeLabel(ControlMode.FrictionContinuous, PinRole.Friction, "A"),
        )
        assertEquals(
            "增量（累加）",
            EngineerEditor.controlModeLabel(ControlMode.Incremental, PinRole.Servo, "RX"),
        )
    }

    @Test
    fun `control mode hints mention negative values for direction`() {
        assertTrue(
            EngineerEditor.controlModeHint(ControlMode.Single, PinRole.Servo, "A")!!.contains("负数即反向"),
        )
        assertEquals(
            "随摇杆实时跟随目标角度",
            EngineerEditor.controlModeHint(ControlMode.Direct, PinRole.Servo, "RX"),
        )
        assertEquals(
            "按住才输出，松开归零",
            EngineerEditor.controlModeHint(ControlMode.Direct, PinRole.Motor, "A"),
        )
        assertNull(EngineerEditor.controlModeHint(null, PinRole.Servo, "A"))
    }

    @Test
    fun `parameter labels and signedness match control modes`() {
        assertEquals("灵敏度 °/周期（带符号）", EngineerEditor.parameterLabel(ControlMode.Single, PinRole.Servo))
        assertEquals("步进角度 °（带符号）", EngineerEditor.parameterLabel(ControlMode.Incremental, PinRole.Servo))
        assertEquals("最大速度 duty", EngineerEditor.parameterLabel(ControlMode.Speed, PinRole.Motor))
        assertEquals("目标角度 °（带符号）", EngineerEditor.parameterLabel(ControlMode.Direct, PinRole.Servo))
        assertEquals("转速 duty（带符号）", EngineerEditor.parameterLabel(ControlMode.Direct, PinRole.Motor))
        assertEquals("每次油门 %（正加负减）", EngineerEditor.parameterLabel(ControlMode.FrictionStep, PinRole.Friction))
        assertEquals("满杆每秒 %", EngineerEditor.parameterLabel(ControlMode.FrictionAxis, PinRole.Friction))
        assertEquals("参数", EngineerEditor.parameterLabel(null, PinRole.Servo))

        assertTrue(EngineerEditor.signedParameter(ControlMode.Direct))
        assertTrue(EngineerEditor.signedParameter(ControlMode.FrictionStep))
        assertFalse(EngineerEditor.signedParameter(ControlMode.Speed))
        assertFalse(EngineerEditor.signedParameter(ControlMode.FrictionAxis))
        assertFalse(EngineerEditor.signedParameter(null))
        assertTrue(EngineerEditor.isDecimalParameter(ControlMode.Single))
        assertTrue(EngineerEditor.isDecimalParameter(ControlMode.Continuous))
        assertFalse(EngineerEditor.isDecimalParameter(ControlMode.Direct))
    }

    @Test
    fun `switching to unsigned mode takes absolute value of parameter`() {
        val action = ActionMapping(mode = ControlMode.Direct, parameter = NumberValue.of(-30))
        val toggle = EngineerEditor.withControlMode(action, ControlMode.FrictionToggle)
        assertEquals(NumberValue.Integer(30), toggle.parameter)
        assertEquals(ControlMode.FrictionToggle, toggle.mode)

        val signed = EngineerEditor.withControlMode(action, ControlMode.FrictionStep)
        assertEquals(NumberValue.Integer(-30), signed.parameter)
        val cleared = EngineerEditor.withControlMode(action, null)
        assertNull(cleared.mode)
    }

    // ------------------------------------------------------------- 参数输入

    @Test
    fun `integer parameter text accepts whole numbers only and keeps invalid input`() {
        assertEquals(NumberValue.Integer(30), EngineerEditor.parseParameterText("30", signed = false, decimal = false))
        assertEquals(NumberValue.Integer(-30), EngineerEditor.parseParameterText("-30", signed = true, decimal = false))
        assertNull(EngineerEditor.parseParameterText("-30", signed = false, decimal = false))
        assertFalse(EngineerEditor.isParameterTextValid("-30", signed = false, decimal = false))
        assertFalse(EngineerEditor.isParameterTextValid("30-", signed = true, decimal = false))
        assertNull(EngineerEditor.parseParameterText("30-", signed = true, decimal = false))
        assertNull(EngineerEditor.parseParameterText("", signed = true, decimal = false))
        assertNull(EngineerEditor.parseParameterText("-", signed = true, decimal = false))
    }

    @Test
    fun `decimal parameter text keeps at most two decimals`() {
        assertEquals(
            NumberValue.Decimal(1.5),
            EngineerEditor.parseParameterText("1.5", signed = true, decimal = true),
        )
        assertEquals(
            NumberValue.Decimal(-1.5),
            EngineerEditor.parseParameterText("-1.5", signed = true, decimal = true),
        )
        assertEquals(
            NumberValue.Decimal(1.0),
            EngineerEditor.parseParameterText("1.", signed = true, decimal = true),
        )
        assertFalse(EngineerEditor.isParameterTextValid("1.234", signed = true, decimal = true))
        assertNull(EngineerEditor.parseParameterText("1.234", signed = true, decimal = true))
        assertFalse(EngineerEditor.isParameterTextValid("-1.5", signed = false, decimal = true))
        assertEquals(
            NumberValue.Decimal(0.5),
            EngineerEditor.parseParameterText(".5", signed = true, decimal = true),
        )
    }

    @Test
    fun `parameter formatting drops trailing dot for whole decimals`() {
        assertEquals("", EngineerEditor.formatParameter(null))
        assertEquals("5", EngineerEditor.formatParameter(NumberValue.Integer(5)))
        assertEquals("1.5", EngineerEditor.formatParameter(NumberValue.Decimal(1.5)))
        assertEquals("2", EngineerEditor.formatParameter(NumberValue.Decimal(2.0)))
    }

    // ------------------------------------------------------------- 输入/输出语义

    @Test
    fun `selecting unspecified input clears key mode and parameter`() {
        val action = ActionMapping(
            key = "A",
            mode = ControlMode.Direct,
            parameter = NumberValue.of(30),
            pin = "P60",
        )
        val expression = EngineerEditor.withInputChoice(action, EngineerInputChoice.Unspecified)
        assertEquals(ActionInputKind.Unspecified, expression.inputKind)
        assertNull(expression.key)
        assertNull(expression.mode)
        assertNull(expression.parameter)
        assertEquals("P60", expression.pin)

        val remote = EngineerEditor.withInputChoice(expression, EngineerInputChoice.RemoteKey("A"))
        assertEquals(ActionInputKind.Remote, remote.inputKind)
        assertEquals("A", remote.key)
        assertNull(remote.expression)
    }

    @Test
    fun `selecting pin output clears variable name and variable output clears pins`() {
        val action = ActionMapping(
            outputKind = ActionOutputKind.Integer,
            variableName = "count",
            pin = "P60",
            mode = ControlMode.Direct,
            parameter = NumberValue.of(1),
        )
        val toPin = EngineerEditor.withOutputChoice(action, EngineerOutputChoice.Pin("P74"))
        assertEquals(ActionOutputKind.Pin, toPin.outputKind)
        assertEquals("P74", toPin.pin)
        assertNull(toPin.variableName)

        val toInteger = EngineerEditor.withOutputChoice(toPin, EngineerOutputChoice.IntegerVariable)
        assertEquals(ActionOutputKind.Integer, toInteger.outputKind)
        assertNull(toInteger.pin)
        assertNull(toInteger.mode)
        assertNull(toInteger.parameter)

        val toRational = EngineerEditor.withOutputChoice(toPin, EngineerOutputChoice.RationalVariable)
        assertEquals(ActionOutputKind.Rational, toRational.outputKind)
        assertNull(toRational.pin)
    }

    @Test
    fun `expression and variable text keeps spaces but treats blank as absent`() {
        val action = ActionMapping()
        assertEquals(" LX + 1 ", EngineerEditor.withExpression(action, " LX + 1 ").expression)
        assertNull(EngineerEditor.withExpression(action, "").expression)
        assertNull(EngineerEditor.withExpression(action, null).expression)
        assertEquals(" count ", EngineerEditor.withVariableName(action, " count ").variableName)
        assertNull(EngineerEditor.withVariableName(action, "   ").variableName)
        assertNull(EngineerEditor.withVariableName(action, "").variableName)
    }

    @Test
    fun `input choices respect preserved chassis sticks`() {
        val free = EngineerEditor.availableInputs(preserveChassis = false)
        assertTrue("LX" in free && "LY" in free)
        val preserved = EngineerEditor.availableInputs(preserveChassis = true)
        assertFalse("LX" in preserved)
        assertFalse("LY" in preserved)
        assertEquals(free.size - 2, preserved.size)
        assertEquals(
            listOf("ZZ", "E", "↑"),
            EngineerEditor.visibleInputs("ZZ", preserveChassis = true).take(3),
        )
    }

    // ------------------------------------------------------------- 动作行编辑

    @Test
    fun `adding duplicating moving and removing actions keeps stable ids`() {
        val config = configWithMode(
            EngineerModeConfig(
                actions = listOf(
                    ActionMapping(id = "a", key = "A", pin = "P60"),
                    ActionMapping(id = "b", key = "B", pin = "P62"),
                ),
            ),
        )
        val added = EngineerEditor.addAction(config, 0)
        assertEquals(3, added.modes[0].actions.size)
        assertEquals(ActionInputKind.Remote, added.modes[0].actions.last().inputKind)
        assertEquals(ActionOutputKind.Pin, added.modes[0].actions.last().outputKind)

        val duplicated = EngineerEditor.duplicateAction(config, 0, 0)
        assertEquals(3, duplicated.modes[0].actions.size)
        assertEquals("a", duplicated.modes[0].actions[0].id)
        assertNotEquals("a", duplicated.modes[0].actions[1].id)
        assertEquals(duplicated.modes[0].actions[0].copy(id = duplicated.modes[0].actions[1].id), duplicated.modes[0].actions[1])

        val moved = EngineerEditor.moveAction(config, 0, 0, 1)
        assertEquals(listOf("b", "a"), moved.modes[0].actions.map { it.id })
        assertEquals(config, EngineerEditor.moveAction(config, 0, 0, 5))
        assertEquals(config, EngineerEditor.moveAction(config, 0, 0, 0))

        val removed = EngineerEditor.removeAction(config, 0, 0)
        assertEquals(listOf("b"), removed.modes[0].actions.map { it.id })
        assertEquals(config, EngineerEditor.removeAction(config, 0, 9))
    }

    @Test
    fun `action counts and expression rows only cover editable modes`() {
        val config = EngineerConfig(
            modeCount = 1,
            modes = listOf(
                EngineerModeConfig(
                    actions = listOf(
                        ActionMapping(inputKind = ActionInputKind.Unspecified, pin = "P60", expression = "LX + 1"),
                        ActionMapping(
                            inputKind = ActionInputKind.Unspecified,
                            outputKind = ActionOutputKind.Integer,
                            variableName = "count",
                            expression = "count + 1",
                        ),
                        ActionMapping(key = "A", pin = "P62", mode = ControlMode.Direct),
                    ),
                    actionTables = listOf(ActionTable(steps = 2)),
                ),
                EngineerModeConfig(actions = listOf(ActionMapping(key = "B"))),
            ),
        )
        assertEquals(3, EngineerEditor.actionCount(config))
        assertEquals(1, EngineerEditor.tableCount(config))
        assertEquals(2, EngineerEditor.expressionRowCount(config))
        val rows = EngineerEditor.expressionRows(config)
        assertEquals(2, rows.size)
        assertEquals("modes.0.actions.0.expression", rows[0].fieldPath)
        assertEquals("modes.0.actions.1.variable", rows[1].fieldPath)
        assertEquals(EngineerOutputChoice.Pin("P60"), EngineerEditor.outputChoice(config.modes[0].actions[0]))
        assertEquals(
            EngineerOutputChoice.IntegerVariable,
            EngineerEditor.outputChoice(config.modes[0].actions[1]),
        )
        assertNull(EngineerEditor.outputChoice(ActionMapping()))
    }

    // ------------------------------------------------------------- 动作表

    @Test
    fun `table steps resize values within two to eight and store raw value`() {
        val table = ActionTable(
            steps = 3,
            rows = listOf(ActionTableRow(pin = "P60", values = listOf(10, 20, 30))),
        )
        val five = EngineerEditor.withTableSteps(table, 5)
        assertEquals(5, five.steps)
        assertEquals(listOf(10, 20, 30, null, null), five.rows.single().values)

        val one = EngineerEditor.withTableSteps(table, 1)
        assertEquals(1, one.steps, "原始档位数原样保存，越界由校验器点名")
        assertEquals(listOf(10, 20), one.rows.single().values, "行内数值按 clamp(2, 8) 截断")

        val cleared = EngineerEditor.withTableSteps(table, null)
        assertNull(cleared.steps)
        assertEquals(table.rows, cleared.rows)
    }

    @Test
    fun `table cells extend rows and pin edits preserve values`() {
        val table = ActionTable(steps = 2, rows = listOf(ActionTableRow(pin = "P60", values = listOf(1, 2))))
        val edited = EngineerEditor.withTableCell(table, 0, 1, 15)
        assertEquals(listOf(1, 15), edited.rows.single().values)
        val extended = EngineerEditor.withTableCell(table, 0, 3, 7)
        assertEquals(listOf(1, 2, null, 7), extended.rows.single().values)
        assertSame(table, EngineerEditor.withTableCell(table, 1, 0, 1))
        assertSame(table, EngineerEditor.withTableCell(table, 0, -1, 1))

        val pinned = EngineerEditor.withTableRowPin(table, 0, "P74")
        assertEquals("P74", pinned.rows.single().pin)
        assertEquals(listOf(1, 2), pinned.rows.single().values)
        assertSame(table, EngineerEditor.withTableRowPin(table, 3, "P74"))
    }

    @Test
    fun `table rows add remove and prefill empty values`() {
        val table = ActionTable(steps = 3, rows = listOf(ActionTableRow(pin = "P60", values = listOf(1, 2, 3))))
        val added = EngineerEditor.addTableRow(table)
        assertEquals(2, added.rows.size)
        assertEquals(listOf(null, null, null), added.rows[1].values)
        val removed = EngineerEditor.removeTableRow(added, 0)
        assertEquals(1, removed.rows.size)
        assertEquals("P60", table.rows.single().pin)
        assertSame(table, EngineerEditor.removeTableRow(table, 5))

        val defaultSteps = EngineerEditor.addTableRow(ActionTable())
        assertEquals(2, defaultSteps.rows.single().values.size)
    }

    @Test
    fun `wrap rule forces cycle without previous key and restores when key set`() {
        val table = ActionTable(key = "A", steps = 2, wrap = true)
        val previous = EngineerEditor.withTablePreviousKey(table, "D")
        assertEquals("D", previous.previousKey)
        val noWrap = EngineerEditor.withTableWrap(previous, false)
        assertFalse(noWrap.wrap)
        assertFalse(EngineerEditor.effectiveWrap(noWrap))

        val cleared = EngineerEditor.withTablePreviousKey(noWrap, null)
        assertNull(cleared.previousKey)
        assertTrue(cleared.wrap, "只有下一档键时必须开启越界重复")
        assertTrue(EngineerEditor.effectiveWrap(cleared))
        // 没有上一档键时关闭开关也不生效。
        assertTrue(EngineerEditor.withTableWrap(cleared, false).wrap)
    }

    @Test
    fun `table add duplicate move and remove keep table identity stable`() {
        val config = configWithMode(
            EngineerModeConfig(
                actionTables = listOf(ActionTable(id = "t1", key = "A", steps = 2)),
            ),
        )
        val added = EngineerEditor.addActionTable(config, 0)
        assertEquals(2, added.modes[0].actionTables.size)
        assertEquals("t1", added.modes[0].actionTables[0].id)
        assertNotEquals("t1", added.modes[0].actionTables[1].id)

        val duplicated = EngineerEditor.duplicateActionTable(config, 0, 0)
        assertEquals("t1", duplicated.modes[0].actionTables[0].id)
        assertNotEquals("t1", duplicated.modes[0].actionTables[1].id)
        assertEquals(
            duplicated.modes[0].actionTables[0].copy(id = duplicated.modes[0].actionTables[1].id),
            duplicated.modes[0].actionTables[1],
        )

        val swapped = EngineerEditor.swapActionTable(added, 0, 0, 1)
        assertNotEquals("t1", swapped.modes[0].actionTables[0].id)
        assertEquals(added, EngineerEditor.swapActionTable(added, 0, 0, 9))
        val removed = EngineerEditor.removeActionTable(swapped, 0, 0)
        assertEquals(1, removed.modes[0].actionTables.size)
        assertEquals(config, EngineerEditor.removeActionTable(config, 0, 9))
    }

    @Test
    fun `table pin choices exclude friction and unused pins`() {
        val pwm = PwmGroupConfig(
            pinRoles = mapOf(
                "P60" to PinRole.Servo,
                "P62" to PinRole.Motor,
                "P64" to PinRole.Friction,
                "P66" to PinRole.Unused,
                "P74" to PinRole.Motor,
                "P75" to PinRole.Unused,
            ),
        )
        val config = EngineerConfig(
            pwm = pwm,
            modeCount = 1,
            modes = listOf(EngineerModeConfig()),
        )
        val choices = EngineerEditor.tablePinChoices(config)
        assertTrue("P60" in choices && "P62" in choices && "P74" in choices)
        assertFalse("P64" in choices)
        assertFalse("P66" in choices)
        assertFalse("P75" in choices)
        // 主控板缺省舵机可选，显式「未使用」后不出现。
        assertTrue("MP03" in choices && "MP74" in choices)
        assertEquals("角度", EngineerEditor.tableCellLabel(config, "P60"))
        assertEquals("转速", EngineerEditor.tableCellLabel(config, "P62"))
        assertEquals("数值", EngineerEditor.tableCellLabel(config, null))
        assertTrue(EngineerEditor.isTablePinAllowed(config, "MP03"))
        assertFalse(EngineerEditor.isTablePinAllowed(config, "P64"))
    }

    @Test
    fun `action pin choices include configured roles and main board servos`() {
        val pwm = PwmGroupConfig(
            pinRoles = mapOf(
                "P60" to PinRole.Servo,
                "P62" to PinRole.Unused,
                "P64" to PinRole.Friction,
            ),
        )
        val config = EngineerConfig(pwm = pwm, modeCount = 1, modes = listOf(EngineerModeConfig()))
        val choices = EngineerEditor.actionPinChoices(config)
        assertEquals(listOf("P60", "P64", "MP03", "MP74"), choices)
        assertEquals(
            listOf("ZZ", "P60", "P64", "MP03", "MP74"),
            EngineerEditor.visibleActionPins(config, "ZZ"),
        )
        assertEquals("未启用摩擦轮输出", EngineerEditor.frictionSummary(config.copy(
            pwm = pwm.copy(pinRoles = emptyMap()),
        )))
    }

    @Test
    fun `pin usage reports chassis actions tables and notes`() {
        val config = EngineerConfig(
            chassis = asia.pieblock.core.model.ChassisConfig(
                enabled = true,
                leftFront = asia.pieblock.core.model.WheelConfig(pin = "P74 P24", direction = null),
            ),
            pwm = PwmGroupConfig(
                pinRoles = mapOf(
                    "P60" to PinRole.Servo,
                    "P62" to PinRole.Motor,
                    "P74" to PinRole.Motor,
                ),
                pinNotes = mapOf("P60" to "抬升舵机"),
            ),
            modeCount = 1,
            modes = listOf(
                EngineerModeConfig(
                    actions = listOf(ActionMapping(key = "A", pin = "P60")),
                    actionTables = listOf(
                        ActionTable(
                            key = "B",
                            steps = 2,
                            rows = listOf(ActionTableRow(pin = "P62", values = listOf(1, 2))),
                        ),
                    ),
                ),
            ),
        )
        val usage = EngineerEditor.pinUsage(config)
        val p74 = usage.single { it.pin == "P74" }
        assertEquals("平滑电机", p74.roleLabel)
        assertEquals("左前轮", p74.chassisOwner)
        assertEquals("底盘：左前轮", p74.usageSummary())
        val p60 = usage.single { it.pin == "P60" }
        assertTrue(p60.used)
        assertEquals("抬升舵机", p60.note)
        assertEquals(listOf("模式 1 · 动作 1"), p60.actionOwners)
        assertTrue(p60.usageSummary().contains("动作：模式 1 · 动作 1"))
        val p62 = usage.single { it.pin == "P62" }
        assertEquals(listOf("模式 1 · 动作表 1 行 1"), p62.tableOwners)
        val p64 = usage.single { it.pin == "P64" }
        assertFalse(p64.used)
        assertEquals("未选择", p64.roleLabel)
        assertTrue(p74.usageSummary().contains("底盘：左前轮"))
    }

    @Test
    fun `table summary includes key steps previous key and rows`() {
        val table = ActionTable(
            key = "A",
            previousKey = "D",
            steps = 3,
            rows = listOf(ActionTableRow(pin = "P60")),
        )
        assertEquals("键 A · 3 档 · 上一档 D · 1 行引脚", EngineerEditor.tableSummary(table))
        assertEquals("档数未填 · 0 行引脚", EngineerEditor.tableSummary(ActionTable()))
    }
}
