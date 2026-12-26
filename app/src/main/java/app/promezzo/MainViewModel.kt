package app.promezzo

import android.app.Application
import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.promezzo.library.Album
import app.promezzo.library.Catalog
import app.promezzo.library.Library
import app.promezzo.library.LibrarySearch
import app.promezzo.library.LibraryStore
import app.promezzo.library.Performance
import app.promezzo.library.AudioFormatLabel
import app.promezzo.library.Track
import android.util.Log
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.analysis.AnalysisWorker
import app.promezzo.analysis.analysisTarget
import app.promezzo.dsp.GainCurve
import app.promezzo.dsp.GainGraph
import app.promezzo.dsp.GainHistory
import app.promezzo.dsp.LoudnessProfile
import app.promezzo.dsp.LoudnessStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.promezzo.playback.DspController
import app.promezzo.playback.DspSettings
import app.promezzo.playback.PlaybackFailure
import app.promezzo.playback.PlaybackFailures
import app.promezzo.playback.PlaybackService
import app.promezzo.playback.toMediaItems
import app.promezzo.queue.QueueStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface LibraryState {
    data object NeedsPermission : LibraryState
    data object Loading : LibraryState
    /** @param catalog 作曲家 → 作品 → 演奏 の一覧。アルバムの一覧の作品の区切りにも使う */
    data class Loaded(val albums: List<Album>, val catalog: Catalog) : LibraryState {
        /** 初めて使うときに照合用の文字列を用意するので、メインスレッドの外で使う */
        val search by lazy { LibrarySearch(albums, catalog) }
    }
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
    /** 曲の MediaStore の ID。一覧にない曲（削除された曲など）は null */
    val trackId: Long? = null,
    /** アルバムアートの読み込み用 */
    val albumId: Long? = null,
    val trackUri: String? = null,
)

/** 再生キューの 1 曲（表示用）。 */
data class QueueEntry(
    val mediaId: String,
    val title: String,
    /** アルバム名と演奏者。ないものは除く */
    val details: List<String>,
    val durationMs: Long?,
    val albumId: Long?,
    val trackUri: String?,
)

/** 再生キュー（表示用）。[currentIndex] は再生中・一時停止中の曲の位置。 */
data class QueueState(val entries: List<QueueEntry> = emptyList(), val currentIndex: Int = 0)

/** 再生バーに出す、ゲイン曲線の状態の知らせ。 */
enum class CurveNotice(@param:StringRes val text: Int) {
    WAITING(R.string.waiting_for_curve),
    NO_CURVE(R.string.playing_without_curve),
}

/**
 * 再生中の曲の音量とゲインのグラフ（表示用）。
 *
 * @param graph 事前解析の結果とゲイン曲線から作った、通しのグラフ。未解析なら null
 * @param zoomGraph [graph] と同じ内容で、拡大表示のために曲全体を細かく分けたもの
 * @param history 実際にかけたゲインの記録（曲全体）
 * @param durationMs 曲の長さ。わからなければ 0
 * @param targetLufs 目標ラウドネス。処理の強さが OFF のときは null
 * @param gainDb 実際にかけているゲインの現在値（一時停止中は止める前の値）。シークの直後などで、まだわからなければ null
 */
