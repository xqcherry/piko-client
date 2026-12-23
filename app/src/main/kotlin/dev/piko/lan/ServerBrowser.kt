package dev.piko.lan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
internal class ServerFolder(
    val id: String,
    val title: String,
    val recursive: Boolean = false,
    val fromFeed: ServerReel? = null,
    targetId: String? = null,
) {
    var highlight by mutableStateOf(targetId)
    var locating by mutableStateOf(targetId != null)
    val files = mutableStateListOf<Media>()
    val list = LazyListState()
    val grid = LazyStaggeredGridState()
    var selecting by mutableStateOf(false)
        private set
    val selection = mutableStateMapOf<String, Media>()
    private val ids = hashSetOf<String>()

    fun toggleSelection() {
        selection.clear()
        selecting = !selecting
    }

    fun select(file: Media) {
        if (file.folder) return
        selecting = true
        if (selection.remove(file.id) == null) selection[file.id] = file
    }

    var cursor by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<Problem?>(null)
    var epoch by mutableIntStateOf(0)
        private set

    fun refresh() {
        epoch++
        highlight = null
        locating = false
        if (selecting) toggleSelection()
        files.clear()
        ids.clear()
        cursor = null
        problem = null
    }

    suspend fun load(api: ServerApi) {
        val before = cursor
        if (before == "" || problem != null) return
        try {
            val result = api.page(id, recursive, before.orEmpty())
            if (before == result.nextCursor) throw ServerException(Problem.UNSUPPORTED)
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
    var feed by remember { mutableStateOf<ServerReel?>(null) }

    fun back() {
        when {
            revoked -> onExit()
            playing != null -> playing = null
            feed != null -> feed = null
            folder?.selecting == true -> folder.toggleSelection()
            path.isNotEmpty() -> feed = path.removeAt(path.lastIndex).fromFeed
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
    feed?.let { reel ->
        ServerFeed(media, history, reel, onBack = ::back, onLocate = { file ->
            val name = file.parentName.ifBlank {
                path.lastOrNull { it.id == file.parentId }?.title ?: containingFolderText()
            }
            path.add(ServerFolder(file.parentId, name, fromFeed = reel, targetId = file.id))
            feed = null
        })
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
                title = if (folder?.selecting == true) selectedText(folder.selection.size) else folder?.title ?: server.name,
                onBackClick = ::back,
                actions = buildList {
                    if (folder != null && folder.files.any { !it.folder }) {
                        add(iconBarItem(
                            icon = if (folder.selecting) Icons.Outlined.Close else Icons.Outlined.Checklist,
                            label = if (folder.selecting) cancelText() else selectVideosText(),
                            onClick = folder::toggleSelection, priority = 3,
                        ))
                    }
                    if (folder?.selecting != true) add(iconBarItem(Icons.Outlined.Refresh, refreshText(), {
                        if (folder == null) reload++ else folder.refresh()
                    }, priority = 2))
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            when {
                folder != null -> Column(Modifier.widthIn(max = 1240.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    FolderToolbar(
                        folder = folder,
                        onSwitch = {
                            if (folder.recursive) back()
                            else path.add(ServerFolder(folder.id, folder.title, recursive = true))
                        },
                        onFeed = {
                            feed = ServerReel(api, folder.id, folder.title, if (folder.selecting) folder.selection.values.toList() else null)
                        },
                    )
                    FolderContents(media, folder) { file ->
                        when {
                            folder.selecting -> folder.select(file)
                            file.folder -> path.add(ServerFolder(file.id, file.name))
                            else -> playing = file
                        }
                    }
                }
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
    if (folder.locating) {
        val problem = folder.problem
        if (problem != null) PikoErrorState(problem.message(), { folder.problem = null }, Modifier.fillMaxSize())
        else {
            LaunchedEffect(folder, folder.epoch) {
                // Resolve the target even when its directory spans more than one API page.
                var index = folder.files.indexOfFirst { it.id == folder.highlight }
                while (index < 0 && folder.cursor != "") {
                    val start = folder.files.size
                    folder.load(media.api)
                    if (folder.problem != null) return@LaunchedEffect
                    index = (start until folder.files.size).firstOrNull { folder.files[it].id == folder.highlight } ?: -1
                }
                if (index >= 0) folder.list.requestScrollToItem(index)
                folder.locating = false
            }
            FullScreenLoading()
        }
        return
    }
    if (folder.highlight != null) LaunchedEffect(folder) {
        delay(3_000)
        folder.highlight = null
    }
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
    if (folder.recursive) {
        ServerWaterfall(media, folder, onClick)
        return
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        state = folder.list,
        contentPadding = PaddingValues(vertical = 6.dp),
    ) {
        items(folder.files, key = { it.id }, contentType = { it.kind }) { file ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (folder.highlight == file.id) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .combinedClickable(
                        enabled = !folder.selecting || !file.folder,
                        onClick = { onClick(file) },
                        onLongClick = if (file.folder) null else ({ folder.select(file) }),
                        onLongClickLabel = if (file.folder) null else selectVideosText(),
                    ).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 104.dp, height = 64.dp).clip(MaterialTheme.shapes.medium)) {
                    ServerThumbnail(media, file, Modifier.fillMaxSize())
                    if (folder.selecting && !file.folder) SelectionMark(file.id in folder.selection)
                }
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
    val background = if (scale == ContentScale.Fit) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = scale)
        else Icon(
            if (item.folder) Icons.Outlined.Folder else Icons.Outlined.VideoFile,
            null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary,
        )
    }
}
