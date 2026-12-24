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
import app.promezzo.dsp.GainCurve
import app.promezzo.dsp.GainGraph
import app.promezzo.dsp.GainHistory
import app.promezzo.dsp.LoudnessProfile
import app.promezzo.dsp.RangeStage
import app.promezzo.dsp.LoudnessStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.promezzo.dsp.AccentHandling
import app.promezzo.playback.DspController
import app.promezzo.playback.DspSettings
import app.promezzo.playback.PlaybackService
import app.promezzo.playback.toMediaItem
import app.promezzo.queue.QueueStore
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

/** 再生バーに出す、ゲイン曲線の状態の知らせ。 */
enum class CurveNotice(val text: String) {
    WAITING("解析中：ゲイン曲線ができるまで待っています"),
    NO_CURVE("ゲイン曲線がないため、元の音量で再生しています"),
}

/** 処理の現在のゲイン（表示用）。 */
data class DspMeter(
    val gainDb: Double = 0.0,
    val limiterGainDb: Double = 0.0,
    /** 事前解析のゲイン曲線を使っているか（false なら 0 dB で再生している） */
    val usingCurve: Boolean = false,
    /** ゲイン曲線上の位置と長さ（秒）。再生位置と合っているかの確認用 */
    val curvePositionSeconds: Double = 0.0,
    val curveLengthSeconds: Double = 0.0,
    /** ゲイン曲線の計算に使った、作品全体の強弱の段階（使わない方法では null） */
    val curveStage: RangeStage? = null,
    /** 再生中の曲の解析結果の要約（弱い部分と強い部分のラウドネス）。未解析なら null */
    val analysisRange: Pair<Double, Double>? = null,
    /** 値の曲 */
    val mediaId: String? = null,
    /** ゲインなどの値が、この曲の再生中の処理から取ったものか（起動時に戻したキューで、まだ再生していない曲は false） */
    val active: Boolean = false,
)

/**
 * 再生中の曲の音量とゲインのグラフ（表示用）。
 *
 * @param graph 事前解析の結果とゲイン曲線から作った、通しのグラフ。未解析なら null
 * @param zoomGraph [graph] と同じ内容で、拡大表示のために曲全体を細かく分けたもの
 * @param history 実際にかけたゲインの記録（曲全体）
 * @param positionMs 再生位置
 * @param durationMs 曲の長さ。わからなければ 0
 * @param targetLufs 目標ラウドネス。処理の強さが 0 のときは null
 */
