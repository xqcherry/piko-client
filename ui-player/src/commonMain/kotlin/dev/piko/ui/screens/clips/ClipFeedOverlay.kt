package dev.piko.ui.screens.clips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwipeVertical
import androidx.compose.material.icons.outlined.SwipeVertical
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.shared.state.Clip
import dev.piko.ui.resources.Res
import dev.piko.ui.resources.player_auto_advance_off
import dev.piko.ui.resources.player_auto_advance_on
import dev.piko.ui.screens.player.CenterIndicator
import dev.piko.ui.screens.player.LocalPlayerLayoutPrefs
import dev.piko.ui.screens.player.PlayerHud
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.random.Random

/** Transient controls for a feed without a drive account or a ClipFeedSession. */
@Stable
class ClipOverlayState {
    var immersive by mutableStateOf(false)
    var autoAdvance by mutableStateOf(false)
    var landscape by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var volume by mutableFloatStateOf(1f)
}

/** Lives inside the pager, so drags still reach the pager and a hold ends on page disposal. */
@Composable
fun ClipTouchLayer(
    state: ClipOverlayState,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onStar: () -> Unit,
    onBoost: (Boolean) -> Unit,
) {
    val tap by rememberUpdatedState { if (state.immersive) state.immersive = false else onTogglePause() }
    val star by rememberUpdatedState(onStar)
    val boost by rememberUpdatedState(onBoost)
    val longPress = LocalPlayerLayoutPrefs.current.gestures.longPressSpeedEnabled
    val bursts = remember { mutableStateListOf<StarBurst>() }
    val label = when {
        state.immersive -> tr("显示控件", "Show controls", "操作ボタンを表示", "컨트롤 표시", "顯示控制項")
        paused -> tr("播放", "Play", "再生", "재생", "播放")
        else -> tr("暂停", "Pause", "一時停止", "일시중지", "暫停")
    }
    Box(
        Modifier.fillMaxSize()
            .semantics { onClick(label) { tap(); true } }
            .pointerInput(state.immersive, longPress) {
                detectTapGestures(
                    onTap = { tap() },
                    onDoubleTap = if (state.immersive) null else { at ->
                        star()
                        bursts += StarBurst(Random.nextLong(), at, Random.nextFloat() * 2 * BURST_TILT - BURST_TILT)
                    },
                    onLongPress = if (longPress) ({ boost(true) }) else null,
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            boost(false)
                        }
                    },
                )
            },
    ) {
        StarBursts(bursts) { bursts.remove(it) }
    }
}

/**
 * The same fixed chrome as ClipFeedScreen over a source-owned player. Times supplied by
 * the host are relative to the clip, not to the file. Read them only in the seek bar.
 */
@Composable
fun ClipFeedOverlay(
    state: ClipOverlayState,
    title: String,
    clip: Clip,
    folderName: String?,
    locateLabel: String,
    starred: Boolean,
    paused: Boolean,
    boostSpeed: Float?,
    lengthMillis: Long,
    position: () -> Long,
    buffered: () -> Long,
    seekStepMillis: Long,
    onSeek: (Long) -> Unit,
    onTogglePause: () -> Unit,
    onToggleStar: () -> Unit,
    onPlayFull: () -> Unit,
    onLocate: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onClose: () -> Unit,
    canRotate: Boolean,
) {
    val motion = MaterialTheme.motionScheme
    val prefs = LocalPlayerLayoutPrefs.current
    var height by remember { mutableIntStateOf(0) }
    val landscape = height > 0 && with(LocalDensity.current) { height.toDp() } < LandscapeBelowHeight
    var scrubbing by remember(clip) { mutableStateOf(false) }
    val topInset = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
    var hud by remember { mutableStateOf<CenterIndicator?>(null) }
    val advanceOn = stringResource(Res.string.player_auto_advance_on)
    val advanceOff = stringResource(Res.string.player_auto_advance_off)
    LaunchedEffect(hud) {
        if (hud != null) {
            delay(1_400)
            hud = null
        }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }) {
        AnimatedVisibility(
            visible = !state.immersive,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.defaultEffectsSpec()),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = !scrubbing,
                    enter = fadeIn(motion.fastEffectsSpec()),
                    exit = fadeOut(motion.fastEffectsSpec()),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .fillMaxHeight(if (landscape) LANDSCAPE_BOTTOM_SCRIM_FRACTION else BOTTOM_SCRIM_FRACTION)
                                .background(Brush.verticalGradient(BottomScrim)),
                        )
                        Crossfade(clip, Modifier.align(Alignment.BottomCenter), motion.defaultEffectsSpec()) { entry ->
                            ClipControls(
                                clip = entry,
                                startMs = entry.startMs,
                                folderName = folderName,
                                starred = starred,
                                onToggleStar = onToggleStar,
                                onPlayFull = onPlayFull,
                                onLocate = onLocate,
                                locateLabel = locateLabel,
                                fullLabel = tr("播放全片", "Full video", "本編を再生", "전체 재생", "播放全片"),
                                compact = false,
                                landscape = landscape,
                                paused = paused,
                                onTogglePause = onTogglePause,
                                canPrevious = onPrevious != null,
                                canNext = onNext != null,
                                onPreviousClip = onPrevious,
                                onNextClip = onNext,
                                seekStepMillis = seekStepMillis,
                                onSeekByMillis = { onSeek(position() + it) },
                            )
                        }
                    }
                }
                key(clip.occurrence) {
                    ClipProgressBar(
                        positionMillisProvider = position,
                        lengthMillis = lengthMillis,
                        bufferedPositionMillisProvider = buffered,
                        isPlaying = !paused,
                        onSeek = onSeek,
                        onScrubbingChange = { scrubbing = it },
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                    )
                }
                ClipFeedTopBar(
                    title = title,
                    muted = state.muted,
                    volume = state.volume,
                    onVolumeChange = {
                        state.volume = it.coerceIn(0f, 1f)
                        state.muted = state.volume == 0f
                    },
                    onToggleMute = {
                        if (state.muted && state.volume == 0f) state.volume = 1f
                        state.muted = !state.muted
                    },
                    onClose = onClose,
                    compact = false,
                    autoAdvance = state.autoAdvance,
                    onToggleAutoAdvance = {
                        state.autoAdvance = !state.autoAdvance
                        val label = if (state.autoAdvance) advanceOn else advanceOff
                        hud = CenterIndicator(
                            icon = if (state.autoAdvance) Icons.Filled.SwipeVertical else Icons.Outlined.SwipeVertical,
                            text = label, description = label,
                        )
                    },
                    onHideChrome = { state.immersive = true },
                    landscapeLocked = state.landscape.takeIf { canRotate },
                    onToggleLandscape = { state.landscape = !state.landscape },
                    landscapeLayout = landscape,
                    paused = paused,
                    onTogglePause = onTogglePause,
                )
            }
        }
        if (paused && !scrubbing && !state.immersive) PausedMark(false, Modifier.align(Alignment.Center))
        if (boostSpeed != null) BoostPill(boostSpeed, Modifier.align(Alignment.TopCenter).then(topInset).padding(top = 68.dp))
        PlayerHud(
            indicator = hud,
            showBackground = prefs.clipsLayout(isLandscape = landscape).showIndicatorBackground,
            modifier = Modifier.align(Alignment.TopCenter).then(topInset).padding(top = 68.dp),
        )
    }
}
