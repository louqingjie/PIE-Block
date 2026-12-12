package asia.pieblock.core.codegen

import asia.pieblock.core.codegen.CodeGenerator.actionTableCode
import asia.pieblock.core.codegen.CodeGenerator.chassis
import asia.pieblock.core.codegen.CodeGenerator.dir
import asia.pieblock.core.codegen.CodeGenerator.expressionInputCode
import asia.pieblock.core.codegen.CodeGenerator.header
import asia.pieblock.core.codegen.CodeGenerator.isFrictionMode
import asia.pieblock.core.codegen.CodeGenerator.key
import asia.pieblock.core.codegen.CodeGenerator.pwmInit
import asia.pieblock.core.codegen.CodeGenerator.readOfKey
import asia.pieblock.core.codegen.CodeGenerator.servoBounds
import asia.pieblock.core.codegen.CodeGenerator.servoDuty
import asia.pieblock.core.codegen.CodeGenerator.slot
import asia.pieblock.core.codegen.CodeGenerator.statusAngle
import asia.pieblock.core.codegen.CodeGenerator.variableCName
import asia.pieblock.core.codegen.CodeGenerator.variableKey
import asia.pieblock.core.expression.ExpressionEmitter
import asia.pieblock.core.expression.ExpressionParser
import asia.pieblock.core.expression.ExpressionRuntime
import asia.pieblock.core.expression.ExpressionType
import asia.pieblock.core.model.ActionInputKind
import asia.pieblock.core.model.ActionMapping
import asia.pieblock.core.model.ActionOutputKind
import asia.pieblock.core.model.ControlMode
import asia.pieblock.core.model.DIGITAL_REMOTE_KEYS
import asia.pieblock.core.model.EXPANSION_PINS
import asia.pieblock.core.model.EngineerConfig
import asia.pieblock.core.model.EngineerPinCapabilities
import asia.pieblock.core.model.MAIN_SERVO_PINS
import asia.pieblock.core.model.PinRole
import asia.pieblock.core.model.SwitchStrategy
import asia.pieblock.core.model.SwitchStrategy.Cycle

/**
 * 工程项目代码生成（对齐 Dart `CodeGenerator._engineer`）。
 *
 * 独立的 `object` 只是为了让 Kotlin 文件不过长；对外仍由 [CodeGenerator.generate]
 * 统一入口分发。
 */
internal object EngineerCodegen {
    /** 一个模式内的一条动作定位（模式序号 + 动作序号 + 动作本身）。 */
    private class ModeAction(val modeIndex: Int, val actionIndex: Int, val action: ActionMapping)

