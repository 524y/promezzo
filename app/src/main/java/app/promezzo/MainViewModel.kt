package app.promezzo

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.promezzo.library.Album
import app.promezzo.library.Catalog
import app.promezzo.library.LibraryCatalog
import app.promezzo.library.Performance
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.Track
import app.promezzo.library.LibraryGrouping
import app.promezzo.library.MediaStoreScanner
import android.net.Uri
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.analysis.AnalysisTarget
import app.promezzo.analysis.AnalysisWorker
import app.promezzo.dsp.LoudnessStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.promezzo.dsp.AccentHandling
import app.promezzo.dsp.Preset
import app.promezzo.dsp.VolumeCeiling
import app.promezzo.playback.DspController
import app.promezzo.playback.DspSettings
import app.promezzo.playback.PlaybackService
import app.promezzo.playback.toMediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface LibraryState {
    data object NeedsPermission : LibraryState
    data object Loading : LibraryState
    /** @param catalog 作曲家 → 作品 → 演奏 の一覧。アルバムの一覧の作品の区切りにも使う */
    data class Loaded(val albums: List<Album>, val catalog: Catalog) : LibraryState
}

data class NowPlaying(
    val title: String? = null,
    val subtitle: String? = null,
    /** 再生ボタンを「一時停止」の表示にするか（再生中のほか、曲線ができるのを待っている間や読み込み中も true） */
    val showsPause: Boolean = false,
    val hasMedia: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 音源の種類（例：「FLAC 24bit/96kHz」） */
    val format: String? = null,
    /** アルバムアートの読み込み用 */
    val albumId: Long? = null,
    val trackUri: String? = null,
)

