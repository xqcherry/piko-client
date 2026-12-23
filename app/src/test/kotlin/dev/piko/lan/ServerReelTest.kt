package dev.piko.lan

import dev.piko.shared.state.Clip
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerReelTest {
    private fun segment(duration: Long = 78_000, start: Long = 10_000): Segment {
        val file = Media("f", "p", "长片.mp4", "video", "v1", durationMs = duration)
        return Segment(Clip(file.id, file.name, file.parentId, start, duration), file)
    }

    @Test fun extendsWithoutReopeningAndRemembersTheOccurrence() {
        val entry = segment()
        assertEquals(30_000L, entry.length)
        assertEquals(WindowAction.CONTINUE, entry.observe(40_020, 78_000, false, true, false))
        assertEquals(60_000L, entry.length)
        entry.observe(44_600, 78_000, false, true, false)
        assertEquals(44_600L, entry.resumeAt)
        assertEquals(10_000L, segment().resumeAt)
        assertEquals(WindowAction.CONTINUE, entry.observe(70_000, 78_000, false, true, false))
        assertEquals(68_000L, entry.length)
        entry.observe(77_000, 78_000, false, true, false)
        assertEquals(10_000L, entry.resumeAt)
        assertEquals(WindowAction.REPLAY, entry.observe(78_000, 78_000, true, true, false))
    }

    @Test fun automaticAdvanceOverridesExtensionAndClearsTheBookmark() {
        val entry = segment()
        assertEquals(WindowAction.NEXT, entry.observe(40_001, 78_000, false, true, true))
        assertEquals(30_000L, entry.length)
        assertEquals(10_000L, entry.resumeAt)
        assertEquals(WindowAction.REPLAY, entry.observe(40_000, 78_000, false, false, false))
    }

    @Test fun shortAndUnknownDurationsUseRealEndOfFile() {
        val short = segment(3_800, 0)
        assertEquals(3_800L, short.length)
        assertEquals(WindowAction.NEXT, short.observe(3_777, 3_800, true, true, true))
        val unknown = segment(0, 0)
        assertEquals(WindowAction.CONTINUE, unknown.observe(1_000, 7_500, false, true, false))
        assertEquals(7_500L, unknown.length)
        assertEquals(WindowAction.REPLAY, unknown.observe(7_480, 7_500, true, true, false))
    }

    @Test fun scrubExpandsOnlyAtTheRightEdgeAndClampsToTheFile() {
        val entry = segment()
        assertEquals(10_000L, entry.seek(-1, extend = true))
        assertEquals(39_900L, entry.seek(29_900, extend = true))
        assertEquals(60_000L, entry.length)
        assertEquals(70_000L, entry.seek(83_000, extend = false))
        assertEquals(78_000L, entry.seek(83_000, extend = true))
    }
}
