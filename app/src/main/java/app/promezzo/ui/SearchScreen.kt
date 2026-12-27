package app.promezzo.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.promezzo.R
import app.promezzo.library.Album
import app.promezzo.library.LibrarySearch
import app.promezzo.library.Performance
import app.promezzo.library.Work
import app.promezzo.library.workTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 種類ごとに最初に表示する件数。アルバムが多いときも、作品と曲が見えるようにする */
private const val INITIAL_COUNT = 5

/** 画面の上部の、検索語の入力欄。検索語が空のとき（検索を始めたとき）は、すぐに入力できるようにする。 */
@Composable
fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onChange(""); focus.requestFocus() }) {
                    Icon(AppIcons.Close, contentDescription = stringResource(R.string.clear_search))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // 入力するたびに結果を更新しているので、キーボードを閉じるだけにする
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/**
 * 検索の結果。曲を押すとアルバムを開くだけで、再生とキューは変えない。
 *
 * @param search 照合用の文字列を用意する処理を含むので、メインスレッドの外で呼ぶ
 */
@Composable
fun SearchScreen(
    query: String,
    search: (String) -> LibrarySearch.Result,
    analyzed: Set<String>,
    currentTrackId: Long?,
    onOpenAlbum: (Album) -> Unit,
    onOpenWork: (Work) -> Unit,
    onOpenSong: (LibrarySearch.Song) -> Unit,
    onPlayAlbum: (Album) -> Unit,
    onAddAlbum: (Album) -> Unit,
    onPlayWork: (Performance) -> Unit,
    onAddWork: (Performance) -> Unit,
    onOpenWorkAlbum: (Performance) -> Unit,
    onAddSong: (LibrarySearch.Song) -> Unit,
) {
    // 検索語が変わっても、新しい結果が出るまで前の結果を表示し続ける（入力するたびに一覧が消えないように）
    var latest by remember { mutableStateOf<LibrarySearch.Result?>(null) }
    LaunchedEffect(query, search) { latest = withContext(Dispatchers.Default) { search(query) } }
    val result = latest ?: return

    if (result.query.isBlank()) return
    if (result.isEmpty) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) { Text(stringResource(R.string.no_results)) }
        return
    }
    // 検索語を変えたら先頭から表示する。アルバムを開いて戻ったときは、元の位置と、すべて表示した状態に戻す
    val listState = rememberSaveable(result.query, saver = LazyListState.Saver) { LazyListState() }
    var allAlbums by rememberSaveable(result.query) { mutableStateOf(false) }
    var allWorks by rememberSaveable(result.query) { mutableStateOf(false) }
    var allSongs by rememberSaveable(result.query) { mutableStateOf(false) }

    // キーボードに隠れた結果を見られるよう、スクロールを始めたら閉じる
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) keyboard?.hide() }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        section("albums", R.string.found_albums, R.string.show_all_albums, result.albums, allAlbums, onShowAll = { allAlbums = true }, key = { it.key }) { album ->
            AlbumItem(album, analyzed, onOpen = { onOpenAlbum(album) }, onPlay = { onPlayAlbum(album) }, onAdd = { onAddAlbum(album) })
        }
        section("works", R.string.found_works, R.string.show_all_works, result.works, allWorks, onShowAll = { allWorks = true }, key = { it.key }) { work ->
            WorkItem(
                work,
                // 作曲家ごとの一覧ではないので、作曲家も表示する
                title = libraryText().workTitle(work.composer, work.title),
                analyzed = analyzed,
                onOpen = { onOpenWork(work) },
                onPlay = onPlayWork,
                onAdd = onAddWork,
                onOpenAlbum = onOpenWorkAlbum,
            )
        }
        section("tracks", R.string.found_tracks, R.string.show_all_tracks, result.songs, allSongs, onShowAll = { allSongs = true }, key = { it.track.id.toString() }) { song ->
            SongItem(song, analyzed, song.track.id == currentTrackId, onOpen = { onOpenSong(song) }, onAdd = { onAddSong(song) })
        }
    }
}

/** 見出しと、見つかったもの（[name] は一覧のキーに使う）。多いときは最初の [INITIAL_COUNT] 件だけを表示し、残りは「すべて表示」で表示する。 */
private fun <T> LazyListScope.section(
    name: String,
    @StringRes heading: Int,
    @StringRes showAllLabel: Int,
    found: List<T>,
    showAll: Boolean,
    onShowAll: () -> Unit,
    key: (T) -> String,
    row: @Composable (T) -> Unit,
) {
    if (found.isEmpty()) return
    item(key = "$name-heading") {
        Text(
            stringResource(heading, found.size),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    items(if (showAll) found else found.take(INITIAL_COUNT), key = { "$name/${key(it)}" }) { row(it) }
    if (!showAll && found.size > INITIAL_COUNT) {
        item(key = "$name-all") {
            TextButton(onClick = onShowAll, modifier = Modifier.padding(horizontal = 4.dp)) { Text(stringResource(showAllLabel)) }
        }
    }
}

@Composable
private fun SongItem(song: LibrarySearch.Song, analyzed: Set<String>, current: Boolean, onOpen: () -> Unit, onAdd: () -> Unit) {
    val track = song.track
    ListItem(
        onClick = onOpen,
        leadingContent = { AlbumArt(track.albumId, track.uri, 48.dp) },
        supportingContent = {
            Column {
                track.artist?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(
                    song.album.title,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = { TrackTrailing(track, analyzed, current, onAdd = onAdd) },
    ) {
        Text(track.title, color = trackTitleColor(current), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider()
}
