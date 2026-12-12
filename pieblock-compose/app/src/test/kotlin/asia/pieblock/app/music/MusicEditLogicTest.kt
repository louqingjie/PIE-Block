package asia.pieblock.app.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.TimeSignatureEvent
import asia.pieblock.core.model.TempoEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 卷帘纯逻辑测试：吸附/时间换算、几何映射、音符增删改、选择/剪贴板、
 * 网格排布、视窗跟随与撤销栈。
 *
 * 这些都是页面手势直接调用的函数，覆盖它们等价于覆盖「拖拽/缩放/多选/复制粘贴」
 * 的计算核心，无需启动 Compose 渲染。
 */
class MusicEditLogicTest {
    private fun config(
        notes: List<MusicNote> = emptyList(),
        ticksPerQuarter: Int = 480,
        tempoEvents: List<TempoEvent> = listOf(TempoEvent(0, 500_000)),
        meters: List<TimeSignatureEvent> = listOf(TimeSignatureEvent(0, 4, 4)),
    ): MusicConfig = MusicConfig(
        ticksPerQuarter = ticksPerQuarter,
        notes = notes,
        tempoEvents = tempoEvents,
        timeSignatureEvents = meters,
    )

    private fun note(id: String, pitch: Int, start: Int, duration: Int) =
        MusicNote(id = id, pitch = pitch, startTick = start, durationTicks = duration)

    // ------------------------------------------------------------------
    // 吸附
    // ------------------------------------------------------------------

    @Test
    fun snapTicksFollowsDivisor() {
        val cfg = config()
        assertEquals(1, MusicEdit.snapTicks(cfg, 0))
        assertEquals(480, MusicEdit.snapTicks(cfg, 1))
        assertEquals(240, MusicEdit.snapTicks(cfg, 2))
        assertEquals(120, MusicEdit.snapTicks(cfg, 4))
        assertEquals(80, MusicEdit.snapTicks(cfg, 6))
        assertEquals(60, MusicEdit.snapTicks(cfg, 8))
        // 分母大于 PPQ 时至少保留 1 tick 的格。
        assertEquals(1, MusicEdit.snapTicks(config(ticksPerQuarter = 4), 8))
    }

    @Test
    fun snapTickRoundsToNearestGrid() {
        assertEquals(0, MusicEdit.snapTick(0, 120))
        assertEquals(0, MusicEdit.snapTick(59, 120))
        assertEquals(120, MusicEdit.snapTick(60, 120))
        assertEquals(120, MusicEdit.snapTick(121, 120))
        assertEquals(240, MusicEdit.snapTick(200, 120))
        assertEquals(0, MusicEdit.snapTick(-40, 120))
        assertEquals(7, MusicEdit.snapTick(7, 1))
    }

    @Test
    fun timelineTicksAlwaysCoversSixteenQuartersPlusTail() {
        assertEquals(480 * 16, MusicEdit.timelineTicks(config()))
        assertEquals(
            480 * 16,
            MusicEdit.timelineTicks(config(listOf(note("a", 60, 0, 480)))),
        )
        val long = config(listOf(note("a", 60, 9000, 480)))
        assertEquals(9000 + 480 + 480 * 4, MusicEdit.timelineTicks(long))
    }

