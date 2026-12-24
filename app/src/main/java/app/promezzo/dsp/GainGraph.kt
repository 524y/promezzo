package app.promezzo.dsp

import kotlin.math.pow

/**
 * 1 曲の音量とゲインのグラフ（表示用）。曲全体を [points] 個の区間に分けた値で、値がない区間は NaN。
 *
 * @property inputLufs 元の音量（区間の平均のラウドネス、LUFS）。ゲートより小さい区間は NaN
 * @property outputLufs ゲイン曲線をかけた後の音量（LUFS）。曲線がない区間は NaN
 * @property gainDb ゲイン曲線の値（区間の平均、dB）。曲線がない区間は NaN
 * @property analyzedFraction 解析が済んだ部分の割合（0〜1）。解析が途中の曲で、グラフのどこまでが解析済みかを示す
 * @property overBoost ブースト過大の位置（曲全体に対する割合、0〜1）。曲線がある部分だけ（[GainCurve.overBoost]）
 */
class GainGraph(
    val points: Int,
    val inputLufs: FloatArray,
    val outputLufs: FloatArray,
    val gainDb: FloatArray,
    val analyzedFraction: Float,
    val overBoost: FloatArray,
) {
    companion object {
        /**
         * 事前解析のエネルギー（100 ms ごと）とゲイン曲線から、グラフを作る。
         *
         * @param energies 解析が済んだ部分のエネルギー（途中の結果でもよい）
         * @param gainsDb ゲイン曲線（100 ms ごとの dB）。null なら曲線なし
         * @param durationSeconds 曲の長さ。解析が途中でも、横軸は曲全体にする（0 以下なら解析が済んだ長さ）
         * @param overBoost ブースト過大の箇所のブロックの番号
         */
        fun build(
            energies: FloatArray,
            gainsDb: FloatArray?,
            durationSeconds: Double,
            points: Int,
            overBoost: List<Int> = emptyList(),
        ): GainGraph {
            val blocks = energies.size
            val totalBlocks = maxOf(
                blocks,
                (durationSeconds / LoudnessAnalyzer.BLOCK_SECONDS).toInt(),
                1,
            )
            val input = FloatArray(points) { Float.NaN }
            val output = FloatArray(points) { Float.NaN }
            val gain = FloatArray(points) { Float.NaN }
            val curveBlocks = minOf(gainsDb?.size ?: 0, blocks)
            for (p in 0 until points) {
                val from = (p.toLong() * totalBlocks / points).toInt()
                val to = maxOf(from + 1, ((p + 1).toLong() * totalBlocks / points).toInt())
                if (from >= blocks) break
                val end = minOf(to, blocks)
                var e = 0.0
                for (i in from until end) e += energies[i]
                val lufs = Loudness.energyToLufs(e / (end - from))
                if (lufs >= Loudness.GATE_LUFS) input[p] = lufs.toFloat()

                // 曲線がある範囲だけで、ゲインをかけた後のエネルギーとゲインの平均を求める
                val curveEnd = minOf(to, curveBlocks)
                if (gainsDb != null && from < curveEnd) {
                    var out = 0.0
                    var raw = 0.0
                    var g = 0.0
                    for (i in from until curveEnd) {
                        out += energies[i] * 10.0.pow(gainsDb[i] / 10.0)
                        raw += energies[i]
                        g += gainsDb[i]
                    }
                    val count = curveEnd - from
                    gain[p] = (g / count).toFloat()
                    val outLufs = Loudness.energyToLufs(out / count)
                    if (Loudness.energyToLufs(raw / count) >= Loudness.GATE_LUFS) {
                        output[p] = outLufs.toFloat()
                    }
                }
            }
            val marks = overBoost.map { it.toFloat() / totalBlocks }.toFloatArray()
            return GainGraph(points, input, output, gain, blocks.toFloat() / totalBlocks, marks)
        }

        /** 処理なし（処理の強さ 0）のグラフ。処理後の音量は元の音量と同じ、ゲインは 0 dB で、ブースト過大はない。 */
        fun unprocessed(energies: FloatArray, durationSeconds: Double, points: Int): GainGraph =
            build(energies, FloatArray(energies.size), durationSeconds, points)
    }
}

/**
 * 実際にかけたゲインの記録（表示用）。曲全体を [points] 個の区間に分け、再生した位置の区間にゲインを書き込む。
 * まだ再生していない区間は NaN。曲が変わったら [reset] する。
 */
class GainHistory(val points: Int) {

    var mediaId: String? = null
        private set

    private var values = FloatArray(points) { Float.NaN }

    /** 記録の写し（表示用）。 */
    fun snapshot(): FloatArray = values.copyOf()

    fun reset(mediaId: String?) {
        this.mediaId = mediaId
        values = FloatArray(points) { Float.NaN }
    }

    /** 曲の [positionMs] の位置で [gainDb] をかけていたことを記録する。 */
    fun record(mediaId: String, positionMs: Long, durationMs: Long, gainDb: Double) {
        if (mediaId != this.mediaId) reset(mediaId)
        if (durationMs <= 0 || positionMs < 0) return
        val p = (positionMs * points / durationMs).toInt()
        if (p in 0 until points) values[p] = gainDb.toFloat()
    }
}
