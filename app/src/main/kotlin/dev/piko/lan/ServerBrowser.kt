package dev.piko.lan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.piko.shared.i18n.tr
import dev.piko.ui.components.CompactProgressIndicator
import dev.piko.ui.components.FullScreenLoading
import dev.piko.ui.components.PikoEmptyState
import dev.piko.ui.components.PikoErrorState
import dev.piko.ui.components.PikoScaffold
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.components.iconBarItem
import dev.piko.ui.format.formatDurationMillis
import kotlinx.coroutines.delay
import java.io.IOException

/** Keep the parent cursor and scroll position when opening a subfolder or a movie. */
internal class ServerFolder(val id: String, val title: String, val recursive: Boolean = false) {
    val files = mutableStateListOf<Media>()
    val list = LazyListState()
    var cursor by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<Problem?>(null)
    var epoch by mutableIntStateOf(0)
        private set

    fun refresh() {
        epoch++
        files.clear()
        cursor = null
        problem = null
    }

    suspend fun load(api: ServerApi) {
        val before = cursor
        if (before == "" || problem != null) return
        try {
            val result = api.page(id, recursive, before.orEmpty())
            if (before == result.nextCursor) throw ServerException(Problem.UNSUPPORTED)
            val ids = files.mapTo(hashSetOf()) { it.id }
            files.addAll(result.items.filter { ids.add(it.id) })
            cursor = result.nextCursor
        } catch (e: Exception) {
            problem = e.problem()
        }
    }
}

internal fun refreshText() = tr("刷新", "Refresh", "更新", "새로고침", "重新整理")

@Composable
internal fun ServerBrowser(server: SavedServer, storage: ServerStorage, onExit: () -> Unit, onPairAgain: () -> Unit) {
    val media = remember(server) { ServerMedia(ServerApi(server)) }
    val api = media.api
    val history = remember(server) { storage.history(server) }
    DisposableEffect(media) { onDispose { media.close() } }
    val path = remember { mutableStateListOf<ServerFolder>() }
    val folder = path.lastOrNull()
    val revoked by api.revoked.collectAsStateWithLifecycle()
    var libraries by remember { mutableStateOf<List<Library>?>(null) }
    var failure by remember { mutableStateOf<Problem?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Media?>(null) }

    fun back() {
        when {
            revoked -> onExit()
            playing != null -> playing = null
            path.isNotEmpty() -> path.removeAt(path.lastIndex)
            else -> onExit()
        }
    }
    BackHandler { back() }
    LaunchedEffect(api, reload) {
        failure = null
        libraries = null
        try {
            api.check(server.serverId)
            libraries = api.libraries()
        } catch (e: Exception) {
            failure = e.problem()
        }
    }
    // A cached short video may not need new byte requests. Still honor device revocation.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(api, owner, revoked) {
        if (!revoked) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (!api.revoked.value) {
                delay(10_000)
                try {
                    api.check(server.serverId)
                } catch (_: IOException) {
                    // A foreground request reports connection failures. A 401 updates api.revoked.
                }
            }
        }
    }
    if (revoked) {
        PikoScaffold(topBar = { PikoTopBar(server.name, onBackClick = onExit) }) { insets ->
            PikoEmptyState(
                title = Problem.REVOKED.message(),
                modifier = Modifier.fillMaxSize().padding(insets),
                actionText = addText(),
                onActionClick = onPairAgain,
            )
        }
        return
    }
    playing?.let { item ->
        ServerMovie(media, history, item, onBack = ::back)
        return
    }
    val libraryScroll = remember { LazyListState() }
    PikoScaffold(
        topBar = {
            PikoTopBar(
                title = folder?.title ?: server.name,
                onBackClick = ::back,
                actions = listOf(
                    iconBarItem(Icons.Outlined.Refresh, refreshText(), {
                        if (folder == null) reload++ else folder.refresh()
                    }, priority = 2),
                ),
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            when {
                folder != null -> FolderContents(
                    media = media, folder = folder,
                    onClick = { if (it.folder) path.add(ServerFolder(it.id, it.name)) else playing = it },
                )
                failure != null -> PikoErrorState(failure!!.message(), { reload++ }, Modifier.fillMaxSize())
                libraries == null -> FullScreenLoading()
                libraries!!.isEmpty() -> PikoEmptyState(
                    title = tr("电脑上还没有共享目录", "No shared folders yet", "共有フォルダがありません", "공유 폴더가 없습니다", "電腦上還沒有共用目錄"),
                    modifier = Modifier.fillMaxSize(),
                    actionText = refreshText(), onActionClick = { reload++ },
                )
                else -> LazyColumn(
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    state = libraryScroll,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(libraries.orEmpty(), key = { it.id }) { library ->
                        Surface(
                            onClick = { path.add(ServerFolder(library.id, library.name)) },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.VideoLibrary, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.padding(start = 16.dp)) {
                                    Text(library.name, style = MaterialTheme.typography.titleMedium)
                                    Text(library.details(), style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Library.details() = when (status) {
    "offline" -> tr("磁盘离线", "Drive offline", "ドライブはオフラインです", "드라이브 오프라인", "磁碟離線")
    "scanning" -> tr("正在扫描", "Scanning", "スキャン中", "스캔 중", "正在掃描")
    else -> tr("$videos 个视频", "$videos videos", "$videos 本の動画", "동영상 ${videos}개", "$videos 部影片")
}

@Composable
internal fun FolderContents(media: ServerMedia, folder: ServerFolder, onClick: (Media) -> Unit) {
    if (folder.cursor == null) {
        val issue = folder.problem
        if (issue != null) PikoErrorState(issue.message(), folder::refresh, Modifier.fillMaxSize())
        else {
            LaunchedEffect(folder, folder.epoch) { folder.load(media.api) }
            FullScreenLoading()
        }
        return
    }
    if (folder.files.isEmpty() && folder.cursor == "") {
        PikoEmptyState(
            tr("这里还没有视频", "No videos here", "動画がありません", "동영상이 없습니다", "這裡還沒有影片"),
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        state = folder.list,
        contentPadding = PaddingValues(vertical = 6.dp),
    ) {
        items(folder.files, key = { it.id }, contentType = { it.kind }) { file ->
            Row(
                Modifier.fillMaxWidth().clickable { onClick(file) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ServerThumbnail(media, file, Modifier.size(width = 104.dp, height = 64.dp).clip(MaterialTheme.shapes.medium))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!file.folder) {
                        val duration = if (file.durationMs > 0) formatDurationMillis(file.durationMs) else "—"
                        val resolution = if (file.width > 0 && file.height > 0) "    ${file.width} × ${file.height}" else ""
                        Text(duration + resolution, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (folder.cursor != "") item { PageFooter(folder, media.api) }
    }
}

@Composable
internal fun PageFooter(folder: ServerFolder, api: ServerApi) {
    val issue = folder.problem
    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
        if (issue == null) {
            LaunchedEffect(folder, folder.cursor, folder.epoch) { folder.load(api) }
            CompactProgressIndicator()
        } else {
            TextButton(onClick = { folder.problem = null }) { Text(issue.message() + "  " + retryText()) }
        }
    }
}

@Composable
internal fun ServerThumbnail(media: ServerMedia, item: Media, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val image by produceState<ImageBitmap?>(null, media, item.cacheKey) {
        value = null
        if (!item.folder) {
            try {
                value = media.cover(item)
            } catch (_: IOException) {
                // A cover is optional. A missing thumbnail must not hide a playable file.
            }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = scale)
        else Icon(
            if (item.folder) Icons.Outlined.Folder else Icons.Outlined.VideoFile,
            null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary,
        )
    }
}
