package dev.piko.shared.state

import kotlin.random.Random

/**
 * A single local-server feed. No account manager, cloud FileStat, playback history or
 * transcoding service is required. The caller decides the scope before adding any files.
 * All calls are serialized by the feed producer, off the UI thread.
 */
class ServerClipQueue(
    private val rootId: String,
    private val random: Random = Random.Default,
) {
    private class Source(val file: Clip, val candidate: FeedCandidate) {
        var recentStarts: List<Long> = emptyList()
    }

    private val sources = linkedMapOf<String, Source>()
    private val counts = mutableMapOf<String, Int>()
    private val recent = ArrayDeque<FeedCandidate>()

    fun add(fileId: String, name: String, parentId: String, durationMs: Long) {
        if (fileId.isBlank() || fileId in sources) return
        val file = Clip(fileId, name, parentId, 0, durationMs.coerceAtLeast(0))
        val candidate = FeedCandidate(
            id = fileId, folder = parentId, work = fileId, content = fileId,
            atRoot = parentId == rootId, original = true,
        )
        sources[fileId] = Source(file, candidate)
    }

    /** During enumeration do not repeat a video instead of waiting for the next page. */
    fun take(limit: Int, collecting: Boolean = false): List<Clip> {
        require(limit in 0..32)
        if (limit == 0 || sources.isEmpty()) return emptyList()
        val pool = sources.values.map { it.candidate }
        val result = ArrayList<Clip>(limit)
        while (result.size < limit) {
            val picks = selectFeedCandidates(
                pool = pool, queued = emptyList(), watched = recent, counts = counts,
                collecting = collecting, limit = limit - result.size, random = random,
            )
            if (picks.isEmpty()) break
            for (candidate in picks) {
                val source = sources.getValue(candidate.id)
                val start = chooseClipStart(source.file.videoDurationMs, source.recentStarts, random)
                result += source.file.copy(startMs = start, occurrence = random.nextLong())
                source.recentStarts = source.recentStarts.takeLast(4) + start
                counts[candidate.content] = counts.getOrElse(candidate.content) { 0 } + 1
                recent.addLast(candidate)
                if (recent.size > 50) recent.removeFirst()
            }
        }
        return result
    }
}
