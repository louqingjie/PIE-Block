package asia.pieblock.core.expression

import kotlin.math.E
import kotlin.math.PI

/** 表达式输入别名：遥控器轴与按键在表达式里的只读名字。 */
val expressionAxisInputs: List<String> = listOf("LX", "LY", "RX", "RY")

val expressionButtonInputs: List<String> =
    listOf("UP", "DOWN", "LEFT", "RIGHT", "A", "B", "C", "D", "E", "LC", "RC")

val expressionBuiltinInputs: List<String> = expressionAxisInputs + expressionButtonInputs

/** 表达式别名到 `.pieproj` 遥控器输入的映射。 */
val expressionInputAliases: Map<String, String> = linkedMapOf(
    "LX" to "LX",
    "LY" to "LY",
    "RX" to "RX",
    "RY" to "RY",
    "UP" to "↑",
    "DOWN" to "↓",
    "LEFT" to "←",
    "RIGHT" to "→",
    "A" to "A",
    "B" to "B",
    "C" to "C",
    "D" to "D",
    "E" to "E",
    "LC" to "LC",
    "RC" to "RC",
)

/** 允许的数学常量。 */
val expressionConstants: Map<String, Double> = mapOf("PI" to PI, "E" to E)

/** 允许的函数名（与 Dart `_functionKinds` 的键一致）。 */
val expressionFunctionNames: List<String> = listOf("abs", "min", "max", "sign", "sqrt", "atan2")

/**
 * 变量名不允许与内置输入、常量、函数、C 关键字冲突。
 */
val expressionReservedNames: Set<String> = buildSet {
    addAll(expressionBuiltinInputs)
    addAll(expressionConstants.keys)
    addAll(expressionFunctionNames)
    addAll(
        listOf(
            "int",
            "float",
            "long",
            "char",
            "void",
            "return",
            "if",
            "else",
            "for",
            "while",
            "switch",
            "case",
            "do",
            "break",
            "continue",
            "static",
            "const",
            "signed",
            "unsigned",
            "short",
            "struct",
            "typedef",
            "union",
            "enum",
            "sizeof",
            "main",
            "true",
            "false",
        ),
    )
}

private val expressionIdentifierPattern = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

/** 用户输入的变量名是否合法（语法 + 保留字层面；作用域唯一性由校验器负责）。 */
fun isValidVariableName(name: String): Boolean =
    expressionIdentifierPattern.matches(name) &&
        !expressionReservedNames.contains(name) &&
        !name.startsWith("_") &&
        name.length <= 24

/** 名字是否是内置遥控器输入。 */
fun isBuiltinInput(name: String): Boolean = expressionBuiltinInputs.contains(name)

/** 表达式别名 → `.pieproj` 遥控器输入；未知返回 null。 */
fun inputAlias(name: String): String? = expressionInputAliases[name]

/** `.pieproj` 遥控器输入 → 表达式别名（例如 `↑` → `UP`）；未知返回 null。 */
fun aliasOfRemoteKey(remoteKey: String?): String? {
    if (remoteKey == null) return null
    for ((alias, key) in expressionInputAliases) {
        if (key == remoteKey) return alias
    }
    return null
}
