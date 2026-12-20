package app.promezzo.dsp

/**
 * 事前解析の結果から、ゲイン曲線（100 ms ごとのゲイン、dB）を計算する。
 *
 * 同じ作品の曲（楽章）をつなげて 1 本の曲線として計算し、曲ごとに分けて返す。楽章の境目でも音量が続く。
 * 作品が変わるところでは計算を区切る（前の作品の音量を次の作品に持ち込まない）。
 *
 * 手順：
 * 1. 400 ms 窓（[FAST_WINDOW_BLOCKS]）のラウドネスを求める。単発の和音のような短い強音もとらえる。
 *    さらに、その値の 6 秒窓（[SLOW_WINDOW_BLOCKS]）での中央値を求める。中央値は窓の半分より短い強音には
 *    影響されないので、数秒以上続く強弱だけを表す（エネルギーの平均だと短い強音に強く引っ張られる）。
 *    窓はどちらも前後対称（先の音も使う）。
 * 2. それぞれ `目標 − ラウドネス` を 0 dB〜最大ブーストに制限する。ゲートより小さい音（曲間の無音など）は
 *    直前の値を保つ。長い窓のゲインから、短い窓のほうが小さい分を [AccentHandling.preLowerRatio] の割合だけ引く。
 *    音量上限（`ceilingLufs`）があれば、400 ms ラウドネスが上限を超える部分は、超えた分だけ下げる（0 dB 未満にもなる）。
 * 3. 上げる速さを [RISE_DB_PER_SECOND] に制限する（前から順に処理）。
 * 4. 下げる速さを [FALL_DB_PER_SECOND] に制限する（後ろから順に処理）。強音の手前から少しずつ下がる。
 * 5. 1 秒の移動平均で角を丸める。
 *
 * 解析が途中の曲は、そこで計算を区切る。4 の処理には先の音が必要なので、解析が済んだ部分のうち
 * 最後の [PARTIAL_MARGIN_BLOCKS] は使わない（その先はリアルタイム AGC を使う）。
 */
object GainPlanner {

    const val FAST_WINDOW_BLOCKS = 4
    const val SLOW_WINDOW_BLOCKS = 60
    const val RISE_DB_PER_SECOND = 2.0
    const val FALL_DB_PER_SECOND = 3.0
    const val SMOOTH_BLOCKS = 10
    const val PARTIAL_MARGIN_BLOCKS = 150

    /**
     * @param tracks 曲ごとの解析結果。未解析の曲は null。
     * @param works 曲ごとの作品の ID。隣の曲と ID が違えば、そこで計算を区切る。null ならすべての曲をつなげる。
     * @return 曲ごとのゲイン曲線。未解析の曲は null。未解析の曲や解析が途中の曲の後と、作品の境目では、別々に計算する。
     */
    fun plan(
        tracks: List<LoudnessProfile?>,
        params: AgcParams,
        accent: AccentHandling,
        works: List<String?>? = null,
        ceilingLufs: Double? = null,
    ): List<GainCurve?> {
        val result = arrayOfNulls<GainCurve>(tracks.size)
        var start = 0
        while (start < tracks.size) {
            if (tracks[start] == null) {
                start++
                continue
            }
            // 解析済みの曲が続く範囲。解析が途中の曲はその範囲の最後にする
            var end = start
            while (end < tracks.size && tracks[end] != null) {
                if (end > start && works != null && works[end] != works[end - 1]) break
                end++
                if (!tracks[end - 1]!!.complete) break
            }
            val run = tracks.subList(start, end).map { it!! }
            val gains = planContinuous(concat(run.map { it.energies }), params, accent, ceilingLufs)
            var offset = 0
            for ((k, t) in run.withIndex()) {
                val n = t.energies.size
                val usable = if (t.complete) n else maxOf(0, n - PARTIAL_MARGIN_BLOCKS)
                if (usable > 0) result[start + k] = GainCurve(gains.copyOfRange(offset, offset + usable), t.complete)
                offset += n
            }
            start = end
        }
        return result.toList()
    }

