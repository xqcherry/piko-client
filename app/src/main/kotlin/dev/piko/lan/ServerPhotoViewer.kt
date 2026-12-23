package dev.piko.lan

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.github.panpf.zoomimage.CoilZoomAsyncImage
import com.github.panpf.zoomimage.rememberCoilZoomState
import com.github.panpf.zoomimage.subsampling.TileState
import com.github.panpf.zoomimage.util.Logger
import dev.piko.ui.components.MediaLoadingIndicator
import dev.piko.ui.platform.LocalPikoPlatform
import dev.piko.ui.screens.player.PlayerTheme
import kotlinx.coroutines.awaitCancellation
import java.io.File

/** Use the same ZoomImage gestures and tiled decoder as ImageViewer, without a cloud
 * FileStat, network fetcher, download task or singleton image cache. */
@Composable
internal fun ServerPhotoViewer(media: ServerMedia, album: ServerAlbum, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val loader = remember(media) {
        ImageLoader.Builder(context)
            .diskCache(null)
            .memoryCache(null)
            .components {
                if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory())
                else add(GifDecoder.Factory())
            }
            .build()
    }
    DisposableEffect(loader) { onDispose { loader.shutdown() } }
    LocalPikoPlatform.current.HideSystemBars()
    val pager = rememberPagerState(initialPage = album.initialIndex) { album.images.size }
    var controls by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(album, retry) {
        snapshotFlow { pager.settledPage }.collect { page ->
            while (album.hasMore && album.images.lastIndex - page <= 2) {
                album.extend(media.api)
                if (album.problem != null) break
            }
        }
    }
    PlayerTheme {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pager,
                key = { album.images[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val file = album.images[page]
                // At most one active original. Precomposed neighbours use small covers only.
                if (page == pager.settledPage) {
                    OriginalPhoto(media, loader, file) { controls = !controls }
                } else {
                    ServerThumbnail(media, file, Modifier.fillMaxSize(), scale = ContentScale.Fit)
                }
            }
            if (controls) {
                val file = album.images[pager.currentPage]
                val counter = when {
                    album.hasMore -> "${pager.currentPage + 1} / ${album.images.size}+"
                    album.images.size > 1 -> "${pager.currentPage + 1} / ${album.images.size}"
                    else -> null
                }
                MovieHeader(file.name, onBack, counter)
            }
            if (album.problem != null && pager.currentPage == album.images.lastIndex) {
                FilledTonalButton(
                    onClick = { retry++ },
                    modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
                ) { Text(retryText()) }
            }
        }
    }
}

@Composable
private fun OriginalPhoto(media: ServerMedia, loader: ImageLoader, item: Media, onTap: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var attempt by remember { mutableIntStateOf(0) }
    key(item.cacheKey, attempt) {
        var file by remember { mutableStateOf<File?>(null) }
        var ready by remember { mutableStateOf(false) }
        var issue by remember { mutableStateOf<Problem?>(null) }
        LaunchedEffect(media) {
            try {
                media.api.withOriginal(item, context.cacheDir) {
                    file = it
                    awaitCancellation()
                }
            } catch (e: Exception) {
                issue = e.problem()
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!ready) ServerThumbnail(media, item, Modifier.fillMaxSize(), scale = ContentScale.Fit)
            val problem = issue
            if (problem != null) {
                Column(
                    Modifier.padding(24.dp).background(Color.Black.copy(alpha = 0.78f), MaterialTheme.shapes.large).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(problem.message(), color = Color.White)
                    FilledTonalButton(onClick = { attempt++ }) { Text(retryText()) }
                }
                return@Box
            }
            file?.let { local ->
                val zoom = rememberCoilZoomState(logLevel = Logger.Level.Assert)
                LaunchedEffect(zoom) {
                    zoom.subsampling.setDisabledTileImageCache(true)
                    zoom.subsampling.setDisabledBackgroundTiles(true)
                    snapshotFlow { zoom.subsampling.foregroundTiles.any { it.state == TileState.STATE_ERROR } }
                        .collect { if (it) issue = Problem.IMAGE }
                }
                val request = remember(local) {
                    ImageRequest.Builder(context).data(local)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .networkCachePolicy(CachePolicy.DISABLED)
                        .build()
                }
                CoilZoomAsyncImage(
                    model = request,
                    imageLoader = loader,
                    contentDescription = item.name,
                    zoomState = zoom,
                    scrollBar = null,
                    onTap = { onTap() },
                    onSuccess = { ready = true },
                    onError = { issue = Problem.IMAGE },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!ready) MediaLoadingIndicator()
        }
    }
}
