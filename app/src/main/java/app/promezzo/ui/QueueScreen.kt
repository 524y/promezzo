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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.QueueState

/** 再生キューの曲の一覧。開いたときに再生中の曲が見える位置から表示する。 */
@Composable
fun QueueScreen(queue: QueueState, onPlay: (Int) -> Unit, onRemove: (Int) -> Unit) {
    if (queue.entries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("キューは空です") }
        return
    }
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
                supportingContent = entry.subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (current) {
                            Icon(AppIcons.Play, contentDescription = "現在の曲", tint = MaterialTheme.colorScheme.primary)
                        }
                        entry.durationMs?.let { Text(formatDuration(it)) }
                        IconButton(onClick = { onRemove(index) }) {
                            Icon(AppIcons.Close, contentDescription = "キューから削除")
                        }
                    }
                },
            ) {
                Text(
                    entry.title,
                    color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider()
        }
    }
}
