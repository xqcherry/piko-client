package dev.piko.lan

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.piko.shared.media.proxy.ProxyByteSource
import dev.piko.shared.media.proxy.ProxyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** One instance per open server. Nothing is written to the cloud playback or image cache. */
internal class ServerMedia(val api: ServerApi) : AutoCloseable {
    private val covers = object : LruCache<String, ImageBitmap>(18 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val thumbnails = Semaphore(3)
    private val transfers = Semaphore(3)
    private val blocks = LruCache<String, ByteArray>(24)
    private val locks = Array(12) { Mutex() }

    fun clearCovers() = covers.evictAll()

    private suspend fun cover(key: String, fetch: suspend () -> ByteArray): ImageBitmap? {
        if (api.revoked.value) throw ServerException(Problem.REVOKED)
        covers.get(key)?.let { return it }
        return thumbnails.withPermit {
            covers.get(key)?.let { return@withPermit it }
            val bytes = fetch()
            withContext(Dispatchers.Default) {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (options.outWidth !in 1..1024 || options.outHeight !in 1..1024) return@withContext null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also {
                    covers.put(key, it)
                }
            }
        }
    }

    suspend fun cover(item: Media): ImageBitmap? = cover(item.cacheKey) { api.thumbnail(item) }

    suspend fun preview(preview: MediaPreview): ImageBitmap? =
        cover("${preview.id}:${preview.version}") { api.thumbnail(preview.id, preview.version) }

    suspend fun block(item: Media, start: Long): ByteArray {
        if (api.revoked.value) throw ServerException(Problem.REVOKED)
        val key = "${item.cacheKey}:$start"
        blocks.get(key)?.let { return it }
        return locks[(key.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            blocks.get(key) ?: transfers.withPermit {
                val length = minOf(BLOCK_BYTES.toLong(), item.size - start).toInt()
                api.range(item, start, length).also { blocks.put(key, it) }
            }
        }
    }

    suspend fun warm(item: Media) {
        if (item.size <= 0) return
        try {
            block(item, 0)
            if (item.size > BLOCK_BYTES) block(item, (item.size - 1) / BLOCK_BYTES * BLOCK_BYTES)
        } catch (_: IOException) {
            // Speculative. Foreground requests own retry and user feedback.
        }
    }

    override fun close() {
        api.close()
        blocks.evictAll()
        covers.evictAll()
    }
}

/** One read cursor per libmpv request. Each network operation is a bounded authenticated Range.
 * The native player sees only a random PikoMediaProxy loopback URL, never the device token.
 */
internal class ServerByteSource(
    private val media: ServerMedia,
    private val item: Media,
) : ProxyByteSource {
    val failure = MutableStateFlow<Problem?>(null)
    override val size = item.size
    private val closed = AtomicBoolean()
    private val readers = ConcurrentHashMap.newKeySet<Reader>()

    override suspend fun openReader(): ProxyReader {
        val reader = Reader()
        readers.add(reader)
        if (closed.get()) {
            reader.close()
            throw CancellationException("Server media closed")
        }
        return reader
    }

    override fun close() {
        closed.set(true)
        readers.forEach { it.close() }
    }

    private inner class Reader : ProxyReader {
        override var position = 0L
            private set
        private val stopped = AtomicBoolean()
        private val reading = AtomicReference<Job?>()

        override suspend fun seekTo(position: Long) {
            this.position = position.coerceIn(0, size)
        }

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int = coroutineScope {
            if (length == 0) return@coroutineScope 0
            if (position >= size) return@coroutineScope -1
            reading.set(coroutineContext.job)
            try {
                if (stopped.get() || closed.get()) throw CancellationException("Closed")
                val start = position / BLOCK_BYTES * BLOCK_BYTES
                val bytes = try {
                    media.block(item, start)
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    if (!stopped.get() && !closed.get()) failure.value = e.problem()
                    throw e
                }
                val from = (position - start).toInt()
                val count = minOf(length, bytes.size - from)
                bytes.copyInto(buffer, offset, from, from + count)
                position += count
                count
            } finally {
                reading.set(null)
            }
        }

        override fun close() {
            stopped.set(true)
            reading.getAndSet(null)?.cancel()
            readers.remove(this)
        }
    }
}
