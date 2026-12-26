package app.promezzo.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.ComposerWorks
import app.promezzo.library.Performance
import app.promezzo.library.Work

@Composable
fun ComposerList(composers: List<ComposerWorks>, listState: LazyListState, onOpen: (ComposerWorks) -> Unit) {
    if (composers.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("音楽ファイルが見つかりません") }
        return
    }
    LazyColumn(state = listState) {
        items(composers, key = { it.key }) { c ->
            ListItem(
                onClick = { onOpen(c) },
                supportingContent = { Text("${c.works.size} 作品") },
            ) {
                Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

@Composable
fun WorkList(
    works: List<Work>,
    analyzed: Set<String>,
    onOpen: (Work) -> Unit,
    onPlay: (Performance) -> Unit,
    onAdd: (Performance) -> Unit,
) {
    LazyColumn {
        items(works, key = { it.key }) { work ->
            WorkItem(work, work.title, analyzed, onOpen = { onOpen(work) }, onPlay = onPlay, onAdd = onAdd)
        }
    }
}

/** 作品の行。 */
@Composable
fun WorkItem(
    work: Work,
    title: String,
    analyzed: Set<String>,
    onOpen: () -> Unit,
    onPlay: (Performance) -> Unit,
    onAdd: (Performance) -> Unit,
) {
    val first = work.performances.first()
    ListItem(
        onClick = onOpen,
        leadingContent = { AlbumArt(first.tracks.first().albumId, first.tracks.first().uri, 48.dp) },
        supportingContent = {
            Column {
                Text(
                    if (work.performances.size > 1) {
                        "${work.performances.size} 演奏"
                    } else {
                        listOfNotNull(first.performer, "${first.tracks.size} 曲", formatDuration(first.durationMs)).joinToString(" ・ ")
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusLine(analysisLabel(work.performances.flatMap { it.tracks }, analyzed))
            }
        },
        // 演奏が複数ある作品は、演奏の一覧で選ぶ
        trailingContent = work.performances.singleOrNull()?.let { p ->
            { QueueMenu(onPlay = { onPlay(p) }, onAdd = { onAdd(p) }) }
        },
    ) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider()
}

@Composable
fun PerformanceList(
    work: Work,
    analyzed: Set<String>,
    onOpen: (Performance) -> Unit,
    onPlay: (Performance) -> Unit,
    onAdd: (Performance) -> Unit,
) {
    LazyColumn {
        items(work.performances, key = { it.id }) { p ->
            val first = p.tracks.first()
            ListItem(
                onClick = { onOpen(p) },
                leadingContent = { AlbumArt(first.albumId, first.uri, 56.dp) },
                supportingContent = {
                    Column {
                        Text(p.album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull("${p.tracks.size} 曲", formatDuration(p.durationMs), AudioFormatLabel.summary(p.tracks))
                                .joinToString(" ・ "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                        StatusLine(analysisLabel(p.tracks, analyzed))
                    }
                },
                trailingContent = { QueueMenu(onPlay = { onPlay(p) }, onAdd = { onAdd(p) }) },
            ) {
                Text(p.performer ?: "演奏者不明", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

/** 演奏の楽章の一覧。楽章を押すと、その演奏の楽章だけを再生キューにして、その楽章から再生する。 */
@Composable
fun MovementList(
    performance: Performance,
    analyzed: Set<String>,
    currentTrackId: Long?,
    onPlay: (Int) -> Unit,
    onAdd: () -> Unit,
    onAddTrack: (Int) -> Unit,
) {
    val first = performance.tracks.first()
    LazyColumn {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(first.albumId, first.uri, 120.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(performance.segment.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    performance.segment.composer?.let { Text(it.displayName, style = MaterialTheme.typography.bodyMedium) }
                    performance.performer?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    Text(
                        listOfNotNull(
                            performance.album.title,
                            formatDuration(performance.durationMs),
                            AudioFormatLabel.summary(performance.tracks),
                            analysisLabel(performance.tracks, analyzed),
                        ).joinToString(" ・ "),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            QueueButtons(onPlay = { onPlay(0) }, onAdd = onAdd)
            HorizontalDivider()
        }
        itemsIndexed(performance.tracks, key = { _, t -> t.id }) { index, track ->
            val current = track.id == currentTrackId
            ListItem(
                onClick = { onPlay(index) },
                leadingContent = {
                    Text("${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(28.dp))
                },
                trailingContent = { TrackTrailing(track, analyzed, current, onAdd = { onAddTrack(index) }) },
            ) {
                Text(performance.segment.movements[index], color = trackTitleColor(current))
            }
        }
    }
}

/** 一覧の項目の、解析の状態の行。 */
@Composable
private fun StatusLine(analysis: String) {
    Text(analysis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
