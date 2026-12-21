package app.promezzo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.promezzo.LibraryState
import app.promezzo.MainViewModel
import app.promezzo.DspMeter
import app.promezzo.GainGraphState
import app.promezzo.NowPlaying
import app.promezzo.dsp.AccentHandling
import app.promezzo.dsp.GainMethod
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.dsp.VolumeCeiling
import app.promezzo.playback.DspSettings
import app.promezzo.library.Album
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.Performance
import app.promezzo.resume.ResumePoint
import app.promezzo.resume.ResumeRules

/** 一覧の上部のタブ */
private enum class LibraryTab(val label: String) { COMPOSERS("作曲家"), ALBUMS("アルバム") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromezzoApp(viewModel: MainViewModel) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val dspSettings by viewModel.dspSettings.collectAsStateWithLifecycle()
    val dspMeter by viewModel.dspMeter.collectAsStateWithLifecycle()
    val gainGraph by viewModel.gainGraph.collectAsStateWithLifecycle()
    val showDetails by viewModel.showDetails.collectAsStateWithLifecycle()
    val resumePoints by viewModel.resumePoints.collectAsStateWithLifecycle()
    val analyzed by viewModel.analyzedIds.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.COMPOSERS) }
    var openAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var composerKey by rememberSaveable { mutableStateOf<String?>(null) }
    var workKey by rememberSaveable { mutableStateOf<String?>(null) }
    var performanceId by rememberSaveable { mutableStateOf<String?>(null) }
    // 開いて戻ったときにスクロール位置を戻せるよう、一覧の状態をここで持つ
    val albumListState = rememberLazyListState()
    val composerListState = rememberLazyListState()
    val workListState = rememberSaveable(composerKey, saver = LazyListState.Saver) { LazyListState() }

    val loaded = library as? LibraryState.Loaded
    val openAlbum = loaded?.albums?.find { it.key == openAlbumKey }
    val composer = loaded?.catalog?.composers?.find { it.key == composerKey }
    val work = composer?.works?.find { it.key == workKey }
    val performance = work?.performances?.find { it.id == performanceId }

    // 1 つ前の階層に戻る。演奏が 1 つだけの作品は演奏の一覧を飛ばしたので、作品の一覧に戻る
    fun back() {
        when {
            tab == LibraryTab.ALBUMS -> openAlbumKey = null
            performance != null -> {
                performanceId = null
                if (work.performances.size == 1) workKey = null
            }
            work != null -> workKey = null
            else -> composerKey = null
        }
    }
    val canGoBack = if (tab == LibraryTab.ALBUMS) openAlbum != null else composer != null
    BackHandler(enabled = canGoBack) { back() }

    val title = when (tab) {
        LibraryTab.ALBUMS -> openAlbum?.title
        LibraryTab.COMPOSERS -> work?.title ?: composer?.title()
    } ?: "promezzo"

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        if (canGoBack) {
                            IconButton(onClick = { back() }) {
                                Icon(AppIcons.Back, contentDescription = "戻る")
                            }
                        }
                    },
                )
                if (loaded != null && !canGoBack) {
                    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                        LibraryTab.entries.forEach { t ->
                            Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) })
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (nowPlaying.hasMedia) {
                NowPlayingBar(
                    state = nowPlaying,
                    onPlayPause = viewModel::togglePlayPause,
                    onNext = { viewModel.next() },
                    onPrevious = { viewModel.previous() },
                    onSeek = { viewModel.seekTo(it) },
                    dspSettings = dspSettings,
                    dspMeter = dspMeter,
                    gainGraph = gainGraph,
                    showDetails = showDetails,
                    onToggleDetails = viewModel::toggleDetails,
                    onLevel = viewModel::setLevel,
                    onAccent = viewModel::setAccentHandling,
                    onMethod = viewModel::setGainMethod,
                    onCeiling = viewModel::setVolumeCeiling,
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val state = library) {
                LibraryState.NeedsPermission -> PermissionRequest(onGranted = viewModel::onPermissionGranted)
                LibraryState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is LibraryState.Loaded -> when (tab) {
                    LibraryTab.ALBUMS ->
                        if (openAlbum != null) {
                            AlbumDetail(
                                openAlbum,
                                state.catalog.segmentsByAlbum[openAlbum.key].orEmpty(),
                                analyzed,
                                resumePoints,
                                onPlay = { index -> viewModel.play(openAlbum, index) },
                                onResume = { point -> viewModel.resume(openAlbum, point) },
                            )
                        } else {
                            val inProgress = remember(state.catalog, resumePoints) {
                                state.albums.filterTo(HashSet()) { album ->
                                    state.catalog.segmentsByAlbum[album.key].orEmpty().any { it.id in resumePoints }
                                }.mapTo(HashSet()) { it.key }
                            }
                            AlbumList(state.albums, albumListState, analyzed, inProgress, onOpen = { openAlbumKey = it.key })
                        }
                    LibraryTab.COMPOSERS -> when {
                        performance != null -> MovementList(
                            performance,
                            analyzed,
                            resumePoints[performance.id],
                            onPlay = { index -> viewModel.play(performance, index) },
                            onResume = { point -> viewModel.resume(performance, point) },
                        )
                        work != null -> PerformanceList(work, analyzed, resumePoints, onOpen = { performanceId = it.id })
                        composer != null -> WorkList(composer.works, workListState, analyzed, resumePoints, onOpen = { w ->
                            workKey = w.key
                            // 演奏が 1 つだけなら、演奏の一覧を飛ばして楽章の一覧を開く
                            performanceId = w.performances.singleOrNull()?.id
                        })
                        else -> ComposerList(state.catalog.composers, composerListState, onOpen = { composerKey = it.key })
                    }
                }
            }
        }
    }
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
        Text("端末内の音楽ファイルを読み込むために、音楽とオーディオへのアクセスを許可してください。")
        Button(onClick = { launcher.launch(Manifest.permission.READ_MEDIA_AUDIO) }, Modifier.padding(top = 16.dp)) {
            Text("アクセスを許可")
        }
    }
}

