package dev.piko.lan

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piko.shared.i18n.tr
import dev.piko.ui.components.PikoDropdownMenu

internal fun pinFolderText() = tr(
    "固定到快速访问",
    "Pin to quick access",
    "クイックアクセスに固定",
    "빠른 액세스에 고정",
    "釘選到快速存取",
)

internal fun unpinFolderText() = tr(
    "从快速访问取消固定",
    "Unpin from quick access",
    "クイックアクセスから外す",
    "빠른 액세스에서 고정 해제",
    "從快速存取取消釘選",
)

/** Compact pinned-folder strip modeled after Piko's quick access capsules. */
@Composable
internal fun ServerQuickAccessStrip(
    favorites: List<FavoriteFolder>,
    activeId: String?,
    onOpen: (FavoriteFolder) -> Unit,
    onRemove: (FavoriteFolder) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (favorites.isEmpty()) return
    val unpinLabel = unpinFolderText()
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(favorites, key = { it.folderId }) { folder ->
            val active = folder.folderId == activeId
            var menu by remember(folder.folderId) { mutableStateOf(false) }
            Box {
                Surface(
                    shape = CircleShape,
                    color = if (active) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (active) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.clip(CircleShape).combinedClickable(
                        onClick = { onOpen(folder) },
                        onLongClick = { menu = true },
                        onLongClickLabel = unpinLabel,
                    ),
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 32.dp)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (active) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            folder.name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp),
                        )
                    }
                }
                PikoDropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(unpinLabel) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.PushPin,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            menu = false
                            onRemove(folder)
                        },
                    )
                }
            }
        }
    }
}
