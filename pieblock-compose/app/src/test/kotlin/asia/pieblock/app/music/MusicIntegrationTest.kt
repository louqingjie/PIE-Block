package asia.pieblock.app.music

import asia.pieblock.app.platform.SettingsStore
import asia.pieblock.app.platform.WindowSettings
import asia.pieblock.app.shell.AppController
import asia.pieblock.core.codegen.CodeGenerator
import asia.pieblock.core.codegen.CodegenException
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.ProjectKind
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.model.TempoEvent
import asia.pieblock.core.music.MusicTimeline
import asia.pieblock.core.music.buildStaffSong
import asia.pieblock.core.music.musicEditorData
import asia.pieblock.core.music.staffFrame
import asia.pieblock.core.validation.ProjectValidator
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * 音乐页与其它模块的接线测试：
 * - 编辑提交 → `AppController.updateConfig` → 撤销/重做；
 * - 检查页复用 `core-validation`；
 * - 代码页复用 `core-codegen` 音乐分支；
 * - 派生数据（裁决/谱面/帧）来自 `core-music`。
 */
class MusicIntegrationTest {
    private val tempDirectory: Path = createTempDirectory("pieblock-music-test")

    @AfterTest
    fun cleanup() {
        tempDirectory.toFile().deleteRecursively()
    }

    private fun validConfig(): MusicConfig = MusicConfig(
        ticksPerQuarter = 480,
        trackName = "test",
        notes = listOf(
            MusicNote("a", 60, 0, 480),
            MusicNote("b", 62, 480, 480),
            MusicNote("c", 64, 960, 960),
        ),
        tempoEvents = listOf(TempoEvent(0, 500_000)),
        timeSignatureEvents = listOf(TimeSignatureEvent(0, 4, 4)),
    )

    @Test
    fun `commit edit writes through controller and supports undo redo`() = runBlocking {
        val controller = AppController(
            this,
            settingsStore = SettingsStore(tempDirectory.resolve("settings.json")),
        )
        assertTrue(controller.createProject(tempDirectory.resolve("music.pieproj"), ProjectKind.Music))
        val editor = MusicEditorState()
        val initial = assertNotNull(controller.state.document?.musicConfig)
        assertEquals(0, initial.notes.size)

        val withNote = initial.copy(
            notes = listOf(MusicNote("n1", 60, 0, 480)),
        )
        assertTrue(commitMusicConfig(editor, controller, withNote))
        assertEquals(1, assertNotNull(controller.state.document?.musicConfig).notes.size)
        assertTrue(editor.undoHistory.canUndo)

        // 相同配置不重复记录历史。
        assertFalse(commitMusicConfig(editor, controller, withNote))
        assertEquals(1, editor.undoHistory.undoCount)

        assertTrue(undoMusicEdit(editor, controller))
        assertEquals(0, assertNotNull(controller.state.document?.musicConfig).notes.size)
        assertTrue(editor.undoHistory.canRedo)

        assertTrue(redoMusicEdit(editor, controller))
        assertEquals(1, assertNotNull(controller.state.document?.musicConfig).notes.size)

        // 导入整首曲子：选区/播放头归零。
        editor.selectedIds = setOf("n1")
        editor.playheadTick = 480
        replaceMusicConfig(editor, controller, validConfig())
        assertEquals(3, assertNotNull(controller.state.document?.musicConfig).notes.size)
        assertTrue(editor.selectedIds.isEmpty())
        assertEquals(0, editor.playheadTick)

        controller.shutdown(WindowSettings())
        assertNull(controller.state.error)
    }

