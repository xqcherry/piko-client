package dev.piko.lan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFavoritesTest {
    private val library = FolderCrumb("library-id", "家庭媒体")
    private val nested = FolderCrumb("folder-id", "旅行")
    private val favorite = FavoriteFolder(
        folderId = "folder-id",
        name = "旅行",
        libraryId = "library-id",
        crumbs = listOf(library, nested),
    )

    @Test
    fun preservesOrderAndDeduplicates() {
        val second = favorite.copy(folderId = "other-folder", name = "电影", crumbs = listOf(library, FolderCrumb("other-folder", "电影")))
        var items = ServerFavoritesCodec.add(emptyList(), favorite)
        items = ServerFavoritesCodec.add(items, second)
        items = ServerFavoritesCodec.add(items, second.copy(name = "其他"))
        assertEquals(listOf("folder-id", "other-folder"), items.map { it.folderId })
        items = ServerFavoritesCodec.remove(items, "folder-id")
        assertEquals(listOf("other-folder"), items.map { it.folderId })
    }

    @Test
    fun roundTripsAndFiltersInvalidStoredValues() {
        val encoded = ServerFavoritesCodec.encode(listOf(favorite))
        assertEquals(listOf(favorite), ServerFavoritesCodec.decode(encoded))
        assertTrue(ServerFavoritesCodec.decode("not json").isEmpty())
        assertTrue(
            ServerFavoritesCodec.decode(
                """[{"folderId":"bad id","name":"x","libraryId":"library-id","crumbs":[]}]""",
            ).isEmpty(),
        )
        val invalid = favorite.copy(crumbs = listOf(library, nested.copy(name = "")))
        assertTrue(ServerFavoritesCodec.decode(ServerFavoritesCodec.encode(listOf(invalid))).isEmpty())
        assertTrue(ServerFavoritesCodec.decode("""[{"folderId":"f","name":"x","libraryId":"l","crumbs":[{"id":"l","name":"root"},{"id":"f","name":"x"}]}]""").size == 1)
    }

    @Test
    fun updatesNameAndCrumbsById() {
        val updated = favorite.copy(
            name = "新名字",
            crumbs = listOf(library.copy(name = "新共享名"), FolderCrumb("folder-id", "新名字")),
        )
        assertEquals(listOf(updated), ServerFavoritesCodec.update(listOf(favorite), updated))
    }
}
