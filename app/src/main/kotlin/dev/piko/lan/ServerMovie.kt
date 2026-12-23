package dev.piko.lan

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.ui.components.CompactProgressIndicator
import dev.piko.ui.components.TooltipIconButton
import dev.piko.ui.format.formatDurationMillis
import dev.piko.ui.format.formatPlaybackSpeed
import dev.piko.ui.screens.player.MpvVideoSurface
import kotlinx.coroutines.delay

@Composable
internal fun ServerMovie(media: ServerMedia, history: SharedPreferences, item: Media, onBack: () -> Unit) {
    val player = rememberPlayback(media)
    val start = remember(item.cacheKey) { history.getLong(item.cacheKey, 0L) }
    player.Load(item, start, item.cacheKey)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        MpvVideoSurface(player.backend, Modifier.fillMaxSize())
        MovieControls(player, item, history, onBack)
    }
}

/** Clip previews do not overwrite progress; history starts when entering full playback. */
@Composable
internal fun BoxScope.MovieControls(player: ServerPlayback, item: Media, history: SharedPreferences, onBack: () -> Unit) {
    val backend = player.backend
    fun save() {
        if (!player.ready || player.issue != null) return
        val position = backend.positionMillis
        val duration = backend.durationMillis
        val edit = history.edit()
        if (player.ended || position < 2000 || (duration > 0 && position + 3000 >= duration)) edit.remove(item.cacheKey)
        else edit.putLong(item.cacheKey, position)
        edit.apply()
    }
    DisposableEffect(item.cacheKey, player) { onDispose { save() } }
    LaunchedEffect(player, item.cacheKey) {
        while (true) {
            delay(5000)
            save()
        }
    }
    var visible by remember { mutableStateOf(true) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    val playing = backend.isPlaying && !player.ended
    LaunchedEffect(visible, playing, seeking != null) {
        if (visible && playing && seeking == null) {
            delay(4000)
            visible = false
        }
    }
    Box(Modifier.fillMaxSize().pointerInput(player) {
        detectTapGestures(
            onTap = { visible = !visible },
            onDoubleTap = { player.toggle(); visible = true },
        )
    })
    PlaybackStatus(player)
    if (visible || !playing || player.issue != null) {
        MovieHeader(item.name, onBack)
        val duration = backend.durationMillis.takeIf { it > 0 } ?: item.durationMs
        val position = seeking?.let { (it * duration).toLong() } ?: backend.positionMillis
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                .safeDrawingPadding().padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            val slider = rememberSliderState()
            slider.value = seeking ?: (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
            Slider(
                state = slider,
                onValueChange = { seeking = it },
                onValueChangeFinished = {
                    seeking?.let { player.seek((it * duration).toLong()) }
                    seeking = null
                },
                enabled = duration > 0 && player.ready && player.issue == null,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val icon = if (player.ended) Icons.Outlined.Replay else if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow
                TooltipIconButton(
                    icon = icon, label = playLabel(playing), onClick = player::toggle,
                    enabled = player.ready && player.issue == null, tint = Color.White,
                )
                Text(
                    formatDurationMillis(position) + " / " + formatDurationMillis(duration),
                    color = Color.White, style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    backend.setSpeed(when (backend.speed) {
                        1f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2f
                        2f -> 0.75f
                        else -> 1f
                    })
                }) { Text(formatPlaybackSpeed(backend.speed) + "×", color = Color.White) }
            }
        }
    }
}

internal fun playLabel(playing: Boolean) =
    if (playing) tr("暂停", "Pause", "一時停止", "일시중지", "暫停")
    else tr("播放", "Play", "再生", "재생", "播放")

@Composable
internal fun BoxScope.MovieHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.76f), Color.Transparent)))
            .safeDrawingPadding().padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TooltipIconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("返回", "Back", "戻る", "뒤로", "返回"), onBack, tint = Color.White)
        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun BoxScope.PlaybackStatus(player: ServerPlayback, showPaused: Boolean = false) {
    val issue = player.issue
    when {
        issue != null -> Column(
            Modifier.align(Alignment.Center).padding(24.dp)
                .background(Color.Black.copy(alpha = 0.74f), MaterialTheme.shapes.large).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(issue.message(), color = Color.White, textAlign = TextAlign.Center)
            FilledTonalButton(onClick = player::retry) { Text(retryText()) }
        }
        !player.ready || player.backend.isBuffering ->
            CompactProgressIndicator(Modifier.align(Alignment.Center), size = 38.dp, color = Color.White)
        showPaused && !player.backend.isPlaying ->
            Icon(Icons.Filled.PlayArrow, null, Modifier.align(Alignment.Center).size(64.dp), tint = Color.White)
    }
}
