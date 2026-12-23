package dev.piko.lan

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.piko.shared.i18n.tr
import dev.piko.shared.state.CLIP_LENGTH_MS
import dev.piko.ui.components.FullScreenLoading
import dev.piko.ui.components.PikoEmptyState
import dev.piko.ui.components.PikoErrorState
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.components.TooltipIconButton
import dev.piko.ui.format.formatDurationMillis
import dev.piko.ui.screens.player.MpvVideoSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

@Composable
internal fun ServerFeed(
    media: ServerMedia,
    history: SharedPreferences,
    request: ServerFeedRequest,
    onBack: () -> Unit,
) {
    val reel = remember(media, request) { ServerReel(media.api, request) }
    val pager = rememberPagerState { reel.segments.size }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(reel, retry) {
        snapshotFlow { pager.settledPage to pager.isScrollInProgress }.collect { (page, scrolling) ->
            if (!scrolling) {
                if (page > 64) {
                    // Retain the last 48 clips and their exact time ranges for backward swipes.
                    reel.trim(page - 48)
                    pager.requestScrollToPage(48)
                }
                if (reel.segments.lastIndex - pager.settledPage <= 3) reel.extend()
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
    var full by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    val end = minOf(
        clip.startMs + CLIP_LENGTH_MS,
        clip.videoDurationMs.takeIf { it > 0 } ?: Long.MAX_VALUE,
    )
    player.Load(segment.file, clip.startMs, clip.occurrence)
    LaunchedEffect(player, muted) { backend.setVolume(if (muted) 0f else 1f) }

    // Never start another player. At most one speculative head and tail (1 MiB total)
    // are fetched after a settled page has produced a frame. A gesture cancels its HTTP call.
    val owner = LocalLifecycleOwner.current
    val next = reel.segments.getOrNull(current + 1)?.file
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

    fun leaveMovie() {
        full = false
        backend.setSpeed(1f)
        if (player.ended || backend.positionMillis !in clip.startMs until end) player.seek(clip.startMs)
        player.play()
    }

    BackHandler(enabled = full) { leaveMovie() }
    LaunchedEffect(clip.occurrence, full, player.attempt, retry) {
        if (full) return@LaunchedEffect
        snapshotFlow {
            player.showing(clip.occurrence) && player.ready && player.issue == null &&
                (player.ended || backend.positionMillis >= end) && !pager.isScrollInProgress
        }.first { it }
        player.pause()
        snapshotFlow { reel.segments.lastIndex > current || reel.failure != null }.first { it }
        if (!pager.isScrollInProgress && pager.settledPage == current && current < reel.segments.lastIndex) {
            pager.animateScrollToPage(current + 1)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The same TextureView stays attached while the pager moves. Neighbours only show
        // a poster; starting a second decoder during the gesture causes overlapping audio.
        MpvVideoSurface(
            backend,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = if (full) 0f else (current - pager.currentPage - pager.currentPageOffsetFraction) * size.height
            },
            useTextureView = true,
        )
        if (full) {
            MovieControls(player, segment.file, history, ::leaveMovie)
        } else {
            VerticalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { reel.segments[it].clip.occurrence },
                beyondViewportPageCount = 1,
            ) { page ->
                val entry = reel.segments[page]
                val active = page == current
                Box(Modifier.fillMaxSize()) {
                    if (!active || !player.showing(clip.occurrence) || !player.ready) {
                        ServerThumbnail(media, entry.file, Modifier.fillMaxSize(), scale = ContentScale.Fit)
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    }
                    if (active) {
                        Box(
                            Modifier.fillMaxSize().clickable(
                                enabled = player.ready && player.issue == null,
                                onClickLabel = playLabel(backend.isPlaying),
                                interactionSource = null,
                                indication = null,
                                onClick = player::toggle,
                            ),
                        )
                        PlaybackStatus(player, showPaused = true)
                        ClipFooter(
                            player, segment, end, muted,
                            onMute = { muted = !muted },
                            onFull = {
                                full = true
                                muted = false
                                if (player.ended) player.seek(0)
                                player.play()
                            },
                        )
                        if (current == reel.segments.lastIndex && reel.failure != null) {
                            FilledTonalButton(
                                onClick = { retry++ },
                                modifier = Modifier.align(Alignment.Center).padding(top = 150.dp),
                            ) { Text(retryText()) }
                        }
                    }
                }
            }
            MovieHeader(request.title, onBack)
        }
    }
}

@Composable
private fun BoxScope.ClipFooter(
    player: ServerPlayback,
    segment: Segment,
    end: Long,
    muted: Boolean,
    onMute: () -> Unit,
    onFull: () -> Unit,
) {
    val clip = segment.clip
    Column(
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
            .safeDrawingPadding().padding(start = 20.dp, top = 44.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    clip.name.substringBeforeLast('.'), color = Color.White, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val duration = if (clip.videoDurationMs > 0) " / " + formatDurationMillis(clip.videoDurationMs) else ""
                Text(
                    formatDurationMillis(clip.startMs) + " – " + formatDurationMillis(end) + duration,
                    color = Color.White.copy(alpha = 0.83f), style = MaterialTheme.typography.labelMedium,
                )
            }
            TooltipIconButton(
                icon = if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                label = if (muted) tr("取消静音", "Unmute", "ミュート解除", "음소거 해제", "取消靜音")
                    else tr("静音", "Mute", "ミュート", "음소거", "靜音"),
                onClick = onMute, tint = Color.White,
            )
            FilledTonalButton(onClick = onFull, enabled = player.ready && player.issue == null) {
                Text(tr("看全片", "Full video", "全編再生", "전체 영상", "看完整影片"))
            }
        }
        LinearProgressIndicator(
            progress = {
                ((player.backend.positionMillis - clip.startMs).toFloat() / (end - clip.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
            },
            modifier = Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.35f),
        )
    }
}
