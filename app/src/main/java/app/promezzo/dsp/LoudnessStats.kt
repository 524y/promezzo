package app.promezzo.dsp

/** 解析結果の要約（表示用）。 */
object LoudnessStats {

    /**
     * 400 ms ラウドネスの 10% 点と 95% 点（LUFS）。曲の弱い部分と強い部分のおおよその音量を表す。
     * ゲートより小さいブロック（無音）は除く。有効なブロックがなければ null。
     */
    fun range(energies: FloatArray): Pair<Double, Double>? {
        val window = GainPlanner.FAST_WINDOW_BLOCKS
        if (energies.size < window) return null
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
        if (values.isEmpty()) return null
        values.sort()
        return values[(values.size * 0.10).toInt()] to values[minOf(values.size - 1, (values.size * 0.95).toInt())]
    }
}