    @Test
    fun `validation reuses core validation rules`() {
        val valid = validConfig()
        val result = ProjectValidator.validate(valid)
        assertTrue(result.ok, "合法音乐配置应无问题：${result.issues}")
        assertEquals(0, result.errorCount)

        val empty = MusicConfig()
        val invalid = ProjectValidator.validate(empty)
        assertTrue(invalid.hasErrors)
        assertEquals("至少添加一个音符", invalid.issues.first().message)
        assertEquals("music.notes", invalid.issues.first().fieldPath)

        val overlap = MusicConfig(
            notes = listOf(
                MusicNote("a", 60, 0, 960),
                MusicNote("b", 64, 480, 960),
            ),
            tempoEvents = listOf(TempoEvent(0, 500_000)),
            timeSignatureEvents = listOf(TimeSignatureEvent(0, 4, 4)),
        )
        val overlapResult = ProjectValidator.validate(overlap)
        assertFalse(overlapResult.hasErrors)
        assertEquals(1, overlapResult.issues.size)
        assertTrue(overlapResult.issues.single().message.contains("处音符重叠"))
    }

    @Test
    fun `code page reuses music codegen branch`() {
        val program = CodeGenerator.generateProgram(validConfig())
        assertTrue(program.source.contains("MUSIC_BUZZER_CH"))
        assertTrue(program.source.contains("Music_PlayOnce"))
        assertTrue(program.source.contains("musicFrequencies"))
        assertTrue(program.source.contains("musicSegments"))
        assertTrue(program.source.contains("staffPitches"))
        assertTrue(program.source.startsWith("// MIDI 单音音乐代码"))
        assertTrue(program.source.endsWith("\n"))
        assertTrue(program.expressionLineFields.isEmpty())

        val invalid = assertFailsWith<CodegenException> {
            CodeGenerator.generate(MusicConfig())
        }
        assertTrue(invalid.message.orEmpty().contains("至少添加一个音符"))
    }

    @Test
    fun `derived data comes from core music`() {
        val config = validConfig()
        val data = musicEditorData(config)
        assertEquals(3, data.noteCoverages.size)
        assertTrue(data.noteCoverages.all { it.span != null && !it.isSilent })
        assertEquals(0, data.overlapCount)
        assertTrue(data.segments.isNotEmpty())
        assertEquals(data.segments.sumOf { it.durationMs }, data.totalDurationMs)
        // 0–480 / 480–960 / 960–1920 tick：120BPM 下共 4 个四分音符 = 2000ms。
        assertEquals(2000, data.totalDurationMs)

        val staffSong = buildStaffSong(config)
        assertEquals(3, staffSong.events.size)
        val frame = staffFrame(staffSong, 0)
        assertEquals(0, frame.index)
        assertEquals(3, frame.eventXs.size)
        assertEquals(frame.cursorX, frame.eventXs[0])
        assertEquals(staffSong.events.first().tickDuration, frame.currentEvent.tickDuration)
    }

    @Test
    fun `editor state mirrors config after external changes`() {
        val editor = MusicEditorState()
        val config = validConfig()
        editor.snapDivisor = 4
        assertEquals(120, editor.snapTicks(config))
        editor.selectAll(config)
        assertEquals(setOf("a", "b", "c"), editor.selectedIds)

        // 外部删掉一个音符后选区会被修剪。
        editor.pruneSelection(config.copy(notes = config.notes.drop(1)))
        assertEquals(setOf("b", "c"), editor.selectedIds)

        editor.playheadTick = 99_999
        editor.clampPlayhead(config)
        assertTrue(editor.playheadTick <= MusicEdit.timelineTicks(config))

        editor.viewportWidth = 400f
        editor.viewportHeight = 200f
        editor.panX = 10_000f
        editor.panY = 10_000f
        val metrics = editor.metrics(config, 18f)
        editor.clampScroll(config, metrics)
        assertTrue(editor.panX <= metrics.contentWidth(config))
        assertTrue(editor.panY <= metrics.contentHeight)

        assertNull(editor.midiTrackChoice)
        assertEquals(MusicTab.Roll, editor.tab)
        assertEquals(MusicTool.Select, editor.tool)
        assertFalse(editor.undoHistory.canUndo)
    }
}
