package dev.piko.shared.state

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ServerClipQueueTest {
    @Test
    fun shortFilesStartAtZeroAndCopiesHaveIndividualPlaybackLifetimes() {
        val q = ServerClipQueue("root", Random(17))
        assertTrue(q.take(5).isEmpty())
        q.add("short", "短片", "root", 5800)
        q.add("short", "重复", "root", 300000)
        val clips = q.take(5)
        assertEquals(5, clips.map { it.occurrence }.distinct().size)
        assertTrue(clips.all { it.name == "短片" && it.startMs == 0L })
    }

    @Test
    fun keepsLongClipsInsideDurationAndAvoidsRecentlyShownSections() {
        val q = ServerClipQueue("root", Random(27))
        q.add("single", "长片", "sub", 900_000)
        val clips = q.take(20)
        assertEquals(20, clips.size)
        assertTrue(clips.all { it.startMs >= 90_000 && it.startMs + CLIP_LENGTH_MS <= 765_000 })
        assertTrue(clips.zipWithNext().all { (a, b) -> abs(a.startMs - b.startMs) >= CLIP_LENGTH_MS })
    }

    @Test
    fun paginationOnlyPicksFreshFilesUntilEnumerationFinishes() {
        val q = ServerClipQueue("root", Random(5))
        q.add("a", "一", "root", 90_000)
        assertEquals(listOf("a"), q.take(3, collecting = true).map { it.fileId })
        assertTrue(q.take(3, collecting = true).isEmpty())
        q.add("b", "二", "nested", 30_000)
        assertEquals(listOf("b"), q.take(3, collecting = true).map { it.fileId })
        val feed = q.take(10) + q.take(10)
        assertTrue(feed.zipWithNext().all { (a, b) -> a.fileId != b.fileId })
        assertTrue(feed.any { it.parentId == "nested" })
    }

    @Test
    fun selectedScopeAndServersCannotLeakIntoEachOther() {
        val one = ServerClipQueue("same", Random(3))
        val two = ServerClipQueue("same", Random(3))
        one.add("selected", "Server A", "same", 60_000)
        one.add("selected-two", "Server A", "same", 2000)
        two.add("selected", "Server B", "same", 4000)
        repeat(25) {
            val chosen = one.take(4)
            assertEquals(setOf("selected", "selected-two"), chosen.map { it.fileId }.toSet())
            assertTrue(chosen.all { it.name == "Server A" })
            val other = two.take(4)
            assertTrue(other.all { it.name == "Server B" && it.startMs == 0L })
            assertNotEquals(chosen.first().videoDurationMs, other.first().videoDurationMs)
        }
    }
}
