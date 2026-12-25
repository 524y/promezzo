package app.promezzo.analysis

import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import app.promezzo.dsp.LoudnessProfile
import app.promezzo.dsp.LoudnessProfileCodec
import app.promezzo.dsp.SampledLoudness
import app.promezzo.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.concurrent.Executors

/** 解析の優先度。 */
enum class AnalysisPriority {
    /** 再生キューの曲（再生中の曲と、その前後の曲） */
    PLAYBACK,
    /** 充電中のライブラリ全体の解析。[PLAYBACK] の解析がある間は一時停止する */
    BACKGROUND,
}

/** 解析する曲。[cacheKey] はファイルの更新日時とサイズから作り、ファイルが変わったら解析し直す。 */
data class AnalysisTarget(val mediaId: String, val uri: Uri, val cacheKey: String)

fun Track.analysisTarget() = AnalysisTarget(id.toString(), Uri.parse(uri), cacheKey)

/**
 * 事前解析の結果（ブロックごとのエネルギー）の読み書きと、解析の実行。
 *
 * 再生サービスと充電中の WorkManager が同じプロセスで使うため、シングルトンにして解析の順番を調整する。
 * 再生キューの曲（[AnalysisPriority.PLAYBACK]）とライブラリ全体（[AnalysisPriority.BACKGROUND]）は、それぞれ 1 曲ずつ解析する。
 * 再生キューの曲の解析が待っている間と実行中は、ライブラリの解析はキャンセルせずに一時停止し、終わったら続きから再開する
 * （[PriorityGate]。キャンセルすると先頭からやり直しになるため）。両方とも同じ解析のスレッドで動くので、並行はしない。
 * 解析は優先度の低いスレッドで行い、再生の処理を妨げないようにする。
 *
 * 解析は曲の先頭から進め、途中結果も [loadProfile] で読めるようにする（曲の初めの部分から使えるように）。
 */
object AnalysisRepository {

    private const val TAG = "AnalysisRepository"

    private lateinit var appContext: Context
    private val dir: File by lazy { File(appContext.filesDir, "analysis").apply { mkdirs() } }

