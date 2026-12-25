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
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.rememberCoroutineScope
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
import dev.piko.ui.components.PikoSnackbarHost
import dev.piko.ui.components.PikoTopBar
import dev.piko.ui.components.iconBarItem
import dev.piko.ui.components.showError
import dev.piko.ui.format.formatDurationMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Keep the parent cursor and scroll position when opening a subfolder or a movie. */
internal class ServerFolder(
    val id: String,
    val title: String,
    val recursive: Boolean = false,
    val fromFeed: ServerReel? = null,
    targetId: String? = null,
    initialFilter: MediaFilter = MediaFilter.ALL,
) {
    var filter by mutableStateOf(initialFilter)
        private set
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
        if (!file.video) return
        selecting = true
        if (selection.remove(file.id) == null) selection[file.id] = file
    }

    var cursor by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<Problem?>(null)
    var epoch by mutableIntStateOf(0)
        private set

    fun filterBy(value: MediaFilter) {
        if (filter == value) return
        filter = value
        refresh()
    }

    fun refresh() {
        epoch++
        list.requestScrollToItem(0)
        grid.requestScrollToItem(0)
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
        val generation = epoch
        if (before == "" || problem != null) return
        try {
            val result = api.page(id, recursive, before.orEmpty(), filter)
            if (generation != epoch || before != cursor) return
            if (before == result.nextCursor) throw ServerException(Problem.UNSUPPORTED)
            files.addAll(result.items.filter { ids.add(it.id) })
            cursor = result.nextCursor
        } catch (e: Exception) {
            val issue = e.problem()
            if (generation == epoch) problem = issue
        }
    }
}

private data class FavoriteJump(
    val savedPath: List<ServerFolder>,
    val savedIndex: Int,
    val savedOffset: Int,
    val targetId: String,
    val targetDepth: Int,
)

internal fun refreshText() = tr("刷新", "Refresh", "更新", "새로고침", "重新整理")

