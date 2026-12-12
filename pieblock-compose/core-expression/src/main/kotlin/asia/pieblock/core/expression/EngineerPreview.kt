package asia.pieblock.core.expression

/**
 * 工程模式试算用的轻量动作描述。
 *
 * 与 Dart `ActionInputKind` / `ActionOutputKind` 对应，但不依赖 core-model 的工程模型；
 * 调用方（codegen/UI/测试）从模型或 JSON 里映射出这些字段即可。
 */
enum class PreviewInputKind(val wireName: String) {
    Remote("remote"),
    Unspecified("unspecified"),
    ;

    companion object {
        @JvmStatic
        fun fromWireName(name: String): PreviewInputKind = when (name) {
            Remote.wireName -> Remote
            Unspecified.wireName -> Unspecified
            else -> throw IllegalArgumentException("未知的动作输入类型：$name")
        }
    }
}

enum class PreviewOutputKind(val wireName: String) {
    Pin("pin"),
    Integer("integer"),
    Rational("rational"),
    ;

    companion object {
        @JvmStatic
        fun fromWireName(name: String): PreviewOutputKind = when (name) {
            Pin.wireName -> Pin
            Integer.wireName -> Integer
            Rational.wireName -> Rational
            else -> throw IllegalArgumentException("未知的动作输出类型：$name")
        }
    }
}

/** 工程模式里参与试算的动作行（`pin` 输出行会被跳过）。 */
data class PreviewAction(
    val inputKind: PreviewInputKind,
    val outputKind: PreviewOutputKind,
    val expression: String? = null,
    val variableName: String? = null,
    val key: String? = null,
)

/** 工程模式；与 Dart `EngineerMode.actions` 对应。 */
data class PreviewMode(
    val id: String,
    val actions: List<PreviewAction>,
)

/** 工程配置里参与试算的部分；与 Dart `EngineerConfig.modes` 对应。 */
data class PreviewConfig(
    val modes: List<PreviewMode>,
)

/** 单个模式表达式试算的结果行。 */
data class EngineerPreviewRow(
    val label: String,
    val fieldPath: String,
    val value: ExpressionValue? = null,
    val error: String? = null,
)

/** 模式试算结果：最终变量与逐行结果（顺序与动作行一致）。 */
data class EngineerPreviewResult(
    val variables: Map<String, ExpressionValue>,
    val rows: List<EngineerPreviewRow>,
)

/**
 * 按模式顺序试算变量/表达式行，对应 Dart `EngineerPreview`。
 *
 * 只做当前模式内的赋值与表达式求值；远程输入行按 [expressionInputAliases] 的别名取值，
 * 未提供的输入按 0 处理。摩擦轮/普通动作行不在这里计算。
 */
object EngineerPreview {
    @JvmStatic
    @JvmOverloads
    fun evaluateMode(
        config: PreviewConfig,
        modeIndex: Int,
        inputs: Map<String, ExpressionValue> = emptyMap(),
    ): EngineerPreviewResult {
        if (modeIndex < 0 || modeIndex >= config.modes.size) {
            return EngineerPreviewResult(LinkedHashMap(), emptyList())
        }
        val mode = config.modes[modeIndex]
        val counts = variableModeCounts(config)
        val variables = LinkedHashMap<String, ExpressionValue>()
        for (action in mode.actions) {
            if (action.outputKind == PreviewOutputKind.Pin) continue
            val name = action.variableName ?: ""
            if (name.isNotEmpty() && (counts[name]?.size ?: 0) >= 2) {
                variables[name] = ExpressionValue.ZERO
            }
        }
        val variableTypes = variableTypes(config, variables.keys)
        val rows = ArrayList<EngineerPreviewRow>()
        for ((index, action) in mode.actions.withIndex()) {
            val fieldPath = "modes.$modeIndex.actions.$index"
            val label = "第 ${index + 1} 行"
            val name = action.variableName ?: ""
            if (action.inputKind == PreviewInputKind.Unspecified) {
                val parsed = ExpressionParser.parse(action.expression ?: "", variableTypes)
                if (!parsed.ok) {
                    rows.add(
                        EngineerPreviewRow(
                            label = label,
                            fieldPath = "$fieldPath.expression",
                            error = parsed.diagnostics.firstOrNull()?.message,
                        ),
                    )
                    continue
                }
                val root = parsed.root ?: continue
                val value = ExpressionEvaluator.evaluate(root, inputs, variables)
                if (action.outputKind != PreviewOutputKind.Pin) {
                    variables[name] = value
                }
                rows.add(
                    EngineerPreviewRow(
                        label = label,
                        fieldPath = if (action.outputKind == PreviewOutputKind.Pin) {
                            "$fieldPath.expression"
                        } else {
                            "$fieldPath.variable"
                        },
                        value = value,
                    ),
                )
            } else if (action.outputKind != PreviewOutputKind.Pin) {
                val alias = aliasOfRemoteKey(action.key)
                val value = alias?.let { inputs[it] } ?: ExpressionValue.ZERO
                variables[name] = value
                rows.add(
                    EngineerPreviewRow(
                        label = label,
                        fieldPath = "$fieldPath.variable",
                        value = value,
                    ),
                )
            }
        }
        return EngineerPreviewResult(variables, rows)
    }

    private fun variableModeCounts(config: PreviewConfig): Map<String, MutableSet<Int>> {
        val counts = LinkedHashMap<String, MutableSet<Int>>()
        for ((modeIndex, mode) in config.modes.withIndex()) {
            for (action in mode.actions) {
                if (action.outputKind == PreviewOutputKind.Pin) continue
                val name = action.variableName ?: ""
                if (name.isEmpty()) continue
                counts.getOrPut(name) { mutableSetOf() }.add(modeIndex)
            }
        }
        return counts
    }

    private fun variableTypes(
        config: PreviewConfig,
        available: Set<String>,
    ): Map<String, ExpressionType> {
        val result = LinkedHashMap<String, ExpressionType>()
        for (mode in config.modes) {
            for (action in mode.actions) {
                if (action.outputKind == PreviewOutputKind.Pin) continue
                val name = action.variableName ?: ""
                if (name.isEmpty() || name !in available) continue
                result[name] = if (action.outputKind == PreviewOutputKind.Integer) {
                    ExpressionType.Integer
                } else {
                    ExpressionType.Rational
                }
            }
        }
        return result
    }
}