    private val playbackLock = Mutex()
    private val backgroundLock = Mutex()
    private val priorityGate = PriorityGate()
    private val analysisDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "promezzo-analysis")
    }.asCoroutineDispatcher()

    /** 曲の頭の部分だけの解析（[analyzeHead]）と、一定の間隔での解析（[sample]）のスレッド。全体の解析と並行して動かす。 */
    private val headDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "promezzo-analysis-head")
    }.asCoroutineDispatcher()

    /** 読み込んだ結果のキャッシュ（再生キューが長くても、計算のたびに読み直さない数にする。1 曲 10 分で約 24 KB） */
    private val memory = object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>) = size > 512
    }

    /** 解析中の曲の途中結果（前回より長い場合だけ更新する） */
    private val partial = PartialResults()

    /** 一定の間隔で解析した結果。通しの解析が済んだら使わないので、保存はしない */
    private val samples = HashMap<String, SampledLoudness>()

    /** このプロセスで解析に失敗した曲（何度も解析し直さないため） */
    private val failed = HashSet<String>()

    private val _analyzed = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** 解析が終わった、途中結果が増えた、または解析に失敗した曲の mediaId */
    val analyzed: SharedFlow<String> = _analyzed.asSharedFlow()

    @Synchronized
    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    private fun file(target: AnalysisTarget) = File(dir, "${target.mediaId}.bin")

    private fun memoryKey(target: AnalysisTarget) = "${target.mediaId}:${target.cacheKey}"

    /** 保存済みの結果を読む。未解析なら null。 */
    suspend fun load(target: AnalysisTarget): FloatArray? {
        synchronized(memory) { memory[memoryKey(target)] }?.let { return it }
        val result = withContext(Dispatchers.IO) {
            val f = file(target)
            if (f.exists()) f.inputStream().use { LoudnessProfileCodec.read(it, target.cacheKey) } else null
        }
        if (result != null) synchronized(memory) { memory[memoryKey(target)] = result }
        return result
    }

    /**
     * [targets] のうち、解析が終わって保存されている曲の mediaId（一覧の表示用）。
     * 結果の全体は読まず、ファイルのヘッダーだけで照合する。
     */
    suspend fun analyzedIds(targets: List<AnalysisTarget>): Set<String> = withContext(Dispatchers.IO) {
        targets.filterTo(HashSet()) { isAnalyzedBlocking(it) }.mapTo(HashSet()) { it.mediaId }
    }

    /** 曲の解析が終わって保存されているか。 */
    suspend fun isAnalyzed(target: AnalysisTarget): Boolean = withContext(Dispatchers.IO) { isAnalyzedBlocking(target) }

    private fun isAnalyzedBlocking(target: AnalysisTarget): Boolean {
        if (synchronized(memory) { memory.containsKey(memoryKey(target)) }) return true
        val f = file(target)
        return f.exists() && f.inputStream().use { LoudnessProfileCodec.matches(it, target.cacheKey) }
    }

    /** 解析が終わった結果、なければ途中結果を読む。どちらもなければ null。 */
    suspend fun loadProfile(target: AnalysisTarget): LoudnessProfile? {
        load(target)?.let { return LoudnessProfile(it, complete = true) }
        return partial.get(memoryKey(target))?.let { LoudnessProfile(it, complete = false) }
    }

    /** 曲がまだ解析されていないか（解析済みの曲と、このプロセスで解析に失敗した曲は false）。 */
    suspend fun needsAnalysis(target: AnalysisTarget): Boolean {
        if (synchronized(failed) { memoryKey(target) in failed }) return false
        return load(target) == null
    }

    /** このプロセスで曲の解析に失敗したか（解析し直さないので、待っても解析済みにならない）。 */
    fun hasFailed(target: AnalysisTarget): Boolean = synchronized(failed) { memoryKey(target) in failed }

    /** 解析中の曲の途中結果のブロック数。途中結果がなければ 0。 */
    fun partialBlocks(target: AnalysisTarget): Int = partial.get(memoryKey(target))?.size ?: 0

    /**
     * 曲の頭の [blocks] ブロックだけを解析し、途中結果として記録する（保存はしない）。
     * 次の曲の初めの部分のゲイン曲線を、再生中の曲の解析が終わる前に用意するため。
     *
     * 全体の解析（[analyze]）とは別のスレッドで並行して動かす。後で全体の解析を始めても、その途中結果が
     * ここで記録した長さを超えるまでは、ここでの結果が使われる。失敗しても [analyze] で解析し直す。
     */
    suspend fun analyzeHead(target: AnalysisTarget, blocks: Int) {
        if (!needsAnalysis(target) || partialBlocks(target) >= blocks) return
        val key = memoryKey(target)
        try {
            // 再生キューのための解析なので、ライブラリの解析はその間一時停止する
            val head = priorityGate.high {
                withContext(headDispatcher) {
                    TrackDecoder(appContext).analyze(
                        target.uri,
                        maxBlocks = blocks,
                        onProgress = { snapshot ->
                            if (partial.update(key, snapshot)) _analyzed.tryEmit(target.mediaId)
                        },
                    )
                }
            }
            if (partial.update(key, head)) _analyzed.tryEmit(target.mediaId)
            // 並行して全体の解析が終わっていたら、途中結果は不要
            if (synchronized(memory) { memory.containsKey(key) }) partial.remove(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "頭の部分の解析に失敗: ${target.uri}", e)
        }
    }

    /** 一定の間隔で解析した結果。まだなら null。 */
    fun sampled(target: AnalysisTarget): SampledLoudness? = synchronized(samples) { samples[memoryKey(target)] }

    /**
     * 曲を一定の間隔で解析し、[passes] 巡目まで済ませる。作品全体の弱い部分と強い部分を、通しの解析の前に推定するため。
     *
     * 通しの解析とは別のスレッドで並行して動かし、区間ごとに [analyzeHead] に順番を譲る。
     * 失敗した曲は、結果が空のものとして推定から除く。
     */
    suspend fun sample(target: AnalysisTarget, passes: Int) {
        val key = memoryKey(target)
        while ((sampled(target)?.passes ?: 0) < passes) {
            if (!needsAnalysis(target)) return
            val previous = sampled(target)
            val result = try {
                priorityGate.high {
                    withContext(headDispatcher) {
                        val start = SystemClock.elapsedRealtime()
                        TrackDecoder(appContext).sample(target.uri, previous, checkpoint = { yield() }).also {
                            val count = it.windows.size - (previous?.windows?.size ?: 0)
                            Log.i(TAG, "間隔をあけた解析 ${it.passes} 巡目: 曲 ${target.mediaId}、$count 区間、${SystemClock.elapsedRealtime() - start} ms")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "間隔をあけた解析に失敗: ${target.uri}", e)
                // 1 巡目が済んでいれば、その結果を使い続ける
                SampledLoudness(previous?.windows.orEmpty(), previous?.durationBlocks ?: 0, SampledLoudness.PASSES)
            }
            synchronized(samples) { samples[key] = result }
        }
    }

    /** 一時停止したライブラリの解析を再開したとき、その曲の解析が再生キュー側で終わっていた */
    private class AlreadyAnalyzed : Exception()

    /** 未解析なら解析して保存する。解析済みならそれを返す。失敗したら null。 */
    suspend fun analyze(target: AnalysisTarget, priority: AnalysisPriority = AnalysisPriority.PLAYBACK): FloatArray? {
        load(target)?.let { return it }
        return when (priority) {
            AnalysisPriority.PLAYBACK -> priorityGate.high { playbackLock.withLock { analyzeLocked(target, priority) } }
            AnalysisPriority.BACKGROUND -> backgroundLock.withLock { analyzeLocked(target, priority) }
        }
    }

    private suspend fun analyzeLocked(target: AnalysisTarget, priority: AnalysisPriority): FloatArray? {
        // 待っている間に別の呼び出しが解析し終えていることがある
        load(target)?.let { return it }
        if (synchronized(failed) { memoryKey(target) in failed }) return null
        return try {
            val energies = withContext(analysisDispatcher) {
                TrackDecoder(appContext).analyze(
                    target.uri,
                    onProgress = { snapshot ->
                        // 中断された曲をやり直すときは、前回の途中結果を超えるまで更新しない
                        if (partial.update(memoryKey(target), snapshot)) _analyzed.tryEmit(target.mediaId)
                    },
                    checkpoint = {
                        if (priority == AnalysisPriority.BACKGROUND && priorityGate.awaitLowAllowed() &&
                            synchronized(memory) { memory.containsKey(memoryKey(target)) }
                        ) {
                            throw AlreadyAnalyzed()
                        }
                    },
                )
            }
            withContext(Dispatchers.IO) {
                val f = file(target)
                val tmp = File(dir, "${target.mediaId}.tmp")
                tmp.outputStream().use { LoudnessProfileCodec.write(it, target.cacheKey, energies) }
                tmp.renameTo(f)
            }
            synchronized(memory) { memory[memoryKey(target)] = energies }
            partial.remove(memoryKey(target))
            synchronized(samples) { samples.remove(memoryKey(target)) }
            _analyzed.tryEmit(target.mediaId)
            energies
        } catch (e: CancellationException) {
            throw e
        } catch (e: AlreadyAnalyzed) {
            load(target)
        } catch (e: Exception) {
            Log.w(TAG, "解析に失敗: ${target.uri}", e)
            synchronized(failed) { failed += memoryKey(target) }
            // この曲を待っていた作品のゲイン曲線を、残りの曲で計算し直せるように知らせる
            _analyzed.tryEmit(target.mediaId)
            null
        }
    }
}
