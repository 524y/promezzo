package app.promezzo.dsp

/**
 * 曲全体を解析し、100 ms のブロックごとに K 特性で重み付けしたエネルギー（全チャンネルの平均二乗の和）を求める。
 *
 * 結果はサンプリング周波数に依存しない（どの形式の曲も 1 ブロック = 100 ms）。
 */
class LoudnessAnalyzer(sampleRate: Int, private val channelCount: Int) {

    private val filters = Array(channelCount) { KWeightingFilter(sampleRate) }
    private val blockSize = sampleRate / 10
    private var blockEnergy = 0.0
    private var blockPos = 0
    private var blocks = FloatArray(1024)
    private var blockCount = 0

    /** インターリーブされた [samples] の先頭 [frameCount] フレームを解析する。 */
    fun feed(samples: FloatArray, frameCount: Int) {
        var i = 0
        for (frame in 0 until frameCount) {
            var sum = 0.0
            for (c in 0 until channelCount) {
                val y = filters[c].process(samples[i + c].toDouble())
                sum += y * y
            }
            i += channelCount
            blockEnergy += sum
            if (++blockPos == blockSize) {
                addBlock(blockEnergy / blockSize)
                blockEnergy = 0.0
                blockPos = 0
            }
        }
    }

    /** ここまでに解析したブロックのエネルギー（端数のブロックは含めない）。 */
    fun snapshot(): FloatArray = blocks.copyOf(blockCount)

    /** ここまでに解析したブロックの数 */
    val blocksAnalyzed: Int get() = blockCount

    /** 解析を終え、ブロックごとのエネルギーを返す。最後の端数のブロックも、その長さで平均して含める。 */
    fun finish(): FloatArray {
        if (blockPos > 0) addBlock(blockEnergy / blockPos)
        blockEnergy = 0.0
        blockPos = 0
        return blocks.copyOf(blockCount)
    }

    private fun addBlock(energy: Double) {
        if (blockCount == blocks.size) blocks = blocks.copyOf(blocks.size * 2)
        blocks[blockCount++] = energy.toFloat()
    }

    companion object {
        /** 1 ブロックの長さ（秒） */
        const val BLOCK_SECONDS = 0.1
    }
}