@Composable
internal fun ServerBrowser(server: SavedServer, storage: ServerStorage, onExit: () -> Unit, onPairAgain: () -> Unit) {
    val media = remember(server) { ServerMedia(ServerApi(server)) }
    val api = media.api
    val history = remember(server) { storage.history(server) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val favoritesStore = remember(server) { storage.favorites(server) }
    val favoriteLock = remember(server) { Mutex() }
    val libraryScroll = remember { LazyListState() }
    DisposableEffect(media) { onDispose { media.close() } }
    val path = remember { mutableStateListOf<ServerFolder>() }
    val jumps = remember(server) { mutableStateListOf<FavoriteJump>() }
    val folder = path.lastOrNull()
    val revoked by api.revoked.collectAsStateWithLifecycle()
    var libraries by remember { mutableStateOf<List<Library>?>(null) }
    var failure by remember { mutableStateOf<Problem?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Media?>(null) }
    var feed by remember { mutableStateOf<ServerReel?>(null) }
    var album by remember { mutableStateOf<ServerAlbum?>(null) }
    var favorites by remember(server) { mutableStateOf(emptyList<FavoriteFolder>()) }
    var favoritesLoaded by remember(server) { mutableStateOf(false) }
    var openingFavorite by remember(server) { mutableStateOf<String?>(null) }
    val root = path.firstOrNull()?.id
    val library = libraries?.firstOrNull { it.id == root }
    val pinnedIds = remember(favorites) { favorites.mapTo(hashSetOf()) { it.folderId } }

    suspend fun replaceFavorites(transform: (List<FavoriteFolder>) -> List<FavoriteFolder>) {
        favoriteLock.withLock {
            val updated = transform(favorites)
            if (updated == favorites) return@withLock
            try {
                favoritesStore.save(updated)
                favorites = updated
            } catch (e: Exception) {
                val issue = e.problem()
                scope.launch { snackbar.showError(issue.message()) }
            }
        }
    }

    fun toggleFavorite(target: FavoriteFolder) {
        scope.launch {
            replaceFavorites { current ->
                if (current.any { it.folderId == target.folderId }) {
                    ServerFavoritesCodec.remove(current, target.folderId)
                } else {
                    ServerFavoritesCodec.add(current, target)
                }
            }
        }
    }

    fun removeFavorite(target: FavoriteFolder) {
        scope.launch {
            replaceFavorites { ServerFavoritesCodec.remove(it, target.folderId) }
        }
    }

    fun offerRemoveFavorite(target: FavoriteFolder) {
        scope.launch {
            val result = snackbar.showError(
                tr(
                    "收藏的文件夹已不存在，可从快速访问移除",
                    "This pinned folder is no longer available. Remove it from quick access?",
                    "固定したフォルダが見つかりません。クイックアクセスから外しますか？",
                    "고정한 폴더를 찾을 수 없습니다. 빠른 액세스에서 제거할까요?",
                    "釘選的資料夾已不存在，可從快速存取移除",
                ),
                actionLabel = removeText(),
            )
            if (result == SnackbarResult.ActionPerformed) {
                replaceFavorites { ServerFavoritesCodec.remove(it, target.folderId) }
            }
        }
    }

    fun currentCrumbs(): List<FolderCrumb> {
        val rootId = path.firstOrNull()?.id ?: return emptyList()
        val rootName = libraries?.firstOrNull { it.id == rootId }?.name ?: path.first().title
        return path.mapIndexed { index, entry ->
            FolderCrumb(entry.id, if (index == 0) rootName else entry.title)
        }
    }

    fun favoriteForFolder(file: Media): FavoriteFolder {
        val crumbs = currentCrumbs()
        return FavoriteFolder(
            folderId = file.id,
            name = file.name,
            libraryId = crumbs.first().id,
            crumbs = crumbs + FolderCrumb(file.id, file.name),
        )
    }

    fun favoriteForLibrary(library: Library) = FavoriteFolder(
        folderId = library.id,
        name = library.name,
        libraryId = library.id,
        crumbs = listOf(FolderCrumb(library.id, library.name)),
    )

    fun openFavorite(favorite: FavoriteFolder) {
        if (openingFavorite != null) return
        openingFavorite = favorite.folderId
        scope.launch {
            try {
                var resolved: FolderPath? = null
                if (api.supportsFolderPath) {
                    try {
                        resolved = api.folderPath(favorite.folderId)
                    } catch (e: Exception) {
                        if (e.problem() == Problem.MISSING) {
                            offerRemoveFavorite(favorite)
                            return@launch
                        }
                    }
                }
                val crumbs = resolved?.crumbs ?: favorite.crumbs
                val libraryId = resolved?.libraryId ?: favorite.libraryId
                val rootLibrary = libraries?.firstOrNull { it.id == libraryId }
                if (crumbs.isEmpty() || crumbs.first().id != libraryId ||
                    crumbs.last().id != favorite.folderId || rootLibrary == null
                ) {
                    offerRemoveFavorite(favorite)
                    return@launch
                }
                val stack = crumbs.mapIndexed { index, crumb ->
                    ServerFolder(crumb.id, if (index == 0) rootLibrary.name else crumb.name)
                }
                val refreshed = favorite.copy(
                    name = crumbs.last().name,
                    libraryId = libraryId,
                    crumbs = crumbs.map { FolderCrumb(it.id, it.name) },
                )
                if (path.lastOrNull()?.id != favorite.folderId) {
                    jumps.add(FavoriteJump(
                        savedPath = path.toList(),
                        savedIndex = libraryScroll.firstVisibleItemIndex,
                        savedOffset = libraryScroll.firstVisibleItemScrollOffset,
                        targetId = favorite.folderId,
                        targetDepth = stack.size,
                    ))
                    path.clear()
                    path.addAll(stack)
                }
                if (refreshed != favorite) {
                    replaceFavorites { current -> ServerFavoritesCodec.update(current, refreshed) }
                }
            } catch (e: Exception) {
                val issue = e.problem()
                scope.launch { snackbar.showError(issue.message()) }
            } finally {
                openingFavorite = null
            }
        }
    }

    suspend fun updateLibraries() {
        val updated = api.libraries()
        val activeId = path.firstOrNull()?.id
        val previous = libraries?.firstOrNull { it.id == activeId }
        val current = updated.firstOrNull { it.id == activeId }
        if (previous != null && current == null) {
            album = null
            feed = null
            playing = null
            path.clear()
            jumps.clear()
            media.clearCovers()
        } else if (current != null && previous != null && previous.includeImages != current.includeImages) {
            // A shared folder may have been changed from the computer with the viewer open.
            album = null
            media.clearCovers()
            path.forEach {
                if (it.filter != MediaFilter.ALL) it.filterBy(MediaFilter.ALL) else it.refresh()
            }
        } else if (current?.includeImages == true && previous?.status != "ready" && current.status == "ready") {
            path.filterNot { it.selecting }.forEach { it.refresh() }
        }
        libraries = updated
    }

    fun back() {
        when {
            revoked -> onExit()
            album != null -> album = null
            playing != null -> playing = null
            feed != null -> feed = null
            folder?.selecting == true -> folder.toggleSelection()
            else -> {
                val jump = jumps.lastOrNull()
                if (jump != null && path.size == jump.targetDepth &&
                    path.lastOrNull()?.id == jump.targetId
                ) {
                    jumps.removeAt(jumps.lastIndex)
                    path.clear()
                    path.addAll(jump.savedPath)
                    if (jump.savedPath.isEmpty()) {
                        scope.launch { libraryScroll.scrollToItem(jump.savedIndex, jump.savedOffset) }
                    }
                } else if (path.isNotEmpty()) {
                    feed = path.removeAt(path.lastIndex).fromFeed
                } else {
                    onExit()
                }
            }
        }
    }
    BackHandler { back() }
    LaunchedEffect(server) {
        try {
            favorites = favoritesStore.load()
        } catch (e: Exception) {
            val issue = e.problem()
            scope.launch { snackbar.showError(issue.message()) }
        } finally {
            favoritesLoaded = true
        }
    }
    LaunchedEffect(api, reload) {
        failure = null
        if (path.isEmpty()) libraries = null
        try {
            api.check(server.serverId)
            updateLibraries()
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
                    if (api.supportsImages && libraries != null) updateLibraries()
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
    album?.let {
        ServerPhotoViewer(media, it, onBack = ::back)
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
    PikoScaffold(
        topBar = {
            PikoTopBar(
                title = if (folder?.selecting == true) selectedText(folder.selection.size) else folder?.title ?: server.name,
                onBackClick = ::back,
                actions = buildList {
                    if (folder != null && folder.files.any { it.video }) {
                        add(iconBarItem(
                            icon = if (folder.selecting) Icons.Outlined.Close else Icons.Outlined.Checklist,
                            label = if (folder.selecting) cancelText() else selectVideosText(),
                            onClick = folder::toggleSelection, priority = 3,
                        ))
                    }
                    if (folder?.selecting != true) add(iconBarItem(Icons.Outlined.Refresh, refreshText(), {
                        reload++
                        folder?.refresh()
                    }, priority = 2))
                },
            )
        },
        snackbarHost = { PikoSnackbarHost(snackbar) },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            when {
                !favoritesLoaded -> FullScreenLoading()
                folder != null -> Column(Modifier.widthIn(max = 1240.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (favorites.isNotEmpty()) {
                        ServerQuickAccessStrip(
                            favorites = favorites,
                            activeId = folder.id,
                            onOpen = ::openFavorite,
                            onRemove = ::removeFavorite,
                        )
                    }
                    FolderToolbar(
                        folder = folder,
                        showFilters = library?.includeImages == true,
                        hasVideos = library?.videos != 0 || folder.files.any { it.video },
                        onSwitch = {
                            if (folder.recursive) {
                                back()
                                path.lastOrNull()?.filterBy(folder.filter)
                            } else {
                                path.add(ServerFolder(folder.id, folder.title, recursive = true, initialFilter = folder.filter))
                            }
                        },
                        onFeed = {
                            feed = ServerReel(api, folder.id, folder.title, if (folder.selecting) folder.selection.values.toList() else null)
                        },
                    )
                    FolderContents(
                        media = media,
                        folder = folder,
                        pinnedFolders = pinnedIds,
                        onToggleFavorite = { file -> toggleFavorite(favoriteForFolder(file)) },
                    ) { file ->
                        when {
                            folder.selecting -> folder.select(file)
                            file.folder -> path.add(ServerFolder(file.id, file.name, initialFilter = folder.filter))
                            file.image -> album = ServerAlbum(folder, file)
                            file.video -> playing = file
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
                else -> Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                    if (favorites.isNotEmpty()) {
                        ServerQuickAccessStrip(
                            favorites = favorites,
                            activeId = null,
                            onOpen = ::openFavorite,
                            onRemove = ::removeFavorite,
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        state = libraryScroll,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(libraries.orEmpty(), key = { it.id }) { library ->
                            val pinned = library.id in pinnedIds
                            Surface(
                                onClick = { path.add(ServerFolder(library.id, library.name)) },
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(width = 104.dp, height = 64.dp).clip(MaterialTheme.shapes.medium)) {
                                        ServerFolderPreview(
                                            media,
                                            library.previews,
                                            Modifier.fillMaxSize(),
                                            fallbackIcon = Icons.Outlined.VideoLibrary,
                                            iconSize = 34.dp,
                                        )
                                    }
                                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                        Text(library.name, style = MaterialTheme.typography.titleMedium)
                                        Text(library.details(api.supportsImages), style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(
                                        onClick = { toggleFavorite(favoriteForLibrary(library)) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                            contentDescription = if (pinned) unpinFolderText() else pinFolderText(),
                                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Library.details(supportsImages: Boolean) = when (status) {
    "offline" -> tr("磁盘离线", "Drive offline", "ドライブはオフラインです", "드라이브 오프라인", "磁碟離線")
    "scanning" -> tr("正在扫描", "Scanning", "スキャン中", "스캔 중", "正在掃描")
    else -> {
        val movies = tr("$videos 个视频", "$videos videos", "$videos 本の動画", "동영상 ${videos}개", "$videos 部影片")
        when {
            includeImages -> tr("$videos 个视频，$images 张图片", "$videos videos, $images images", "動画 ${videos}本、画像 ${images}枚", "동영상 ${videos}개, 이미지 ${images}개", "$videos 部影片，$images 張圖片")
            supportsImages -> movies + "    " + tr("图片共享未开启", "Image sharing off", "画像共有オフ", "이미지 공유 꺼짐", "圖片共享未開啟")
            else -> movies
        }
    }
}

@Composable
internal fun FolderContents(
    media: ServerMedia,
    folder: ServerFolder,
    pinnedFolders: Set<String>,
    onToggleFavorite: (Media) -> Unit,
    onClick: (Media) -> Unit,
) {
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
            when (folder.filter) {
                MediaFilter.IMAGES -> tr("这里还没有图片", "No images here", "画像がありません", "이미지가 없습니다", "這裡還沒有圖片")
                MediaFilter.VIDEOS -> tr("这里还没有视频", "No videos here", "動画がありません", "동영상이 없습니다", "這裡還沒有影片")
                MediaFilter.ALL -> tr("这里还没有媒体文件", "No media here", "メディアがありません", "미디어가 없습니다", "這裡還沒有媒體檔案")
            },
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
                        enabled = !folder.selecting || file.video,
                        onClick = { onClick(file) },
                        onLongClick = if (file.video) ({ folder.select(file) }) else null,
                        onLongClickLabel = if (file.video) selectVideosText() else null,
                    ).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 104.dp, height = 64.dp).clip(MaterialTheme.shapes.medium)) {
                    if (file.folder) {
                        ServerFolderPreview(media, file.previews, Modifier.fillMaxSize())
                    } else {
                        ServerThumbnail(media, file, Modifier.fillMaxSize())
                    }
                    if (folder.selecting && file.video) SelectionMark(file.id in folder.selection)
                }
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!file.folder) {
                        val type = when {
                            file.image -> file.name.substringAfterLast('.').uppercase()
                            file.durationMs > 0 -> formatDurationMillis(file.durationMs)
                            else -> "—"
                        }
                        val resolution = if (file.width > 0 && file.height > 0) "    ${file.width} × ${file.height}" else ""
                        Text(type + resolution, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (file.folder && !folder.selecting) {
                    val pinned = file.id in pinnedFolders
                    IconButton(
                        onClick = { onToggleFavorite(file) },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (pinned) unpinFolderText() else pinFolderText(),
                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
            when {
                item.folder -> Icons.Outlined.Folder
                item.image -> Icons.Outlined.Image
                else -> Icons.Outlined.VideoFile
            },
            null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary,
        )
    }
}
