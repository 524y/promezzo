package app.promezzo.analysis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.promezzo.library.MediaStoreScanner
import java.util.concurrent.TimeUnit

/**
 * 充電中に、ライブラリ全体を事前解析する。
 *
 * WorkManager は 1 回の実行を約 10 分で打ち切るが、解析結果は曲ごとに保存するので、次の実行で続きから再開する。
 */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val granted = applicationContext.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return Result.success()
        AnalysisRepository.init(applicationContext)
        val tracks = MediaStoreScanner(applicationContext).scan()
        for (track in tracks) {
            if (isStopped) break
            AnalysisRepository.analyze(
                AnalysisTarget(track.id.toString(), Uri.parse(track.uri), track.cacheKey),
                AnalysisPriority.BACKGROUND,
            )
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "analysis-periodic"
        private const val NOW = "analysis-now"

        /** 充電中に解析するよう登録する。すでに登録済みなら何もしない。 */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()
            val wm = WorkManager.getInstance(context)
            // 新しく追加された曲のため、1 日 1 回
            wm.enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AnalysisWorker>(1, TimeUnit.DAYS).setConstraints(constraints).build(),
            )
            // 起動時に、次に充電したときすぐ解析する
            wm.enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<AnalysisWorker>().setConstraints(constraints).build(),
            )
        }
    }
}
