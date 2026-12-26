package app.promezzo.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.QueueState
import app.promezzo.R

/** 再生キューの曲の一覧。開いたときに再生中の曲が見える位置から表示する。 */
@Composable
fun QueueScreen(queue: QueueState, onPlay: (Int) -> Unit, onRemove: (Int) -> Unit) {
    if (queue.entries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.queue_empty)) }
        return
    }
    val separator = libraryText().separator
    // 再生中の曲の 1 つ前から表示する
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (queue.currentIndex - 1).coerceAtLeast(0))
    LazyColumn(state = listState) {
        // 同じ曲が 2 回以上あることがあるので、キーには位置を使う（既定）
        itemsIndexed(queue.entries) { index, entry ->
            val current = index == queue.currentIndex
            ListItem(
                onClick = { onPlay(index) },
                leadingContent = {
                    if (entry.albumId != null && entry.trackUri != null) AlbumArt(entry.albumId, entry.trackUri, 40.dp)
                },
                supportingContent = entry.details.ifEmpty { null }?.let { { Text(it.joinToString(separator), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (current) {
                            Icon(AppIcons.Play, contentDescription = stringResource(R.string.current_track), tint = MaterialTheme.colorScheme.primary)
                        }
                        entry.durationMs?.let { Text(formatDuration(it)) }
                        IconButton(onClick = { onRemove(index) }) {
                            Icon(AppIcons.Close, contentDescription = stringResource(R.string.remove_from_queue))
                        }
                    }
                },
            ) {
                Text(
                    entry.title,
                    color = trackTitleColor(current),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider()
        }
    }
}
