package app.promezzo.dsp

import kotlin.math.log10
import kotlin.math.pow

/** AGC の強さを決めるパラメータ。 */
data class AgcParams(
    /** 持ち上げた後の目標ラウドネス（LUFS）。 */
    val targetLufs: Double,
    /** 持ち上げる量の上限（dB）。 */
    val maxBoostDb: Double,
    /** 事前解析の [GainMethod.RANGE] で、作品の弱い部分〜強い部分をそろえる幅（LU）。 */
    val rangeLu: Double = 12.0,
)

/**
 * リアルタイム AGC。K 特性で重み付けした短時間ラウドネスを測り、目標より小さい部分をゆっくり持ち上げる。
 *
 * - 測定：100 ms のブロックごとに平均二乗を求め、直近 [WINDOW_BLOCKS] ブロック（3 秒）の平均をラウドネスとする。
 * - ゲイン：`目標 − ラウドネス` を 0 dB〜最大ブースト の範囲に制限した値を目指す。元の音量より下げることはしない。
 * - 速さ：上げるときは 1 dB あたり [RISE_SECONDS_PER_DB] 秒、下げるときは 1 dB あたり [FALL_SECONDS_PER_DB] 秒。
 *   ブロック内ではゲインを線形に補間し、ゲインの段差による雑音を防ぐ。
 * - ゲート：ラウドネスが [GATE_LUFS] 未満（曲間の無音や録音の暗騒音）のときは、ゲインを上げない。
 *
 * ゲインはフィルターの状態とは別に保持し、[flush] や同じ形式での [configure] では保つ。
 * ギャップレス再生で曲をまたいでも音量が急に変わらない。ユーザーが別の曲を選んだときは [resetGain] で 0 dB に戻す。
 */
class AutoGainControl(params: AgcParams) : FloatProcessor {

    @Volatile
    var params: AgcParams = params

    /** 現在のゲイン（dB）。表示用に別スレッドから読まれる。 */
    @Volatile
    var gainDb: Double = 0.0
        private set

    private var sampleRate = 0
    private var channelCount = 0
    private var filters: Array<KWeightingFilter> = emptyArray()
    private var blockSize = 0

    // 測定中のブロック
    private var blockEnergy = 0.0
    private var blockPos = 0

    // 直近のブロックの平均二乗（リングバッファ）
    private val history = DoubleArray(WINDOW_BLOCKS)
    private var historyCount = 0
    private var historyIndex = 0

    // 現在のブロックで補間しているゲイン（線形）
    private var gainFrom = 1.0
    private var gainTo = 1.0

    override fun configure(sampleRate: Int, channelCount: Int) {
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        filters = Array(channelCount) { KWeightingFilter(sampleRate) }
        blockSize = sampleRate / 10
        resetMeasurement()
    }

    override fun flush() {
        filters.forEach { it.reset() }
        resetMeasurement()
    }

    /** ゲインを 0 dB に戻し、測定をやり直す。 */
    fun resetGain() {
        gainDb = 0.0
        filters.forEach { it.reset() }
        resetMeasurement()
    }

    private fun resetMeasurement() {
        blockEnergy = 0.0
        blockPos = 0
        historyCount = 0
        historyIndex = 0
        // 測定をやり直す間は、いまのゲインを保つ
        val g = dbToLinear(gainDb)
        gainFrom = g
        gainTo = g
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        run(samples, frameCount, null)
    }

    /**
     * 測定だけを行い、フレームごとのゲイン（線形）を [gains] に書き込む。[samples] は変更しない。
     * 事前解析のゲイン曲線を使う間も、この関数で測定を続け、曲線がない曲に移ったときに備える。
     */
    fun computeGains(samples: FloatArray, frameCount: Int, gains: FloatArray) {
        run(samples, frameCount, gains)
    }

    /** [gains] が null ならゲインを [samples] にかけ、null でなければ [gains] に書き込む。 */
    private fun run(samples: FloatArray, frameCount: Int, gains: FloatArray?) {
        val ch = channelCount
        var i = 0
        for (frame in 0 until frameCount) {
            // 測定（入力のラウドネス）
            var sum = 0.0
            for (c in 0 until ch) {
                val y = filters[c].process(samples[i + c].toDouble())
                sum += y * y
            }
            blockEnergy += sum

            // ゲイン（ブロック内で線形に補間）
            val g = (gainFrom + (gainTo - gainFrom) * blockPos / blockSize).toFloat()
            if (gains == null) {
                for (c in 0 until ch) samples[i + c] *= g
            } else {
                gains[frame] = g
            }
            i += ch

            if (++blockPos == blockSize) endBlock()
        }
    }

    private fun endBlock() {
        history[historyIndex] = blockEnergy / blockSize
        historyIndex = (historyIndex + 1) % WINDOW_BLOCKS
        if (historyCount < WINDOW_BLOCKS) historyCount++
        blockEnergy = 0.0
        blockPos = 0

        var mean = 0.0
        for (k in 0 until historyCount) mean += history[k]
        mean /= historyCount
        val loudness = energyToLufs(mean)

        val p = params
        val current = gainDb
        val desired = (p.targetLufs - loudness).coerceIn(0.0, p.maxBoostDb.coerceAtLeast(0.0))
        val blockSeconds = 0.1
        val next = when {
            desired < current -> maxOf(desired, current - blockSeconds / FALL_SECONDS_PER_DB)
            // 測定が十分にたまるまでと、ゲートより小さい音では上げない
            historyCount < WARMUP_BLOCKS || loudness < GATE_LUFS -> current
            else -> minOf(desired, current + blockSeconds / RISE_SECONDS_PER_DB)
        }
        gainDb = next
        gainFrom = gainTo
        gainTo = dbToLinear(next)
    }

    companion object {
        const val WINDOW_BLOCKS = 30
        const val WARMUP_BLOCKS = 10
        const val RISE_SECONDS_PER_DB = 1.0
        const val FALL_SECONDS_PER_DB = 0.2
        const val GATE_LUFS = -55.0

        fun energyToLufs(meanSquareSum: Double): Double =
            if (meanSquareSum <= 1e-20) -200.0 else -0.691 + 10 * log10(meanSquareSum)

        fun dbToLinear(db: Double): Double = 10.0.pow(db / 20)
    }
}
