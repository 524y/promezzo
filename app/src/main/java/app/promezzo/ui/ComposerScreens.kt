package app.promezzo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.R
import app.promezzo.library.ComposerWorks
import app.promezzo.library.Performance
import app.promezzo.library.Work
import app.promezzo.library.composerName
import app.promezzo.library.join

@Composable
fun ComposerList(composers: List<ComposerWorks>, listState: LazyListState, onOpen: (ComposerWorks) -> Unit) {
    val text = libraryText()
    if (composers.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text.noMusic) }
        return
    }
    LazyColumn(state = listState) {
        items(composers, key = { it.key }) { c ->
            ListItem(
                onClick = { onOpen(c) },
                supportingContent = { Text(text.works(c.works.size)) },
            ) {
                Text(text.composerName(c.composer), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    onOpenAlbum: (Performance) -> Unit,
) {
    KindFilteredList(works, { setOf(it.kind) }, rememberLazyListState(), rememberSaveable { mutableStateOf(null) }) { shown ->
        items(shown, key = { it.key }) { work ->
            WorkItem(work, work.title, analyzed, onOpen = { onOpen(work) }, onPlay = onPlay, onAdd = onAdd, onOpenAlbum = onOpenAlbum)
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
    onOpenAlbum: (Performance) -> Unit,
) {
    val text = libraryText()
    val first = work.performances.first()
    ListItem(
        onClick = onOpen,
        leadingContent = { AlbumArt(first.tracks.first().albumId, first.tracks.first().uri, 48.dp) },
        supportingContent = {
            Column {
                Text(
                    if (work.performances.size > 1) {
                        text.performances(work.performances.size)
                    } else {
                        text.join(first.performer, text.tracks(first.tracks.size), formatDuration(first.durationMs))
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusLine(analysisLabel(work.performances.flatMap { it.tracks }, analyzed))
            }
        },
        // 演奏が複数ある作品は、演奏の一覧で選ぶ
        trailingContent = work.performances.singleOrNull()?.let { p ->
            { QueueMenu(onPlay = { onPlay(p) }, onAdd = { onAdd(p) }, onOpenAlbum = { onOpenAlbum(p) }) }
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
    onOpenAlbum: (Performance) -> Unit,
) {
    val text = libraryText()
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
                            text.join(text.tracks(p.tracks.size), formatDuration(p.durationMs), formatSummary(p.tracks)),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                        StatusLine(analysisLabel(p.tracks, analyzed))
                    }
                },
                trailingContent = { QueueMenu(onPlay = { onPlay(p) }, onAdd = { onAdd(p) }, onOpenAlbum = { onOpenAlbum(p) }) },
            ) {
                Text(p.performer ?: text.unknownPerformer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

/**
 * 演奏の楽章の一覧。楽章を押すと、その演奏の楽章だけを再生キューにして、その楽章から再生する。
 *
 * @param onOpenAlbum 演奏が入っているアルバムを開く（アルバムアートかアルバム名を押したとき）
 */
@Composable
fun MovementList(
    performance: Performance,
    analyzed: Set<String>,
    currentTrackId: Long?,
    onPlay: (Int) -> Unit,
    onAdd: () -> Unit,
    onAddTrack: (Int) -> Unit,
    onOpenAlbum: () -> Unit,
) {
    val text = libraryText()
    val first = performance.tracks.first()
    LazyColumn {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                // アルバム名のボタンと同じ動作なので、読み上げの対象は 1 つにする
                AlbumArt(first.albumId, first.uri, 120.dp, Modifier.clearAndSetSemantics {}.clickable(onClick = onOpenAlbum))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(performance.segment.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    performance.segment.composer?.let { Text(it.displayName, style = MaterialTheme.typography.bodyMedium) }
                    performance.performer?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    Text(
                        performance.album.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable(onClickLabel = stringResource(R.string.open_album), role = Role.Button, onClick = onOpenAlbum)
                            // 押せる高さを 48 dp 以上にする
                            .heightIn(min = 48.dp)
                            .wrapContentHeight(),
                    )
                    Text(
                        text.join(
                            formatDuration(performance.durationMs),
                            formatSummary(performance.tracks),
                            analysisLabel(performance.tracks, analyzed),
                        ),
                        style = MaterialTheme.typography.labelMedium,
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
