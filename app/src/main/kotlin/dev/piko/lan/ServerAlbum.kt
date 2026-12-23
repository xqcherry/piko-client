package dev.piko.lan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/** A private photo cursor. Page past the last loaded picture, not the last video on the
 * mixed page. The folder has its own cursor and scroll position when we return. */
internal class ServerAlbum(folder: ServerFolder, selected: Media) {
    private val folderId = folder.id
    private val recursive = folder.recursive
    val images = mutableStateListOf<Media>().apply { addAll(folder.files.filter { it.image }) }
    val initialIndex = images.indexOfFirst { it.id == selected.id }.also { require(it >= 0) }
    private val ids = images.mapTo(hashSetOf()) { it.id }
    private var cursor by mutableStateOf(if (folder.cursor == "") "" else images.last().id)
    val hasMore: Boolean get() = cursor.isNotEmpty()
    var problem by mutableStateOf<Problem?>(null)
        private set

    suspend fun extend(api: ServerApi) {
        if (!hasMore) return
        problem = null
        try {
            val result = api.page(folderId, recursive, cursor, MediaFilter.IMAGES)
            if (result.nextCursor == cursor) throw ServerException(Problem.UNSUPPORTED)
            images.addAll(result.items.filter { it.image && ids.add(it.id) })
            cursor = result.nextCursor
        } catch (e: Exception) {
            problem = e.problem()
        }
    }
}

/** No filenames, addresses, credentials, or cross-server cache keys on disk.
 * A process killed by Android can leave one private file behind. Sweep it on next use. */
private object PhotoStaging {
    private var swept = false

    @Synchronized
    fun create(cacheDir: File, item: Media): File {
        val dir = File(cacheDir, "lan-viewer")
        if (!dir.isDirectory && !dir.mkdirs()) throw ServerException(Problem.STORAGE)
        if (!swept) {
            dir.listFiles()?.forEach { if (it.isFile) it.delete() }
            swept = true
        }
        val suffix = item.name.substringAfterLast('.').lowercase()
        if (suffix !in setOf("jpg", "jpeg", "png", "webp", "gif")) throw ServerException(Problem.IMAGE)
        return File.createTempFile("view-", ".$suffix", dir)
    }
}

internal suspend fun ServerApi.withOriginal(item: Media, cacheDir: File, display: suspend (File) -> Unit) {
    var staged: File? = null
    try {
        withContext(Dispatchers.IO) { staged = PhotoStaging.create(cacheDir, item) }
        val file = checkNotNull(staged)
        original(item, file)
        display(file)
    } finally {
        withContext(NonCancellable + Dispatchers.IO) { staged?.delete() }
    }
}
