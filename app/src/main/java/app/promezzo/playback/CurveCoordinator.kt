package app.promezzo.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.analysis.AnalysisTarget
import app.promezzo.dsp.DspChain
import app.promezzo.dsp.GainCurve
import app.promezzo.dsp.GainPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 再生キュー（アルバム）の曲を事前解析し、ゲイン曲線を計算して [chain] に渡す。
 *
 * - キューが変わったら、再生中の曲から順に未解析の曲を解析する（終わるまではリアルタイム AGC）。
 * - 1 曲の解析が終わるたび、プリセットや短い強音の扱いが変わるたびに、キュー全体のゲイン曲線を計算し直す。
 *
 * Player はメインスレッドからだけ触る。解析と計算はバックグラウンドで行う。
 */
class CurveCoordinator(
    private val player: Player,
    private val chain: DspChain,
    private val scope: CoroutineScope,
) {

    /** 現在のキューの曲（解析できない曲は null） */
    private var targets: List<AnalysisTarget?> = emptyList()
    private var analyzeJob: Job? = null
    private val replanRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) refresh()
        }
    }

    fun start() {
        player.addListener(listener)
        scope.launch { replanRequests.collectLatest { replan() } }
        scope.launch { DspController.settings.collect { replanRequests.tryEmit(Unit) } }
        scope.launch {
            AnalysisRepository.analyzed.collect { id ->
                if (targets.any { it?.mediaId == id }) replanRequests.tryEmit(Unit)
            }
        }
        refresh()
    }

    /** 曲（[mediaId]）のゲイン曲線が、解析が途中のものも含めて用意できているか。 */
    fun hasCurve(mediaId: String): Boolean = chain.curves.containsKey(mediaId)

    /** 曲（[mediaId]）を解析できるか（キューにあり、ファイルの情報がそろっている）。 */
    fun canAnalyze(mediaId: String): Boolean = targets.any { it?.mediaId == mediaId }

    fun stop() {
        player.removeListener(listener)
        analyzeJob?.cancel()
    }

    private fun refresh() {
        targets = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            val uri = item.localConfiguration?.uri
            val key = item.mediaMetadata.extras?.getString(EXTRA_CACHE_KEY)
            if (uri != null && key != null) AnalysisTarget(item.mediaId, uri, key) else null
        }
        replanRequests.tryEmit(Unit)

        // 再生中の曲から後ろへ、その後で前の曲を解析する
        val current = player.currentMediaItemIndex.coerceIn(0, maxOf(0, targets.size - 1))
        val order = (current until targets.size) + (0 until current)
        val queue = order.mapNotNull { targets.getOrNull(it) }
        analyzeJob?.cancel()
        analyzeJob = scope.launch {
            for (target in queue) AnalysisRepository.analyze(target)
        }
    }

    private suspend fun replan() {
        val current = targets
        val settings = DspController.settings.value
        val curves = withContext(Dispatchers.Default) {
            val profiles = current.map { target -> target?.let { AnalysisRepository.loadProfile(it) } }
            val planned = GainPlanner.plan(profiles, settings.preset.params, settings.accent)
            buildMap<String, GainCurve> {
                for ((i, curve) in planned.withIndex()) {
                    val id = current[i]?.mediaId ?: continue
                    if (curve != null) put(id, curve)
                }
            }
        }
        chain.curves = curves
    }
}
