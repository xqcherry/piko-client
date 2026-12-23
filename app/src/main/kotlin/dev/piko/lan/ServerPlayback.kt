package dev.piko.lan

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.piko.shared.media.player.PlaybackBackendEvent
import dev.piko.shared.media.player.PlaybackTarget
import dev.piko.shared.media.proxy.PikoMediaProxy
import dev.piko.shared.media.proxy.ProxyStream
import dev.piko.ui.LocalPikoServices
import dev.piko.ui.platform.LocalPikoPlatform
import dev.piko.ui.screens.player.MpvPlaybackBackend
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One decoder and one loopback proxy per player, including an entire vertical feed. */
internal class ServerPlayback(
    private val media: ServerMedia,
    val backend: MpvPlaybackBackend,
) : AutoCloseable {
    private val proxy = PikoMediaProxy()
    private val serial = Mutex()
    private var stream: ProxyStream? = null
    private var closed = false
    private var foreground = false
    private var wantsPlay = true
    private var active by mutableStateOf<Any?>(null)
    fun showing(identity: Any): Boolean = active == identity
    var ready by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var issue by mutableStateOf<Problem?>(null)
        private set
    var attempt by mutableIntStateOf(0)
        private set
    private var retryFrom: Long? = null

    fun retry() {
        retryFrom = if (ready && !ended) backend.positionMillis else null
        attempt++
    }

    fun seek(ms: Long) {
        ended = false
        backend.seekTo(ms.coerceAtLeast(0))
    }

    fun play() {
        if (ended) seek(0)
        wantsPlay = true
        if (foreground) backend.play()
    }

    fun pause() {
        wantsPlay = false
        backend.pause()
    }

    fun toggle() {
        if (backend.isPlaying && !ended) pause() else play()
    }

    fun foreground(value: Boolean) {
        foreground = value
        if (!value) backend.pause() else if (wantsPlay && !ended && stream != null) backend.play()
    }

    // A new page cannot call open until cancellation has drained the previous page.
    suspend fun show(identity: Any, item: Media, start: Long) = serial.withLock {
        if (closed) return@withLock
        ready = false
        issue = null
        ended = false
        wantsPlay = true
        val from = if (active == identity) retryFrom ?: start else start
        active = identity
        retryFrom = null
        try {
            if (item.size <= 0) throw ServerException(Problem.UNSUPPORTED)
            val source = ServerByteSource(media, item)
            val registered = proxy.register(source, item.name)
            stream = registered
            coroutineScope {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    backend.events.collect { event ->
                        when (event) {
                            PlaybackBackendEvent.Ready -> {
                                ready = true
                                if (!foreground || !wantsPlay) backend.pause()
                            }
                            PlaybackBackendEvent.Ended -> if (ready) {
                                ended = true
                                pause()
                            }
                            is PlaybackBackendEvent.Error -> {
                                issue = source.failure.value ?: Problem.UNSUPPORTED
                                pause()
                            }
                        }
                    }
                }
                // A dropped loopback read can be mistaken for EOF by a native demuxer.
                // Report the actual transport error; never advance past that page as if it ended.
                launch {
                    issue = source.failure.filterNotNull().first()
                    pause()
                }
                launch {
                    delay(22_000)
                    if (!ready && issue == null) {
                        issue = source.failure.value ?: Problem.OFFLINE
                        pause()
                    }
                }
                backend.open(PlaybackTarget.Url(registered.url), from, playWhenReady = foreground)
                awaitCancellation()
            }
        } catch (e: Exception) {
            issue = e.problem()
        } finally {
            withContext(NonCancellable) {
                val old = stream
                try {
                    if (!closed) backend.beginStop()
                    old?.withdrawTransport()
                    if (!closed) backend.stopAndAwaitIdle()
                } finally {
                    old?.close()
                    stream = null
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        backend.stop()
        stream?.withdrawTransport()
        stream?.close()
        stream = null
        backend.release()
        proxy.close()
    }
}

@Composable
internal fun rememberPlayback(media: ServerMedia, feed: Boolean = false): ServerPlayback {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val preferences = LocalPikoServices.current.preferences
    val platform = LocalPikoPlatform.current
    val player = remember(media, feed) {
        val settings = preferences.currentSnapshot
        ServerPlayback(
            media,
            MpvPlaybackBackend(
                context.applicationContext,
                // Keep the 8 MiB preview budget and accurate seeking for the whole swipe session.
                preview = feed,
                hardwareDecoding = settings.hardwareDecoding,
                // Avoid stale intermediate framebuffers when TextureView changes aspect ratio.
                gpuCompatMode = feed || platform.videoRenderCompatMode?.enabled?.value == true,
                initialSubtitleStyle = settings.subtitleStyle,
            ),
        )
    }
    DisposableEffect(player) { onDispose { player.close() } }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.foreground(false)
                Lifecycle.Event.ON_RESUME -> player.foreground(true)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.foreground(false)
        }
    }
    val playing = player.backend.isPlaying
    DisposableEffect(player, playing, view) {
        val previous = view.keepScreenOn
        val audio = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener { change ->
                if (change < 0) player.pause()
            }.build()
        if (playing) {
            view.keepScreenOn = true
            audio?.requestAudioFocus(request)
        }
        onDispose {
            view.keepScreenOn = previous
            if (playing) audio?.abandonAudioFocusRequest(request)
        }
    }
    return player
}

@Composable
internal fun ServerPlayback.Load(item: Media, start: Long, identity: Any) {
    LaunchedEffect(this, identity, attempt) { show(identity, item, start) }
}
