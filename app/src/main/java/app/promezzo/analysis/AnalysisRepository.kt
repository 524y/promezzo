package app.promezzo.analysis

import android.content.Context
import android.net.Uri
import android.os.Process
import android.util.Log
import app.promezzo.dsp.LoudnessProfile
import app.promezzo.dsp.LoudnessProfileCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** 解析する曲。[cacheKey] はファイルの更新日時とサイズから作り、ファイルが変わったら解析し直す。 */
data class AnalysisTarget(val mediaId: String, val uri: Uri, val cacheKey: String)

/**
 * 事前解析の結果（ブロックごとのエネルギー）の読み書きと、解析の実行。
 *
 * 再生サービスと充電中の WorkManager が同じプロセスで使うため、シングルトンにして解析を 1 曲ずつに制限する。
 * 解析は優先度の低いスレッドで行い、再生の処理を妨げないようにする。
 *
 * 解析は曲の先頭から進め、途中結果も [loadProfile] で読めるようにする（曲の初めの部分から使えるように）。
 */
object AnalysisRepository {

    private const val TAG = "AnalysisRepository"

    private lateinit var appContext: Context
    private val dir: File by lazy { File(appContext.filesDir, "analysis").apply { mkdirs() } }

    private val analyzeLock = Mutex()
    private val analysisDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "promezzo-analysis")
    }.asCoroutineDispatcher()

    /** 読み込んだ結果のキャッシュ（直近の数アルバム分） */
    private val memory = object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>) = size > 128
    }

    /** 解析中の曲の途中結果（前回より長い場合だけ更新する） */
    private val partial = PartialResults()

    /** このプロセスで解析に失敗した曲（何度も解析し直さないため） */
    private val failed = HashSet<String>()

    private val _analyzed = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** 解析が終わった、または途中結果が増えた曲の mediaId */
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

    /** 未解析なら解析して保存する。解析済みならそれを返す。失敗したら null。 */
    suspend fun analyze(target: AnalysisTarget): FloatArray? {
        load(target)?.let { return it }
        return analyzeLock.withLock {
            // 待っている間に別の呼び出しが解析し終えていることがある
            load(target)?.let { return@withLock it }
            if (synchronized(failed) { memoryKey(target) in failed }) return@withLock null
            try {
                val energies = withContext(analysisDispatcher) {
                    TrackDecoder(appContext).analyze(target.uri) { snapshot ->
                        // 中断された曲をやり直すときは、前回の途中結果を超えるまで更新しない
                        if (partial.update(memoryKey(target), snapshot)) _analyzed.tryEmit(target.mediaId)
                    }
                }
                withContext(Dispatchers.IO) {
                    val f = file(target)
                    val tmp = File(dir, "${target.mediaId}.tmp")
                    tmp.outputStream().use { LoudnessProfileCodec.write(it, target.cacheKey, energies) }
                    tmp.renameTo(f)
                }
                synchronized(memory) { memory[memoryKey(target)] = energies }
                partial.remove(memoryKey(target))
                _analyzed.tryEmit(target.mediaId)
                energies
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "解析に失敗: ${target.uri}", e)
                synchronized(failed) { failed += memoryKey(target) }
                null
            }
        }
    }
}
