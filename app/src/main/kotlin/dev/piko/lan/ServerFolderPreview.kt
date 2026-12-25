package dev.piko.lan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private sealed interface PreviewLoad {
    data object Loading : PreviewLoad
    data class Ready(val bitmap: ImageBitmap) : PreviewLoad
    data object Failed : PreviewLoad
}

/**
 * A folder card's contents preview. Up to four direct child thumbnails are loaded lazily;
 * when there is nothing to show, the caller's normal icon is kept.
 */
@Composable
internal fun ServerFolderPreview(
    media: ServerMedia,
    previews: List<MediaPreview>,
    modifier: Modifier = Modifier,
    fallbackIcon: ImageVector = Icons.Outlined.Folder,
    iconSize: Dp = 30.dp,
) {
    val states = remember(media, previews) {
        previews.map { mutableStateOf<PreviewLoad>(PreviewLoad.Loading) }
    }
    val allFailed = previews.isNotEmpty() && states.all { it.value is PreviewLoad.Failed }
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        when {
            previews.isEmpty() || allFailed -> Icon(
                fallbackIcon,
                null,
                Modifier.size(iconSize),
                tint = MaterialTheme.colorScheme.primary,
            )
            previews.size == 1 -> PreviewCell(media, previews[0], states[0], Modifier.fillMaxSize())
            else -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (row in 0 until 2) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (column in 0 until 2) {
                            val index = row * 2 + column
                            if (index < previews.size) {
                                PreviewCell(
                                    media,
                                    previews[index],
                                    states[index],
                                    Modifier.weight(1f).fillMaxHeight(),
                                )
                            } else {
                                Box(
                                    Modifier.weight(1f).fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewCell(
    media: ServerMedia,
    preview: MediaPreview,
    state: MutableState<PreviewLoad>,
    modifier: Modifier,
) {
    LaunchedEffect(media, preview) {
        if (state.value is PreviewLoad.Ready) return@LaunchedEffect
        state.value = PreviewLoad.Loading
        state.value = try {
            media.preview(preview)?.let { PreviewLoad.Ready(it) } ?: PreviewLoad.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PreviewLoad.Failed
        }
    }
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        val current = state.value
        if (current is PreviewLoad.Ready) {
            Image(current.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
