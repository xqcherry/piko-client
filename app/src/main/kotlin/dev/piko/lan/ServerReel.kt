package dev.piko.lan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.piko.shared.state.CLIP_LENGTH_MS
import dev.piko.shared.state.Clip
import dev.piko.shared.state.ServerClipQueue
import dev.piko.shared.state.clipWindowEnded
import dev.piko.ui.screens.clips.ClipOverlayState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class WindowAction { CONTINUE, REPLAY, NEXT }

/** A revisit is by occurrence, not by file: two picks of the same video are independent. */
internal class Segment(val clip: Clip, val file: Media) {
    private var remaining = remaining(clip.videoDurationMs)
    var length by mutableLongStateOf(minOf(CLIP_LENGTH_MS, remaining))
        private set
    // Position changes at decoder frequency. Do not observe it from composition.
    var offset = 0L
        private set
    val resumeAt: Long get() = clip.startMs + offset

    private fun remaining(duration: Long): Long =
        if (duration > 0) (duration - clip.startMs).coerceAtLeast(1) else Long.MAX_VALUE

    private fun grow() {
        length += minOf(CLIP_LENGTH_MS, remaining - length)
    }

    /** Translate a drag on the clip seek bar to the one full-file clock. */
    fun seek(requested: Long, extend: Boolean): Long {
        if (extend && requested >= length - 2_000) grow()
        offset = requested.coerceIn(0, length)
        return resumeAt
    }

    fun observe(position: Long, duration: Long, ended: Boolean, extend: Boolean, advance: Boolean): WindowAction {
        if (duration > 0) {
            remaining = remaining(duration)
            if (length > remaining) length = remaining
        }
        val elapsed = (position - clip.startMs).coerceIn(0, length)
        val reached = ended || clipWindowEnded(position, clip.startMs, length, local = true, staleSlackMs = 0)
        offset = if (ended || remaining - elapsed < 5_000) 0 else elapsed
        if (!reached) return WindowAction.CONTINUE
        if (!advance && extend && !ended && length < remaining) {
            grow()
            return WindowAction.CONTINUE
        }
        offset = 0
        return if (advance) WindowAction.NEXT else WindowAction.REPLAY
    }
}

/** A null selection means the entire subtree, never the entire server. Suspended while locating a file. */
internal class ServerReel(
    private val api: ServerApi,
    val folderId: String,
    val title: String,
    private val selection: List<Media>?,
) {
    private val queue = ServerClipQueue(folderId)
    private val producer = Mutex()
    private val files = linkedMapOf<String, Media>()
    private var cursor: String? = null
    var page = 0
    val chrome = ClipOverlayState()
    var segments by mutableStateOf<List<Segment>>(emptyList())
        private set
    var failure by mutableStateOf<Problem?>(null)
        private set
    var loading by mutableStateOf(true)
        private set

    suspend fun extend() = producer.withLock {
        failure = null
        loading = true
        try {
            do {
                val result = when {
                    cursor == "" -> null
                    selection != null -> MediaPage(selection)
                    else -> api.page(folderId, recursive = true, cursor = cursor.orEmpty())
                }
                if (result != null && result.nextCursor == cursor) throw ServerException(Problem.UNSUPPORTED)
                val clips = withContext(Dispatchers.Default) {
                    if (result != null) {
                        result.items.forEach { file ->
                            if (file.kind == "video" && file.size > 0 && file.id !in files) {
                                files[file.id] = file
                                queue.add(file.id, file.name, file.parentId, file.durationMs)
                            }
                        }
                        cursor = result.nextCursor
                    }
                    queue.take(6, collecting = !cursor.isNullOrEmpty()).map { Segment(it, files.getValue(it.fileId)) }
                }
                segments = segments + clips
            } while (clips.isEmpty() && !cursor.isNullOrEmpty())
        } catch (e: Exception) {
            failure = e.problem()
        } finally {
            loading = false
        }
    }

    fun trim(count: Int) {
        segments = segments.drop(count)
        page -= count
    }
}
