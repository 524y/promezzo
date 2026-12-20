package app.promezzo.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow

/**
 * 先読みリミッター。音を [LOOKAHEAD_SECONDS] だけ遅らせ、その間に来るピークが上限（[ceilingDb]）を
 * 超えないよう、前もってゲインを下げる。全チャンネルに同じゲインをかける（定位を変えない）。
 *
 * 仕組み（L = 先読みのサンプル数）：
 * 1. サンプルごとに、上限に収めるのに必要なゲイン req = min(1, 上限 / ピーク) を求める。
 * 2. 直近 L + 1 サンプルの req の最小値を取る。
 * 3. 下げるときは即座に、戻すときは時定数 [RELEASE_SECONDS] で 1 に近づける。
 * 4. 直近 L サンプルの移動平均でゲインを滑らかにし、L サンプル遅らせた音にかける。
 *
 * 4 の平均に使う L 個の値は、どれも 2 の窓に「遅らせた音のサンプル」を含むので、そのサンプルの req 以下になる。
 * したがって出力は上限を超えない。
 */
class LookaheadLimiter(ceilingDb: Double = -1.0) : FloatProcessor {

    private val ceiling = 10.0.pow(ceilingDb / 20).toFloat()

    private var sampleRate = 0
    private var channelCount = 0
    private var length = 1

    /** 遅延させた音（L フレーム分のリングバッファ） */
    private var delay = FloatArray(0)
    private var delayPos = 0

    // 直近 L + 1 サンプルの req の最小値を求めるための単調キュー（値と位置）
    private var minValues = FloatArray(0)
    private var minIndices = LongArray(0)
    private var minHead = 0
    private var minSize = 0
    private var sampleIndex = 0L

    private var envelope = 1f
    private var releaseCoef = 0f

    // 移動平均
    private var avgBuffer = FloatArray(0)
    private var avgPos = 0
    private var avgSum = 0.0

    /** 直近のバッファの終わりでのゲイン（dB、0 以下）。表示用に別スレッドから読まれる。 */
    @Volatile
    var gainDb: Double = 0.0
        private set

    /** 処理による遅延（フレーム数）。 */
    val latencyFrames: Int get() = length

    override fun configure(sampleRate: Int, channelCount: Int) {
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        length = maxOf(1, (sampleRate * LOOKAHEAD_SECONDS).toInt())
        releaseCoef = exp(-1.0 / (RELEASE_SECONDS * sampleRate)).toFloat()
        delay = FloatArray(length * channelCount)
        minValues = FloatArray(length + 1)
        minIndices = LongArray(length + 1)
        avgBuffer = FloatArray(length)
        flush()
    }

    override fun flush() {
        delay.fill(0f)
        delayPos = 0
        minHead = 0
        minSize = 0
        sampleIndex = 0
        envelope = 1f
        avgBuffer.fill(1f)
        avgPos = 0
        avgSum = length.toDouble()
        gainDb = 0.0
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        val ch = channelCount
        val l = length
        val window = l + 1
        var i = 0
        for (frame in 0 until frameCount) {
            // 1. 必要なゲイン
            var peak = 0f
            for (c in 0 until ch) peak = maxOf(peak, abs(samples[i + c]))
            val req = if (peak > ceiling) ceiling / peak else 1f

            // 2. 直近 L + 1 サンプルの最小値（値が単調に増えるキュー）
            while (minSize > 0 && minValues[(minHead + minSize - 1) % window] >= req) minSize--
            val tail = (minHead + minSize) % window
            minValues[tail] = req
            minIndices[tail] = sampleIndex
            minSize++
            if (minIndices[minHead] <= sampleIndex - window) {
                minHead = (minHead + 1) % window
                minSize--
            }
            val windowMin = minValues[minHead]
            sampleIndex++

            // 3. 下げるときは即座に、戻すときはゆっくり
            envelope = if (windowMin < envelope) windowMin else windowMin + (envelope - windowMin) * releaseCoef

            // 4. 移動平均
            avgSum += envelope - avgBuffer[avgPos]
            avgBuffer[avgPos] = envelope
            if (++avgPos == l) {
                avgPos = 0
                // 足し引きの丸め誤差が長時間の再生でたまらないよう、一周ごとに合計を求め直す
                var sum = 0.0
                for (v in avgBuffer) sum += v
                avgSum = sum
            }
            val gain = (avgSum / l).toFloat()

            // 遅延させた音にゲインをかけて出力し、新しい音を遅延バッファに入れる
            val d = delayPos * ch
            for (c in 0 until ch) {
                val delayed = delay[d + c]
                delay[d + c] = samples[i + c]
                samples[i + c] = delayed * gain
            }
            delayPos = if (delayPos + 1 == l) 0 else delayPos + 1
            i += ch
        }
        gainDb = 20 * log10((avgSum / l).coerceIn(1e-6, 1.0))
    }

    companion object {
        const val LOOKAHEAD_SECONDS = 0.005
        const val RELEASE_SECONDS = 0.1
    }
}
