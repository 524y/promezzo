package app.promezzo.dsp

/**
 * 音量上限の保護（リアルタイム）。ゲインをかけた後の音の 400 ms ラウドネス（K 特性）を測り、
 * 上限（[ceilingLufs]）を超えた分だけゲインを下げる。
 *
 * - 測定：100 ms のブロックごとに平均二乗を求め、直近 [WINDOW_BLOCKS] ブロック（400 ms）の平均をラウドネスとする。
 *   測るのはこの処理の前の音（ゲインをかける前の音）なので、下げた結果で測定が変わってゲインが揺れることはない。
 * - ゲイン：`上限 − ラウドネス` を 0 dB 以下に制限した値を目指す。
 * - 速さ：下げるときは [ATTACK_DB_PER_SECOND]、戻すときは [RELEASE_DB_PER_SECOND]。ブロック内では線形に補間する。
 *
 * 先読みはしないので、急な強音では最初の 100〜200 ms は上限を超える（サンプルのピークはリミッターが抑える）。
 * 事前解析の曲は、ゲイン曲線の計算で上限を考えて前もって下げるので、この処理はほとんど働かない。
 *
 * [ceilingLufs] は UI などのスレッドから変更され、次のブロックの終わりから反映される。
 */
class LoudnessCeiling : FloatProcessor {

    /** 上限（LUFS）。null なら上限なし（ゲインを 0 dB に戻していく）。 */
    @Volatile
    var ceilingLufs: Double? = null

    /** 現在のゲイン（dB、0 以下）。表示用に別スレッドから読まれる。 */
    @Volatile
    var gainDb: Double = 0.0
        private set

    private var sampleRate = 0
    private var channelCount = 0
    private var filters: Array<KWeightingFilter> = emptyArray()
    private var blockSize = 1

    private var blockEnergy = 0.0
    private var blockPos = 0
    private val history = DoubleArray(WINDOW_BLOCKS)
    private var historyCount = 0
    private var historyIndex = 0

    private var gainFrom = 1.0
    private var gainTo = 1.0

    override fun configure(sampleRate: Int, channelCount: Int) {
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        filters = Array(channelCount) { KWeightingFilter(sampleRate) }
        blockSize = maxOf(1, sampleRate / 10)
        flush()
    }

    /** 測定をやり直す。ゲインは保つ（シークの直後に急に大きくならないように）。 */
    override fun flush() {
        filters.forEach { it.reset() }
        blockEnergy = 0.0
        blockPos = 0
        historyCount = 0
        historyIndex = 0
        val g = AutoGainControl.dbToLinear(gainDb)
        gainFrom = g
        gainTo = g
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        val ch = channelCount
        var i = 0
        for (frame in 0 until frameCount) {
            var sum = 0.0
            for (c in 0 until ch) {
                val y = filters[c].process(samples[i + c].toDouble())
                sum += y * y
            }
            blockEnergy += sum
            val g = (gainFrom + (gainTo - gainFrom) * blockPos / blockSize).toFloat()
            if (g != 1f) for (c in 0 until ch) samples[i + c] *= g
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
        val loudness = AutoGainControl.energyToLufs(mean)

        val ceiling = ceilingLufs
        val desired = if (ceiling == null) 0.0 else minOf(0.0, ceiling - loudness)
        val current = gainDb
        val next = if (desired < current) {
            maxOf(desired, current - ATTACK_DB_PER_SECOND * BLOCK_SECONDS)
        } else {
            minOf(desired, current + RELEASE_DB_PER_SECOND * BLOCK_SECONDS)
        }
        gainDb = next
        gainFrom = gainTo
        gainTo = AutoGainControl.dbToLinear(next)
    }

    companion object {
        const val WINDOW_BLOCKS = 4
        const val BLOCK_SECONDS = 0.1
        const val ATTACK_DB_PER_SECOND = 30.0
        const val RELEASE_DB_PER_SECOND = 3.0
    }
}