    /** つながった 1 本のエネルギーの列からゲイン曲線を計算する。 */
    fun planContinuous(
        energy: FloatArray,
        params: AgcParams,
        accent: AccentHandling,
        ceilingLufs: Double? = null,
    ): FloatArray {
        val n = energy.size
        if (n == 0) return FloatArray(0)
        val maxBoost = params.maxBoostDb.coerceAtLeast(0.0)
        val momentary = momentaryLoudness(energy)
        val fast = desiredGain(momentary, params.targetLufs, maxBoost)
        val slow = desiredGain(slidingMedian(momentary, SLOW_WINDOW_BLOCKS), params.targetLufs, maxBoost)

        val g = DoubleArray(n) { slow[it] - accent.preLowerRatio * maxOf(0.0, slow[it] - fast[it]) }
        if (ceilingLufs != null) {
            for (i in 0 until n) {
                if (momentary[i] >= AutoGainControl.GATE_LUFS) g[i] = minOf(g[i], ceilingLufs - momentary[i])
            }
        }

        val rise = RISE_DB_PER_SECOND * LoudnessAnalyzer.BLOCK_SECONDS
        for (i in 1 until n) g[i] = minOf(g[i], g[i - 1] + rise)
        val fall = FALL_DB_PER_SECOND * LoudnessAnalyzer.BLOCK_SECONDS
        for (i in n - 2 downTo 0) g[i] = minOf(g[i], g[i + 1] + fall)

        return movingAverage(g, SMOOTH_BLOCKS)
    }

    /** 前後対称の [FAST_WINDOW_BLOCKS] ブロックの窓で、ブロックごとのラウドネス（LUFS）を求める。 */
    private fun momentaryLoudness(energy: FloatArray): DoubleArray {
        val n = energy.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + energy[i]
        val half = FAST_WINDOW_BLOCKS / 2
        return DoubleArray(n) { i ->
            val from = maxOf(0, i - half)
            val to = minOf(n, i - half + FAST_WINDOW_BLOCKS)
            AutoGainControl.energyToLufs((prefix[to] - prefix[from]) / (to - from))
        }
    }

    /** 前後対称の [window] ブロックの窓での中央値。 */
    private fun slidingMedian(x: DoubleArray, window: Int): DoubleArray {
        val n = x.size
        val half = window / 2
        val buf = DoubleArray(window)
        return DoubleArray(n) { i ->
            val from = maxOf(0, i - half)
            val to = minOf(n, i - half + window)
            val len = to - from
            System.arraycopy(x, from, buf, 0, len)
            buf.sort(0, len)
            if (len % 2 == 1) buf[len / 2] else (buf[len / 2 - 1] + buf[len / 2]) / 2
        }
    }

    /** ラウドネスから、目標に近づけるゲインを求める。ゲートより小さい部分は前後の値で埋める。 */
    private fun desiredGain(loudness: DoubleArray, target: Double, maxBoost: Double): DoubleArray {
        val n = loudness.size
        val out = DoubleArray(n) { i ->
            if (loudness[i] >= AutoGainControl.GATE_LUFS) (target - loudness[i]).coerceIn(0.0, maxBoost) else Double.NaN
        }
        // ゲートより小さい部分は直前の値を保つ（先頭は最初の有効な値、すべて無音なら 0 dB）
        val first = out.firstOrNull { !it.isNaN() } ?: 0.0
        var last = first
        for (i in 0 until n) {
            if (out[i].isNaN()) out[i] = last else last = out[i]
        }
        return out
    }

    private fun movingAverage(x: DoubleArray, window: Int): FloatArray {
        val n = x.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + x[i]
        val half = window / 2
        return FloatArray(n) { i ->
            val from = maxOf(0, i - half)
            val to = minOf(n, i - half + window)
            ((prefix[to] - prefix[from]) / (to - from)).toFloat()
        }
    }

    private fun concat(arrays: List<FloatArray>): FloatArray {
        val out = FloatArray(arrays.sumOf { it.size })
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, out, pos, a.size)
            pos += a.size
        }
        return out
    }
}
