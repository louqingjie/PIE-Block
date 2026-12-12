package asia.pieblock.core.codegen

/**
 * 五线谱显示用的 1bit 字形点阵（对齐 Dart `staff_glyphs.dart`）。
 *
 * 这批点阵同时供固件代码生成与主机对拍使用，必须与 Dart/C 侧枚举顺序一致；
 * 行宽上限 16（C 侧每行用 uint16_t 掩码，bit0 = 最左像素）。
 */
internal enum class StaffGlyphId {
    trebleClef,
    bassClef,
    sharp,
    flat,
    natural,
    noteHeadFilled,
    noteHeadHollow,
    restWhole,
    restHalf,
    restQuarter,
    restEighth,
    restSixteenth,
    digit0,
    digit1,
    digit2,
    digit3,
    digit4,
    digit5,
    digit6,
    digit7,
    digit8,
    digit9,
}

/** 一个字形：若干行 `#`/`.` 点阵；[width] 取首行长度（空字形为 0）。 */
internal class StaffGlyph(rows: List<String>) {
    val rows: List<String> = rows.toList()

    val width: Int get() = if (rows.isEmpty()) 0 else rows.first().length

    val height: Int get() = rows.size

    /** 每行的位掩码（bit0 = 最左像素），供 C 固件表使用。 */
    val rowBits: List<Int>
        get() = rows.map { row ->
            var value = 0
            for (col in row.indices) {
                if (row[col] == '#') value = value or (1 shl col)
            }
            value
        }

    companion object {
        /** 从 `#`/`.` 点阵字符串构造（测试与数据校验用）。 */
        fun of(vararg rows: String): StaffGlyph = StaffGlyph(rows.toList())
    }
}

