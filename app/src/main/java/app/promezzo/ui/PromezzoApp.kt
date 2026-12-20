package app.promezzo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import app.promezzo.NowPlaying
import app.promezzo.dsp.AccentHandling
import app.promezzo.dsp.Preset
import app.promezzo.playback.DspSettings
import app.promezzo.library.Album
import app.promezzo.library.AudioFormatLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromezzoApp(viewModel: MainViewModel) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val dspSettings by viewModel.dspSettings.collectAsStateWithLifecycle()
    val dspMeter by viewModel.dspMeter.collectAsStateWithLifecycle()
    var openAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    // アルバムを開いて戻ったときにスクロール位置を戻せるよう、一覧の状態をここで持つ
    val albumListState = rememberLazyListState()
    val openAlbum = (library as? LibraryState.Loaded)?.albums?.find { it.key == openAlbumKey }

    BackHandler(enabled = openAlbum != null) { openAlbumKey = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(openAlbum?.title ?: "promezzo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (openAlbum != null) {
                        IconButton(onClick = { openAlbumKey = null }) {
                            Icon(AppIcons.Back, contentDescription = "戻る")
                        }
                    }
                },
            )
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
                    onPreset = viewModel::setPreset,
                    onProcessingEnabled = viewModel::setProcessingEnabled,
                    onAccent = viewModel::setAccentHandling,
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val state = library) {
                LibraryState.NeedsPermission -> PermissionRequest(onGranted = viewModel::onPermissionGranted)
                LibraryState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is LibraryState.Loaded ->
                    if (openAlbum != null) {
                        AlbumDetail(openAlbum, onPlay = { index -> viewModel.play(openAlbum, index) })
                    } else {
                        AlbumList(state.albums, albumListState, onOpen = { openAlbumKey = it.key })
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
private fun AlbumList(albums: List<Album>, listState: LazyListState, onOpen: (Album) -> Unit) {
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
                        AudioFormatLabel.summary(album.tracks)?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            ) {
                Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun AlbumDetail(album: Album, onPlay: (Int) -> Unit) {
    val multiDisc = album.tracks.map { it.discNumber }.distinct().size > 1
    val first = album.tracks.first()
    LazyColumn {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(first.albumId, first.uri, 120.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    album.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    Text(
                        listOfNotNull("${album.tracks.size} 曲", formatDuration(album.durationMs), AudioFormatLabel.summary(album.tracks))
                            .joinToString(" ・ "),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            HorizontalDivider()
        }
        itemsIndexed(album.tracks, key = { _, t -> t.id }) { index, track ->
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
                        Text(listOfNotNull(track.composer, track.artist).joinToString(" / "), maxLines = 1)
                        AudioFormatLabel.of(track)?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                },
                trailingContent = { Text(formatDuration(track.durationMs)) },
            ) {
                Text(track.title)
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
    onPreset: (Preset) -> Unit,
    onProcessingEnabled: (Boolean) -> Unit,
    onAccent: (AccentHandling) -> Unit,
) {
    // スライダー操作中は再生位置の更新で表示が戻らないよう、ドラッグ中の値を別に持つ
    var dragging by remember { mutableStateOf(false) }
    val sliderState = remember { SliderState() }
    val duration = state.durationMs.coerceAtLeast(1)
    if (!dragging) sliderState.value = state.positionMs.toFloat() / duration

    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.albumId != null && state.trackUri != null) {
                    AlbumArt(state.albumId, state.trackUri, 48.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(state.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    listOfNotNull(state.subtitle, state.format).joinToString(" ・ ").ifEmpty { null }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Slider(
                state = sliderState,
                onValueChange = {
                    dragging = true
                    sliderState.value = it
                },
                onValueChangeFinished = {
                    onSeek((sliderState.value * duration).toLong())
                    dragging = false
                },
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatDuration(state.positionMs)} / ${formatDuration(state.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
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
            DspControls(dspSettings, dspMeter, onPreset, onProcessingEnabled, onAccent)
        }
    }
}

/** プリセットの選択と、処理あり/なしの切り替え。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DspControls(
    settings: DspSettings,
    meter: DspMeter,
    onPreset: (Preset) -> Unit,
    onProcessingEnabled: (Boolean) -> Unit,
    onAccent: (AccentHandling) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            Preset.entries.forEachIndexed { index, preset ->
                SegmentedButton(
                    selected = settings.preset == preset,
                    onClick = { onPreset(preset) },
                    shape = SegmentedButtonDefaults.itemShape(index, Preset.entries.size),
                    icon = {},
                ) {
                    Text(preset.label)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Text("処理", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(8.dp))
        Switch(checked = settings.enabled, onCheckedChange = onProcessingEnabled)
    }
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
    Text(
        "ゲイン ${formatDb(meter.gainDb)}（${if (meter.usingCurve) "事前解析" else "リアルタイム"}）" +
            " ・ リミッター ${formatDb(meter.limiterGainDb)}" +
            if (settings.enabled) "" else "（処理なしで再生中）",
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 4.dp),
    )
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
        Text(details.joinToString(" ・ "), style = MaterialTheme.typography.labelSmall)
    }
}
