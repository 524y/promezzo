package app.promezzo.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import app.promezzo.analysis.AnalysisQueue
import app.promezzo.analysis.AnalysisRepository
import app.promezzo.analysis.AnalysisTarget
import app.promezzo.analysis.WorkMembers
import app.promezzo.dsp.DspChain
import app.promezzo.dsp.GainCurve
import app.promezzo.dsp.GainPlanner
import app.promezzo.dsp.PlanCache
import app.promezzo.dsp.SampledLoudness
import app.promezzo.dsp.TrackLoudness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 再生キュー（アルバム）の曲を事前解析し、ゲイン曲線を計算して [chain] に渡す。
 *
 * - キューが変わったら、再生中の曲から順に未解析の曲を解析する（曲線ができるまで再生を待つ。[app.promezzo.dsp.CurveHold]）。
 *   再生中の曲と同じ作品の曲は、前の楽章も含めて別の作品より先に解析する。
 *   「次の曲」「前の曲」などで曲を移ったときも、移った先の曲から順に解析し直す。
 *   新しい順番で最初に解析する曲がすでに解析中なら、中断せずに続ける（[AnalysisQueue]）。
 * - 再生中の曲の頭の部分の解析が済んだら、次の曲の頭の部分だけを並行して解析する
 *   （長い曲の再生中でも、次の曲の初めからゲイン曲線を使えるように）。
 * - その後、再生中の作品の全曲を一定の間隔で短く解析し、作品全体の強弱を推定する（通しの解析と並行して行う）。
 * - 1 曲の解析が終わるたび、処理の強さが変わるたびに、キュー全体のゲイン曲線を計算し直す。
 *   曲線は作品ごとに区切って計算する（作品の ID は MediaItem の extras の [EXTRA_WORK_ID]）。
 * - 作品の強弱は、キューにない曲も含めて作品のすべての曲から求める（[WorkMembers]）。キューにない曲は最後に解析する。
 *
 * Player と解析の順番の状態はメインスレッド（[scope]）からだけ触る。解析と計算はバックグラウンドで行う。
 */
