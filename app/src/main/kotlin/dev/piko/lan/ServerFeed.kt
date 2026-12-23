package dev.piko.lan

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.piko.data.auth.PlayerGestureDefaults
import dev.piko.shared.i18n.tr
import dev.piko.ui.LocalPikoServices
import dev.piko.ui.components.FullScreenLoading
import dev.piko.ui.components.PikoEmptyState
import dev.piko.ui.components.PikoErrorState
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.platform.LocalPikoPlatform
import dev.piko.ui.screens.clips.ClipFeedOverlay
import dev.piko.ui.screens.clips.ClipTouchLayer
import dev.piko.ui.screens.player.MpvVideoSurface
import dev.piko.ui.screens.player.PlayerTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun containingFolderText() =
    tr("所在目录", "Folder", "フォルダ", "파일 위치", "所在目錄")

@Composable
internal fun ServerFeed(
    media: ServerMedia,
    history: SharedPreferences,
    reel: ServerReel,
    onBack: () -> Unit,
    onLocate: (Media) -> Unit,
) {
    val pager = rememberPagerState(initialPage = reel.page) { reel.segments.size }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(reel, retry) {
        snapshotFlow { pager.settledPage to pager.isScrollInProgress }.collect { (page, scrolling) ->
            if (!scrolling) {
                reel.page = page
                if (page > 64) {
                    // Discard the old bookmarks together with their clips, not in an unbounded map.
                    reel.trim(page - 48)
                    pager.requestScrollToPage(48)
                }
                if (reel.segments.lastIndex - reel.page <= 3) reel.extend()
            }
        }
    }
    val current = pager.settledPage
    val segment = reel.segments.getOrNull(current)
    if (segment == null) {
        PikoScaffold(topBar = { PikoTopBar(clipsText(), onBackClick = onBack) }) { insets ->
            val modifier = Modifier.fillMaxSize().padding(insets)
            when {
                reel.loading -> FullScreenLoading(modifier)
                reel.failure != null -> PikoErrorState(reel.failure!!.message(), { retry++ }, modifier)
                else -> PikoEmptyState(
                    tr("当前范围没有视频", "No videos in this selection", "この範囲に動画がありません", "선택한 범위에 동영상이 없습니다", "目前範圍沒有影片"),
                    modifier,
                )
            }
        }
        return
    }

    val player = rememberPlayback(media, feed = true)
    val backend = player.backend
    val clip = segment.clip
    val chrome = reel.chrome
    val platform = LocalPikoPlatform.current
    val lock = platform.rememberLandscapeLock()
    val prefs = LocalPikoServices.current.preferences
    val extend by prefs.clipAutoExtendFlow.collectAsState(initial = true)
    val boostSpeed by prefs.playerBoostSpeedFlow.collectAsState(initial = PlayerGestureDefaults.BOOST_SPEED)
    val step by prefs.playerSeekStepSecondsFlow.collectAsState(initial = PlayerGestureDefaults.SEEK_STEP_SECONDS)
    var full by remember { mutableStateOf(false) }
    var returnTo by remember(segment) { mutableStateOf<Long?>(null) }
    var boosting by remember(segment) { mutableStateOf(false) }
    var waiting by remember(segment) { mutableStateOf(false) }
    val ready = player.showing(clip.occurrence) && player.ready && player.issue == null
    val starKey = "star:${segment.file.id}"
    var starred by remember(clip) { mutableStateOf(history.getBoolean(starKey, false)) }
    fun setStar(value: Boolean) {
        starred = value
        history.edit().apply { if (value) putBoolean(starKey, true) else remove(starKey) }.apply()
    }

    player.Load(segment.file, segment.resumeAt, clip.occurrence)
    LaunchedEffect(lock, chrome.landscape, full) {
        if (chrome.landscape && !full) lock?.lock() else lock?.release()
    }
    platform.HideSystemBars()
    LaunchedEffect(player, chrome.muted, chrome.volume, full) {
        backend.setVolume(if (full) 1f else if (chrome.muted) 0f else chrome.volume)
    }
    if (boosting && !full) {
        DisposableEffect(player, segment, boostSpeed) {
            backend.setSpeed(boostSpeed)
            onDispose { backend.setSpeed(1f) }
        }
    }
    fun close() {
        when {
            full -> full = false
            chrome.immersive -> chrome.immersive = false
            chrome.landscape -> chrome.landscape = false
            else -> onBack()
        }
    }
    BackHandler { close() }

    // MovieControls saves the movie clock on disposal. Only afterwards restore the feed clock.
    LaunchedEffect(player, full, segment, extend, chrome.autoAdvance, ready) {
        if (full || !ready) return@LaunchedEffect
        returnTo?.let { position ->
            backend.setSpeed(1f)
            player.seek(position)
            player.play()
            returnTo = null
        }
        if (waiting && !chrome.autoAdvance) {
            waiting = false
            if (!player.ended) player.play()
        }
        snapshotFlow {
            if (pager.isScrollInProgress) null
            else Triple(backend.positionMillis, backend.durationMillis, player.ended)
        }.collect { sample ->
            if (sample == null) return@collect
            val (position, duration, ended) = sample
            when (segment.observe(position, duration, ended, extend, chrome.autoAdvance)) {
                WindowAction.CONTINUE -> Unit
                WindowAction.REPLAY -> {
                    player.seek(clip.startMs)
                    player.play()
                }
                WindowAction.NEXT -> {
                    waiting = true
                    player.pause()
                    // Never turn to an empty page. A retry of the list request wakes this wait.
                    snapshotFlow { !waiting || reel.segments.lastIndex > current || pager.isScrollInProgress }.first { it }
                    if (waiting && !pager.isScrollInProgress && pager.settledPage == current) {
                        pager.animateScrollToPage(current + 1)
                    }
                    waiting = false
                }
            }
        }
    }

    val next = reel.segments.getOrNull(current + 1)?.file
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, player, clip.occurrence, next, full) {
        if (next == null || full || next.id == segment.file.id) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                !pager.isScrollInProgress && player.showing(clip.occurrence) &&
                    player.ready && player.issue == null && backend.isPlaying
            }.collectLatest { play ->
                if (play) {
                    delay(250)
                    media.warm(next)
                }
            }
        }
    }

    val scope = rememberCoroutineScope()
    fun move(delta: Int) {
        if (!pager.isScrollInProgress) scope.launch { pager.animateScrollToPage(current + delta) }
    }
    fun toggle() {
        if (!ready) return
        if (player.ended || waiting) {
            waiting = false
            player.seek(clip.startMs)
        }
        player.toggle()
    }

    PlayerTheme {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // One persistent TextureView and one audio source. Only the picture moves with a swipe.
            FeedVideo(media, player, segment.file, pager, current, full)
            if (full) {
                MovieControls(player, segment.file, history, ::close)
                return@Box
            }
            VerticalPager(
                state = pager, modifier = Modifier.fillMaxSize(),
                key = { reel.segments[it].clip.occurrence }, beyondViewportPageCount = 1,
            ) { page ->
                val entry = reel.segments[page]
                Box(Modifier.fillMaxSize()) {
                    if (page != current || !ready) {
                        ServerThumbnail(media, entry.file, Modifier.fillMaxSize(), scale = ContentScale.Fit)
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    }
                    if (page == current) {
                        ClipTouchLayer(
                            state = chrome,
                            paused = !backend.isPlaying,
                            onTogglePause = ::toggle,
                            onStar = { setStar(true) },
                            onBoost = { boosting = it && ready && backend.isPlaying },
                        )
                        PlaybackStatus(player)
                        if (next == null && reel.failure != null) {
                            FilledTonalButton(
                                onClick = { retry++ },
                                modifier = Modifier.align(Alignment.Center).padding(top = 150.dp),
                            ) { Text(retryText()) }
                        }
                    }
                }
            }
            ClipFeedOverlay(
                state = chrome,
                title = reel.title,
                clip = clip,
                folderName = segment.file.parentName.takeIf { clip.parentId != reel.folderId },
                locateLabel = containingFolderText(),
                starred = starred,
                paused = ready && !backend.isPlaying && !backend.isBuffering && !player.ended,
                boostSpeed = boostSpeed.takeIf { boosting },
                lengthMillis = segment.length,
                position = {
                    if (ready) (backend.positionMillis - clip.startMs).coerceIn(0, segment.length) else segment.offset
                },
                buffered = {
                    if (ready) (backend.bufferedPositionMillis - clip.startMs).coerceIn(0, segment.length) else 0L
                },
                seekStepMillis = step * 1000L,
                onSeek = {
                    if (ready) {
                        player.seek(segment.seek(it, extend && !chrome.autoAdvance))
                        if (waiting) player.play()
                        waiting = false
                    }
                },
                onTogglePause = ::toggle,
                onToggleStar = { setStar(!starred) },
                onPlayFull = {
                    if (ready) {
                        lock?.release()
                        boosting = false
                        returnTo = if (player.ended) clip.startMs else backend.positionMillis
                        full = true
                        player.play()
                    }
                },
                onLocate = {
                    player.pause()
                    reel.page = current
                    onLocate(segment.file)
                },
                onPrevious = if (current > 0) ({ move(-1) }) else null,
                onNext = if (next != null) ({ move(1) }) else null,
                onClose = ::close,
                canRotate = lock != null,
            )
        }
    }
}

@Composable
private fun BoxScope.FeedVideo(
    media: ServerMedia,
    player: ServerPlayback,
    file: Media,
    pager: PagerState,
    current: Int,
    full: Boolean,
) {
    val fit = !full && file.width > 0 && file.height > 0
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            translationY = if (full) 0f else (current - pager.currentPage - pager.currentPageOffsetFraction) * size.height
        },
        contentAlignment = Alignment.Center,
    ) {
        if (fit) {
            // The server URL must never enter the cloud Coil loader or its disk cache.
            ServerThumbnail(media, file, Modifier.fillMaxSize().blur(28.dp))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
        MpvVideoSurface(
            player.backend,
            modifier = if (fit) Modifier.aspectRatio(file.width.toFloat() / file.height) else Modifier.fillMaxSize(),
            useTextureView = true,
        )
    }
}
