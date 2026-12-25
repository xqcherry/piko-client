package dev.piko.lan

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class FavoriteFolder(
    val folderId: String,
    val name: String,
    val libraryId: String,
    val crumbs: List<FolderCrumb>,
)

internal object ServerFavoritesCodec {
    private const val MAX_FAVORITES = 200
    private val idPattern = Regex("[a-zA-Z0-9_-]{1,64}")

    fun decode(raw: String): List<FavoriteFolder> {
        if (raw.isBlank()) return emptyList()
        val decoded = runCatching {
            serverJson.decodeFromString<List<FavoriteFolder>>(raw)
        }.getOrNull() ?: return emptyList()
        return decoded.filter(::valid).distinctBy { it.folderId }.take(MAX_FAVORITES)
    }

    fun encode(items: List<FavoriteFolder>): String =
        serverJson.encodeToString(items.distinctBy { it.folderId })

    fun add(items: List<FavoriteFolder>, favorite: FavoriteFolder): List<FavoriteFolder> =
        if (items.any { it.folderId == favorite.folderId }) items else (items + favorite).take(MAX_FAVORITES)

    fun remove(items: List<FavoriteFolder>, folderId: String): List<FavoriteFolder> =
        items.filterNot { it.folderId == folderId }

    fun update(items: List<FavoriteFolder>, updated: FavoriteFolder): List<FavoriteFolder> =
        items.map { if (it.folderId == updated.folderId) updated else it }

    private fun valid(favorite: FavoriteFolder): Boolean {
        if (!favorite.folderId.matches(idPattern) || !favorite.libraryId.matches(idPattern) ||
            favorite.name.isBlank() || favorite.name.length > 1024 ||
            favorite.crumbs.isEmpty() || favorite.crumbs.size > 256 ||
            favorite.crumbs.first().id != favorite.libraryId ||
            favorite.crumbs.last().id != favorite.folderId
        ) return false
        return favorite.crumbs.all {
            it.id.matches(idPattern) && it.name.isNotBlank() && it.name.length <= 1024
        }
    }
}

/** Per-server local storage. Folder names and IDs never leave the device. */
internal class ServerFavoritesStore(private val prefs: SharedPreferences) {
    suspend fun load(): List<FavoriteFolder> = withContext(Dispatchers.IO) {
        ServerFavoritesCodec.decode(prefs.getString(KEY, "").orEmpty())
    }

    suspend fun save(items: List<FavoriteFolder>) {
        withContext(Dispatchers.IO) {
            if (!prefs.edit().putString(KEY, ServerFavoritesCodec.encode(items)).commit()) {
                throw ServerException(Problem.STORAGE)
            }
        }
    }

    private companion object {
        const val KEY = "folders"
    }
}