class CurveCoordinator(
    private val player: Player,
    private val chain: DspChain,
    private val scope: CoroutineScope,
) {

    /** 現在のキューの曲（解析できない曲は null） */
    private var targets: List<AnalysisTarget?> = emptyList()
    /** 現在のキューの曲の mediaId */
    private var mediaIds: List<String> = emptyList()
    /** 現在のキューの曲の作品の ID（ゲイン曲線を作品の境目で区切る） */
    private var works: List<String?> = emptyList()
    /** キューの曲の作品ごとの、作品のすべての曲（キューにない曲も含む） */
    private var members: Map<String, List<AnalysisTarget>> = emptyMap()
    /** 解析の結果がゲイン曲線に影響する曲の mediaId（キューの曲と [members] の曲） */
    private var relevantIds: Set<String> = emptySet()
    private val planCache = PlanCache()
    /** これから解析する曲（解析中の曲を含まない） */
    private var pending: List<AnalysisTarget> = emptyList()
    /** 解析中の曲 */
    private var inProgress: AnalysisTarget? = null
    /** [pending] の曲を順に解析するジョブ */
    private var analyzeJob: Job? = null
    /** キューが変わったときに、解析の順番を決めるジョブ */
    private var scheduleJob: Job? = null
    /** 次の曲の頭の部分を解析するジョブと、その曲 */
    private var headJob: Job? = null
    private var headTargetId: String? = null
    /** 再生中の作品を一定の間隔で解析するジョブと、その作品の曲 */
    private var samplingJob: Job? = null
    private var samplingWork: Set<AnalysisTarget> = emptySet()
    /** 間隔をあけた解析の巡の数。遅い端末や音源では 1 巡に減らす */
    private var samplingPasses = SampledLoudness.PASSES
    private val replanRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) refresh()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // ユーザーが曲を移ったときは移った先の曲を優先し、自動で次の曲に進んだときは新しい次の曲の頭を解析する
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            ) {
                schedule()
                // 同じ曲がキューに 2 回以上あると、どの位置の曲線を使うかが再生中の位置で変わる
                if (mediaIds.size != mediaIds.toSet().size) replanRequests.tryEmit(Unit)
            }
        }
    }

    fun start() {
        player.addListener(listener)
        // 計算の途中で次の要求が来ても中断しない（キューが長いと、いつまでも曲線が更新されなくなるため）。
        // 計算中に来た要求は 1 つにまとめ、終わってからもう一度計算する
        scope.launch { replanRequests.collect { replan() } }
        scope.launch { DspController.settings.collect { replanRequests.tryEmit(Unit) } }
        scope.launch {
            AnalysisRepository.analyzed.collect { id ->
                if (id in relevantIds) replanRequests.tryEmit(Unit)
            }
        }
        refresh()
    }

    /** 曲を解析できるか（ファイルの情報がそろっている）。キューが変わる前でも判断できるよう、MediaItem で調べる。 */
    fun canAnalyze(item: MediaItem): Boolean =
        item.localConfiguration?.uri != null && item.mediaMetadata.extras?.getString(EXTRA_CACHE_KEY) != null

    fun stop() {
        player.removeListener(listener)
        scheduleJob?.cancel()
        analyzeJob?.cancel()
        headJob?.cancel()
        samplingJob?.cancel()
    }

    private fun refresh() {
        targets = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            val uri = item.localConfiguration?.uri
            val key = item.mediaMetadata.extras?.getString(EXTRA_CACHE_KEY)
            if (uri != null && key != null) AnalysisTarget(item.mediaId, uri, key) else null
        }
        mediaIds = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        works = (0 until player.mediaItemCount).map { i ->
            player.getMediaItemAt(i).mediaMetadata.extras?.getString(EXTRA_WORK_ID)
        }
        // 同じ曲を 2 回解析しないよう、キューにある曲はキューの AnalysisTarget を使う
        val inQueue = targets.filterNotNull().associateBy { it.mediaId }
        val byWork = WorkMembers.byWork
        members = works.filterNotNull().distinct().mapNotNull { work ->
            byWork[work]?.let { tracks -> work to tracks.map { inQueue[it.mediaId] ?: it } }
        }.toMap()
        relevantIds = inQueue.keys + members.values.flatten().map { it.mediaId }
        replanRequests.tryEmit(Unit)
        schedule()
    }

    /**
     * 再生中の曲と同じ作品、その他の曲の順に（それぞれ再生中の曲から後ろへ、その後で前の曲を）解析するよう、
     * 解析の順番を決め直す。作品の曲のうちキューにない曲は最後に解析する。
     */
    private fun schedule() {
        val queue = targets
        val queueWorks = works
        val current = player.currentMediaItemIndex
        val currentMembers = queueWorks.getOrNull(current)?.let { members[it] }.orEmpty()
        val extra = AnalysisQueue.playOrder(queue.size, current)
            .mapNotNull { queueWorks[it] }.distinct()
            .flatMap { members[it].orEmpty() }
            .minus(queue.filterNotNull().toSet())
        scheduleJob?.cancel()
        scheduleJob = scope.launch {
            val unanalyzed = (queue.filterNotNull() + extra).filter { AnalysisRepository.needsAnalysis(it) }.toSet()
            // ここから先は中断せずにメインスレッドで実行するので、inProgress は解析のジョブと矛盾しない
            val plan = AnalysisQueue.plan(queue, current, inProgress, queueWorks, extra) { it in unanalyzed }
            pending = plan.pending
            val fullTarget = if (plan.continueCurrent) inProgress else plan.pending.firstOrNull()
            if (!plan.continueCurrent) {
                analyzeJob?.cancel()
                inProgress = null
                startAnalysis()
            }
            val head = AnalysisQueue.headTarget(
                queue, current, fullTarget, { it in unanalyzed }, AnalysisRepository::partialBlocks,
            )
            scheduleHead(queue.getOrNull(current), head)
            scheduleSampling(queue, current, queueWorks, currentMembers)
        }
    }

    /**
     * 再生中の作品の曲（[workMembers]。キューにない曲も含む）を、再生中の曲から順に一定の間隔で解析する。
     * 再生中の曲と次の曲の頭の解析が済んでから始める。
     * 同じ作品をすでに解析中なら、そのまま続ける。
     */
    private fun scheduleSampling(
        queue: List<AnalysisTarget?>,
        current: Int,
        queueWorks: List<String?>,
        workMembers: List<AnalysisTarget>,
    ) {
        val order = if (current in queue.indices) {
            val work = AnalysisQueue.workRange(queue.size, current, queueWorks)
            (((current..work.last) + (work.first until current)).mapNotNull { queue[it] } + workMembers).distinct()
        } else {
            emptyList()
        }
        if (order.toSet() == samplingWork && samplingJob?.isActive == true) return
        samplingJob?.cancel()
        samplingWork = order.toSet()
        if (order.isEmpty()) return
        val currentTarget = queue[current]
        samplingJob = scope.launch {
            awaitHead(currentTarget)
            headJob?.join()
            var pass = 1
            while (pass <= samplingPasses) {
                val start = SystemClock.elapsedRealtime()
                for (target in order) AnalysisRepository.sample(target, pass)
                replanRequests.tryEmit(Unit)
                // 位置の移動が遅ければ、以降は 1 巡目の推定値のまま通しの解析を待つ
                if (SystemClock.elapsedRealtime() - start > SAMPLING_PASS_LIMIT_MS) samplingPasses = 1
                pass++
            }
        }
    }

    /** 再生中の曲（[current]）の頭の部分の解析が済むのを待つ。 */
    private suspend fun awaitHead(current: AnalysisTarget?) {
        while (true) {
            val needs = current != null && AnalysisRepository.needsAnalysis(current)
            if (AnalysisQueue.isHeadReady(current, { needs }, AnalysisRepository::partialBlocks)) break
            delay(HEAD_POLL_MS)
        }
    }

    /**
     * 再生中の曲（[current]）の頭の部分の解析が済むのを待ってから、次の曲（[next]）の頭の部分を解析する。
     * 同じ曲の頭の部分をすでに解析中（または待機中）なら、そのまま続ける。
     */
    private fun scheduleHead(current: AnalysisTarget?, next: AnalysisTarget?) {
        if (next != null && next.mediaId == headTargetId && headJob?.isActive == true) return
        headJob?.cancel()
        headTargetId = next?.mediaId
        if (next == null) return
        headJob = scope.launch {
            awaitHead(current)
            AnalysisRepository.analyzeHead(next, AnalysisQueue.HEAD_BLOCKS)
        }
    }

    /** [pending] の曲を先頭から 1 曲ずつ解析する。解析中に [pending] が置き換わったら、次の曲から新しい順番に従う。 */
    private fun startAnalysis() {
        analyzeJob = scope.launch {
            val self = currentCoroutineContext()[Job]
            while (true) {
                val next = pending.firstOrNull() ?: break
                pending = pending.drop(1)
                inProgress = next
                try {
                    AnalysisRepository.analyze(next)
                } finally {
                    // キャンセルされた古いジョブが、新しいジョブの解析中の曲を消さないようにする
                    if (analyzeJob === self) inProgress = null
                }
            }
        }
    }

    private suspend fun replan() {
        val current = targets
        val currentWorks = works
        val currentIds = mediaIds
        val currentMembers = members
        val order = AnalysisQueue.playOrder(current.size, player.currentMediaItemIndex)
        val settings = DspController.settings.value
        val (curves, unavailableIds) = withContext(Dispatchers.Default) {
            val profiles = current.map { target -> target?.let { AnalysisRepository.loadProfile(it) } }
            val unavailable = current.indices.filterTo(HashSet()) { i ->
                current[i]?.let { AnalysisRepository.hasFailed(it) } ?: true
            }
            val planned = GainPlanner.plan(
                profiles,
                settings.preset.params,
                currentWorks,
                unavailable,
                current.map { target -> target?.let { AnalysisRepository.sampled(it) } },
                currentMembers.mapValues { (_, tracks) ->
                    tracks.map {
                        TrackLoudness(
                            AnalysisRepository.loadProfile(it),
                            AnalysisRepository.sampled(it),
                            AnalysisRepository.hasFailed(it),
                        )
                    }
                },
                planCache,
            )
            val curves = buildMap<String, GainCurve> {
                // 同じ曲が 2 回以上あるときは、これから先に再生する位置の曲線を使う（前の曲とのつながりが位置で違う）
                for (i in order) {
                    val id = current[i]?.mediaId ?: continue
                    planned[i]?.let { if (id !in this) put(id, it) }
                }
            }
            // 解析に失敗しても、途中までの曲線は使わない（途中で終わり、その先の曲線ができないため）
            val ids = unavailable.mapTo(HashSet()) { currentIds[it] }
            (curves - ids) to ids
        }
        // 計算中にキューが変わっていたら、前のキューの曲線は使わない（refresh が次の計算を要求している）
        if (current !== targets) return
        chain.hold.unavailable = unavailableIds
        chain.curves = curves
    }

    private companion object {
        const val HEAD_POLL_MS = 250L

        /** 一定の間隔での解析の 1 巡目にこれより長くかかったら、2 巡目は行わない */
        const val SAMPLING_PASS_LIMIT_MS = 20_000L
    }
}
