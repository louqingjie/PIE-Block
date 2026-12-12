package asia.pieblock.core.music

/**
 * 五线谱显示用的 1bit 字形点阵（纯数据，无平台依赖）。
 *
 * 这批点阵同时供三处使用，必须保持一致：
 * - Kotlin 主机侧预览 / 音乐编辑器 UI（把字形 blit 到 128×64 帧缓冲）；
 * - 固件代码生成的 C 数据表（[StaffFirmwareC] 发射 `uint16_t` 行掩码）；
 * - 固件 `StaffRender.h` 的枚举顺序（[StaffGlyphId] 的声明顺序必须一致）。
 *
 * 行宽上限 16（C 侧每行用 `uint16_t` 掩码，bit0 = 最左像素，bit1 = 右边一格…）。
 */
enum class StaffGlyphId {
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

/**
 * 一个字形：若干行 `#`/`.` 点阵；`#` = 点亮像素。
 *
 * [width] 取首行长度（空字形为 0），[height] 为行数；[rowBits] 给出每行的
 * 位掩码（bit0 = 最左像素），供 C 固件表直接使用。
 */
class StaffGlyph(rows: List<String>) {
    val rows: List<String> = rows.toList()

    val width: Int get() = if (this.rows.isEmpty()) 0 else this.rows.first().length

    val height: Int get() = this.rows.size

    /** 每行的位掩码（bit0 = 最左像素），供 C 固件表使用。 */
    val rowBits: List<Int>
        get() = rows.map { row ->
            var value = 0
            for (col in row.indices) {
                if (row[col] == '#') value = value or (1 shl col)
            }
            value
        }

    /** 该行列像素是否点亮（越界返回 false）。 */
    fun isPixelSet(row: Int, col: Int): Boolean =
        row in rows.indices && col in rows[row].indices && rows[row][col] == '#'

    companion object {
        /** 从 `#`/`.` 点阵字符串构造（测试与数据校验用）。 */
        fun of(vararg rows: String): StaffGlyph = StaffGlyph(rows.toList())
    }
}

/** 高音谱号（13×27）。放置：左端 x=1，上沿在谱表顶线上方 2px。 */
val trebleClefGlyph: StaffGlyph = StaffGlyph(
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

/** 低音谱号（12×12，含右侧两个点）。 */
val bassClefGlyph: StaffGlyph = StaffGlyph(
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

/** 升号（5×7）：两根竖线 + 两根横线；绘制时须擦掉字形包围盒内的谱线像素。 */
val sharpGlyph: StaffGlyph = StaffGlyph(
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

/** 降号（4×7）。 */
val flatGlyph: StaffGlyph = StaffGlyph(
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

/** 还原号（3×7）：紧凑 ♮，中间 1px 空洞。 */
val naturalGlyph: StaffGlyph = StaffGlyph(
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

/** 符头：实心 / 空心（4×3）。 */
val noteHeadFilled: StaffGlyph = StaffGlyph.of(".##.", "####", ".##.")
val noteHeadHollow: StaffGlyph = StaffGlyph.of(".##.", "#..#", ".##.")

/** 休止符。 */
val restWholeGlyph: StaffGlyph = StaffGlyph.of("#####", "#####")
val restHalfGlyph: StaffGlyph = StaffGlyph.of("#####", "#####")
val restQuarterGlyph: StaffGlyph = StaffGlyph(
    listOf(".##", "#..", ".#.", "..#", ".#.", "#.."),
)
val restEighthGlyph: StaffGlyph = StaffGlyph.of(".#", "#.", ".#", ".#")
val restSixteenthGlyph: StaffGlyph = StaffGlyph(
    listOf(".#", "#.", ".#", ".#", ".#"),
)

/** 拍号数字（7×8）。 */
val digitGlyphs: Map<String, StaffGlyph> = mapOf(
    "0" to StaffGlyph(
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
    ),
    "1" to StaffGlyph(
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
    ),
    "2" to StaffGlyph(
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
    ),
    "3" to StaffGlyph(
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
    ),
    "4" to StaffGlyph(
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
    ),
    "5" to StaffGlyph(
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
    ),
    "6" to StaffGlyph(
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
    ),
    "7" to StaffGlyph(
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
    ),
    "8" to StaffGlyph(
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
    ),
    "9" to StaffGlyph(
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
    ),
)

/** 按 [StaffGlyphId] 顺序排列的字形表；C 侧枚举顺序必须与此一致。 */
val staffGlyphList: List<StaffGlyph> = listOf(
    trebleClefGlyph,
    bassClefGlyph,
    sharpGlyph,
    flatGlyph,
    naturalGlyph,
    noteHeadFilled,
    noteHeadHollow,
    restWholeGlyph,
    restHalfGlyph,
    restQuarterGlyph,
    restEighthGlyph,
    restSixteenthGlyph,
    digitGlyphs.getValue("0"),
    digitGlyphs.getValue("1"),
    digitGlyphs.getValue("2"),
    digitGlyphs.getValue("3"),
    digitGlyphs.getValue("4"),
    digitGlyphs.getValue("5"),
    digitGlyphs.getValue("6"),
    digitGlyphs.getValue("7"),
    digitGlyphs.getValue("8"),
    digitGlyphs.getValue("9"),
)

/** 按编号取字形（模拟器与代码生成器共用）。 */
fun staffGlyph(id: StaffGlyphId): StaffGlyph = staffGlyphList[id.ordinal]

/** 字形表项数（C 侧 `StaffRender.h` 枚举大小）。 */
const val STAFF_GLYPH_COUNT: Int = 22