/** trebleClef 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val trebleClef: StaffGlyph = StaffGlyph(
    listOf(
        "......##.....",
        ".....####....",
        ".....#..#....",
        ".....#..#....",
        ".....#..#....",
        ".....#..#....",
        ".....###.....",
        ".....###.....",
        "....###......",
        "..#####......",
        "..###.#......",
        ".###..#......",
        ".##...####...",
        "##...######..",
        "#...########.",
        "#...##.#...#.",
        "#...#..#...#.",
        "##..#..#...#.",
        ".#......#..#.",
        "..#.....#.#..",
        "...#######...",
        "........#....",
        "........#....",
        "....##..##...",
        "....###.##...",
        "....###.#....",
        ".....###.....",
    ),
)

/** bassClef 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val bassClef: StaffGlyph = StaffGlyph(
    listOf(
        "............",
        "...####.....",
        ".###..##....",
        ".##....##.##",
        ".#.....##.##",
        ".###...##...",
        ".####..##...",
        "..##...##.##",
        ".......#..##",
        "......##....",
        "....###.....",
        ".####.......",
    ),
)

/** sharp 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val sharp: StaffGlyph = StaffGlyph(
    listOf(
        ".#.#.",
        ".#.#.",
        "#####",
        ".#.#.",
        "#####",
        ".#.#.",
        ".#.#.",
    ),
)

/** flat 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val flat: StaffGlyph = StaffGlyph(
    listOf(
        "#...",
        "#...",
        "#...",
        "#...",
        "###.",
        "#..#",
        "###.",
    ),
)

/** natural 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val natural: StaffGlyph = StaffGlyph(
    listOf(
        "#..",
        "#..",
        "###",
        "#.#",
        "###",
        "..#",
        "..#",
    ),
)

/** noteHeadFilled 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val noteHeadFilled: StaffGlyph = StaffGlyph(
    listOf(
        ".##.",
        "####",
        ".##.",
    ),
)

/** noteHeadHollow 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val noteHeadHollow: StaffGlyph = StaffGlyph(
    listOf(
        ".##.",
        "#..#",
        ".##.",
    ),
)

/** restWhole 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val restWhole: StaffGlyph = StaffGlyph(
    listOf(
        "#####",
        "#####",
    ),
)

/** restHalf 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val restHalf: StaffGlyph = StaffGlyph(
    listOf(
        "#####",
        "#####",
    ),
)

/** restQuarter 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val restQuarter: StaffGlyph = StaffGlyph(
    listOf(
        ".##",
        "#..",
        ".#.",
        "..#",
        ".#.",
        "#..",
    ),
)

/** restEighth 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val restEighth: StaffGlyph = StaffGlyph(
    listOf(
        ".#",
        "#.",
        ".#",
        ".#",
    ),
)

/** restSixteenth 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val restSixteenth: StaffGlyph = StaffGlyph(
    listOf(
        ".#",
        "#.",
        ".#",
        ".#",
        ".#",
    ),
)

/** digit0 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit0: StaffGlyph = StaffGlyph(
    listOf(
        "..###..",
        ".##..#.",
        ".#...##",
        ".#.####",
        "####.##",
        ".##..##",
        ".#...#.",
        "..###..",
    ),
)

/** digit1 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit1: StaffGlyph = StaffGlyph(
    listOf(
        "..###..",
        ".#.##..",
        "...##..",
        "...##..",
        "...##..",
        "...##..",
        "...##..",
        ".#####.",
    ),
)

/** digit2 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit2: StaffGlyph = StaffGlyph(
    listOf(
        "..###..",
        ".#..##.",
        ".....#.",
        "....##.",
        "...##..",
        "..##...",
        ".##....",
        ".######",
    ),
)

/** digit3 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit3: StaffGlyph = StaffGlyph(
    listOf(
        "####..",
        "...##.",
        "...##.",
        ".###..",
        "...##.",
        "....#.",
        "...##.",
        "####..",
    ),
)

/** digit4 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit4: StaffGlyph = StaffGlyph(
    listOf(
        "...###.",
        "...###.",
        "..#.##.",
        ".##.##.",
        ".#..##.",
        "#######",
        "....##.",
        "....##.",
    ),
)

/** digit5 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit5: StaffGlyph = StaffGlyph(
    listOf(
        "#####.",
        "#.....",
        "#.....",
        "####..",
        "...##.",
        "....#.",
        "...##.",
        "####..",
    ),
)

/** digit6 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit6: StaffGlyph = StaffGlyph(
    listOf(
        "...###.",
        ".##....",
        ".#.....",
        ".#####.",
        ".##..#.",
        ".#...##",
        ".##..#.",
        "..###..",
    ),
)

/** digit7 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit7: StaffGlyph = StaffGlyph(
    listOf(
        ".#####.",
        ".....#.",
        "....##.",
        "....#..",
        "...##..",
        "...#...",
        "..##...",
        "..#....",
    ),
)

/** digit8 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit8: StaffGlyph = StaffGlyph(
    listOf(
        "..####.",
        ".#...#.",
        ".##.##.",
        "..###..",
        ".##.##.",
        ".#...#.",
        ".#...#.",
        "..####.",
    ),
)

/** digit9 字形（顺序即 C 侧 `StaffGlyphId`）。 */
internal val digit9: StaffGlyph = StaffGlyph(
    listOf(
        "..###..",
        ".#...#.",
        ".#...#.",
        ".#..##.",
        ".#####.",
        ".....#.",
        "....##.",
        ".####..",
    ),
)

/** 按 [StaffGlyphId] 顺序排列的字形表；C 侧枚举顺序必须与此一致。 */
internal val staffGlyphList: List<StaffGlyph> = listOf(
    trebleClef,
    bassClef,
    sharp,
    flat,
    natural,
    noteHeadFilled,
    noteHeadHollow,
    restWhole,
    restHalf,
    restQuarter,
    restEighth,
    restSixteenth,
    digit0,
    digit1,
    digit2,
    digit3,
    digit4,
    digit5,
    digit6,
    digit7,
    digit8,
    digit9,
)
