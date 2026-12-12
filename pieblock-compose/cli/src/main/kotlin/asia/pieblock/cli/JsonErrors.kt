package asia.pieblock.cli

/**
 * 把 core-model JSON 解析器的错误文案翻译成 Dart `jsonDecode` 的 `FormatException.message`。
 *
 * 为什么需要翻译：Dart CLI 对非法 JSON 的 stderr 是
 * `工程文件不是合法 JSON：<path>\n<FormatException.message>`，而 Dart 的
 * `jsonDecode` 只会上报一组固定文案（`Unexpected character` /
 * `Unexpected end of input` / `Unterminated string` / ...）。core-model 的
 * [asia.pieblock.core.model.JsonParser] 自带更详细的中文定位信息，不能直接透传，
 * 否则 stderr 与 Dart 基准不再是逐字节一致。
 *
 * 映射依据（Dart SDK 3.13.7 `_JsonParserWithListener.fail` 及其显式 message）：
 * - 位置落在输入末尾时默认 `Unexpected end of input`，否则默认 `Unexpected character`；
 * - 显式文案：`Unterminated string`、`Unterminated number literal`、
 *   `Invalid unicode escape`、`Unrecognized string escape`、
 *   `Control character in string`、`Missing expected digit`。
 *
 * 已知边界：core-model 解析器对个别非法 JSON（如数字前导零 `01`）比 Dart 更宽松，
 * 属于解析器行为差异而非文案差异；golden 覆盖的工程全部是合法 JSON，不受影响。
 */
internal fun dartJsonDecodeError(text: String, kotlinMessage: String?): String {
    val detail = kotlinMessage ?: return "Unexpected character"
    // core-model 的错误文案形如「项目文件不是有效的 JSON（第 N 个字符附近）：…」，
    // N 是 1 起的失败位置；末尾失败时 N == 文本长度 + 1。
    val index = JSON_ERROR_POSITION.find(detail)?.groupValues?.get(1)?.toIntOrNull()?.minus(1)
    val atEnd = index != null && index >= text.length

    // `\u` 转义窗口不足 4 个字符时 core-model 与 Dart 都会在字符串结束前读到文件末尾
    // （Dart 侧显式报 `Unterminated string`）。Kotlin 侧没有 atEnd 标记，按剩余长度判断。
    if ("\\u 转义缺少数字" in detail) return "Unterminated string"

    if (atEnd) {
        return when {
            "数字缺少整数部分" in detail ||
                "指数缺少数字" in detail ||
                "小数点后缺少数字" in detail -> "Unterminated number literal"
            "字符串没有正常结束" in detail ||
                "转义序列没有正常结束" in detail -> "Unterminated string"
            else -> "Unexpected end of input"
        }
    }

    // `true`/`false`/`null` 只读到一半就到文件末尾时，Dart 报 `Unexpected end of input`；
    // 后面还有其它字符（如 `{"a":tru}`）才是 `Unexpected character`。
    if ("非法字面量" in detail) {
        val remaining = if (index != null && index <= text.length) text.substring(index) else ""
        val incompleteLiteral = remaining.isEmpty() ||
            "true".startsWith(remaining) ||
            "false".startsWith(remaining) ||
            "null".startsWith(remaining)
        return if (incompleteLiteral) "Unexpected end of input" else "Unexpected character"
    }

    return when {
        "字符串没有正常结束" in detail -> "Unterminated string"
        "转义序列没有正常结束" in detail -> "Unterminated string"
        "\\u 转义不是十六进制" in detail -> "Invalid unicode escape"
        "未知转义" in detail -> "Unrecognized string escape"
        "字符串里出现未转义的控制字符" in detail -> "Control character in string"
        "数字缺少整数部分" in detail ||
            "指数缺少数字" in detail -> "Missing expected digit"
        else -> "Unexpected character"
    }
}

private val JSON_ERROR_POSITION = Regex("第 (\\d+) 个字符附近")
