package asia.pieblock.core.music

import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.model.MusicNote
import asia.pieblock.core.model.MusicOverlapMode
import asia.pieblock.core.model.arrayOrEmpty
import asia.pieblock.core.model.asArrayOrNull
import asia.pieblock.core.model.asIntOrNull
import asia.pieblock.core.model.intOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * UI 数据快照测试：钢琴卷帘的灰色/打断显示、总时长、与 Dart 参考数据一致。
 */
class MusicEditorDataTest {
    @Test
    fun snapshotMatchesReferenceForEveryCase() {
        for ((name, config) in musicReferenceConfigs()) {
            val editor = musicEditorData(config)
            val reference = DartMusicReference.staffCase(name)
            assertEquals(reference.intOrNull("overlapCount"), editor.overlapCount, "$name: overlapCount")
            val expectedSegments = reference.arrayOrEmpty("segments").map { item ->
                val parts = item.asArrayOrNull()!!.items
                (parts[0].asIntOrNull() ?: -1) to (parts[1].asIntOrNull()!!)
            }
            assertEquals(
                expectedSegments,
                editor.segments.map { (it.pitch ?: -1) to it.durationMs },
                "$name: segments",
            )
            assertEquals(
                editor.segments.sumOf { it.durationMs },
                editor.totalDurationMs,
                "$name: 总时长 = 片段时和",
            )
            assertEquals(editor.config, config)
            assertEquals(editor.soundingSpans, MusicTimeline.soundingSpans(config))
            assertEquals(editor.staffSong, buildStaffSong(config))
            assertEquals(config.notes.size, editor.noteCoverages.size)
            // 覆盖区间必须落在音符内部，且音符的 span 与裁决结果一一对应。
            val spanIds = editor.soundingSpans.map { it.noteId }.toSet()
            for (coverage in editor.noteCoverages) {
                if (coverage.isSilent) {
                    assertFalse(coverage.note.id in spanIds, "$name: ${coverage.note.id} 不发声")
                    continue
                }
                val span = coverage.span!!
                assertTrue(coverage.note.id in spanIds)
                assertTrue(span.startTick >= coverage.note.startTick)
                assertTrue(span.endTick <= coverage.note.endTick)
                assertEquals(span.durationTicks, coverage.soundingTicks)
            }
            // staffFrame 可用；空工程没有可渲染帧。
            if (editor.staffSong.events.isNotEmpty()) {
                val frame = editor.staffFrame(0)
                assertEquals(0, frame.index)
            }
        }
    }

    @Test
    fun interruptedNoteShowsTruncatedTail() {
        val config = MusicConfig(
            notes = listOf(
                MusicNote(id = "a", pitch = 60, startTick = 0, durationTicks = 1920),
                MusicNote(id = "b", pitch = 64, startTick = 600, durationTicks = 600),
            ),
        )
        val editor = musicEditorData(config)
        assertEquals(2, editor.noteCoverages.size)
        val a = editor.noteCoverages.single { it.note.id == "a" }
        val b = editor.noteCoverages.single { it.note.id == "b" }
        assertTrue(a.isTruncated, "a 的尾巴被 b 抢占")
        assertEquals(600, a.soundingTicks)
        assertEquals(600, a.span!!.endTick)
        assertFalse(b.isTruncated)
        assertEquals(600, b.soundingTicks)
        assertEquals(1, editor.overlapCount)
        assertEquals(2, editor.segments.size)
        assertEquals(60, editor.segments[0].pitch)
        assertEquals(64, editor.segments[1].pitch)
    }

    @Test
    fun chordLoserIsSilent() {
        val config = MusicConfig(
            notes = listOf(
                MusicNote(id = "low", pitch = 60, startTick = 0, durationTicks = 480),
                MusicNote(id = "high", pitch = 67, startTick = 0, durationTicks = 480),
            ),
            overlapMode = MusicOverlapMode.Highest,
        )
        val editor = musicEditorData(config)
        val low = editor.noteCoverages.single { it.note.id == "low" }
        val high = editor.noteCoverages.single { it.note.id == "high" }
        assertTrue(low.isSilent, "和弦输家在卷帘里是灰色")
        assertNull(low.span)
        assertEquals(0, low.soundingTicks)
        assertFalse(high.isSilent)
        assertEquals(1, editor.overlapCount)
        assertEquals(1, editor.soundingSpans.size)
    }

    @Test
    fun invalidNotesNeverSoundButStayInEditorList() {
        val config = MusicConfig(
            notes = listOf(
                MusicNote(id = "bad", pitch = 0, startTick = 0, durationTicks = 480),
                MusicNote(id = "ok", pitch = 62, startTick = 0, durationTicks = 480),
            ),
        )
        val editor = musicEditorData(config)
        assertEquals(2, editor.noteCoverages.size, "UI 仍列出非法音符（由校验器提示）")
        assertTrue(editor.noteCoverages.single { it.note.id == "bad" }.isSilent)
        assertFalse(editor.noteCoverages.single { it.note.id == "ok" }.isSilent)
        assertTrue(editor.hasSoundingNotes)
    }

    @Test
    fun emptyProjectSnapshotIsEmpty() {
        val editor = musicEditorData(MusicConfig())
        assertTrue(editor.noteCoverages.isEmpty())
        assertTrue(editor.soundingSpans.isEmpty())
        assertTrue(editor.segments.isEmpty())
        assertEquals(0, editor.totalDurationMs)
        assertEquals(0, editor.overlapCount)
        assertTrue(editor.staffSong.events.isEmpty())
        assertFalse(editor.hasSoundingNotes)
    }
}