    fun generate(c: EngineerConfig): String {
        val modeFunctions = ArrayList<String>()
        val cases = ArrayList<String>()
        val servoButtonRemainderIndexes = HashMap<String, Int>()
        val servoButtonRemainderActions = ArrayList<ModeAction>()
        val servoButtonEdgeIndexes = HashMap<String, Int>()
        val servoButtonEdgeActions = ArrayList<ModeAction>()
        for (modeIndex in 0 until c.modeCount!!) {
            val actions = c.modes[modeIndex].actions
            for (actionIndex in actions.indices) {
                val action = actions[actionIndex]
                val isServoButton = action.key in DIGITAL_REMOTE_KEYS &&
                    action.pin != null &&
                    c.pwm.isServoPin(action.pin!!)
                if (!isServoButton) continue
                if (action.mode == ControlMode.Single || action.mode == ControlMode.Continuous) {
                    servoButtonRemainderIndexes["$modeIndex:$actionIndex"] =
                        servoButtonRemainderActions.size
                    servoButtonRemainderActions.add(ModeAction(modeIndex, actionIndex, action))
                }
                if (action.mode == ControlMode.Direct || action.mode == ControlMode.Single) {
                    servoButtonEdgeIndexes["$modeIndex:$actionIndex"] =
                        servoButtonEdgeActions.size
                    servoButtonEdgeActions.add(ModeAction(modeIndex, actionIndex, action))
                }
            }
        }
        val frictionKeyActions = ArrayList<ModeAction>()
        val frictionKeyIndexes = HashMap<String, Int>()
        val frictionRateActions = ArrayList<ModeAction>()
        val frictionRateIndexes = HashMap<String, Int>()
        val hasFrictionControl = c.modes.take(c.modeCount!!)
            .any { mode -> mode.actions.any { a -> isFrictionMode(a.mode) } }
        // 所有角色为摩擦轮的输出脚共享同一油门；按扩展脚、主控脚的自然顺序
        // 生成，旧工程只有 P64/P66 时与旧输出保持一致。
        val frictionRolePins = EngineerPinCapabilities.ALL_OUTPUT_PINS.filter { pin ->
            c.pwm.roleOf(pin) == PinRole.Friction
        }
        if (hasFrictionControl) {
            for (modeIndex in 0 until c.modeCount!!) {
                val actions = c.modes[modeIndex].actions
                for (actionIndex in actions.indices) {
                    val action = actions[actionIndex]
                    if (action.mode == ControlMode.FrictionToggle ||
                        action.mode == ControlMode.FrictionStep
                    ) {
                        frictionKeyIndexes["$modeIndex:$actionIndex"] = frictionKeyActions.size
                        frictionKeyActions.add(ModeAction(modeIndex, actionIndex, action))
                    } else if (action.mode == ControlMode.FrictionContinuous ||
                        action.mode == ControlMode.FrictionAxis
                    ) {
                        frictionRateIndexes["$modeIndex:$actionIndex"] = frictionRateActions.size
                        frictionRateActions.add(ModeAction(modeIndex, actionIndex, action))
                    }
                }
            }
        }
        val usedPins = LinkedHashSet<String>()
        for (mode in c.modes.take(c.modeCount!!)) {
            for (action in mode.actions) {
                if (action.pin != null) usedPins.add(action.pin!!)
            }
            // 动作表的引脚也要初始化 PWM、纳入主控板舵机的周期输出。
            for (table in mode.actionTables) {
                for (row in table.rows) {
                    if (row.pin != null) usedPins.add(row.pin!!)
                }
            }
        }
        val expressionHelpers = LinkedHashSet<String>()
        val expressionEmitter = ExpressionEmitter(
            { name: String -> expressionInputCode(name) },
            { name: String -> variableCName(name) },
        )
        val variableDefinitions = LinkedHashMap<String, ExpressionType>()
        val variableModes = HashMap<String, MutableSet<Int>>()
        for (mi in 0 until c.modeCount!!) {
            val seenNames = HashSet<String>()
            for (action in c.modes[mi].actions) {
                if (action.outputKind == ActionOutputKind.Pin) continue
                val name = variableKey(action)
                if (name.isEmpty() || !seenNames.add(name)) continue
                val type = if (action.outputKind == ActionOutputKind.Integer) {
                    ExpressionType.Integer
                } else {
                    ExpressionType.Rational
                }
                variableDefinitions[name] = type
                variableModes.getOrPut(name) { HashSet() }.add(mi)
            }
        }
        val globalVariables = LinkedHashMap<String, ExpressionType>()
        for (entry in variableDefinitions.entries) {
            if ((variableModes[entry.key]?.size ?: 0) >= 2) {
                globalVariables[entry.key] = entry.value
            }
        }
        for (i in 0 until c.modeCount!!) {
            val mode = c.modes[i]
            val body = ArrayList<String>()
            // 同一引脚的多条「直接」行：每行原本生成 `duty = 按下 ? 值 : 0`，
            // 后一行在按键未按下时会写 0，把前一行刚写入的值清掉——表现为
            // 「B 反转按下没反应，C 正转正常」。这里按引脚合并成一条
            // if/else-if 链（行序在后的优先，全部松开归零），单行配置的输出
            // 保持逐字节不变。
            val directMotorRows = LinkedHashMap<Int, MutableList<Int>>()
            for (index in mode.actions.indices) {
                val action = mode.actions[index]
                if (action.outputKind != ActionOutputKind.Pin) continue
                if (action.inputKind != ActionInputKind.Remote) continue
                if (action.mode != ControlMode.Direct) continue
                val s = EXPANSION_PINS.indexOf(action.pin!!)
                if (s < 0) continue
                if (c.pwm.roleOf(action.pin!!) == PinRole.Servo) continue
                directMotorRows.getOrPut(s) { ArrayList() }.add(index)
            }
            val modeVariableTypes = LinkedHashMap<String, ExpressionType>(globalVariables)
            val localVariables = LinkedHashMap<String, ExpressionType>()
            for (action in mode.actions) {
                if (action.outputKind == ActionOutputKind.Pin) continue
                val name = variableKey(action)
                if (name.isEmpty() || globalVariables.containsKey(name)) continue
                localVariables[name] = if (action.outputKind == ActionOutputKind.Integer) {
                    ExpressionType.Integer
                } else {
                    ExpressionType.Rational
                }
            }
            if (mode.preserveChassis && c.chassis.enabled) {
                body.add("    CalculateChassis();")
            }
            for (actionIndex in mode.actions.indices) {
                val a = mode.actions[actionIndex]
                if (a.inputKind == ActionInputKind.Unspecified) {
                    val parsed = ExpressionParser.parse(
                        a.expression ?: "",
                        modeVariableTypes,
                    )
                    val root = parsed.root
                    if (root != null && parsed.diagnostics.isEmpty()) {
                        val marker = " /*@expr:modes.$i.actions.$actionIndex.expression*/"
                        val variableType = if (a.outputKind == ActionOutputKind.Integer) {
                            ExpressionType.Integer
                        } else {
                            ExpressionType.Rational
                        }
                        val emitted = if (a.outputKind == ActionOutputKind.Pin) {
                            expressionEmitter.emit(root)
                        } else {
                            expressionEmitter.emitCast(root, variableType)
                        }
                        expressionHelpers.addAll(expressionEmitter.helpers)
                        if (a.outputKind != ActionOutputKind.Pin) {
                            body.add(
                                "    ${variableCName(variableKey(a))} = ($emitted);$marker",
                            )
                            modeVariableTypes[variableKey(a)] = variableType
                        } else if (a.pin != null) {
                            val s = EXPANSION_PINS.indexOf(a.pin!!)
                            if (s >= 0) {
                                val role = c.pwm.pinRoles[a.pin!!]
                                if (role == PinRole.Servo) {
                                    expressionHelpers.addAll(setOf("clamp_f", "servo_duty"))
                                    body.add(
                                        "    dutyOfMotor[$s] = pb_servo_duty(pb_clamp_f((float)($emitted), -90.0f, 90.0f));$marker",
                                    )
                                } else if (root.type == ExpressionType.Rational) {
                                    expressionHelpers.add("clamp_f")
                                    body.add(
                                        "    dutyOfMotor[$s] = (int)pb_clamp_f((float)($emitted), -10000.0f, 10000.0f);$marker",
                                    )
                                } else {
                                    expressionHelpers.add("clamp_i")
                                    body.add(
                                        "    dutyOfMotor[$s] = (int)pb_clamp_i((int32_t)($emitted), -10000, 10000);$marker",
                                    )
                                }
                            } else {
                                val mainIndex = if (a.pin == "MP74") 1 else 0
                                expressionHelpers.addAll(setOf("clamp_f", "servo_duty"))
                                body.add(
                                    "    mainServoDuty[$mainIndex] = pb_servo_duty(pb_clamp_f((float)($emitted), -90.0f, 90.0f));$marker",
                                )
                            }
                        }
                    }
                    continue
                }
                if (a.outputKind != ActionOutputKind.Pin) {
                    val variableType = if (a.outputKind == ActionOutputKind.Integer) {
                        ExpressionType.Integer
                    } else {
                        ExpressionType.Rational
                    }
                    body.add(
                        "    ${variableCName(variableKey(a))} = (${variableType.cType})(${readOfKey(a.key!!)});",
                    )
                    modeVariableTypes[variableKey(a)] = variableType
                    continue
                }
                val isAxis = a.key!!.endsWith("X") || a.key!!.endsWith("Y")
                val read = readOfKey(a.key!!)
                if (isFrictionMode(a.mode)) {
                    val parameter = a.parameter!!.asInt
                    when (a.mode) {
                        ControlMode.FrictionToggle -> {
                            val index = frictionKeyIndexes["$i:$actionIndex"]!!
                            body.add(
                                "    if ($read && !frictionKeyLast[$index]) frictionLevel = frictionLevel > 0 ? 0 : $parameter;",
                            )
                            body.add("    frictionKeyLast[$index] = $read;")
                        }

                        ControlMode.FrictionStep -> {
                            val index = frictionKeyIndexes["$i:$actionIndex"]!!
                            val delta = if (parameter >= 0) "+ $parameter" else "- ${-parameter}"
                            body.add("    if ($read && !frictionKeyLast[$index]) {")
                            body.add(
                                "        if (frictionLevel $delta > FRICTION_LEVEL_MAX) frictionLevel = FRICTION_LEVEL_MAX;",
                            )
                            body.add(
                                "        else if (frictionLevel $delta < 0) frictionLevel = 0;",
                            )
                            body.add("        else frictionLevel = frictionLevel $delta;")
                            body.add("    }")
                            body.add("    frictionKeyLast[$index] = $read;")
                        }

                        ControlMode.FrictionContinuous -> {
                            val index = frictionRateIndexes["$i:$actionIndex"]!!
                            body.add("    if ($read) {")
                            body.add("        frictionRateAcc[$index] += $parameter;")
                            if (parameter >= 0) {
                                body.add(
                                    "        while (frictionRateAcc[$index] >= FRICTION_RATE_LOOPS) {",
                                )
                                body.add(
                                    "            frictionRateAcc[$index] -= FRICTION_RATE_LOOPS;",
                                )
                                body.add(
                                    "            if (frictionLevel < FRICTION_LEVEL_MAX) frictionLevel++;",
                                )
                                body.add("        }")
                            } else {
                                body.add(
                                    "        while (frictionRateAcc[$index] <= -FRICTION_RATE_LOOPS) {",
                                )
                                body.add(
                                    "            frictionRateAcc[$index] += FRICTION_RATE_LOOPS;",
                                )
                                body.add(
                                    "            if (frictionLevel > 0) frictionLevel--;",
                                )
                                body.add("        }")
                            }
                            body.add("    } else {")
                            body.add("        frictionRateAcc[$index] = 0;")
                            body.add("    }")
                        }

                        ControlMode.FrictionAxis -> {
                            val index = frictionRateIndexes["$i:$actionIndex"]!!
                            body.add(
                                "    frictionRateAcc[$index] += (int32_t)$read * $parameter;",
                            )
                            body.add(
                                "    while (frictionRateAcc[$index] >= 2047L * FRICTION_RATE_LOOPS) {",
                            )
                            body.add(
                                "        frictionRateAcc[$index] -= 2047L * FRICTION_RATE_LOOPS;",
                            )
                            body.add(
                                "        if (frictionLevel < FRICTION_LEVEL_MAX) frictionLevel++;",
                            )
                            body.add("    }")
                            body.add(
                                "    while (frictionRateAcc[$index] <= -2047L * FRICTION_RATE_LOOPS) {",
                            )
                            body.add(
                                "        frictionRateAcc[$index] += 2047L * FRICTION_RATE_LOOPS;",
                            )
                            body.add("        if (frictionLevel > 0) frictionLevel--;")
                            body.add("    }")
                            body.add(
                                "    if (frictionLevel == 0 && frictionRateAcc[$index] < 0) frictionRateAcc[$index] = 0;",
                            )
                            body.add(
                                "    else if (frictionLevel == FRICTION_LEVEL_MAX && frictionRateAcc[$index] > 0) frictionRateAcc[$index] = 0;",
                            )
                        }

                        else -> {}
                    }
                    continue
                }
                val s = EXPANSION_PINS.indexOf(a.pin!!)
                val role = c.pwm.roleOf(a.pin!!)
                if (s >= 0) {
                    if (role == PinRole.Servo) {
                        val home = servoDuty(c.pwm.servoMids[a.pin!!])
                        if (!isAxis) {
                            if (a.mode == ControlMode.Direct) {
                                val edgeIndex = servoButtonEdgeIndexes["$i:$actionIndex"]!!
                                val signedAngle = a.parameter!!.asInt
                                val bounds = servoBounds(c.pwm, a.pin!!)
                                val target = servoDuty(
                                    (c.pwm.servoMids[a.pin!!] ?: 0) + signedAngle,
                                ).coerceIn(bounds.low, bounds.high)
                                body.add(
                                    "    if ($read && !servoButtonKeyLast[$edgeIndex]) dutyOfMotor[$s] = $target;",
                                )
                                body.add("    servoButtonKeyLast[$edgeIndex] = $read;")
                                continue
                            }
                            val remainderIndex = servoButtonRemainderIndexes["$i:$actionIndex"]!!
                            val sensitivityHundredths =
                                dartRound(a.parameter!!.asDouble * 100)
                            val signedNumerator = sensitivityHundredths * 1000
                            val edgeIndex = if (a.mode == ControlMode.Single) {
                                servoButtonEdgeIndexes["$i:$actionIndex"]!!
                            } else {
                                null
                            }
                            val condition = if (a.mode == ControlMode.Single) {
                                "$read && !servoButtonKeyLast[$edgeIndex]"
                            } else {
                                read
                            }
                            body.add(
                                "    if ($condition) {\n" +
                                    "        servoButtonRemainder[$remainderIndex] += ${signedNumerator}L;\n" +
                                    "        dutyOfMotor[$s] += (int)(servoButtonRemainder[$remainderIndex] / 18000L);\n" +
                                    "        servoButtonRemainder[$remainderIndex] %= 18000L;\n" +
                                    "    }",
                            )
                            if (a.mode == ControlMode.Single) {
                                body.add("    servoButtonKeyLast[$edgeIndex] = $read;")
                            }
                            val bounds = servoBounds(c.pwm, a.pin!!)
                            body.add(
                                "    if (dutyOfMotor[$s] < ${bounds.low}) { dutyOfMotor[$s] = ${bounds.low}; servoButtonRemainder[$remainderIndex] = 0; } " +
                                    "else if (dutyOfMotor[$s] > ${bounds.high}) { dutyOfMotor[$s] = ${bounds.high}; servoButtonRemainder[$remainderIndex] = 0; }",
                            )
                            continue
                        }
                        val parameter = a.parameter!!.asInt
                        val delta =
                            "(int)((float)$read * $parameter * 1000.0f / 180.0f / 2047.0f)"
                        if (a.mode == ControlMode.Direct) {
                            body.add("    dutyOfMotor[$s] = $home + $delta;")
                        } else {
                            body.add("    dutyOfMotor[$s] += $delta;")
                        }
                        val bounds = servoBounds(c.pwm, a.pin!!)
                        body.add(
                            "    if (dutyOfMotor[$s] < ${bounds.low}) dutyOfMotor[$s] = ${bounds.low}; else if (dutyOfMotor[$s] > ${bounds.high}) dutyOfMotor[$s] = ${bounds.high};",
                        )
                    } else if (a.mode == ControlMode.Direct) {
                        val merged = directMotorRows[s]
                        if (merged == null || merged.size < 2) {
                            body.add("    dutyOfMotor[$s] = $read ? ${a.parameter!!.asInt} : 0;")
                        } else {
                            // 链在首行处一次性输出，后续同引脚的行跳过，避免互相清零。
                            if (merged.first() != actionIndex) continue
                            for (index in merged.size - 1 downTo 0) {
                                val row = mode.actions[merged[index]]
                                val head = if (index == merged.size - 1) "if" else "else if"
                                body.add(
                                    "    $head (${readOfKey(row.key!!)}) dutyOfMotor[$s] = ${row.parameter!!.asInt};",
                                )
                            }
                            body.add("    else dutyOfMotor[$s] = 0;")
                        }
                    } else if (a.mode == ControlMode.Speed) {
                        body.add(
                            "    dutyOfMotor[$s] = (int)(((int32_t)$read * ${a.parameter!!.asInt}L) / 2047L);",
                        )
                    } else {
                        // 增速：每周期累加摇杆增量，必须钳位在 ±10000——
                        // 持续打杆会无界增长，目标机的 16 位 int 会回绕翻转方向位。
                        body.add(
                            "    dutyOfMotor[$s] += (int)(((int32_t)$read * ${a.parameter!!.asInt}L) / 2047L);",
                        )
                        body.add(
                            "    if (dutyOfMotor[$s] > 10000) dutyOfMotor[$s] = 10000; " +
                                "else if (dutyOfMotor[$s] < -10000) dutyOfMotor[$s] = -10000;",
                        )
                    }
                } else {
                    val mainIndex = if (a.pin == "MP74") 1 else 0
                    val home = servoDuty(c.pwm.servoMids[a.pin!!])
                    if (!isAxis) {
                        if (a.mode == ControlMode.Direct) {
                            val edgeIndex = servoButtonEdgeIndexes["$i:$actionIndex"]!!
                            val signedAngle = a.parameter!!.asInt
                            val bounds = servoBounds(c.pwm, a.pin!!)
                            val target = servoDuty(
                                (c.pwm.servoMids[a.pin!!] ?: 0) + signedAngle,
                            ).coerceIn(bounds.low, bounds.high)
                            body.add(
                                "    if ($read && !servoButtonKeyLast[$edgeIndex]) mainServoDuty[$mainIndex] = $target;",
                            )
                            body.add("    servoButtonKeyLast[$edgeIndex] = $read;")
                            continue
                        }
                        val remainderIndex = servoButtonRemainderIndexes["$i:$actionIndex"]!!
                        val sensitivityHundredths = dartRound(a.parameter!!.asDouble * 100)
                        val signedNumerator = sensitivityHundredths * 1000
                        val edgeIndex = if (a.mode == ControlMode.Single) {
                            servoButtonEdgeIndexes["$i:$actionIndex"]!!
                        } else {
                            null
                        }
                        val condition = if (a.mode == ControlMode.Single) {
                            "$read && !servoButtonKeyLast[$edgeIndex]"
                        } else {
                            read
                        }
                        body.add(
                            "    if ($condition) {\n" +
                                "        servoButtonRemainder[$remainderIndex] += ${signedNumerator}L;\n" +
                                "        mainServoDuty[$mainIndex] += (int)(servoButtonRemainder[$remainderIndex] / 18000L);\n" +
                                "        servoButtonRemainder[$remainderIndex] %= 18000L;\n" +
                                "    }",
                        )
                        if (a.mode == ControlMode.Single) {
                            body.add("    servoButtonKeyLast[$edgeIndex] = $read;")
                        }
                        val bounds = servoBounds(c.pwm, a.pin!!)
                        body.add(
                            "    if (mainServoDuty[$mainIndex] < ${bounds.low}) { mainServoDuty[$mainIndex] = ${bounds.low}; servoButtonRemainder[$remainderIndex] = 0; } " +
                                "else if (mainServoDuty[$mainIndex] > ${bounds.high}) { mainServoDuty[$mainIndex] = ${bounds.high}; servoButtonRemainder[$remainderIndex] = 0; }",
                        )
                        continue
                    }
                    val parameter = a.parameter!!.asInt
                    val delta = "(int)((float)$read * $parameter * 1000.0f / 180.0f / 2047.0f)"
                    if (a.mode == ControlMode.Direct) {
                        body.add("    mainServoDuty[$mainIndex] = $home + $delta;")
                    } else {
                        body.add("    mainServoDuty[$mainIndex] += $delta;")
                    }
                    val bounds = servoBounds(c.pwm, a.pin!!)
                    body.add(
                        "    if (mainServoDuty[$mainIndex] < ${bounds.low}) mainServoDuty[$mainIndex] = ${bounds.low}; else if (mainServoDuty[$mainIndex] > ${bounds.high}) mainServoDuty[$mainIndex] = ${bounds.high};",
                    )
                }
            }
            val declarations = localVariables.entries.map { entry ->
                "    ${entry.value.cType} ${variableCName(entry.key)} = " +
                    "${if (entry.value == ExpressionType.Rational) "0.0f" else "0"};"
            }
            modeFunctions.add(
                "void RunMode${i + 1}(void)\n{\n${(declarations + body).joinToString("\n")}\n}",
            )
            cases.add("        case ${i + 1}: RunMode${i + 1}(); break;")
        }
        val expressionPrelude = run {
            val runtime = ExpressionRuntime.code(expressionHelpers)
            val globals = globalVariables.entries.map { entry ->
                "${entry.value.cType} ${variableCName(entry.key)} = " +
                    "${if (entry.value == ExpressionType.Rational) "0.0f" else "0"};"
            }
            val parts = ArrayList<String>()
            if (runtime.isNotEmpty()) parts.add(runtime.trimEnd())
            parts.addAll(globals)
            if (parts.isEmpty()) {
                ""
            } else {
                parts.joinToString("\n") + "\n"
            }
        }
        val feedbackEnabled = c.modeCount!! > 1 && !c.pwm.buzzerDisabled
        val chassisSlots = if (c.chassis.enabled) {
            setOf(
                slot(c.chassis.leftFront.pin),
                slot(c.chassis.leftRear.pin),
                slot(c.chassis.rightFront.pin),
                slot(c.chassis.rightRear.pin),
            )
        } else {
            emptySet<Int>()
        }
        val frictionSlots = if (hasFrictionControl) {
            frictionRolePins
                .filter { EXPANSION_PINS.contains(it) }
                .map { EXPANSION_PINS.indexOf(it) }
                .toSet()
        } else {
            emptySet<Int>()
        }
        val prepareCases = ArrayList<String>()
        for (i in 0 until c.modeCount!!) {
            val mapped = c.modes[i].actions
                .map { EXPANSION_PINS.indexOf(it.pin ?: "") }
                .filter { it >= 0 }
                .toSet()
            // 底盘槽只在「保留底盘」的模式里豁免归零：不保留底盘的模式里底盘
            // 引脚无人重写，残留占空比会让底盘保持旧速度继续跑（安全隐患）。
            val modeChassisSlots =
                if (c.chassis.enabled && c.modes[i].preserveChassis) chassisSlots else emptySet()
            val lines = ArrayList<String>()
            for (s in EXPANSION_PINS.indices) {
                if (!modeChassisSlots.contains(s) &&
                    !frictionSlots.contains(s) &&
                    !mapped.contains(s) &&
                    (c.pwm.roleOf(EXPANSION_PINS[s]) == PinRole.Motor ||
                        c.pwm.roleOf(EXPANSION_PINS[s]) == PinRole.Friction ||
                        c.pwm.roleOf(EXPANSION_PINS[s]) == PinRole.JitterMotor)
                ) {
                    lines.add("            dutyOfMotor[$s] = 0;")
                }
            }
            prepareCases.add(
                "        case ${i + 1}:\n${lines.joinToString("\n")}\n            break;",
            )
        }
        val prepareMode =
            """static void PrepareMode(uint8_t mode)
{
    switch (mode) {
${prepareCases.joinToString("\n")}
    }
}
"""
        val frictionStackEnabled = hasFrictionControl && frictionRolePins.isNotEmpty()
        val frictionMaxDefines = frictionRolePins.joinToString("\n") { pin ->
            "#define FRICTION_MAX_DUTY_$pin ${c.pwm.frictionMaxDuties[pin] ?: 800}"
        }
        val frictionTargetDeclarations = frictionRolePins.joinToString("\n") { pin ->
            "uint16_t frictionTargetDuty$pin = 0;"
        }
        val frictionDutyDeclarations = frictionRolePins.joinToString("\n") { pin ->
            "uint16_t frictionDuty$pin = 0;"
        }
        val frictionTargetUpdates = frictionRolePins.joinToString("\n") { pin ->
            """    frictionTargetDuty$pin = frictionLevel > 0
        ? FrictionDutyOfLevel(frictionLevel, FRICTION_MAX_DUTY_$pin) : 0;"""
        }
        val firstFrictionPin = if (frictionRolePins.isEmpty()) "" else frictionRolePins.first()
        val frictionActivationCheck = if (firstFrictionPin.isEmpty()) {
            ""
        } else {
            """    if (frictionLevel > 0 && frictionDuty$firstFrictionPin == 0
        && frictionTargetDuty$firstFrictionPin >= FRICTION_START_DUTY)
        frictionActivateLoops = FRICTION_ACTIVATE_LOOPS;"""
        }
        val frictionActivationSet = frictionRolePins.joinToString("\n") { pin ->
            "        frictionDuty$pin = FRICTION_START_DUTY;"
        }
        // 斜坡逐脚展开，避免 SDCC C251 在「数组 + 运行时变址」上取错字节。
        val frictionRamps = frictionRolePins.joinToString("\n") { pin ->
            """        if (frictionTargetDuty$pin >= FRICTION_START_DUTY && frictionDuty$pin < FRICTION_START_DUTY)
            frictionDuty$pin = FRICTION_START_DUTY;
        else if (frictionDuty$pin < frictionTargetDuty$pin)
            frictionDuty$pin += FRICTION_RAMP_STEP;
        else if (frictionDuty$pin > frictionTargetDuty$pin) {
            if (frictionTargetDuty$pin == 0 && frictionDuty$pin <= FRICTION_START_DUTY)
                frictionDuty$pin = 0;
            else
                frictionDuty$pin -= FRICTION_RAMP_STEP;
        }"""
        }
        val frictionWrites = frictionRolePins.joinToString("\n") { pin ->
            if (EXPANSION_PINS.contains(pin)) {
                "    dutyOfMotor[${EXPANSION_PINS.indexOf(pin)}] = frictionDuty$pin;"
            } else {
                "    mainServoDuty[${if (pin == "MP74") 1 else 0}] = frictionDuty$pin;"
            }
        }
        val frictionSupport = if (frictionStackEnabled) {
            """#define FRICTION_START_DUTY 500
#define FRICTION_LEVEL_MAX 100
#define FRICTION_RAMP_STEP 1
#define FRICTION_ACTIVATE_MS 1000
#define FRICTION_LOOP_MS 20
#define FRICTION_ACTIVATE_LOOPS ((FRICTION_ACTIVATE_MS + FRICTION_LOOP_MS - 1) / FRICTION_LOOP_MS)
#define FRICTION_RATE_LOOPS 50
${frictionMaxDefines}
uint8_t frictionLevel = 0;
${frictionTargetDeclarations}
${frictionDutyDeclarations}
uint8_t frictionActivateLoops = 0;
${if (frictionKeyActions.isEmpty()) "" else "uint8_t frictionKeyLast[${frictionKeyActions.size}] = {0};"}
${if (frictionRateActions.isEmpty()) "" else "int32_t frictionRateAcc[${frictionRateActions.size}] = {0};"}
static uint16_t FrictionDutyOfLevel(uint8_t level, uint16_t maxDuty)
{
    return (uint16_t)(FRICTION_START_DUTY
        + ((uint16_t)level * (uint16_t)(maxDuty - FRICTION_START_DUTY)) / FRICTION_LEVEL_MAX);
}
static void UpdateFriction(void)
{
    if (frictionLevel == 0) frictionActivateLoops = 0;
${frictionTargetUpdates}
${frictionActivationCheck}
    if (frictionActivateLoops > 0) {
        frictionActivateLoops--;
${frictionActivationSet}
    } else {
${frictionRamps}
    }
${frictionWrites}
}
"""
        } else {
            ""
        }
        val frictionSync = if (!hasFrictionControl) {
            ""
        } else {
            val switchCases = ArrayList<String>()
            for (modeIndex in 0 until c.modeCount!!) {
                val lines = ArrayList<String>()
                for (index in frictionKeyActions.indices) {
                    val entry = frictionKeyActions[index]
                    if (entry.modeIndex == modeIndex) {
                        lines.add(
                            "            frictionKeyLast[$index] = RcKeyValueRead(${key(entry.action.key!!)});",
                        )
                    }
                }
                for (index in frictionRateActions.indices) {
                    val entry = frictionRateActions[index]
                    if (entry.modeIndex == modeIndex) {
                        lines.add("            frictionRateAcc[$index] = 0;")
                    }
                }
                if (lines.isNotEmpty()) {
                    switchCases.add(
                        "        case ${modeIndex + 1}:\n${lines.joinToString("\n")}\n            break;",
                    )
                }
            }
            """uint8_t frictionStateMode = 0;
static void SyncFrictionKeys(uint8_t mode)
{
    switch (mode) {
${switchCases.joinToString("\n")}
    }
}
"""
        }
        val frictionSyncCall = if (hasFrictionControl) {
            """        if (frictionStateMode != currentMode) {
            SyncFrictionKeys(currentMode);
            frictionStateMode = currentMode;
        }
"""
        } else {
            ""
        }
        val frictionUpdateCall = if (hasFrictionControl) "        UpdateFriction();\n" else ""
        val servoButtonDeclarations =
            "${if (servoButtonRemainderActions.isEmpty()) "" else "int32_t servoButtonRemainder[${servoButtonRemainderActions.size}] = {0};"}\n" +
                "${if (servoButtonEdgeActions.isEmpty()) "" else "uint8_t servoButtonKeyLast[${servoButtonEdgeActions.size}] = {0};"}"
        val servoButtonSync = if (servoButtonEdgeActions.isEmpty()) {
            ""
        } else {
            val switchCases = ArrayList<String>()
            for (modeIndex in 0 until c.modeCount!!) {
                val lines = ArrayList<String>()
                for (index in servoButtonEdgeActions.indices) {
                    val entry = servoButtonEdgeActions[index]
                    if (entry.modeIndex == modeIndex) {
                        lines.add(
                            "            servoButtonKeyLast[$index] = RcKeyValueRead(${key(entry.action.key!!)});",
                        )
                    }
                }
                if (lines.isNotEmpty()) {
                    switchCases.add(
                        "        case ${modeIndex + 1}:\n${lines.joinToString("\n")}\n            break;",
                    )
                }
            }
            """uint8_t servoButtonStateMode = 0;
static void SyncServoButtonKeys(uint8_t mode)
{
    switch (mode) {
${switchCases.joinToString("\n")}
    }
}
"""
        }
        val feedback = if (feedbackEnabled) {
            """static void ModeSwitchFeedback(uint8_t mode)
{
    Beep(523, 500);
    Ms_Delay(200);
    if (mode >= 1) { Beep(659, 200); if (mode > 1) Ms_Delay(200); }
    if (mode >= 2) { Beep(784, 200); if (mode > 2) Ms_Delay(200); }
    if (mode >= 3) { Beep(1047, 200); if (mode > 3) Ms_Delay(200); }
    if (mode >= 4) Beep(1319, 200);
}
"""
        } else {
            ""
        }
        val servoExpressions = ArrayList<String>()
        for (pin in usedPins) {
            if (EXPANSION_PINS.contains(pin) && c.pwm.pinRoles[pin] == PinRole.Servo) {
                servoExpressions.add("dutyOfMotor[${EXPANSION_PINS.indexOf(pin)}]")
            }
        }
        if (usedPins.contains("MP03") && c.pwm.isServoPin("MP03")) servoExpressions.add("mainServoDuty[0]")
        if (usedPins.contains("MP74") && c.pwm.isServoPin("MP74")) servoExpressions.add("mainServoDuty[1]")
        val engineerFeedbackChecks = ArrayList<String>()
        for (index in servoExpressions.indices) {
            val expression = servoExpressions[index]
            engineerFeedbackChecks.add(
                "    if (servoFeedbackInitialized && $expression != lastServoFeedback[$index]) { changed = 1; feedbackDuty = $expression; }\n" +
                    "    lastServoFeedback[$index] = $expression;",
            )
        }
        val frictionFeedbackCondition = if (frictionStackEnabled) {
            frictionRolePins.joinToString(" || ") { pin -> "frictionDuty$pin != frictionTargetDuty$pin" }
        } else {
            ""
        }
        val frictionFeedbackTonePin = if (frictionRolePins.isEmpty()) "" else frictionRolePins.first()
        val hasEngineerFeedback = servoExpressions.isNotEmpty() || frictionStackEnabled
        val engineerFeedback = if (c.pwm.buzzerDisabled || !hasEngineerFeedback) {
            ""
        } else {
            """static uint8_t servoFeedbackInitialized = 0;
static uint16_t lastServoFeedback[${if (servoExpressions.isEmpty()) 1 else servoExpressions.size}] = {0};
static void UpdateServoFeedback(void)
{
    uint8_t changed = 0;
    uint16_t feedbackDuty = 0;
${engineerFeedbackChecks.joinToString("\n")}
    if (!servoFeedbackInitialized) { servoFeedbackInitialized = 1; changed = 0; }
    if (changed) PWM_SET_Frequency(BUZZER_CH, feedbackDuty, 5000);
${if (frictionStackEnabled) "    else if (frictionActivateLoops == 0 && ($frictionFeedbackCondition)) PWM_SET_Frequency(BUZZER_CH, frictionDuty$frictionFeedbackTonePin, 5000);" else ""}
    else PWM_SET_Frequency(BUZZER_CH, 500, 0);
}
"""
        }
        val actionTableCode = actionTableCode(c)
        // 切模式后动作表的档位计数清零，下一次按键从第一档开始。
        val tableReset = if (actionTableCode.isEmpty()) "" else " ResetActionTables();"
        val transitionCall =
            " PrepareMode(currentMode);${if (feedbackEnabled) " ModeSwitchFeedback(currentMode);" else ""}$tableReset"
        val switchLogic: String = when {
            c.modeCount == 1 -> "// 单模式，无需切换"
            c.switchStrategy == Cycle ->
                """if (RcKeyValueRead(${key(c.modeSwitchKey!!)}) && !lastSwitch) { currentMode++; if (currentMode > ${c.modeCount}) currentMode = 1;$transitionCall }
        lastSwitch = RcKeyValueRead(${key(c.modeSwitchKey!!)});"""

            else -> (0 until c.modeCount!!).joinToString("\n        ") { i ->
                """if (RcKeyValueRead(${key(c.modeKeys[i]!!)}) && !modeKeyLast[$i]) { currentMode = ${i + 1};$transitionCall }
        modeKeyLast[$i] = RcKeyValueRead(${key(c.modeKeys[i]!!)});"""
            }
        }
        val directionArgs = (0 until 8).map { s ->
            val role = c.pwm.pinRoles[EXPANSION_PINS[s]]
            if (role == PinRole.Servo) "1" else "dutyOfMotor[$s]>=0"
        }.joinToString(",")
        fun mainServoUpdate(pin: String, index: Int): String {
            val role = c.pwm.roleOf(pin)
            val channel = if (pin == "MP74") "PWMB_CH1_P74" else "PWMB_CH4_P03"
            if (role == PinRole.Servo) {
                return if (usedPins.contains(pin)) {
                    "        PWM_SET_Frequency($channel, 50, mainServoDuty[$index]);"
                } else {
                    ""
                }
            }
            // 摩擦轮角色由共享油门驱动，无论是否被动作引用都要周期输出。
            return if (role == PinRole.Friction) {
                "        PWM_SET_Frequency($channel, 50, mainServoDuty[$index]);"
            } else {
                ""
            }
        }

        val mainServoDutyDeclaration =
            "int mainServoDuty[2] = {${servoDuty(c.pwm.servoMids["MP03"])}, ${servoDuty(c.pwm.servoMids["MP74"])}};"
        // 十路 IO 状态回传：顺序固定为 P60/P62/P64/P66/P74/P75/P76/P77/MP03/MP74。
        // 扩展脚作舵机时回传角度，其余回传有符号 duty；主控脚只回传真正在输出的
        // 角色（舵机需被动作引用，摩擦轮由共享油门驱动），其余回传 0。
        val remoteStatusArgs = ArrayList<String>()
        for (s in EXPANSION_PINS.indices) {
            remoteStatusArgs.add(
                if (c.pwm.roleOf(EXPANSION_PINS[s]) == PinRole.Servo) {
                    statusAngle("dutyOfMotor[$s]")
                } else {
                    "(int)(dutyOfMotor[$s])"
                },
            )
        }
        for (index in MAIN_SERVO_PINS.indices) {
            val pin = MAIN_SERVO_PINS[index]
            remoteStatusArgs.add(
                when {
                    c.pwm.roleOf(pin) == PinRole.Servo && usedPins.contains(pin) ->
                        statusAngle("mainServoDuty[$index]")

                    c.pwm.roleOf(pin) == PinRole.Friction -> "(int)(mainServoDuty[$index])"
                    else -> "0"
                },
            )
        }
        // 主控板脚作摩擦轮时，UpdateFriction 要在声明之前写 mainServoDuty，
        // 因此提前声明；其余配置保持原来的声明位置与生成字节。
        val earlyMainServoDuty = frictionRolePins.any { pin -> MAIN_SERVO_PINS.contains(pin) }
        val engineerSafeSlots = ArrayList<Int>()
        for (s in EXPANSION_PINS.indices) {
            if (c.pwm.pinRoles[EXPANSION_PINS[s]] != PinRole.Servo) engineerSafeSlots.add(s)
        }
        val engineerFrictionMain = MAIN_SERVO_PINS.filter { pin ->
            c.pwm.pinRoles[pin] == PinRole.Friction
        }
        val engineerSafeState = """/* 断链安全状态：清零所有电机/摩擦轮输出，舵机保持最后位置。 */
static void RemoteSafeState(void)
{
${engineerSafeSlots.joinToString("\n") { "    dutyOfMotor[$it] = 0;" }}
${engineerFrictionMain.joinToString("\n") { "    mainServoDuty[${if (it == "MP74") 1 else 0}] = 0;" }}
${if (frictionStackEnabled) """    frictionLevel = 0;
    frictionActivateLoops = 0;
${frictionRolePins.joinToString("\n") { "    frictionTargetDuty$it = 0;\n    frictionDuty$it = 0;" }}""" else ""}
${if (c.pwm.buzzerDisabled) "" else "    PWM_SET_Frequency(BUZZER_CH, 500, 0);"}
}
"""

        return """${header(c, "工程机器人控制代码", c.pwm.buzzerDisabled)}
${if (earlyMainServoDuty) "$mainServoDutyDeclaration\n" else ""}$frictionSupport${expressionPrelude}uint8_t currentMode = 1;
uint8_t lastSwitch = 0;
uint8_t modeKeyLast[4] = {0};
${if (earlyMainServoDuty) "" else "$mainServoDutyDeclaration\n"}$servoButtonDeclarations
$feedback
$prepareMode
$servoButtonSync
$frictionSync$engineerFeedback
$actionTableCode

${if (c.chassis.enabled) chassis(c.chassis) else ""}
${modeFunctions.joinToString("\n\n")}

$engineerSafeState
void All_Init(void)
{
    uint8_t radioOk;
    StepBegin(0);
    Board_Init();
    StepDone(0);
    StepBegin(1);
    UART_Init(UART_1, UART1_RX_P30, UART1_TX_P31, 230400, TIM1);
    StepDone(1);
    GPIO_Init(LED_PORT, (GPIO_Pin_enum)(LED1_PIN | LED2_PIN | LED3_PIN), GPIO_OUT_PP);
${if (c.pwm.buzzerDisabled) "" else "    PWM_Init(BUZZER_CH, 500, 0);"}
    StepBegin(3);
    EA = 0;
    radioOk = remoteControlInitWithTimeout();
    P2INTE &= ~GPIO_Pin_6;
    EA = 1;
    StepDone(3);
${pwmInit(c.pwm, usedPins)}
    Ms_Delay(EXPANSION_FRAME_GAP_MS);
${usedPins.filter { EXPANSION_PINS.contains(it) }.filter { c.pwm.pinRoles[it] == PinRole.Servo }.joinToString("\n") { pin -> "    dutyOfMotor[${EXPANSION_PINS.indexOf(pin)}] = ${servoDuty(c.pwm.servoMids[pin])};" }}
    PrepareMode(1);
    if (!radioOk) {
        LedShow(0x07);
${if (c.pwm.buzzerDisabled) "" else """        Beep(220, 300);
        Ms_Delay(80);
        Beep(220, 300);"""}
    } else {
${if (c.pwm.buzzerDisabled) "" else """        Beep(523, 120);
        Beep(659, 120);
        Beep(784, 120);
        Beep(1047, 240);"""}
    }
}

void main(void)
{
    All_Init();
    while (1) {
        nrf_handler(); // 轮询 NRF 接收（P2.6 中断已关）
        if (RcKeyValueRead(KEY_RCDISCONNECTED)) {
            LedShow(0x07); /* 断链/射频故障：三灯常亮 */
            RemoteSafeState();
        } else {
            LedShow(0x00);
            ReadControllerInputs();
        $switchLogic
${if (servoButtonEdgeActions.isEmpty()) "" else """        if (servoButtonStateMode != currentMode) {
            SyncServoButtonKeys(currentMode);
            servoButtonStateMode = currentMode;
        }"""}
$frictionSyncCall${if (actionTableCode.isEmpty()) "" else "        UpdateActionTables();\n"}        switch (currentMode) {
${cases.joinToString("\n")}
        }
$frictionUpdateCall${if (engineerFeedback.isEmpty()) "" else "        UpdateServoFeedback();\n"}        }
        ExpansionBoradControl(Dir_Change_Order, $directionArgs);
        Ms_Delay(EXPANSION_FRAME_GAP_MS);
        ExpansionBoradControl(Duty_Change_Order, abs(dutyOfMotor[0]),abs(dutyOfMotor[1]),abs(dutyOfMotor[2]),abs(dutyOfMotor[3]),abs(dutyOfMotor[4]),abs(dutyOfMotor[5]),abs(dutyOfMotor[6]),abs(dutyOfMotor[7]));
        Ms_Delay(EXPANSION_FRAME_GAP_MS);
${mainServoUpdate("MP03", 0)}
${mainServoUpdate("MP74", 1)}
        RemoteStatusSend(${remoteStatusArgs.joinToString(", ")});
        Ms_Delay(10);
    }
}
"""
    }
}