@Composable
private fun AlbumList(
    albums: List<Album>,
    listState: LazyListState,
    analyzed: Set<String>,
    inProgress: Set<String>,
    onOpen: (Album) -> Unit,
) {
    if (albums.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("音楽ファイルが見つかりません")
        }
        return
    }
    LazyColumn(state = listState) {
        items(albums, key = { it.key }) { album ->
            val first = album.tracks.first()
            ListItem(
                onClick = { onOpen(album) },
                leadingContent = { AlbumArt(first.albumId, first.uri, 56.dp) },
                supportingContent = {
                    // ListItem の各欄は要素を重ねて配置するので、複数行は Column で並べる
                    Column {
                        Text(
                            listOfNotNull(album.artist, "${album.tracks.size} 曲", formatDuration(album.durationMs))
                                .joinToString(" ・ "),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(
                                if (album.key in inProgress) IN_PROGRESS_LABEL else null,
                                AudioFormatLabel.summary(album.tracks),
                                analysisLabel(album.tracks, analyzed),
                            ).joinToString(" ・ "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            ) {
                Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

/** アルバムの曲の一覧。作品が複数あるアルバムでは、作品の名前を見出しにする（推定した作品の区切りの確認にもなる）。 */
@Composable
private fun AlbumDetail(
    album: Album,
    works: List<Performance>,
    analyzed: Set<String>,
    resumePoints: Map<String, ResumePoint>,
    onPlay: (Int) -> Unit,
    onResume: (ResumePoint) -> Unit,
) {
    val multiDisc = album.tracks.map { it.discNumber }.distinct().size > 1
    val first = album.tracks.first()
    // 曲の ID から、その曲で始まる作品
    val workStarts = if (works.size > 1 || works.singleOrNull()?.segment?.fromAlbumTitle == false) {
        works.associateBy { it.tracks.first().id }
    } else {
        emptyMap()
    }
    val movementNames = works.flatMap { p -> p.tracks.map { it.id }.zip(p.segment.movements) }.toMap()
    LazyColumn {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(first.albumId, first.uri, 120.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    album.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    Text(
                        listOfNotNull(
                            "${album.tracks.size} 曲",
                            formatDuration(album.durationMs),
                            AudioFormatLabel.summary(album.tracks),
                            analysisLabel(album.tracks, analyzed),
                        ).joinToString(" ・ "),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            // アルバムの作品のうち、最後に聴いていた作品の続き
            ResumeRules.latest(resumePoints, works.map { it.id })?.second?.let { point ->
                val track = album.tracks.find { it.id.toString() == point.mediaId }
                if (track != null) ResumeButton(movementNames[track.id] ?: track.title, point) { onResume(point) }
            }
            HorizontalDivider()
        }
        album.tracks.forEachIndexed { index, track ->
            workStarts[track.id]?.let { p ->
                item(key = "work-${p.id}") {
                    Text(
                        listOfNotNull(p.segment.composer?.displayName, p.segment.title).joinToString("：")
                            .let { if (p.segment.fromAlbumTitle) "$it（アルバム名）" else it },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
            }
            item(key = track.id) {
                ListItem(
                    onClick = { onPlay(index) },
                    leadingContent = {
                        Text(
                            if (multiDisc) "${track.discNumber}-${track.trackNumber}" else "${track.trackNumber}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.width(36.dp),
                        )
                    },
                    supportingContent = {
                        Column {
                            if (workStarts.isNotEmpty() && movementNames[track.id] != track.title) {
                                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(listOfNotNull(track.composer, track.artist).joinToString(" / "), maxLines = 1)
                            AudioFormatLabel.of(track)?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    },
                    trailingContent = { TrackTrailing(track, analyzed) },
                ) {
                    Text(if (workStarts.isNotEmpty()) movementNames[track.id] ?: track.title else track.title)
                }
            }
        }
    }
}

@Composable
private fun NowPlayingBar(
    state: NowPlaying,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    dspSettings: DspSettings,
    dspMeter: DspMeter,
    gainGraph: GainGraphState,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onLevel: (Int) -> Unit,
    onAccent: (AccentHandling) -> Unit,
    onMethod: (GainMethod) -> Unit,
    onCeiling: (VolumeCeiling) -> Unit,
) {
    // スライダー操作中は再生位置の更新で表示が戻らないよう、操作中の値を別に持つ
    var dragValue by remember { mutableStateOf<Float?>(null) }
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
            // 曲の情報と再生の操作。曲の情報を押すと詳細の表示と非表示を切り替える
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(onClick = onToggleDetails),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.albumId != null && state.trackUri != null) {
                        AlbumArt(state.albumId, state.trackUri, 48.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(state.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // 演奏者の名前が長くても見えるよう、音源の種類は別の行にする
                        if (showDetails) {
                            state.format?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                IconButton(onClick = onPrevious, enabled = state.hasPrevious) {
                    Icon(AppIcons.SkipPrevious, contentDescription = "前の曲")
                }
                IconButton(onClick = onPlayPause) {
                    Icon(if (state.showsPause) AppIcons.Pause else AppIcons.Play, contentDescription = if (state.showsPause) "一時停止" else "再生")
                }
                IconButton(onClick = onNext, enabled = state.hasNext) {
                    Icon(AppIcons.SkipNext, contentDescription = "次の曲")
                }
            }
            if (showDetails) {
                GainGraphView(gainGraph, Modifier.fillMaxWidth().padding(top = 4.dp))
                // タップでもドラッグでも、指を離したときにその位置へシークする
                Slider(
                    value = dragValue ?: progress,
                    onValueChange = { dragValue = it },
                    onValueChangeFinished = {
                        dragValue?.let { onSeek((it * duration).toLong()) }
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
            if (showDetails) DspDetails(dspSettings, dspMeter, onAccent, onMethod, onCeiling)
        }
    }
}

/** 処理の強さ 0〜4 の選択と、詳細の表示の切り替え。 */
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
                    Text("$level")
                }
            }
        }
        IconButton(onClick = onToggleDetails) {
            Icon(
                if (showDetails) AppIcons.ExpandMore else AppIcons.ExpandLess,
                contentDescription = if (showDetails) "詳細を隠す" else "詳細を表示",
            )
        }
    }
    // 選んでいる段階の場面と値
    val preset = ProcessingLevel.presetOf(settings.level)
    Text(
        if (preset == null) {
            "0 オフ ・ 処理なしで再生"
        } else {
            "${settings.level} ${preset.label} ・ 目標 ${formatLufs(preset.params.targetLufs)} ・ 最大 +${preset.params.maxBoostDb.toInt()} dB"
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 詳細を表示しているときだけ出す、処理の設定と状態。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DspDetails(
    settings: DspSettings,
    meter: DspMeter,
    onAccent: (AccentHandling) -> Unit,
    onMethod: (GainMethod) -> Unit,
    onCeiling: (VolumeCeiling) -> Unit,
) {
    // 事前解析で、各時点のゲインをどう決めるか（聴き比べて決めるための設定）
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("決め方", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            GainMethod.entries.forEachIndexed { index, method ->
                SegmentedButton(
                    selected = settings.method == method,
                    onClick = { onMethod(method) },
                    shape = SegmentedButtonDefaults.itemShape(index, GainMethod.entries.size),
                    icon = {},
                ) {
                    Text(method.label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    Text(
        settings.method.description(settings.preset.params),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp),
    )
    // 事前解析で、短い強音をどう扱うか（聴き比べて決めるための設定）
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("急な強音", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            AccentHandling.entries.forEachIndexed { index, accent ->
                SegmentedButton(
                    selected = settings.accent == accent,
                    onClick = { onAccent(accent) },
                    shape = SegmentedButtonDefaults.itemShape(index, AccentHandling.entries.size),
                    icon = {},
                ) {
                    Text(accent.label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    // 音量上限の保護：処理後の音が「目標 + N LU」を超えないよう下げる
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("音量上限", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            VolumeCeiling.entries.forEachIndexed { index, ceiling ->
                SegmentedButton(
                    selected = settings.ceiling == ceiling,
                    onClick = { onCeiling(ceiling) },
                    shape = SegmentedButtonDefaults.itemShape(index, VolumeCeiling.entries.size),
                    icon = {},
                ) {
                    Text(ceiling.label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    // 行数が変わってパネルの高さが変わらないよう、ゲインの表示は常に 2 行（1 行ずつ省略する）にする
    val source = when {
        !meter.usingCurve -> "リアルタイム"
        meter.curveStage != null -> "事前解析・作品の強弱は${meter.curveStage.label}"
        else -> "事前解析"
    }
    val gainLine: String
    val reductionLine: String
    if (settings.enabled && !meter.active) {
        gainLine = "一時停止中"
        reductionLine = "ゲイン・上限・リミッターは再生中に表示する"
    } else if (settings.enabled) {
        gainLine = "ゲイン ${formatDb(meter.gainDb)}（$source）"
        reductionLine = listOfNotNull(
            if (settings.ceiling != VolumeCeiling.OFF) "上限 ${formatDb(meter.ceilingGainDb)}" else null,
            "リミッター ${formatDb(meter.limiterGainDb)}",
        ).joinToString(" ・ ")
    } else {
        // 処理なしのときは、処理の値（止める前のゲインなど）を出さない
        gainLine = "処理なしで再生中"
        reductionLine = "ゲイン・上限・リミッターはかけていない"
    }
    Text(gainLine, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    Text(reductionLine, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    // 事前解析が正しく働いているかを確かめるための表示
    val details = listOfNotNull(
        if (meter.usingCurve) {
            "曲線の位置 ${formatDuration((meter.curvePositionSeconds * 1000).toLong())}" +
                " / ${formatDuration((meter.curveLengthSeconds * 1000).toLong())}"
        } else {
            null
        },
        meter.analysisRange?.let { (low, high) -> "解析 弱 ${formatLufs(low)} ・ 強 ${formatLufs(high)}" },
    )
    if (details.isNotEmpty()) {
        Text(details.joinToString(" ・ "), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
