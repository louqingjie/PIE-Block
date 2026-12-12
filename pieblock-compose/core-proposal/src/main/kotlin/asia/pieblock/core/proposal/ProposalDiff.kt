package asia.pieblock.core.proposal

import asia.pieblock.core.model.JsonArray
import asia.pieblock.core.model.JsonBoolean
import asia.pieblock.core.model.JsonDecimal
import asia.pieblock.core.model.JsonInteger
import asia.pieblock.core.model.JsonNull
import asia.pieblock.core.model.JsonObject
import asia.pieblock.core.model.JsonString
import asia.pieblock.core.model.JsonValue
import java.math.BigDecimal

/**
 * 递归比较两份配置，返回所有差异（路径按 `a.b[0].c` 形式）。
 *
 * 与 Dart `diffConfigs` 一致：差异项在容器层展开成多条，只有叶子值不同才产生一条
 * [ProposalChange]；数值按 `num ==` 语义比较（`1` 与 `1.0` 不算差异）。
 */
fun diffConfigs(before: JsonObject, after: JsonObject): List<ProposalChange> {
    val changes = ArrayList<ProposalChange>()
    collectChanges(before, after, "", changes)
    return changes
}

private fun collectChanges(
    before: JsonValue?,
    after: JsonValue?,
    path: String,
    out: MutableList<ProposalChange>,
) {
    if (before is JsonObject && after is JsonObject) {
        // Dart 用 Set 收集键：基线键在前，候选新增键在后（插入顺序稳定）。
        val keys = LinkedHashSet<String>()
        keys.addAll(before.keys())
        keys.addAll(after.keys())
        for (key in keys) {
            collectChanges(
                before[key],
                after[key],
                if (path.isEmpty()) key else "$path.$key",
                out,
            )
        }
        return
    }
    if (before is JsonArray && after is JsonArray) {
        val length = maxOf(before.items.size, after.items.size)
        for (index in 0 until length) {
            collectChanges(
                before.items.getOrNull(index),
                after.items.getOrNull(index),
                "$path[$index]",
                out,
            )
        }
        return
    }
    if (!deepEquals(before, after)) {
        out.add(ProposalChange(path = path, before = before ?: JsonNull, after = after ?: JsonNull))
    }
}

/**
 * 找出候选 JSON 里「写进去但模型读不回来」的字段。
 *
 * 只检查候选实际写出的字段：缺省字段表示沿用默认值，不算问题。未知字段（模型写错键名）
 * 会因为解析后不存在而被拒绝；枚举拼错回退到默认值时，写回值与候选值不同，同样会被拒绝。
 * 对齐 Dart `findUnroundtrippedFields`。
 */
fun findUnroundtrippedFields(rawConfig: JsonObject, parsedConfig: JsonObject): List<String> {
    val fields = ArrayList<String>()
    collectUnroundtripped(rawConfig, parsedConfig, "", fields)
    return fields
}

private fun collectUnroundtripped(
    raw: JsonValue?,
    parsed: JsonValue?,
    path: String,
    out: MutableList<String>,
) {
    if (raw is JsonObject) {
        if (parsed !is JsonObject) {
            out.add(if (path.isEmpty()) "<root>" else path)
            return
        }
        for ((key, value) in raw.entries()) {
            val childPath = if (path.isEmpty()) key else "$path.$key"
            if (!parsed.containsKey(key)) {
                out.add(childPath)
                continue
            }
            collectUnroundtripped(value, parsed[key], childPath, out)
        }
        return
    }
    if (raw is JsonArray) {
        if (parsed !is JsonArray || parsed.items.size < raw.items.size) {
            out.add(if (path.isEmpty()) "<root>" else path)
            return
        }
        for (index in raw.items.indices) {
            collectUnroundtripped(raw.items[index], parsed.items[index], "$path[$index]", out)
        }
        return
    }
    if (!deepEquals(raw, parsed)) out.add(if (path.isEmpty()) "<root>" else path)
}

/**
 * Dart `==` 语义的 JSON 深度比较。
 *
 * - 对象按键值集合递归比较；数组按长度与逐项递归比较；
 * - 数值按 `num ==` 语义比较（`1 == 1.0` 为真）；
 * - 缺失的键与 JSON `null` 等价（Dart 里都是 `null`）。
 */
internal fun deepEquals(a: JsonValue?, b: JsonValue?): Boolean {
    val left = a ?: JsonNull
    val right = b ?: JsonNull
    if (left is JsonObject && right is JsonObject) {
        if (left.size != right.size) return false
        for ((key, value) in left.entries()) {
            if (!right.containsKey(key)) return false
            if (!deepEquals(value, right[key])) return false
        }
        return true
    }
    if (left is JsonArray && right is JsonArray) {
        if (left.items.size != right.items.size) return false
        for (index in left.items.indices) {
            if (!deepEquals(left.items[index], right.items[index])) return false
        }
        return true
    }
    return when {
        left is JsonInteger && right is JsonInteger -> left.value == right.value
        left is JsonDecimal && right is JsonDecimal -> left.value == right.value
        left is JsonInteger && right is JsonDecimal ->
            right.value.isFinite() && BigDecimal(left.value).compareTo(BigDecimal(right.value)) == 0
        left is JsonDecimal && right is JsonInteger ->
            left.value.isFinite() && BigDecimal(right.value).compareTo(BigDecimal(left.value)) == 0
        left is JsonString && right is JsonString -> left.value == right.value
        left is JsonBoolean && right is JsonBoolean -> left.value == right.value
        left is JsonNull && right is JsonNull -> true
        else -> false
    }
}