class GainGraphState(
    val graph: GainGraph? = null,
    val zoomGraph: GainGraph? = null,
    val history: FloatArray = FloatArray(0),
    val durationMs: Long = 0,
    val targetLufs: Double? = null,
    val gainDb: Double? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _library = MutableStateFlow<LibraryState>(LibraryState.NeedsPermission)
    val library: StateFlow<LibraryState> = _library.asStateFlow()

    private val _nowPlaying = MutableStateFlow(NowPlaying())
    val nowPlaying: StateFlow<NowPlaying> = _nowPlaying.asStateFlow()

    private val _queue = MutableStateFlow(QueueState())
    val queue: StateFlow<QueueState> = _queue.asStateFlow()

    val dspSettings: StateFlow<DspSettings> = DspController.settings

    private val _curveNotice = MutableStateFlow<CurveNotice?>(null)
    val curveNotice: StateFlow<CurveNotice?> = _curveNotice.asStateFlow()

    /** 再生できなかった曲の知らせ。閉じるまで残る */
    val playbackFailure: StateFlow<PlaybackFailure?> = PlaybackFailures.latest

    fun dismissPlaybackFailure(failure: PlaybackFailure) = PlaybackFailures.dismiss(failure)

    private val _gainGraph = MutableStateFlow(GainGraphState())
    val gainGraph: StateFlow<GainGraphState> = _gainGraph.asStateFlow()

    private val history = GainHistory()

    private val _analyzedIds = MutableStateFlow<Set<String>>(emptySet())

    /** 解析が終わって保存されている曲の mediaId（一覧の解析済みの印に使う） */
    val analyzedIds: StateFlow<Set<String>> = _analyzedIds.asStateFlow()

    private val uiPrefs = application.getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)

    /** 再生バーの詳細（グラフとシークバー）を表示するか。次回の起動にも引き継ぐ */
    private val _showDetails = MutableStateFlow(uiPrefs.getBoolean(KEY_SHOW_DETAILS, false))
    val showDetails: StateFlow<Boolean> = _showDetails.asStateFlow()

    fun toggleDetails() {
        val show = !_showDetails.value
        _showDetails.value = show
        uiPrefs.edit().putBoolean(KEY_SHOW_DETAILS, show).apply()
    }

    private var controller: MediaController? = null

    /** 再生サービスに接続したら完了する */
    private val connected = CompletableDeferred<MediaController>()

    /** 再生中の曲の音源の種類を調べるための、MediaStore の ID から曲への対応 */
    private var tracksById: Map<String, Track> = emptyMap()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player)
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY)) {
                publishQueue(player)
            }
        }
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
            publishQueue(c)
            connected.complete(c)
            // 再生位置はイベントが発生しないので定期的に反映する
            while (isActive) {
                awaitNextUpdate()
                val playing = c.isPlaying
                val chain = DspController.chain
                val mediaId = c.currentMediaItem?.mediaId
                // 自動で次の曲に進むときなどは、Player が再生中のまま待つので、isPlaying だけでは判断できない
                val holding = chain.hold.holding && c.playWhenReady
                if (playing && !holding) recordGain(c, mediaId)
                if (!screenVisible) continue
                if (playing) publish(c)
                _curveNotice.value = when {
                    !chain.enabled -> null
                    holding -> CurveNotice.WAITING
                    playing && !chain.usingCurve -> CurveNotice.NO_CURVE
                    else -> null
                }
                val profile = loadProfile(mediaId)
                if (playing) logState(mediaId, profile)
                publishGraph(c, mediaId, profile)
            }
        }
    }

    /** 画面を表示しているか。画面は、表示している間だけ状態を受け取る（collectAsStateWithLifecycle） */
    private val screenVisible: Boolean get() = _gainGraph.subscriptionCount.value > 0

    /**
     * 次に表示を更新する時まで待つ。
     *
     * 画面を表示していない間は、電池を使わないよう表示を更新せず、実際にかけたゲインの記録だけを続ける
     * （次に画面を開いたときに、グラフの線が途切れないように）。再生もしていなければ、記録もせずに待つ。
     */
    private suspend fun awaitNextUpdate() {
        if (screenVisible) {
            delay(UPDATE_INTERVAL_MS)
            return
        }
        val screens = _gainGraph.subscriptionCount
        combine(screens, _nowPlaying) { count, now -> count > 0 || now.showsPause }.first { it }
        // 画面を開いたら、次の間隔を待たずに更新する
        withTimeoutOrNull(UPDATE_INTERVAL_MS) { screens.first { it > 0 } }
    }

    private var loadedLibrary: Library? = null
    private var libraryJob: Job? = null

    /**
     * 端末内の曲を一覧に反映する。曲を読み込む権限を得たときと、その後で画面を表示するたびに呼ぶ。
     * 前回から曲の追加、削除、変更がなければ、何も変えない。再生中の曲とキューは、一覧が変わってもそのまま続ける。
     */
    fun refreshLibrary() {
        if (libraryJob?.isActive == true) return
        if (_library.value is LibraryState.NeedsPermission) _library.value = LibraryState.Loading
        libraryJob = viewModelScope.launch {
            val previous = loadedLibrary
            val library = LibraryStore.refresh(getApplication())
            if (library === previous) return@launch
            loadedLibrary = library
            tracksById = library.tracksById
            // 削除された曲と、ファイルが変わった曲の、解析済みの印を消す（変わった曲は、下で解析済みか調べ直す）
            val changed = previous?.tracksById.orEmpty().filter { (id, track) -> library.tracksById[id] != track }.keys
            _analyzedIds.update { it - changed }
            _library.value = LibraryState.Loaded(library.albums, library.catalog)
            restoreQueue()
            controller?.let {
                publish(it)
                publishQueue(it)
            }
            AnalysisWorker.schedule(getApplication())
            val analyzed = AnalysisRepository.analyzedIds(library.tracks.map { it.analysisTarget() })
            _analyzedIds.update { it + analyzed }
        }
    }

    /** アルバム全体を再生キューにして、[startIndex] の曲から再生する。ゲイン曲線は作品の境目で区切る。 */
    fun play(album: Album, startIndex: Int) {
        playItems(items(album), startIndex)
    }

    /** 作品の 1 つの演奏（の楽章）だけを再生キューにして、[startIndex] の楽章から再生する。 */
    fun play(performance: Performance, startIndex: Int) {
        playItems(items(performance), startIndex)
    }

    /** アルバム全体（[index] を指定したらその曲だけ）を再生キューの最後に追加し、追加した曲の数を返す。 */
    fun addToQueue(album: Album, index: Int? = null): Int = addItems(items(album), index)

    /** 作品の 1 つの演奏（[index] を指定したらその楽章だけ）を再生キューの最後に追加し、追加した曲の数を返す。 */
    fun addToQueue(performance: Performance, index: Int? = null): Int = addItems(items(performance), index)

    private fun items(album: Album): List<MediaItem> =
        album.toMediaItems((_library.value as? LibraryState.Loaded)?.catalog)

    private fun items(performance: Performance): List<MediaItem> = performance.toMediaItems()

    /**
     * 再生キューの最後に追加する。再生中・一時停止中の曲と位置は変えない。
     * キューが空か、最後まで再生し終わっているときは、追加した曲から再生を始める。
     */
    private fun addItems(all: List<MediaItem>, index: Int?): Int {
        val c = controller ?: return 0
        val added = if (index == null) all else listOf(all[index])
        if (c.mediaItemCount == 0 || c.playbackState == Player.STATE_ENDED) {
            val before = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
            playItems(before + added, before.size)
        } else {
            c.addMediaItems(added)
        }
        return added.size
    }

    private var queueRestoreTried = false

    /**
     * 前回の再生キューを、一時停止の状態で戻す（再生は始めない）。ライブラリの読み込みとサービスへの接続の
     * 両方が済んだときに 1 回だけ行う。サービスがすでに曲を持っている（画面を閉じても再生を続けていた、または
     * 先に再生の操作が届いてサービスがキューを戻した）ときは戻さない。
     */
    @OptIn(UnstableApi::class)
    private fun restoreQueue() {
        val c = controller ?: return
        if (_library.value !is LibraryState.Loaded || queueRestoreTried) return
        queueRestoreTried = true
        if (c.mediaItemCount > 0) return
        val saved = QueueStore.load()?.toMediaItems(tracksById) ?: return
        c.setMediaItems(saved.mediaItems, saved.startIndex, saved.startPositionMs)
        c.prepare()
    }

    private fun playItems(items: List<MediaItem>, startIndex: Int) {
        val c = controller ?: return
        c.setMediaItems(items, startIndex, 0L)
        c.prepare()
        c.play()
    }

    private val _searchFailure = MutableStateFlow<String?>(null)

    /** 音声などの依頼で見つからなかった検索語。知らせたら [dismissSearchFailure] で消す */
    val searchFailure: StateFlow<String?> = _searchFailure.asStateFlow()

    fun dismissSearchFailure() {
        _searchFailure.value = null
    }

    private var searchPlayJob: Job? = null

    /**
     * 検索語 [queries] を順に試して、最初に見つかった作品、アルバム、曲を再生する。空なら、今のキューか前回のキューを再生する。
     * ライブラリの読み込み（権限がなければ、許可されるまで）とサービスへの接続を待つ。
     */
    fun playFromSearch(queries: List<String>) {
        searchPlayJob?.cancel()
        searchPlayJob = viewModelScope.launch {
            val c = connected.await()
            val loaded = _library.first { it is LibraryState.Loaded } as LibraryState.Loaded
            // 後から前回のキューに置き換わらないよう、先に戻しておく
            restoreQueue()
            if (queries.isEmpty()) {
                if (!showsPause(c)) c.play()
                return@launch
            }
            when (val found = withContext(Dispatchers.Default) { queries.firstNotNullOfOrNull(loaded.search::findPlayable) }) {
                is LibrarySearch.Playable.InPerformance -> play(found.performance, 0)
                is LibrarySearch.Playable.InAlbum -> play(found.album, found.index)
                null -> _searchFailure.value = queries.first()
            }
        }
    }

    /** キューの [index] の曲に移って、先頭から再生する。 */
    fun playQueueItem(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, 0L)
        c.play()
    }

    /** キューの [index] の曲を削除する。再生中の曲なら、次の曲に移る。 */
    fun removeQueueItem(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    /** 再生を止めて、キューを空にする。 */
    fun clearQueue() {
        val c = controller ?: return
        c.pause()
        c.clearMediaItems()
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

    private var lastLogKey: Any? = null

    /**
     * 事前解析が正しく働いているかを確かめるためのログ。曲、作品の強弱の段階、曲線の有無が変わったときと、
     * [LOG_INTERVAL_SECONDS] 秒ごとに出す（画面を表示している間だけ）。曲線の位置が再生位置と同じように進むか、
     * 解析の値が正常かを見る。
     */
    private suspend fun logState(mediaId: String?, profile: LoudnessProfile?) {
        val chain = DspController.chain
        val position = chain.curvePositionSeconds
        val stage = mediaId?.let { chain.curves[it]?.stage }
        val key = listOf(mediaId, stage, chain.usingCurve, (position / LOG_INTERVAL_SECONDS).toInt())
        if (key == lastLogKey) return
        lastLogKey = key
        val range = profile?.let { withContext(Dispatchers.Default) { LoudnessStats.range(it.energies) } }
        Log.i(
            TAG,
            "曲 $mediaId: ゲイン %.1f dB、リミッター %.1f dB、曲線 %s、作品の強弱 %s、曲線の位置 %.1f / %.1f 秒、解析 %s".format(
                java.util.Locale.ROOT,
                chain.appliedGainDb,
                chain.limiterGainDb,
                if (chain.usingCurve) "あり" else "なし",
                stage?.label ?: "-",
                position,
                chain.curveLengthSeconds,
                range?.let { (weak, strong) -> "弱 %.1f 強 %.1f LUFS".format(java.util.Locale.ROOT, weak, strong) } ?: "なし",
            ),
        )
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

    /** 実際にかけたゲインを、グラフに表示するために記録する。 */
    private fun recordGain(player: Player, mediaId: String?) {
        // 自動で次の曲に進むときは、Player の曲が変わる前に、次の曲の処理が始まっている
        val applied = DspController.chain.applied?.takeIf { it.mediaId == mediaId } ?: return
        history.record(applied.mediaId, applied.positionMs, player.duration.coerceAtLeast(0), applied.gainDb)
    }

    /** グラフを更新する。 */
    private suspend fun publishGraph(player: Player, mediaId: String?, profile: LoudnessProfile?) {
        val chain = DspController.chain
        val durationMs = player.duration.coerceAtLeast(0)
        if (mediaId == null) {
            _gainGraph.value = GainGraphState()
            return
        }
        val enabled = chain.enabled
        val applied = chain.applied?.takeIf { it.mediaId == mediaId }
        // 一時停止中に OFF にしたときは、処理が進まず applied が前の値のままなので、0 にする
        val gainNow = if (!enabled && !player.isPlaying) 0.0 else applied?.gainDb

        // 通しのグラフと、拡大表示用の細かいグラフ
        val graphs = profile?.let {
            // 処理の強さが OFF でも曲線は前の強さで計算してあるが、かけていないのでグラフには使わない
            val curve = if (enabled) chain.curves[mediaId] else null
            val key = GraphKey(mediaId, it.energies.size, enabled, curve, durationMs)
            graphCache?.takeIf { (k, _) -> k == key }?.second
                ?: withContext(Dispatchers.Default) {
                    val seconds = durationMs / 1000.0
                    fun build(points: Int) = if (enabled) {
                        GainGraph.build(it.energies, curve?.gainsDb, seconds, points)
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
            durationMs = durationMs,
            targetLufs = if (enabled) dspSettings.value.preset.params.targetLufs else null,
            gainDb = gainNow,
        )
    }

    /** 処理の強さを選ぶ（[level] は ProcessingLevel の段階）。 */
    fun setLevel(level: Int) =
        DspController.update(getApplication(), dspSettings.value.withLevel(level))

    private fun publishQueue(player: Player) {
        val entries = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            val track = tracksById[item.mediaId]
            val meta = item.mediaMetadata
            QueueEntry(
                mediaId = item.mediaId,
                title = meta.title?.toString().orEmpty(),
                details = listOfNotNull(meta.albumTitle, meta.artist).map { it.toString() },
                durationMs = track?.durationMs,
                albumId = track?.albumId,
                trackUri = track?.uri,
            )
        }
        _queue.value = QueueState(entries, player.currentMediaItemIndex)
    }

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
                trackId = track?.id,
                albumId = track?.albumId,
                trackUri = track?.uri,
            )
        }
    }

    private companion object {
        const val TAG = "MainViewModel"
        const val LOG_INTERVAL_SECONDS = 10

        /** 再生位置とグラフを更新する間隔 */
        const val UPDATE_INTERVAL_MS = 500L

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
