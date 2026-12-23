package dev.piko.lan

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material.icons.outlined.SwipeVertical
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.ui.format.formatDurationMillis

internal fun selectVideosText() = tr("选择视频", "Select videos", "動画を選択", "동영상 선택", "選取影片")
internal fun selectedText(count: Int) = tr("已选 $count 个", "$count selected", "${count}件を選択", "${count}개 선택됨", "已選 $count 部")
internal fun clipsText() = tr("信息流", "Feed", "フィード", "피드", "資訊流")

@Composable
internal fun FolderToolbar(
    folder: ServerFolder,
    showFilters: Boolean,
    hasVideos: Boolean,
    onSwitch: () -> Unit,
    onFeed: () -> Unit,
) {
    Row(
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val button = Modifier.weight(1f).heightIn(min = 46.dp)
        if (!folder.selecting) {
            FilledTonalButton(onClick = onSwitch, modifier = button, contentPadding = PaddingValues(10.dp)) {
                Icon(if (folder.recursive) Icons.Outlined.Reorder else Icons.AutoMirrored.Outlined.ViewQuilt, null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    if (folder.recursive) tr("目录", "Folders", "フォルダ", "폴더", "目錄")
                    else tr("瀑布流", "Gallery", "ギャラリー", "갤러리", "瀑布流"),
                )
            }
        }
        val count = folder.selection.size
        Button(
            onClick = onFeed,
            enabled = if (folder.selecting) count > 0 else hasVideos && folder.filter != MediaFilter.IMAGES && folder.files.isNotEmpty(),
            modifier = button,
            contentPadding = PaddingValues(10.dp),
        ) {
            Icon(Icons.Outlined.SwipeVertical, null, Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text(
                if (!folder.selecting) clipsText()
                else if (count == 0) selectVideosText()
                else tr("只刷所选视频", "Clips from selection", "選択した動画のみ再生", "선택한 동영상만 재생", "只播放所選影片"),
            )
        }
    }
    if (showFilters && !folder.selecting) {
        Row(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MediaFilter.entries.forEach { filter ->
                val label = when (filter) {
                    MediaFilter.ALL -> tr("全部", "All", "すべて", "전체", "全部")
                    MediaFilter.IMAGES -> tr("图片", "Images", "画像", "이미지", "圖片")
                    MediaFilter.VIDEOS -> tr("视频", "Videos", "動画", "동영상", "影片")
                }
                val selected = folder.filter == filter
                FilterChip(
                    selected = selected,
                    onClick = { folder.filterBy(filter) },
                    label = { Text(label) },
                    leadingIcon = if (selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null,
                )
            }
        }
    }
}

@Composable
internal fun ServerWaterfall(media: ServerMedia, folder: ServerFolder, onClick: (Media) -> Unit) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(146.dp),
        state = folder.grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalItemSpacing = 8.dp,
    ) {
        items(folder.files, key = { it.id }) { file ->
            val chosen = file.id in folder.selection
            Box(
                Modifier.fillMaxWidth().aspectRatio(file.aspect)
                    .clip(MaterialTheme.shapes.large)
                    .semantics { if (folder.selecting && file.video) selected = chosen }
                    .combinedClickable(
                        enabled = !folder.selecting || file.video,
                        onClick = { onClick(file) },
                        onLongClickLabel = if (file.video) selectVideosText() else null,
                        onLongClick = if (file.video) ({ folder.select(file) }) else null,
                    ),
            ) {
                ServerThumbnail(media, file, Modifier.fillMaxSize())
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))))
                        .padding(start = 10.dp, end = 10.dp, top = 26.dp, bottom = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        file.name.substringBeforeLast('.'), Modifier.weight(1f), color = Color.White,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (file.image) {
                        Icon(Icons.Outlined.Image, tr("图片", "Image", "画像", "이미지", "圖片"), Modifier.size(16.dp), tint = Color.White)
                    } else if (file.durationMs > 0) {
                        Text(formatDurationMillis(file.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (folder.selecting && file.video) SelectionMark(chosen)
            }
        }
        if (folder.cursor != "") item(span = StaggeredGridItemSpan.FullLine) { PageFooter(folder, media.api) }
    }
}

@Composable
internal fun BoxScope.SelectionMark(chosen: Boolean) {
    if (chosen) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)))
    Icon(
        imageVector = if (chosen) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
        contentDescription = null,
        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp)
            .background(if (chosen) Color.White else Color.Black.copy(alpha = 0.52f), CircleShape),
        tint = if (chosen) MaterialTheme.colorScheme.primary else Color.White,
    )
}
