package app.promezzo.dsp

/** 解析結果の要約（表示用）。 */
object LoudnessStats {

    /**
     * 400 ms ラウドネスの 10% 点と 95% 点（LUFS）。曲の弱い部分と強い部分のおおよその音量を表す。
     * ゲートより小さいブロック（無音）は除く。有効なブロックがなければ null。
     */
    fun range(energies: FloatArray): Pair<Double, Double>? {
        val values = loudness(energies)
        if (values.isEmpty()) return null
        values.sort()
        return values[(values.size * WEAK).toInt()] to values[minOf(values.size - 1, (values.size * STRONG).toInt())]
    }

    /**
     * 通しの解析が済んだ曲（[complete]）と、一定の間隔で解析した曲（[sampled]）を合わせた、弱い部分と強い部分の推定値。
     * 間隔をあけて解析した値には、曲の長さに合うよう重みを付ける。有効な値がなければ null。
     */
    fun estimateRange(complete: List<FloatArray>, sampled: List<SampledLoudness>): LoudnessRange? {
        val values = ArrayList<Pair<Double, Double>>()
        for (energies in complete) loudness(energies).mapTo(values) { it to 1.0 }
        for (s in sampled) {
            // 無音の区間も曲の長さに含めるので、重みはゲートで除く前の個数から求める
            val count = s.windows.sumOf { maxOf(0, it.size - GainPlanner.FAST_WINDOW_BLOCKS + 1) }
            if (count == 0) continue
            val weight = s.durationBlocks.toDouble() / count
            for (w in s.windows) loudness(w).mapTo(values) { it to weight }
        }
        if (values.isEmpty()) return null
        values.sortBy { it.first }
        val total = values.sumOf { it.second }
        fun percentile(p: Double): Double {
            var sum = 0.0
            for ((value, weight) in values) {
                sum += weight
                if (sum > p * total) return value
            }
            return values.last().first
        }
        return LoudnessRange(percentile(WEAK), percentile(STRONG))
    }

    /** 400 ms ラウドネス（LUFS）。ゲートより小さい値は除く。 */
    private fun loudness(energies: FloatArray): ArrayList<Double> {
        val window = GainPlanner.FAST_WINDOW_BLOCKS
        val values = ArrayList<Double>(energies.size)
        var sum = 0.0
        for (i in energies.indices) {
            sum += energies[i]
            if (i >= window) sum -= energies[i - window]
            if (i >= window - 1) {
                val l = AutoGainControl.energyToLufs(sum / window)
                if (l >= AutoGainControl.GATE_LUFS) values += l
            }
        }
        return values
    }

    private const val WEAK = 0.10
    private const val STRONG = 0.95
}
