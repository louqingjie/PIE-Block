package asia.pieblock.core.codegen

import asia.pieblock.core.model.ChassisConfig
import asia.pieblock.core.model.InfantryConfig
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.ProjectDocument
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.RemoteConfig
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.model.TimeSignatureEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 生成器局部行为的单元测试：数值舍入、舵机换算、阻断校验文案、音乐时间轴裁决
 * 与五线谱数据（这些都是与 Dart 逐字节对齐最容易出错的点）。
 *
 * 期望值取自 Dart 实现的实际输出（开发期用 `dart run` 对拍导出后固化），
 * 与 golden 的 17 例形成互补：golden 覆盖整文件主路径，这里覆盖分支与中间值。
 */
class CodegenUnitTest {
    // ------------------------------------------------------------------ 数值语义

    @Test
    fun dartRoundRoundsHalfAwayFromZero() {
        // Dart `(-0.5).round() == -1`、`(-1.5).round() == -2`（Kotlin roundToInt 会向 +∞）。
        assertEquals(-3, dartRound(-2.5))
        assertEquals(-2, dartRound(-1.5))
        assertEquals(-1, dartRound(-0.5))
        assertEquals(1, dartRound(0.5))
        assertEquals(2, dartRound(1.5))
        assertEquals(3, dartRound(2.5))
        assertEquals(56, dartRound(55.55555555555556))
    }

    @Test
    fun servoDutyMatchesDartConversion() {
        assertEquals(750, CodeGenerator.servoDuty(null))
        assertEquals(750, CodeGenerator.servoDuty(0))
        assertEquals(806, CodeGenerator.servoDuty(10))
        assertEquals(694, CodeGenerator.servoDuty(-10))
        assertEquals(1250, CodeGenerator.servoDuty(90))
        assertEquals(250, CodeGenerator.servoDuty(-90))
        // 超出电气行程的角度截断到 250~1250。
        assertEquals(1250, CodeGenerator.servoDuty(200))
        assertEquals(250, CodeGenerator.servoDuty(-200))
        assertEquals(500, CodeGenerator.dutySpan(90))
        assertEquals(-500, CodeGenerator.dutySpan(-90))
    }

    @Test
    fun keyMappingMatchesDartConstants() {
        assertEquals("KEY_OFFSET_1", CodeGenerator.key("E"))
        assertEquals("KEY_OFFSET_Rocker11", CodeGenerator.key("LC"))
        assertEquals("KEY_OFFSET_Rocker21", CodeGenerator.key("RC"))
        assertEquals("KEY_OFFSET_UP", CodeGenerator.key("↑"))
        assertEquals("KEY_OFFSET_A", CodeGenerator.key("A"))
        assertEquals("valueOfRoker[0][0]", CodeGenerator.readOfKey("LX"))
        assertEquals("valueOfRoker[0][1]", CodeGenerator.readOfKey("LY"))
        assertEquals("valueOfRoker[1][1]", CodeGenerator.readOfKey("RY"))
        assertEquals("RcKeyValueRead(KEY_OFFSET_UP)", CodeGenerator.readOfKey("↑"))
    }

    // ------------------------------------------------------------------ 生成前阻断校验

    @Test
    fun preflightMatchesDartErrorMessages() {
        // 四类新建工程的默认配置都会被 Dart 校验器拒绝，文案逐字一致。
        assertEquals(
            "配置尚未完成，不能生成代码：遥控器通道号尚未填写",
            assertFailsWith<CodegenException> {
                CodeGenerator.generate(ProjectDocument.create(ProjectKind.Infantry))
            }.message,
        )
        assertEquals(
            "配置尚未完成，不能生成代码：遥控器通道号尚未填写",
            assertFailsWith<CodegenException> {
                CodeGenerator.generate(ProjectDocument.create(ProjectKind.Engineer))
            }.message,
        )
        assertEquals(
            "配置尚未完成，不能生成代码：至少启用一个调试项目",
            assertFailsWith<CodegenException> {
                CodeGenerator.generate(ProjectDocument.create(ProjectKind.Debug))
            }.message,
        )
        assertEquals(
            "配置尚未完成，不能生成代码：至少添加一个音符",
            assertFailsWith<CodegenException> {
                CodeGenerator.generate(ProjectDocument.create(ProjectKind.Music))
            }.message,
        )
    }

    @Test
    fun preflightRangeMessagesMatchDart() {
        val infantry = InfantryConfig(
            remote = RemoteConfig(channel = 200, deadzone = 100),
            chassis = ChassisConfig(normalSpeed = 6000),
        )
        assertEquals(
            "配置尚未完成，不能生成代码：遥控器通道号必须在 0–125 之间",
            assertFailsWith<CodegenException> { CodeGenerator.generate(infantry) }.message,
        )
        val music = MusicConfig(ticksPerQuarter = 0, notes = listOf(MusicNote("n1", 60, 0, 480)))
        assertEquals(
            "配置尚未完成，不能生成代码：MIDI PPQ 必须在 1–32767 之间",
            assertFailsWith<CodegenException> { CodeGenerator.generate(music) }.message,
        )
    }