/** 処理の現在のゲイン（表示用）。 */
data class DspMeter(
    val gainDb: Double = 0.0,
    val limiterGainDb: Double = 0.0,
    /** 音量上限で下げているゲイン（dB、0 以下） */
    val ceilingGainDb: Double = 0.0,
    /** 事前解析のゲイン曲線を使っているか（false ならリアルタイム AGC） */
    val usingCurve: Boolean = false,
    /** ゲイン曲線上の位置と長さ（秒）。再生位置と合っているかの確認用 */
    val curvePositionSeconds: Double = 0.0,
    val curveLengthSeconds: Double = 0.0,
    /** 再生中の曲の解析結果の要約（弱い部分と強い部分のラウドネス）。未解析なら null */
    val analysisRange: Pair<Double, Double>? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val scanner = MediaStoreScanner(application)

    private val _library = MutableStateFlow<LibraryState>(LibraryState.NeedsPermission)
    val library: StateFlow<LibraryState> = _library.asStateFlow()

    private val _nowPlaying = MutableStateFlow(NowPlaying())
    val nowPlaying: StateFlow<NowPlaying> = _nowPlaying.asStateFlow()

    val dspSettings: StateFlow<DspSettings> = DspController.settings

    private val _dspMeter = MutableStateFlow(DspMeter())
    val dspMeter: StateFlow<DspMeter> = _dspMeter.asStateFlow()

    private var controller: MediaController? = null

    /** 再生中の曲の音源の種類を調べるための、MediaStore の ID から曲への対応 */
    private var tracksById: Map<String, Track> = emptyMap()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    init {
        DspController.init(application)
        AnalysisRepository.init(application)
        viewModelScope.launch {
            val token = SessionToken(application, ComponentName(application, PlaybackService::class.java))
            val c = MediaController.Builder(application, token).buildAsync().await()
            controller = c
            c.addListener(listener)
            publish(c)
            // 再生位置はイベントが発生しないので定期的に反映する
            while (isActive) {
                delay(500)
                if (c.isPlaying) {
                    publish(c)
                    val chain = DspController.chain
                    _dspMeter.value = DspMeter(
                        gainDb = chain.appliedGainDb,
                        limiterGainDb = chain.limiterGainDb,
                        ceilingGainDb = chain.ceilingGainDb,
                        usingCurve = chain.usingCurve,
                        curvePositionSeconds = chain.curvePositionSeconds,
                        curveLengthSeconds = chain.curveLengthSeconds,
                        analysisRange = analysisRange(c.currentMediaItem?.mediaId),
                    )
                }
            }
        }
    }

    fun onPermissionGranted() {
        if (_library.value is LibraryState.Loaded) return
        _library.value = LibraryState.Loading
        AnalysisWorker.schedule(getApplication())
        viewModelScope.launch {
            val tracks = scanner.scan()
            tracksById = tracks.associateBy { it.id.toString() }
            val albums = LibraryGrouping.groupIntoAlbums(tracks)
            val catalog = withContext(Dispatchers.Default) { LibraryCatalog.build(albums) }
            _library.value = LibraryState.Loaded(albums, catalog)
            controller?.let { publish(it) }
        }
    }

    /** アルバム全体を再生キューにして、[startIndex] の曲から再生する。ゲイン曲線は作品の境目で区切る。 */
    fun play(album: Album, startIndex: Int) {
        val catalog = (_library.value as? LibraryState.Loaded)?.catalog
        val workIds = catalog?.workIds(album)
        playItems(album.tracks.mapIndexed { i, t -> t.toMediaItem(workIds?.get(i)) }, startIndex)
    }

    /** 作品の 1 つの演奏（の楽章）だけを再生キューにして、[startIndex] の楽章から再生する。 */
    fun play(performance: Performance, startIndex: Int) {
        playItems(performance.tracks.map { it.toMediaItem(performance.id) }, startIndex)
    }

    private fun playItems(items: List<MediaItem>, startIndex: Int) {
        val c = controller ?: return
        c.setMediaItems(items, startIndex, 0L)
        c.prepare()
        c.play()
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (showsPause(c)) c.pause() else c.play()
    }

    /**
     * 再生ボタンを「一時停止」の表示にするか。isPlaying ではなく playWhenReady で判断する
     * （曲線ができるのを待っている間や読み込み中も、再生する意図があれば「一時停止」にし、押したら止められるように）。
     */
    private fun showsPause(player: Player): Boolean =
        player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(positionMs: Long) = controller?.seekTo(positionMs)

    private var rangeCache: Pair<String, Pair<Double, Double>?>? = null

    /** 再生中の曲の解析結果の要約。曲ごとに一度だけ計算する（解析中は毎回計算し直す）。 */
    private suspend fun analysisRange(mediaId: String?): Pair<Double, Double>? {
        val track = mediaId?.let { tracksById[it] } ?: return null
        rangeCache?.let { (id, range) -> if (id == mediaId && range != null) return range }
        val target = AnalysisTarget(mediaId, Uri.parse(track.uri), track.cacheKey)
        val profile = AnalysisRepository.loadProfile(target) ?: return null
        val range = withContext(Dispatchers.Default) { LoudnessStats.range(profile.energies) }
        rangeCache = mediaId to (if (profile.complete) range else null)
        return range
    }

    fun setPreset(preset: Preset) =
        DspController.update(getApplication(), dspSettings.value.copy(preset = preset))

    fun setAccentHandling(accent: AccentHandling) =
        DspController.update(getApplication(), dspSettings.value.copy(accent = accent))

    fun setVolumeCeiling(ceiling: VolumeCeiling) =
        DspController.update(getApplication(), dspSettings.value.copy(ceiling = ceiling))

    fun setProcessingEnabled(enabled: Boolean) =
        DspController.update(getApplication(), dspSettings.value.copy(enabled = enabled))

    private fun publish(player: Player) {
        val meta = player.mediaMetadata
        val track = player.currentMediaItem?.mediaId?.let { tracksById[it] }
        _nowPlaying.update {
            NowPlaying(
                title = meta.title?.toString(),
                subtitle = listOfNotNull(meta.composer, meta.artist).joinToString(" / ").ifEmpty { null },
                showsPause = showsPause(player),
                hasMedia = player.mediaItemCount > 0,
                hasPrevious = player.mediaItemCount > 0,
                hasNext = player.hasNextMediaItem(),
                positionMs = player.currentPosition,
                durationMs = player.duration.coerceAtLeast(0),
                format = track?.let { AudioFormatLabel.of(it) },
                albumId = track?.albumId,
                trackUri = track?.uri,
            )
        }
    }

    override fun onCleared() {
        controller?.run {
            removeListener(listener)
            release()
        }
        controller = null
    }
}
