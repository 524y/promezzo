package app.promezzo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import app.promezzo.R
import app.promezzo.library.composerName
import app.promezzo.library.heading
import app.promezzo.library.join
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.promezzo.CurveNotice
import app.promezzo.LibraryState
import app.promezzo.MainViewModel
import app.promezzo.GainGraphState
import app.promezzo.NowPlaying
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.dsp.ZoomWindow
import app.promezzo.playback.DspSettings
import app.promezzo.library.Album
import app.promezzo.library.AlbumRow
import app.promezzo.library.AlbumRows
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.Performance
import app.promezzo.library.Track
import app.promezzo.library.Work
import app.promezzo.library.WorkKind
import app.promezzo.library.showsHeadings

/** 一覧の上部のタブ */
private enum class LibraryTab(@param:StringRes val label: Int) { COMPOSERS(R.string.composers), ALBUMS(R.string.albums) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromezzoApp(viewModel: MainViewModel) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val dspSettings by viewModel.dspSettings.collectAsStateWithLifecycle()
    val curveNotice by viewModel.curveNotice.collectAsStateWithLifecycle()
    val playbackFailure by viewModel.playbackFailure.collectAsStateWithLifecycle()
    val searchFailure by viewModel.searchFailure.collectAsStateWithLifecycle()
    val gainGraph by viewModel.gainGraph.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val showDetails by viewModel.showDetails.collectAsStateWithLifecycle()
    val analyzed by viewModel.analyzedIds.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.COMPOSERS) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var screens by rememberSaveable(stateSaver = ScreenStackSaver) { mutableStateOf(ScreenStack()) }
    // 開いて戻ったときにスクロール位置と絞り込みを戻せるよう、タブの一覧の状態をここで持つ。開いた画面の状態は screenStates が持つ
    val albumListState = rememberLazyListState()
    val albumKind = rememberSaveable { mutableStateOf<WorkKind?>(null) }
    val composerListState = rememberLazyListState()
    val screenStates = rememberSaveableStateHolder()

    val loaded = library as? LibraryState.Loaded
    // 曲の削除などで表示するものがなくなった画面は、履歴から除く
    val shown = remember(screens, loaded) {
        if (loaded == null) ScreenStack() else screens.retain { loaded.has(it) }
    }
    val current = shown.top

    fun show(next: ScreenStack) {
        val kept = next.entries.map { it.id }.toSet()
        screens.entries.filter { it.id !in kept }.forEach { screenStates.removeState(it.id) }
        screens = next
    }
    fun open(screen: Screen) = show(shown.push(screen))
    fun back() = show(shown.pop())
    // 演奏が 1 つだけの作品は、演奏の一覧を飛ばして楽章の一覧を開く
    fun open(work: Work) =
        open(work.performances.singleOrNull()?.let { Screen.Performance(work.key, it.id) } ?: Screen.Work(work.key))
    // 演奏が入っているアルバムを、その演奏の位置で開く
    fun openAlbum(performance: Performance) = open(Screen.Album(performance.album.key, performance.tracks.first().id))
    BackHandler(enabled = current != null) { back() }

    val resources = LocalResources.current
    val text = libraryText()
    val title = when (val screen = current?.screen) {
        is Screen.Composer -> loaded?.composer(screen.key)?.let { text.composerName(it.composer) }
        is Screen.Work -> loaded?.work(screen.key)?.title
        is Screen.Performance -> loaded?.work(screen.workKey)?.title
        is Screen.Album -> loaded?.album(screen.key)?.title
        Screen.Search -> stringResource(R.string.search)
        Screen.Queue -> stringResource(R.string.queue_title, queue.entries.size)
        null -> null
    } ?: "promezzo"

    // キューに追加したことを知らせる。続けて追加したら、前の知らせを待たずに置き換える
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun added(count: Int) {
        if (count == 0) return
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getQuantityString(R.plurals.added_to_queue, count, count))
        }
    }

    fun noBrowser() {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(resources.getString(R.string.no_browser))
        }
    }

    // 再生できなかった曲があることを知らせる。画面を見ていない間に起きることが多いので、閉じるまで表示する
    LaunchedEffect(playbackFailure) {
        val failure = playbackFailure ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(failure.message(resources), withDismissAction = true, duration = SnackbarDuration.Indefinite)
        viewModel.dismissPlaybackFailure(failure)
    }

    // 音声などで頼まれた曲がないことを知らせる
    LaunchedEffect(searchFailure) {
        val query = searchFailure ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(resources.getString(R.string.no_track_for_query, query), duration = SnackbarDuration.Long)
        viewModel.dismissSearchFailure()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        if (current?.screen == Screen.Search) {
                            SearchField(searchQuery, onChange = { searchQuery = it })
                        } else {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        if (current != null) {
                            IconButton(onClick = { back() }) {
                                Icon(AppIcons.Back, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        if (current?.screen == Screen.Queue) {
                            TextButton(onClick = viewModel::clearQueue, enabled = queue.entries.isNotEmpty()) {
                                Text(stringResource(R.string.clear_queue))
                            }
                        } else if (loaded != null) {
                            if (current?.screen != Screen.Search) {
                                IconButton(onClick = { searchQuery = ""; open(Screen.Search) }) {
                                    Icon(AppIcons.Search, contentDescription = stringResource(R.string.search))
                                }
                            }
                            IconButton(onClick = { open(Screen.Queue) }) {
                                Icon(AppIcons.Queue, contentDescription = stringResource(R.string.queue))
                            }
                        }
                        if (current == null) AppMenu(onNoBrowser = ::noBrowser)
                    },
                )
                if (loaded != null && current == null) {
                    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                        LibraryTab.entries.forEach { t ->
                            Tab(selected = tab == t, onClick = { tab = t }, text = { Text(stringResource(t.label)) })
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (nowPlaying.hasMedia) {
                NowPlayingBar(
                    state = nowPlaying,
                    notice = curveNotice,
                    onPlayPause = viewModel::togglePlayPause,
                    onNext = { viewModel.next() },
                    onPrevious = { viewModel.previous() },
                    onSeek = { viewModel.seekTo(it) },
                    onOpenAlbum = {
                        loaded?.albumOf(nowPlaying.trackId)?.let { open(Screen.Album(it.key, nowPlaying.trackId)) }
                    },
                    dspSettings = dspSettings,
                    gainGraph = gainGraph,
                    showDetails = showDetails,
                    onToggleDetails = viewModel::toggleDetails,
                    onLevel = viewModel::setLevel,
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val state = library) {
                LibraryState.NeedsPermission -> PermissionRequest(onGranted = viewModel::refreshLibrary)
                LibraryState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is LibraryState.Loaded -> if (current == null) {
                    when (tab) {
                        LibraryTab.ALBUMS -> AlbumList(
                            state.albums,
                            state.catalog::kinds,
                            albumListState,
                            albumKind,
                            analyzed,
                            onOpen = { open(Screen.Album(it.key)) },
                            onPlay = { viewModel.play(it, 0) },
                            onAdd = { added(viewModel.addToQueue(it)) },
                        )
                        LibraryTab.COMPOSERS ->
                            ComposerList(state.catalog.composers, composerListState, onOpen = { open(Screen.Composer(it.key)) })
                    }
                } else {
                    screenStates.SaveableStateProvider(current.id) {
                        when (val screen = current.screen) {
                            is Screen.Composer -> state.composer(screen.key)?.let { composer ->
                                WorkList(
                                    composer.works,
                                    analyzed,
                                    onOpen = { open(it) },
                                    onPlay = { viewModel.play(it, 0) },
                                    onAdd = { added(viewModel.addToQueue(it)) },
                                    onOpenAlbum = { openAlbum(it) },
                                )
                            }
                            is Screen.Work -> state.work(screen.key)?.let { work ->
                                PerformanceList(
                                    work,
                                    analyzed,
                                    onOpen = { open(Screen.Performance(work.key, it.id)) },
                                    onPlay = { viewModel.play(it, 0) },
                                    onAdd = { added(viewModel.addToQueue(it)) },
                                    onOpenAlbum = { openAlbum(it) },
                                )
                            }
                            is Screen.Performance -> state.performance(screen)?.let { performance ->
                                MovementList(
                                    performance,
                                    analyzed,
                                    nowPlaying.trackId,
                                    onPlay = { index -> viewModel.play(performance, index) },
                                    onAdd = { added(viewModel.addToQueue(performance)) },
                                    onAddTrack = { index -> added(viewModel.addToQueue(performance, index)) },
                                    onOpenAlbum = { openAlbum(performance) },
                                )
                            }
                            is Screen.Album -> state.album(screen.key)?.let { album ->
                                AlbumDetail(
                                    album,
                                    state.catalog.segmentsByAlbum[album.key].orEmpty(),
                                    analyzed,
                                    nowPlaying.trackId,
                                    scrollToTrackId = screen.trackId,
                                    onPlay = { index -> viewModel.play(album, index) },
                                    onAdd = { added(viewModel.addToQueue(album)) },
                                    onAddTrack = { index -> added(viewModel.addToQueue(album, index)) },
                                    onPlayWork = { viewModel.play(it, 0) },
                                    onAddWork = { added(viewModel.addToQueue(it)) },
                                )
                            }
                            Screen.Search -> SearchScreen(
                                searchQuery,
                                search = remember(state) { { state.search.search(it) } },
                                analyzed,
                                nowPlaying.trackId,
                                onOpenAlbum = { open(Screen.Album(it.key)) },
                                onOpenWork = { open(it) },
                                onOpenSong = { open(Screen.Album(it.album.key, it.track.id)) },
                                onPlayAlbum = { viewModel.play(it, 0) },
                                onAddAlbum = { added(viewModel.addToQueue(it)) },
                                onPlayWork = { viewModel.play(it, 0) },
                                onAddWork = { added(viewModel.addToQueue(it)) },
                                onOpenWorkAlbum = { openAlbum(it) },
                                onAddSong = { added(viewModel.addToQueue(it.album, it.index)) },
                            )
                            Screen.Queue ->
                                QueueScreen(queue, onPlay = viewModel::playQueueItem, onRemove = viewModel::removeQueueItem)
                        }
                    }
                }
            }
        }
    }
}

private val ScreenStackSaver = listSaver<ScreenStack, String>(
    save = { it.toStrings() },
    restore = { ScreenStack.fromStrings(it) },
)

private fun LibraryState.Loaded.composer(key: String) = catalog.composers.find { it.key == key }

private fun LibraryState.Loaded.work(key: String) = catalog.composers.firstNotNullOfOrNull { c -> c.works.find { it.key == key } }

private fun LibraryState.Loaded.performance(screen: Screen.Performance) =
    work(screen.workKey)?.performances?.find { it.id == screen.id }

private fun LibraryState.Loaded.album(key: String) = albums.find { it.key == key }

private fun LibraryState.Loaded.albumOf(trackId: Long?) = albums.find { a -> a.tracks.any { it.id == trackId } }

/** 画面に表示するものが、今の一覧にあるか。 */
private fun LibraryState.Loaded.has(screen: Screen): Boolean = when (screen) {
    is Screen.Composer -> composer(screen.key) != null
    is Screen.Work -> work(screen.key) != null
    is Screen.Performance -> performance(screen) != null
    is Screen.Album -> album(screen.key) != null
    Screen.Search, Screen.Queue -> true
}

@Composable
private fun PermissionRequest(onGranted: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted()
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.permission_reason))
        Button(onClick = { launcher.launch(Manifest.permission.READ_MEDIA_AUDIO) }, Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.grant_permission))
        }
    }
}