    // ------------------------------------------------------------------ API 契约

    @Test
    fun documentOverloadsProduceSameResult() {
        val document = ProjectDocument.create(ProjectKind.Debug).let {
            // 构造一份可生成的调试工程：启用一个电机测试项。
            it.copyWith(
                config = asia.pieblock.core.model.DebugConfig(
                    tests = it.debugConfig!!.tests.map { test ->
                        if (test.pin == "P60") {
                            test.copy(
                                enabled = true,
                                driveType = asia.pieblock.core.model.DebugDriveType.Motor,
                                value = 3000,
                            )
                        } else {
                            test
                        }
                    },
                ),
            )
        }
        assertEquals(CodeGenerator.generate(document.config), CodeGenerator.generate(document))
        val program = CodeGenerator.generateProgram(document)
        assertEquals(program.source, program.code, "GenerateResult.code 应与 source 相同")
        assertEquals(program.expressionLineFields, program.lineMap, "GenerateResult.lineMap 应与字段相同")
    }

    // ------------------------------------------------------------------ 音乐时间轴与五线谱

    /** 带休止、低音谱号、临时记号与调号的配置（golden 未覆盖的合成用例）。 */
    private fun restsAndAccidentals(): MusicConfig = MusicConfig(
        ticksPerQuarter = 480,
        notes = listOf(
            MusicNote("n1", 40, 0, 480),
            MusicNote("n2", 43, 960, 480),
            MusicNote("n3", 61, 1920, 240),
            MusicNote("n4", 66, 2160, 240),
            MusicNote("n5", 72, 2880, 960),
        ),
        overlapMode = MusicOverlapMode.Nearest,
        newNoteInterrupts = true,
        keySignatureFifths = 2,
        tempoEvents = listOf(TempoEvent(0, 500_000)),
        timeSignatureEvents = listOf(TimeSignatureEvent(0, 4, 4)),
    )

    @Test
    fun musicTimelineSegmentsMatchDart() {
        // 期望值来自 Dart `MusicTimeline.segments`（与 Dart CLI codegen 的
        // Keil 分支 musicSegments 表逐项一致）。
        val expected = listOf(
            MusicSegment(40, 500),
            MusicSegment(null, 500),
            MusicSegment(43, 500),
            MusicSegment(null, 500),
            MusicSegment(61, 250),
            MusicSegment(66, 250),
            MusicSegment(null, 500),
            MusicSegment(72, 1000),
        )
        assertEquals(expected, MusicTimeline.segments(restsAndAccidentals()))
    }

    @Test
    fun staffSongTablesMatchDart() {
        val song = buildStaffSong(restsAndAccidentals())
        assertEquals(8, song.events.size)
        assertEquals(listOf(480, 480, 480, 480, 240, 240, 480, 960), song.events.map { it.tickDuration })
        assertEquals(listOf(500, 500, 500, 500, 250, 250, 500, 1000), song.events.map { it.durationMs })
        assertEquals(listOf(40, 0, 43, 0, 61, 66, 0, 72), song.events.map { it.pitch })
        assertEquals(listOf(-2, 0, 0, 0, -2, 1, 0, 5), song.events.map { it.step })
        assertEquals(
            listOf(0x1C, 0x1C, 0x1C, 0x1C, 0x28, 0x28, 0x18, 0x0B),
            song.events.map { staffFirmwareFlags(it) },
        )
        assertEquals(2, song.keyCount)
        assertTrue(song.keyIsSharp)
        assertEquals(listOf(8, 5), song.keyStepsTreble)
        assertEquals(listOf(6, 3), song.keyStepsBass)
        assertEquals(480, song.ticksPerQuarter)
        assertEquals(4, song.timeNumerator)
        assertEquals(4, song.timeDenominator)
    }

    @Test
    fun musicFrequencyTableMatchesDart() {
        // A4 = 440Hz、C4 = 262Hz；第 0 号是单声道蜂鸣器的静音占位。
        val frequencies = (0 until 128).map { note ->
            if (note == 0) 1000 else dartRound(440.0 * Math.pow(2.0, (note - 69) / 12.0))
        }
        assertEquals(1000, frequencies[0])
        assertEquals(262, frequencies[60])
        assertEquals(440, frequencies[69])
        assertEquals(12544, frequencies[127])
        assertEquals(9, frequencies[1])
    }

    @Test
    fun emitStaffFirmwareTablesStartsLikeGolden() {
        val tables = emitStaffFirmwareTables(buildStaffSong(restsAndAccidentals()), "staff")
        assertTrue(tables.startsWith("/* ---- 五线谱显示数据（由 Pie-Block 代码生成器自动生成）---- */\n"))
        assertTrue(tables.contains("#define STAFF_EVENT_COUNT 8\n"))
        assertTrue(tables.contains("#define STAFF_GLYPH_COUNT 22\n"))
        assertTrue(tables.contains("#define STAFF_KEY_COUNT 2\n"))
        assertTrue(tables.contains("static const StaffGlyph staffGlyphDescs[] =\n{\n    {13, 27, 0},"))
        assertTrue(tables.endsWith("    &staffGlyphSet\n};\n"))
    }
}