class GainGraphState(
    val graph: GainGraph? = null,
    val zoomGraph: GainGraph? = null,
    val history: FloatArray = FloatArray(0),
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val targetLufs: Double? = null,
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

    private val _curveNotice = MutableStateFlow<CurveNotice?>(null)
    val curveNotice: StateFlow<CurveNotice?> = _curveNotice.asStateFlow()

    private val _gainGraph = MutableStateFlow(GainGraphState())
    val gainGraph: StateFlow<GainGraphState> = _gainGraph.asStateFlow()

    private val history = GainHistory()

    private val _analyzedIds = MutableStateFlow<Set<String>>(emptySet())

    /** 解析が終わって保存されている曲の mediaId（一覧の解析済みの印に使う） */
    val analyzedIds: StateFlow<Set<String>> = _analyzedIds.asStateFlow()

    private val uiPrefs = application.getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)

    /** 再生バーの詳細（グラフ、シークバー、処理の設定と状態）を表示するか。次回の起動にも引き継ぐ */
    private val _showDetails = MutableStateFlow(uiPrefs.getBoolean(KEY_SHOW_DETAILS, false))
    val showDetails: StateFlow<Boolean> = _showDetails.asStateFlow()

    fun toggleDetails() {
        val show = !_showDetails.value
        _showDetails.value = show
        uiPrefs.edit().putBoolean(KEY_SHOW_DETAILS, show).apply()
    }

    private var controller: MediaController? = null

    /** 再生中の曲の音源の種類を調べるための、MediaStore の ID から曲への対応 */
    private var tracksById: Map<String, Track> = emptyMap()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    init {
        DspController.init(application)
        AnalysisRepository.init(application)
        QueueStore.init(application)
        // 解析が終わった曲を一覧の印に反映する（途中結果の更新も届くので、保存済みかを確かめる）
        viewModelScope.launch {
            AnalysisRepository.analyzed.collect { mediaId ->
                if (mediaId in _analyzedIds.value) return@collect
                val track = tracksById[mediaId] ?: return@collect
                if (AnalysisRepository.isAnalyzed(track.analysisTarget())) _analyzedIds.update { it + mediaId }
            }
        }
        viewModelScope.launch {
            val token = SessionToken(application, ComponentName(application, PlaybackService::class.java))
            val c = MediaController.Builder(application, token).buildAsync().await()
            controller = c
            c.addListener(listener)
            restoreQueue()
            publish(c)
            // 再生位置はイベントが発生しないので定期的に反映する
            while (isActive) {
                delay(500)
                val playing = c.isPlaying
                if (playing) publish(c)
                val chain = DspController.chain
                val mediaId = c.currentMediaItem?.mediaId
                // 自動で次の曲に進むときなどは、Player が再生中のまま待つので、isPlaying だけでは判断できない
                val holding = chain.hold.holding && c.playWhenReady
                _curveNotice.value = when {
                    !chain.enabled -> null
                    holding -> CurveNotice.WAITING
                    playing && !chain.usingCurve -> CurveNotice.NO_CURVE
                    else -> null
                }
                val profile = loadProfile(mediaId)
                val range = analysisRange(mediaId, profile)
                if (playing) {
                    _dspMeter.value = DspMeter(
                        gainDb = chain.appliedGainDb,
                        limiterGainDb = chain.limiterGainDb,
                        usingCurve = chain.usingCurve,
                        curvePositionSeconds = chain.curvePositionSeconds,
                        curveLengthSeconds = chain.curveLengthSeconds,
                        curveStage = mediaId?.let { chain.curves[it]?.stage },
                        analysisRange = range,
                        mediaId = mediaId,
                        active = true,
                    )
                } else if (_dspMeter.value.mediaId != mediaId || !_dspMeter.value.active) {
                    // 一時停止中（起動時に戻したキューなど）でも、解析の結果とグラフは表示する。
                    // ゲインの値は処理をしていないのでわからない（一時停止の前に再生していた曲なら、その値を残す）
                    _dspMeter.value = DspMeter(analysisRange = range, mediaId = mediaId)
                }
                publishGraph(c, mediaId, profile, record = playing && !holding)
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
            restoreQueue()
            controller?.let { publish(it) }
            val analyzed = AnalysisRepository.analyzedIds(tracks.map { it.analysisTarget() })
            _analyzedIds.update { it + analyzed }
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

    private var queueRestoreTried = false

    /**
     * 前回の再生キューを、一時停止の状態で戻す（再生は始めない）。ライブラリの読み込みとサービスへの接続の
     * 両方が済んだときに 1 回だけ行う。サービスがすでに曲を持っている（画面を閉じても再生を続けていた）ときは戻さない。
     */
    private fun restoreQueue() {
        val c = controller ?: return
        if (_library.value !is LibraryState.Loaded || queueRestoreTried) return
        queueRestoreTried = true
        if (c.mediaItemCount > 0) return
        val saved = QueueStore.load()?.restore(tracksById.keys) ?: return
        val items = saved.items.map { tracksById.getValue(it.mediaId).toMediaItem(it.workId) }
        c.setMediaItems(items, saved.index, saved.positionMs)
        c.prepare()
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

    private suspend fun loadProfile(mediaId: String?): LoudnessProfile? {
        val track = mediaId?.let { tracksById[it] } ?: return null
        return AnalysisRepository.loadProfile(track.analysisTarget())
    }

    private fun Track.analysisTarget() = AnalysisTarget(id.toString(), Uri.parse(uri), cacheKey)

    private var rangeCache: Pair<String, Pair<Double, Double>?>? = null

    /** 再生中の曲の解析結果の要約。曲ごとに一度だけ計算する（解析中は毎回計算し直す）。 */
    private suspend fun analysisRange(mediaId: String?, profile: LoudnessProfile?): Pair<Double, Double>? {
        if (mediaId == null || profile == null) return null
        rangeCache?.let { (id, range) -> if (id == mediaId && range != null) return range }
        val range = withContext(Dispatchers.Default) { LoudnessStats.range(profile.energies) }
        rangeCache = mediaId to (if (profile.complete) range else null)
        return range
    }

    /** グラフの元にした値（同じなら作り直さない） */
    private data class GraphKey(
        val mediaId: String,
        val blocks: Int,
        val enabled: Boolean,
        val curve: GainCurve?,
        val durationMs: Long,
    )

    private var graphCache: Pair<GraphKey, Pair<GainGraph, GainGraph>>? = null

    /** 実際のゲインを記録し、グラフを更新する。 */
    private suspend fun publishGraph(player: Player, mediaId: String?, profile: LoudnessProfile?, record: Boolean) {
        val chain = DspController.chain
        val durationMs = player.duration.coerceAtLeast(0)
        if (mediaId == null) {
            _gainGraph.value = GainGraphState()
            return
        }
        val enabled = chain.enabled
        val actual = if (enabled) chain.appliedGainDb else 0.0
        if (record) history.record(mediaId, player.currentPosition, durationMs, actual)

        // 通しのグラフと、拡大表示用の細かいグラフ
        val graphs = profile?.let {
            // 処理の強さが 0 でも曲線は前の強さで計算してあるが、かけていないのでグラフには使わない
            val curve = if (enabled) chain.curves[mediaId] else null
            val key = GraphKey(mediaId, it.energies.size, enabled, curve, durationMs)
            graphCache?.takeIf { (k, _) -> k == key }?.second
                ?: withContext(Dispatchers.Default) {
                    val seconds = durationMs / 1000.0
                    fun build(points: Int) = if (enabled) {
                        GainGraph.build(it.energies, curve?.gainsDb, seconds, points, curve?.overBoost.orEmpty())
                    } else {
                        GainGraph.unprocessed(it.energies, seconds, points)
                    }
                    build(GRAPH_POINTS) to build(GainGraph.zoomPoints(it.energies.size, seconds))
                }.also { g -> graphCache = key to g }
        }
        _gainGraph.value = GainGraphState(
            graph = graphs?.first,
            zoomGraph = graphs?.second,
            history = history.snapshot(),
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = durationMs,
            targetLufs = if (enabled) dspSettings.value.preset.params.targetLufs else null,
        )
    }

    /** 処理の強さ 0〜4 を選ぶ（0 は処理なし）。 */
    fun setLevel(level: Int) =
        DspController.update(getApplication(), dspSettings.value.withLevel(level))

    fun setAccentHandling(accent: AccentHandling) =
        DspController.update(getApplication(), dspSettings.value.copy(accent = accent))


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

    private companion object {
        /** 通しのグラフの横方向の区間の数 */
        const val GRAPH_POINTS = 240
        const val UI_PREFS = "ui"
        const val KEY_SHOW_DETAILS = "show_details"
    }

    override fun onCleared() {
        controller?.run {
            removeListener(listener)
            release()
        }
        controller = null
    }
}
