package asia.pieblock.app.code

/**
 * 一处搜索命中：行下标（0 起）+ 该行文本内的字节偏移区间。
 *
 * 偏移与 Compose 的 `AnnotatedString` 一样按 UTF-16 码元计，中文注释也能正确高亮。
 *
 * @property lineIndex 行下标（0 起），与 [CodeSearch] 的 `lines` 参数同一口径。
 * @property start 起始偏移（含）。
 * @property end 结束偏移（不含）。
 */
data class SearchMatch(
    val lineIndex: Int,
    val start: Int,
    val end: Int,
) {
    /** 命中文本长度。 */
    val length: Int
        get() = (end - start).coerceAtLeast(0)
}

/**
 * 代码搜索状态：查询串、全部命中、当前命中下标。
 *
 * 纯数据，页面直接放进 `remember`/`mutableStateOf` 即可；命中集合为空时
 * [currentIndex] 恒为 -1，`next`/`previous` 不会产生非法下标。
 *
 * @property query 当前查询串（原样保存，方便输入框回显）。
 * @property matches 全部命中，按「先行、再列」升序。
 * @property currentIndex 当前命中在 [matches] 里的下标；无命中为 -1。
 */
data class SearchState(
    val query: String = "",
    val matches: List<SearchMatch> = emptyList(),
    val currentIndex: Int = -1,
) {
    /** 当前命中的行下标；无命中为 `null`（代码面板用来滚动定位）。 */
    val currentLine: Int?
        get() = matches.getOrNull(currentIndex)?.lineIndex

    /** `3 / 12` 形式的计数；无命中时显示 `0 / 0` 由页面决定。 */
    val counter: String
        get() = if (matches.isEmpty()) "0 / 0" else "${currentIndex + 1} / ${matches.size}"

    /** 是否有查询串（用于区分「未搜索」与「搜不到」）。 */
    val active: Boolean
        get() = query.isNotEmpty()

    companion object {
        /** 空搜索。 */
        val EMPTY: SearchState = SearchState()
    }
}

/**
 * 代码搜索的纯逻辑：逐行、按字面量、大小写不敏感地查找。
 *
 * 与 Flutter 版 `_updateSearch` 的语义一致：`RegExp.escape(query)` 再忽略大小写匹配，
 * 不做正则解释——用户在代码里搜 `a + b` 时不该被当成模式。
 */
object CodeSearch {
    /**
     * 在 [lines] 中查找 [query]，返回新的 [SearchState]。
     *
     * 空查询返回 [SearchState.EMPTY]；有命中时默认选中第一处。
     */
    fun search(lines: List<String>, query: String): SearchState {
        if (query.isEmpty()) return SearchState.EMPTY
        val matches = ArrayList<SearchMatch>()
        lines.forEachIndexed { lineIndex, line ->
            if (line.isEmpty()) return@forEachIndexed
            var from = 0
            while (true) {
                val found = line.indexOf(query, startIndex = from, ignoreCase = true)
                if (found < 0) break
                matches.add(SearchMatch(lineIndex, found, found + query.length))
                from = found + 1
            }
        }
        return SearchState(query = query, matches = matches, currentIndex = if (matches.isEmpty()) -1 else 0)
    }

    /** 循环移动到下一处命中。 */
    fun next(state: SearchState): SearchState = move(state, +1)

    /** 循环移动到上一处命中。 */
    fun previous(state: SearchState): SearchState = move(state, -1)

    /** 跳到指定命中下标（越界时按循环回绕）。 */
    fun select(state: SearchState, index: Int): SearchState {
        if (state.matches.isEmpty()) return state
        val normalized = wrap(index, state.matches.size)
        return state.copy(currentIndex = normalized)
    }

    /**
     * 查询串变化但希望保留当前命中：尽量停在同一处（行/列接近），否则回到第一处。
     */
    fun refocus(state: SearchState, previousLine: Int?, previousColumn: Int?): SearchState {
        if (state.matches.isEmpty()) return state
        if (previousLine == null) return state.copy(currentIndex = 0)
        val candidate = state.matches.indexOfFirst { it.lineIndex == previousLine }
        if (candidate >= 0) return state.copy(currentIndex = candidate)
        val nearest = state.matches.minByOrNull {
            kotlin.math.abs(it.lineIndex - previousLine) * 10_000 +
                kotlin.math.abs(it.start - (previousColumn ?: 0))
        }
        return state.copy(currentIndex = state.matches.indexOf(nearest))
    }

    /** 当前命中所在的可见行集合（页面可用来做行内高亮）。 */
    fun matchesOfLine(state: SearchState): Map<Int, List<SearchMatch>> =
        state.matches.groupBy { it.lineIndex }

    private fun move(state: SearchState, delta: Int): SearchState {
        if (state.matches.isEmpty()) return state
        return state.copy(currentIndex = wrap(state.currentIndex + delta, state.matches.size))
    }

    private fun wrap(index: Int, size: Int): Int = ((index % size) + size) % size
}