    @Test
    fun tickAtMillisUsesTempoMap() {
        val cfg = config(
            tempoEvents = listOf(TempoEvent(0, 500_000), TempoEvent(480, 250_000)),
        )
        assertEquals(0, MusicEdit.tickAtMillis(cfg, 0))
        assertEquals(480, MusicEdit.tickAtMillis(cfg, 500))
        // 第二个四分音符（tick 480–960）只要 250ms。
        assertEquals(960, MusicEdit.tickAtMillis(cfg, 750))
        assertEquals(7680, MusicEdit.tickAtMillis(cfg, 10_000))
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    @Test
    fun tickPixelRoundTripAndPitchRows() {
        val m = MusicRollMetrics(
            ticksPerQuarter = 480,
            pixelsPerQuarter = 120f,
            rowHeight = 18f,
        )
        assertEquals(0f, m.xOfTick(0))
        assertEquals(120f, m.xOfTick(480))
        assertEquals(480, m.tickAtX(120f))
        assertEquals(240, m.tickAtX(60f))
        assertEquals(0f, m.yOfPitch(127))
        assertEquals((127 - 60) * 18f, m.yOfPitch(60))
        assertEquals(127, m.pitchAtY(0f))
        assertEquals(127, m.pitchAtY(-100f))
        assertEquals(1, m.pitchAtY(126f * 18f))
        assertEquals(1, m.pitchAtY(10_000f))
        assertEquals(127 * 18f, m.contentHeight)
    }

    @Test
    fun noteBodyUsesMinimumWidthAndRowInset() {
        val m = MusicRollMetrics(480, 120f, 18f)
        val short = m.bodyOf(note("a", 60, 0, 1))
        assertEquals(0f, short.left)
        assertEquals((127 - 60) * 18f + 1f, short.top)
        assertEquals(MusicRollMetrics.MIN_NOTE_WIDTH, short.width)
        assertEquals(16f, short.height)
        val quarter = m.bodyOf(note("b", 64, 480, 480))
        assertEquals(120f, quarter.left)
        assertEquals(120f, quarter.width)
    }

    @Test
    fun resizeZoneKeepsShortNotesDraggable() {
        val wide = MusicNoteBody(0f, 0f, 120f, 16f)
        assertEquals(10f, MusicEdit.resizeZoneWidth(wide))
        val short = MusicNoteBody(0f, 0f, 8f, 16f)
        assertEquals(3f, MusicEdit.resizeZoneWidth(short))
        val mid = MusicNoteBody(0f, 0f, 20f, 16f)
        assertEquals(5f, MusicEdit.resizeZoneWidth(mid))
    }

    @Test
    fun hitTestPrefersLastDrawnNote() {
        val cfg = config(
            listOf(
                note("first", 60, 0, 480),
                note("second", 60, 0, 480),
            ),
        )
        val m = MusicRollMetrics(480, 120f, 18f)
        val body = m.bodyOf(cfg.notes.first())
        val hit = MusicEdit.hitTest(cfg, m, body.left + 4f, body.top + 4f)
        assertEquals("second", hit?.id)
        assertNull(MusicEdit.hitTest(cfg, m, 500f, 500f))
    }

    // ------------------------------------------------------------------
    // 音符编辑
    // ------------------------------------------------------------------

    @Test
    fun addNoteClampsPitchAndTick() {
        val next = MusicEdit.addNote(config(), pitch = 200, startTick = -20, durationTicks = 0, id = "n1")
        assertEquals(1, next.notes.size)
        assertEquals(127, next.notes.single().pitch)
        assertEquals(0, next.notes.single().startTick)
        assertEquals(1, next.notes.single().durationTicks)
        assertEquals("n1", next.notes.single().id)
    }

    @Test
    fun deleteAndReplaceNotes() {
        val cfg = config(listOf(note("a", 60, 0, 480), note("b", 62, 480, 480)))
        val deleted = MusicEdit.deleteNotes(cfg, setOf("a"))
        assertEquals(listOf("b"), deleted.notes.map { it.id })
        assertEquals(cfg, MusicEdit.deleteNotes(cfg, emptySet()))
        assertEquals(cfg, MusicEdit.deleteNotes(cfg, setOf("missing")))

        val replaced = MusicEdit.replaceNote(cfg, note("b", 70, 960, 240))
        assertEquals(70, replaced.notes.first { it.id == "b" }.pitch)
        assertEquals(cfg, MusicEdit.replaceNote(cfg, note("missing", 70, 0, 1)))
    }

    @Test
    fun resizeNoteNeverGoesBelowOneTick() {
        val cfg = config(listOf(note("a", 60, 0, 480)))
        val shrunk = MusicEdit.resizeNote(cfg, "a", 120)
        assertEquals(120, shrunk.notes.single().durationTicks)
        assertEquals(1, MusicEdit.resizeNote(cfg, "a", -5).notes.single().durationTicks)
        assertEquals(cfg, MusicEdit.resizeNote(cfg, "a", 480))
        assertEquals(cfg, MusicEdit.resizeNote(cfg, "missing", 240))
    }

    @Test
    fun moveClampsDeltaToPitchAndTickBounds() {
        val originals = listOf(note("a", 60, 120, 480), note("b", 64, 480, 480))
        assertEquals(-120, MusicEdit.clampTickDelta(originals, -300))
        assertEquals(300, MusicEdit.clampTickDelta(originals, 300))
        assertEquals(63, MusicEdit.clampPitchDelta(originals, 100))
        assertEquals(-59, MusicEdit.clampPitchDelta(originals, -100))
        assertEquals(5, MusicEdit.clampPitchDelta(emptyList(), 5))
    }

    @Test
    fun moveNotesOnlyMovesOriginalsAndKeepsDuration() {
        val cfg = config(
            listOf(note("a", 60, 120, 480), note("b", 64, 480, 240)),
        )
        val moved = MusicEdit.moveNotes(
            cfg,
            originals = mapOf("a" to cfg.notes[0]),
            deltaTick = 240,
            deltaPitch = 2,
        )
        assertEquals(360, moved.notes[0].startTick)
        assertEquals(62, moved.notes[0].pitch)
        assertEquals(480, moved.notes[0].durationTicks)
        assertEquals(cfg.notes[1], moved.notes[1])
        assertEquals(cfg, MusicEdit.moveNotes(cfg, emptyMap(), 100, 100))
        assertEquals(cfg, MusicEdit.moveNotes(cfg, mapOf("a" to cfg.notes[0]), 0, 0))
    }

    @Test
    fun moveNotesStopsAtPitchBounds() {
        val cfg = config(listOf(note("a", 126, 0, 480)))
        val up = MusicEdit.moveNotes(cfg, mapOf("a" to cfg.notes[0]), 0, 10)
        assertEquals(127, up.notes.single().pitch)
        val down = MusicEdit.moveNotes(cfg, mapOf("a" to cfg.notes[0]), 0, -200)
        assertEquals(1, down.notes.single().pitch)
    }

    @Test
    fun moveNotesNeverMakesStartNegative() {
        val cfg = config(listOf(note("a", 60, 120, 480)))
        val left = MusicEdit.moveNotes(cfg, mapOf("a" to cfg.notes[0]), -1000, 0)
        assertEquals(0, left.notes.single().startTick)
    }

    // ------------------------------------------------------------------
    // 选择 / 剪贴板
    // ------------------------------------------------------------------

    @Test
    fun clipboardNormalizesToEarliestTickAndStableSort() {
        val cfg = config(
            listOf(
                note("a", 60, 480, 480),
                note("b", 72, 0, 240),
                note("c", 64, 0, 480),
            ),
        )
        val clip = MusicEdit.normalizedClipboard(cfg, setOf("a", "b", "c"))
        assertEquals(listOf("b", "c", "a"), clip.map { it.id })
        assertEquals(listOf(0, 0, 480), clip.map { it.startTick })
        assertEquals(emptyList(), MusicEdit.normalizedClipboard(cfg, emptySet()))
    }

    @Test
    fun pasteOffsetsFromPlayheadAndKeepsRelativeTicks() {
        val cfg = config(listOf(note("a", 60, 0, 480)))
        val clipboard = listOf(
            note("x", 60, 0, 240),
            note("y", 64, 240, 240),
        )
        val result = MusicEdit.paste(cfg, clipboard, baseTick = 960, idPrefix = "p")
        assertEquals(3, result.config.notes.size)
        assertEquals(listOf("p0", "p1"), result.pasted.map { it.id })
        assertEquals(listOf(960, 1200), result.pasted.map { it.startTick })
        assertEquals(listOf(60, 64), result.pasted.map { it.pitch })
        assertEquals(cfg, MusicEdit.paste(cfg, emptyList(), 960, "p").config)
        // 负起点会被夹到 0。
        val atZero = MusicEdit.paste(cfg, clipboard, baseTick = -50, idPrefix = "q")
        assertEquals(0, atZero.pasted.first().startTick)
    }

    @Test
    fun selectAllAndPruneSelection() {
        val cfg = config(listOf(note("a", 60, 0, 480), note("b", 62, 0, 480)))
        assertEquals(setOf("a", "b"), MusicEdit.allNoteIds(cfg))
        assertEquals(setOf("a"), MusicEdit.pruneSelection(setOf("a", "gone"), cfg))
        val untouched = setOf("a", "b")
        assertTrue(MusicEdit.pruneSelection(untouched, cfg) === untouched)
        assertEquals(emptySet(), MusicEdit.pruneSelection(emptySet(), cfg))
    }

    @Test
    fun marqueeSelectionUsesOverlap() {
        val cfg = config(
            listOf(
                note("low", 40, 0, 480),
                note("high", 100, 960, 480),
            ),
        )
        val m = MusicRollMetrics(480, 120f, 18f)
        val highBody = m.bodyOf(cfg.notes[1])
        val rect = MusicContentRect.between(
            highBody.left,
            highBody.top,
            highBody.right,
            highBody.bottom,
        )
        assertEquals(setOf("high"), MusicEdit.notesInRect(cfg, m, rect))
        val all = MusicContentRect.between(-100f, -100f, 5000f, 5000f)
        assertEquals(setOf("low", "high"), MusicEdit.notesInRect(cfg, m, all))
        assertEquals(emptySet(), MusicEdit.notesInRect(cfg, m, MusicContentRect.between(0f, 0f, 0f, 0f)))
        assertEquals(
            setOf("high"),
            MusicEdit.rectForNotes(cfg, m, setOf("high"))?.let { rect2 ->
                MusicEdit.notesInRect(cfg, m, rect2)
            },
        )
    }

    // ------------------------------------------------------------------
    // 时间轴网格 / 小节号
    // ------------------------------------------------------------------

    @Test
    fun gridLinesFollowTimeSignature() {
        val lines = MusicTimelineGrid.lines(config(), upToTick = 1920)
        assertEquals(listOf(0, 480, 960, 1440, 1920), lines.map { it.tick })
        assertEquals(listOf(true, false, false, false, true), lines.map { it.bar })
        assertEquals(listOf(1, 1, 1, 1, 2), lines.map { it.barIndex })
    }

    @Test
    fun gridLinesRestartAtMeterChange() {
        val cfg = config(
            meters = listOf(
                TimeSignatureEvent(0, 2, 4),
                TimeSignatureEvent(1920, 3, 4),
            ),
        )
        val lines = MusicTimelineGrid.lines(cfg, upToTick = 2400)
        assertEquals(listOf(0, 480, 960, 1440, 1920, 2400), lines.map { it.tick })
        assertEquals(listOf(true, false, true, false, true, false), lines.map { it.bar })
    }

    @Test
    fun meterAtTickFallsBackAndFollowsEvents() {
        val cfg = config(
            meters = listOf(TimeSignatureEvent(0, 4, 4), TimeSignatureEvent(1920, 3, 4)),
        )
        assertEquals(4, MusicEdit.meterAtTick(cfg, 0).numerator)
        assertEquals(3, MusicEdit.meterAtTick(cfg, 2000).numerator)
        val empty = config(meters = emptyList())
        assertEquals(4, MusicEdit.meterAtTick(empty, 100).numerator)
    }

    @Test
    fun barTicksAndBarBeatLabels() {
        val cfg = config()
        assertEquals(1920, MusicEdit.barTicks(TimeSignatureEvent(0, 4, 4), 480))
        assertEquals(1440, MusicEdit.barTicks(TimeSignatureEvent(0, 3, 4), 480))
        assertEquals(1440, MusicEdit.barTicks(TimeSignatureEvent(0, 6, 8), 480))
        assertEquals("1:1", MusicEdit.barBeatLabel(cfg, 0))
        assertEquals("1:2", MusicEdit.barBeatLabel(cfg, 480))
        assertEquals("2:1", MusicEdit.barBeatLabel(cfg, 1920))
        assertEquals("1:2", MusicEdit.barBeatLabel(480, 4, 4, 480))

        val switching = config(
            meters = listOf(TimeSignatureEvent(0, 4, 4), TimeSignatureEvent(1920, 3, 4)),
        )
        assertEquals("2:1", MusicEdit.barBeatLabel(switching, 1920))
        assertEquals("2:2", MusicEdit.barBeatLabel(switching, 2400))
    }

    // ------------------------------------------------------------------
    // 视窗跟随
    // ------------------------------------------------------------------

    @Test
    fun followPanFixedModeDoesNotMove() {
        val pan = followPanX(
            mode = MusicViewportMode.Fixed,
            panX = 320f,
            playheadX = 1000f,
            viewportWidth = 400f,
            previousTick = 0,
            tick = 960,
            contentWidth = 4000f,
        )
        assertEquals(320f, pan)
    }

    @Test
    fun followPanPagedModeJumpsWholePages() {
        val jumped = followPanX(
            mode = MusicViewportMode.Paged,
            panX = 0f,
            playheadX = 950f,
            viewportWidth = 400f,
            previousTick = 480,
            tick = 960,
            contentWidth = 4000f,
        )
        assertEquals(800f, jumped)
        val visible = followPanX(
            mode = MusicViewportMode.Paged,
            panX = 800f,
            playheadX = 950f,
            viewportWidth = 400f,
            previousTick = 800,
            tick = 900,
            contentWidth = 4000f,
        )
        assertEquals(800f, visible)
    }

    @Test
    fun followPanPagedModeRewindsWhenLooping() {
        val looped = followPanX(
            mode = MusicViewportMode.Paged,
            panX = 2000f,
            playheadX = 100f,
            viewportWidth = 400f,
            previousTick = 4000,
            tick = 10,
            contentWidth = 4000f,
        )
        assertEquals(0f, looped)
    }

    @Test
    fun followPanAnchoredKeepsPlayheadAtThirtyPercent() {
        val anchored = followPanX(
            mode = MusicViewportMode.Anchored,
            panX = 0f,
            playheadX = 900f,
            viewportWidth = 400f,
            previousTick = 0,
            tick = 3600,
            contentWidth = 4000f,
        )
        assertEquals(900f - 120f, anchored)
        // 夹到内容两端。
        assertEquals(0f, followPanX(MusicViewportMode.Anchored, 0f, 10f, 400f, 0, 0, 4000f))
        assertEquals(
            3600f,
            followPanX(MusicViewportMode.Anchored, 0f, 4000f, 400f, 0, 100, 4000f),
        )
        // 视窗宽度为 0 时不移动。
        assertEquals(50f, followPanX(MusicViewportMode.Paged, 50f, 10f, 0f, 0, 0, 4000f))
    }

    @Test
    fun clampPanFunctions() {
        assertEquals(0f, clampPanX(-10f, 100f))
        assertEquals(100f, clampPanX(150f, 100f))
        assertEquals(0f, clampPanY(-10f, 0f))
        assertEquals(50f, clampPanY(50f, 100f))
    }

    // ------------------------------------------------------------------
    // 展示小工具
    // ------------------------------------------------------------------

    @Test
    fun formattingHelpers() {
        assertEquals("0:00", formatMillis(0))
        assertEquals("0:01", formatMillis(1000))
        assertEquals("1:01", formatMillis(61_000))
        assertEquals("0:00", formatMillis(-10))
        assertEquals("120", formatBpm(500_000))
        assertEquals("240", formatBpm(250_000))
        assertEquals("—", formatBpm(0))
    }

    @Test
    fun pitchNamesAndBlackKeys() {
        assertEquals("C4", pitchName(60))
        assertEquals("A4", pitchName(69))
        assertEquals("C#4", pitchName(61))
        assertTrue(isBlackPitch(61))
        assertFalse(isBlackPitch(60))
        assertFalse(isBlackPitch(64))
        assertTrue(isBlackPitch(70))
    }

    // ------------------------------------------------------------------
    // 撤销栈
    // ------------------------------------------------------------------

    @Test
    fun undoHistorySupportsUndoRedoAndClearsRedoOnRecord() {
        val history = MusicUndoHistory()
        val a = config(listOf(note("a", 60, 0, 480)))
        val b = config(listOf(note("a", 62, 0, 480)))
        val c = config(listOf(note("a", 64, 0, 480)))

        history.record(a)
        assertTrue(history.canUndo)
        assertEquals(1, history.undoCount)
        assertFalse(history.canRedo)

        val undo1 = history.undo(b)
        assertEquals(a, undo1)
        assertTrue(history.canRedo)
        assertEquals(1, history.redoCount)

        val redo1 = history.redo(a)
        assertEquals(b, redo1)
        assertFalse(history.canRedo)

        // 新的修改清空重做栈；此时撤销栈里是 [a, c]。
        history.record(c)
        assertEquals(2, history.undoCount)
        assertFalse(history.canRedo)

        history.clear()
        assertNull(history.undo(a))
        assertNull(history.redo(a))
    }

    @Test
    fun undoHistoryHonoursLimit() {
        val history = MusicUndoHistory(limit = 2)
        val snapshots = (0 until 5).map { index ->
            config(listOf(note("n$index", 60 + index, 0, 480)))
        }
        snapshots.forEach { history.record(it) }
        assertEquals(2, history.undoCount)
        assertEquals(listOf(snapshots[3], snapshots[4]), history.undoSnapshots())
    }

    @Test
    fun musicUndoHistoryClear() {
        val history = MusicUndoHistory()
        history.record(config())
        history.record(config())
        history.clear()
        assertEquals(0, history.undoCount)
        assertEquals(0, history.redoCount)
        assertFalse(history.canUndo)
    }
}
