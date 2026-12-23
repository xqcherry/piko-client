package dev.piko.lan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.piko.shared.state.Clip
import dev.piko.shared.state.ServerClipQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** null selection means the entire subtree, never the entire server. */
internal class ServerFeedRequest(val folderId: String, val title: String, val selection: List<Media>?)

internal class Segment(val clip: Clip, val file: Media)

/** Only the one producer in ServerFeed mutates this state. */
internal class ServerReel(private val api: ServerApi, private val request: ServerFeedRequest) {
    private val queue = ServerClipQueue(request.folderId)
    private val files = linkedMapOf<String, Media>()
    private var cursor: String? = null
    var segments by mutableStateOf<List<Segment>>(emptyList())
        private set
    var failure by mutableStateOf<Problem?>(null)
        private set
    var loading by mutableStateOf(true)
        private set

    suspend fun extend() {
        failure = null
        loading = true
        try {
            val page = when {
                cursor == "" -> null
                request.selection != null -> MediaPage(request.selection)
                else -> api.page(request.folderId, recursive = true, cursor = cursor.orEmpty())
            }
            if (page != null && page.nextCursor == cursor) throw ServerException(Problem.UNSUPPORTED)
            val clips = withContext(Dispatchers.Default) {
                if (page != null) {
                    page.items.forEach { file ->
                        if (!file.folder && file.size > 0 && file.id !in files) {
                            files[file.id] = file
                            queue.add(file.id, file.name, file.parentId, file.durationMs)
                        }
                    }
                    cursor = page.nextCursor
                }
                queue.take(6, collecting = !cursor.isNullOrEmpty()).map { Segment(it, files.getValue(it.fileId)) }
            }
            segments = segments + clips
        } catch (e: Exception) {
            failure = e.problem()
        } finally {
            loading = false
        }
    }

    fun trim(count: Int) {
        segments = segments.drop(count)
    }
}