@Composable
private fun AlbumList(
    albums: List<Album>,
    kindsOf: (Album) -> Set<WorkKind>,
    listState: LazyListState,
    chosenKind: MutableState<WorkKind?>,
    analyzed: Set<String>,
    onOpen: (Album) -> Unit,
    onPlay: (Album) -> Unit,
    onAdd: (Album) -> Unit,
) {
    if (albums.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.no_music))
        }
        return
    }
    KindFilteredList(albums, kindsOf, listState, chosenKind) { shown ->
        items(shown, key = { it.key }) { album ->
            AlbumItem(album, analyzed, onOpen = { onOpen(album) }, onPlay = { onPlay(album) }, onAdd = { onAdd(album) })
        }
    }
}

/** アルバムの行。 */
@Composable
fun AlbumItem(album: Album, analyzed: Set<String>, onOpen: () -> Unit, onPlay: () -> Unit, onAdd: () -> Unit) {
    val text = libraryText()
    val first = album.tracks.first()
    ListItem(
        onClick = onOpen,
        leadingContent = { AlbumArt(first.albumId, first.uri, 56.dp) },
        supportingContent = {
            // ListItem の各欄は要素を重ねて配置するので、複数行は Column で並べる
            Column {
                Text(
                    text.join(album.artist, text.tracks(album.tracks.size), formatDuration(album.durationMs)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text.join(formatSummary(album.tracks), analysisLabel(album.tracks, analyzed)),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = { QueueMenu(onPlay = onPlay, onAdd = onAdd) },
    ) {
        Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider()
}

/**
 * アルバムの曲の一覧。作品が複数あるアルバムでは、作品の名前を見出しにする（推定した作品の区切りの確認にもなる）。
 * 見出しのメニューで、その作品だけを再生・キューに追加できる。
 *
 * @param scrollToTrackId 開いたときに見える位置までスクロールする曲。null なら先頭から表示する
 */
@Composable
private fun AlbumDetail(
    album: Album,
    works: List<Performance>,
    analyzed: Set<String>,
    currentTrackId: Long?,
    scrollToTrackId: Long?,
    onPlay: (Int) -> Unit,
    onAdd: () -> Unit,
    onAddTrack: (Int) -> Unit,
    onPlayWork: (Performance) -> Unit,
    onAddWork: (Performance) -> Unit,
) {
    val multiDisc = album.tracks.map { it.discNumber }.distinct().size > 1
    val rows = remember(album, works) { AlbumRows.build(album, works) }
    val headings = works.showsHeadings()
    val movementNames = remember(works) { works.flatMap { p -> p.tracks.map { it.id }.zip(p.segment.movements) }.toMap() }
    // 別の画面から戻ったときは、この位置ではなく、前に表示していた位置に戻る
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = AlbumRows.scrollIndex(rows, scrollToTrackId))
    // 検索で選んだ曲と、作曲家のタブから開いた作品の最初の曲は、この画面で再生を始めるまで背景の色で示す。再生中の曲には別の印があるので付けない
    var highlightedId by rememberSaveable { mutableStateOf(scrollToTrackId.takeIf { it != currentTrackId }) }
    fun playFrom(index: Int) {
        highlightedId = null
        onPlay(index)
    }
    LazyColumn(state = listState) {
        items(
            rows,
            key = { row ->
                when (row) {
                    AlbumRow.Header -> "header"
                    is AlbumRow.Heading -> "work-${row.work.id}"
                    is AlbumRow.Song -> row.track.id
                }
            },
        ) { row ->
            when (row) {
                AlbumRow.Header -> AlbumHeader(album, analyzed, onPlay = { playFrom(0) }, onAdd = onAdd)
                is AlbumRow.Heading -> WorkHeading(row.work, onPlay = { highlightedId = null; onPlayWork(row.work) }, onAdd = { onAddWork(row.work) })
                is AlbumRow.Song -> SongRow(
                    row.track,
                    movementName = if (headings) movementNames[row.track.id] else null,
                    multiDisc = multiDisc,
                    analyzed = analyzed,
                    current = row.track.id == currentTrackId,
                    highlighted = row.track.id == highlightedId,
                    onPlay = { playFrom(row.index) },
                    onAdd = { onAddTrack(row.index) },
                )
            }
        }
    }
}

/** アルバムの画面の先頭：アルバムアート、アルバム名、再生とキューに追加のボタン。 */
@Composable
private fun AlbumHeader(album: Album, analyzed: Set<String>, onPlay: () -> Unit, onAdd: () -> Unit) {
    val text = libraryText()
    val first = album.tracks.first()
    Column {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(first.albumId, first.uri, 120.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                album.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                Text(
                    text.join(
                        text.tracks(album.tracks.size),
                        formatDuration(album.durationMs),
                        formatSummary(album.tracks),
                        analysisLabel(album.tracks, analyzed),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        QueueButtons(onPlay = onPlay, onAdd = onAdd)
        HorizontalDivider()
    }
}

/** 作品の見出し。 */
@Composable
private fun WorkHeading(work: Performance, onPlay: () -> Unit, onAdd: () -> Unit) {
    // メニューのボタンの右端を、曲の行のメニュー（ListItem の余白 16 dp）とそろえる
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            libraryText().heading(work),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        QueueMenu(onPlay = onPlay, onAdd = onAdd)
    }
}

/**
 * アルバムの曲の行。
 *
 * @param movementName 作品の見出しがあるアルバムでの楽章名。見出しがなければ null
 */
@Composable
private fun SongRow(
    track: Track,
    movementName: String?,
    multiDisc: Boolean,
    analyzed: Set<String>,
    current: Boolean,
    highlighted: Boolean,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
) {
    ListItem(
        onClick = onPlay,
        leadingContent = {
            Text(
                if (multiDisc) "${track.discNumber}-${track.trackNumber}" else "${track.trackNumber}",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(36.dp),
            )
        },
        supportingContent = {
            Column {
                if (movementName != null && movementName != track.title) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(listOfNotNull(track.composer, track.artist).joinToString(" / "), maxLines = 1)
                AudioFormatLabel.of(track)?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        },
        trailingContent = { TrackTrailing(track, analyzed, current, onAdd = onAdd) },
        colors = if (highlighted) {
            // 文字の色を変えずに読めるよう、背景に主要色を薄く重ねる
            ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    .compositeOver(MaterialTheme.colorScheme.surface),
            )
        } else {
            ListItemDefaults.colors()
        },
    ) {
        Text(movementName ?: track.title, color = trackTitleColor(current))
    }
}

@Composable
private fun NowPlayingBar(
    state: NowPlaying,
    notice: CurveNotice?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenAlbum: () -> Unit,
    dspSettings: DspSettings,
    gainGraph: GainGraphState,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onLevel: (Int) -> Unit,
) {
    // スライダー操作中は再生位置の更新で表示が戻らないよう、操作中の値を別に持つ
    var dragValue by remember { mutableStateOf<Float?>(null) }
    // 停止中にグラフのタップかスワイプで選んだ位置。その周辺を拡大する。再生を始める・曲やシークで位置が変わると消し、再生位置の周辺に戻す
    var inspectedMs by remember(state.trackUri, state.showsPause) { mutableStateOf<Long?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val progress = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)

    Surface(tonalElevation = 3.dp) {
        // 画面の下端のジェスチャーの領域に重ならないよう上げる。ジェスチャーのバーを表示しない設定では
        // navigationBars が 0 になるので、上にスワイプする操作の領域（mandatorySystemGestures）と大きいほうを使う
        Column(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(WindowInsets.mandatorySystemGestures).only(WindowInsetsSides.Bottom),
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // 曲の情報と再生の操作。アルバムアートを押すと曲のアルバムを開き、曲名を押すと詳細の表示と非表示を切り替える
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.albumId != null && state.trackUri != null) {
                    val description = stringResource(R.string.current_album)
                    AlbumArt(
                        state.albumId,
                        state.trackUri,
                        48.dp,
                        Modifier
                            .clickable(onClickLabel = stringResource(R.string.open_album), role = Role.Button, onClick = onOpenAlbum)
                            .semantics { contentDescription = description },
                    )
                }
                Column(Modifier.weight(1f).clickable(onClick = onToggleDetails).padding(start = 12.dp)) {
                    Text(state.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // 解析を待っている間などは、作曲家と演奏者の代わりに知らせを表示する（パネルの高さを変えないため）
                    (notice?.let { stringResource(it.text) } ?: state.subtitle)?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (notice != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // 演奏者の名前が長くても見えるよう、音源の種類は別の行にする
                    if (showDetails) {
                        state.format?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                IconButton(onClick = { inspectedMs = null; onPrevious() }, enabled = state.hasPrevious) {
                    Icon(AppIcons.SkipPrevious, contentDescription = stringResource(R.string.previous_track))
                }
                IconButton(onClick = onPlayPause) {
                    Icon(if (state.showsPause) AppIcons.Pause else AppIcons.Play, contentDescription = stringResource(if (state.showsPause) R.string.pause else R.string.play))
                }
                IconButton(onClick = onNext, enabled = state.hasNext) {
                    Icon(AppIcons.SkipNext, contentDescription = stringResource(R.string.next_track))
                }
            }
            if (showDetails) {
                // シークバーの操作中は、移動先の位置の周辺を拡大する。gainGraph は一定の間隔でしか更新されないので、
                // シークの直後に前の位置へ戻って見えないよう、位置は state のものを使う
                val shownMs = dragValue?.let { (it * duration).toLong() } ?: state.positionMs
                GainGraphView(
                    gainGraph,
                    positionMs = shownMs,
                    window = inspectedMs?.takeIf { dragValue == null }?.let { ZoomWindow.centeredAt(it, gainGraph.durationMs) }
                        ?: ZoomWindow.aroundPlayhead(shownMs, gainGraph.durationMs),
                    onInspect = if (state.showsPause) null else { ms -> inspectedMs = ms },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
                // タップでもドラッグでも、指を離したときにその位置へシークする
                Slider(
                    value = dragValue ?: progress,
                    onValueChange = { dragValue = it },
                    onValueChangeFinished = {
                        dragValue?.let { onSeek((it * duration).toLong()) }
                        inspectedMs = null
                        dragValue = null
                    },
                )
                Text(
                    "${formatDuration(state.positionMs)} / ${formatDuration(state.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
            LevelSelector(dspSettings, showDetails, onToggleDetails, onLevel)
        }
    }
}

/** 処理の強さ（OFF・Low・High）の選択と、詳細の表示の切り替え。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LevelSelector(
    settings: DspSettings,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onLevel: (Int) -> Unit,
) {
    val levels = ProcessingLevel.all.toList()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            levels.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = settings.level == level,
                    onClick = { onLevel(level) },
                    shape = SegmentedButtonDefaults.itemShape(index, levels.size),
                    icon = {},
                ) {
                    Text(ProcessingLevel.label(level))
                }
            }
        }
        IconButton(onClick = onToggleDetails) {
            Icon(
                if (showDetails) AppIcons.ExpandMore else AppIcons.ExpandLess,
                contentDescription = stringResource(if (showDetails) R.string.hide_details else R.string.show_details),
            )
        }
    }
    // 選んでいる段階の値
    val preset = ProcessingLevel.presetOf(settings.level)
    Text(
        if (preset == null) {
            stringResource(R.string.level_off_description)
        } else {
            stringResource(
                R.string.level_description,
                formatLufs(preset.params.targetLufs),
                preset.params.rangeLu.toInt(),
                preset.params.maxBoostDb.toInt(),
            )
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
