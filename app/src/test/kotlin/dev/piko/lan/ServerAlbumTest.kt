package dev.piko.lan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAlbumTest {
    private val folder = Media("p", "root", "假期", "folder")
    private val first = Media("a", "p", "冬日.jpg", "image", "v1", width = 2400, height = 4000)
    private val movie = Media("b", "p", "散步.mp4", "video", "v1", size = 100)
    private val last = Media("c", "p", "日落.png", "image", "v2", width = 4400, height = 1200)

    @Test fun oldServersRemainVideoOnly() {
        val info = serverJson.decodeFromString<ServerInfo>(
            """{"serverId":"0123456789","name":"客厅","apiVersion":1}""",
        )
        assertFalse(info.supportsImages)
        val lib = serverJson.decodeFromString<Library>(
            """{"id":"l","name":"假期","videos":2,"status":"ready"}""",
        )
        assertFalse(lib.includeImages)
        assertEquals(0, lib.images)
    }

    @Test fun filtersLeaveDirectoriesReachableAndHonorAspectRatios() {
        val items = listOf(folder, first, movie, last, first.copy(kind = "unexpected"))
        assertEquals(items.take(4), items.filter(MediaFilter.ALL::accepts))
        assertEquals(listOf(folder, first, last), items.filter(MediaFilter.IMAGES::accepts))
        assertEquals(listOf(folder, movie), items.filter(MediaFilter.VIDEOS::accepts))
        assertEquals(0.6f, first.aspect, 0.001f)
        assertEquals(4400f / 1200, last.aspect, 0.001f)
    }

    @Test fun theAlbumSkipsVideosAndTheFeedSkipsImages() {
        val listing = ServerFolder("p", "假期")
        listing.files.addAll(listOf(folder, first, movie, last))
        val album = ServerAlbum(listing, last)
        assertEquals(listOf(first, last), album.images.toList())
        assertEquals(1, album.initialIndex)
        assertThrows(IllegalArgumentException::class.java) { ServerAlbum(listing, movie) }
        listing.select(first)
        assertFalse(listing.selecting)
        listing.select(movie)
        listing.select(last)
        assertEquals(listOf(movie), listing.selection.values.toList())
        listing.filterBy(MediaFilter.IMAGES)
        assertTrue(listing.files.isEmpty())
        assertFalse(listing.selecting)
        assertTrue(listing.selection.isEmpty())
        assertEquals(2, album.images.size)
    }
}
