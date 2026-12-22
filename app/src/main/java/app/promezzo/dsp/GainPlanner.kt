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
 * 2. それぞれ、ラウドネスから目標のゲインを求め（作品の弱い部分〜強い部分を一定の幅に変換する。[LoudnessRange.gainDb]）、
 *    0 dB〜最大ブーストに制限する。ゲートより小さい音（曲間の無音など）は
 *    直前の値を保つ。長い窓のゲインから、短い窓のほうが小さい分を [SHORT_WINDOW_RATIO] の割合だけ引く。
 *    さらに、持ち上げた後の 400 ms ラウドネスが `目標 + `[BOOST_CEILING_LU] を超えないよう、持ち上げる量を減らす
 *    （短い強音の持ち上げすぎを防ぐ）。元の音がそれより大きければ 0 dB にし、元の音量より下げることはしない。
 * 3. 上げる速さを [RISE_DB_PER_SECOND] に制限する（前から順に処理）。
 * 4. 下げる速さを [FALL_DB_PER_SECOND] に制限する（後ろから順に処理）。強音の手前から少しずつ下がる。
 * 5. 1 秒の移動平均で角を丸める。
 * 6. ブースト過大の箇所を求める（[overBoostDb]）。5 のゲインをかけた後の音量が、作品の強い部分の処理後の音量を超える箇所で、
 *    弱音用のゲインが短い強音に残ると起こる。超えた分を [AccentHandling.lowerRatio] の割合だけ引き、3〜5 をやり直す。
 *
 * 作品全体の弱い部分と強い部分（[LoudnessRange]）は、作品の曲がすべて解析済みになるまでは、一般的な値か、
 * 一定の間隔で解析した結果からの推定値を使う（[RangeStage]）。
 *
 * 解析が途中の曲は、そこで計算を区切る。4 の処理には先の音が必要なので、解析が済んだ部分のうち
 * 最後の [PARTIAL_MARGIN_BLOCKS] は使わない（その先は解析が進むまで再生を待つ）。
 */
object GainPlanner {

    const val FAST_WINDOW_BLOCKS = 4
    const val SLOW_WINDOW_BLOCKS = 60
    const val RISE_DB_PER_SECOND = 2.0
    const val FALL_DB_PER_SECOND = 3.0
    const val SMOOTH_BLOCKS = 10
    const val PARTIAL_MARGIN_BLOCKS = 150

    /** 6 秒窓の中央値より大きい音のために下げる割合（必要な分のうち） */
    const val SHORT_WINDOW_RATIO = 0.5

    /** ブースト過大とみなす、超えた分の下限（dB）。聴いてもわからない小さな差を除く */
    const val OVER_BOOST_MIN_DB = 2.0

    /** ブースト過大の印の間隔の下限（3 秒）。これより近い箇所は 1 つにまとめる */
    const val OVER_BOOST_MARK_GAP_BLOCKS = 30

    /** 持ち上げた後の 400 ms ラウドネスの上限（目標からの差、LU） */
    const val BOOST_CEILING_LU = 10.0

    /**
     * @param tracks 曲ごとの解析結果。未解析の曲は null。
     * @param works 曲ごとの作品の ID。隣の曲と ID が違えば、そこで計算を区切る。null ならすべての曲をつなげる。
     *   作品の弱い部分と強い部分は、ID が同じで隣り合う曲（作品）全体から求める。
     * @param unavailable 解析できない曲（解析に失敗した曲など）の位置。作品の弱い部分と強い部分は、残りの曲から求める。
     * @param samples 曲ごとの、一定の間隔で解析した結果。まだなら null（解析済みの曲では使わない）。
     * @return 曲ごとのゲイン曲線。未解析の曲は null。未解析の曲や解析が途中の曲の後と、作品の境目では、別々に計算する。
     */
    fun plan(
        tracks: List<LoudnessProfile?>,
        params: GainParams,
        accent: AccentHandling,
        works: List<String?>? = null,
        unavailable: Set<Int> = emptySet(),
        samples: List<SampledLoudness?>? = null,
    ): List<GainCurve?> {
        val result = arrayOfNulls<GainCurve>(tracks.size)
        val ranges = workRanges(tracks, works, unavailable, samples)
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
            val (range, stage) = ranges[start]
            val (gains, marks) = planWithMarks(concat(run.map { it.energies }), params, accent, range)
            var offset = 0
            for ((k, t) in run.withIndex()) {
                val n = t.energies.size
                val usable = if (t.complete) n else maxOf(0, n - PARTIAL_MARGIN_BLOCKS)
                if (usable > 0) {
                    result[start + k] = GainCurve(
                        gains.copyOfRange(offset, offset + usable),
                        t.complete,
                        stage,
                        marks.filter { it in offset until offset + usable }.map { it - offset },
                    )
                }
                offset += n
            }
            start = end
        }
        return result.toList()
    }

    /**
     * 作品ごとの弱い部分と強い部分と、その段階（曲ごと、同じ作品の曲は同じ値）。
     *
     * - 作品の曲がすべて解析済みなら、その結果から求める（[RangeStage.FINAL]）。
     * - 残りの曲も一定の間隔で解析してあれば、解析済みの曲と合わせて推定する（[RangeStage.ESTIMATED]）。
     * - まだ何もわからない曲があれば、一般的な値を使う（[RangeStage.INITIAL]）。わかっている曲だけから求めると、
     *   静かな楽章だけのときに持ち上げすぎ、後でゲインが大きく下がるため。
     *
     * 解析できない曲（[unavailable]）は待っても解析済みにならないので、除いて求める。
     */
    private fun workRanges(
        tracks: List<LoudnessProfile?>,
        works: List<String?>?,
        unavailable: Set<Int>,
        samples: List<SampledLoudness?>?,
    ): List<Pair<LoudnessRange, RangeStage>> {
        val out = ArrayList<Pair<LoudnessRange, RangeStage>>(tracks.size)
        while (out.size < tracks.size) {
            val start = out.size
            var end = start + 1
            while (end < tracks.size && (works == null || works[end] == works[start])) end++
            val group = (start until end).filter { it !in unavailable }
            val (done, rest) = group.partition { tracks[it]?.complete == true }
            val complete = done.map { tracks[it]!!.energies }
            val sampled = rest.mapNotNull { samples?.get(it) }
            val range = when {
                group.isEmpty() || sampled.size < rest.size -> null
                rest.isEmpty() -> LoudnessStats.range(concat(complete))
                    ?.let { (weak, strong) -> LoudnessRange(weak, strong) to RangeStage.FINAL }
                else -> LoudnessStats.estimateRange(complete, sampled)?.let { it to RangeStage.ESTIMATED }
            } ?: (LoudnessRange.INITIAL to RangeStage.INITIAL)
            repeat(end - start) { out += range }
        }
        return out
    }

    /**
     * つながった 1 本のエネルギーの列からゲイン曲線を計算する。
     *
     * @param range 作品全体の弱い部分と強い部分。null なら、[energy] 全体から求める。
     */
    fun planContinuous(
        energy: FloatArray,
        params: GainParams,
        accent: AccentHandling,
        range: LoudnessRange? = null,
    ): FloatArray = planWithMarks(energy, params, accent, range).first

    /** [planContinuous] のゲイン曲線と、ブースト過大の箇所のブロックの番号（[accent] によらない）。 */
    private fun planWithMarks(
        energy: FloatArray,
        params: GainParams,
        accent: AccentHandling,
        range: LoudnessRange?,
    ): Pair<FloatArray, List<Int>> {
        val n = energy.size
        if (n == 0) return FloatArray(0) to emptyList()
        val maxBoost = params.maxBoostDb.coerceAtLeast(0.0)
        // 全体が無音なら範囲を求められないが、ゲートですべて除かれて 0 dB になるので、どの値でもよい
        val workRange = range
            ?: LoudnessStats.range(energy)?.let { (weak, strong) -> LoudnessRange(weak, strong) }
            ?: LoudnessRange.INITIAL
        val toGain = { loudness: Double -> workRange.gainDb(loudness, params) }
        val momentary = momentaryLoudness(energy)
        val fast = desiredGain(momentary, toGain, maxBoost)
        val slow = desiredGain(slidingMedian(momentary, SLOW_WINDOW_BLOCKS), toGain, maxBoost)

        val g = DoubleArray(n) { slow[it] - SHORT_WINDOW_RATIO * maxOf(0.0, slow[it] - fast[it]) }
        val ceilingLufs = params.targetLufs + BOOST_CEILING_LU
        for (i in 0 until n) {
            if (momentary[i] >= Loudness.GATE_LUFS) g[i] = minOf(g[i], maxOf(0.0, ceilingLufs - momentary[i]))
        }

        limitSpeed(g)
        val base = movingAverage(g, SMOOTH_BLOCKS)

        val excess = overBoostDb(momentary, base, fast, workRange.topLufs(params))
        val marks = overBoostMarks(excess)
        if (marks.isEmpty() || accent.lowerRatio == 0.0) return base to marks
        for (i in 0 until n) g[i] = maxOf(0.0, g[i] - accent.lowerRatio * excess[i])
        limitSpeed(g)
        return movingAverage(g, SMOOTH_BLOCKS) to marks
    }

    /**
     * ブーストした結果、作品の強い部分の処理後の音量 [topLufs] を超えた分（dB）。超えていないブロックは 0。
     *
     * もともと強い部分より大きい音は、その音量に合わせたゲイン [fast] をかけた音量までは超えたとみなさない。
     * 超えた分は [gain] を上限にする（元の音量より下げない）。続いて超えている範囲の最大が [OVER_BOOST_MIN_DB] より
     * 小さければ、その範囲は 0 にする。
     */
    private fun overBoostDb(momentary: DoubleArray, gain: FloatArray, fast: DoubleArray, topLufs: Double): DoubleArray {
        val n = momentary.size
        val out = DoubleArray(n) { i ->
            if (momentary[i] < Loudness.GATE_LUFS) return@DoubleArray 0.0
            val allowed = maxOf(0.0, fast[i], topLufs - momentary[i])
            maxOf(0.0, gain[i] - allowed)
        }
        var i = 0
        while (i < n) {
            var end = i
            var peak = 0.0
            while (end < n && out[end] > 0) peak = maxOf(peak, out[end++])
            if (peak < OVER_BOOST_MIN_DB) out.fill(0.0, i, end)
            i = end + 1
        }
        return out
    }

    /** 超えている範囲の始まりのブロック。前の印から [OVER_BOOST_MARK_GAP_BLOCKS] 以内のものは省く。 */
    private fun overBoostMarks(excess: DoubleArray): List<Int> {
        val marks = ArrayList<Int>()
        for (i in excess.indices) {
            val starts = excess[i] > 0 && (i == 0 || excess[i - 1] <= 0)
            if (starts && (marks.isEmpty() || i - marks.last() > OVER_BOOST_MARK_GAP_BLOCKS)) marks += i
        }
        return marks
    }

    /** 上げる速さと下げる速さを制限する。 */
    private fun limitSpeed(g: DoubleArray) {
        val n = g.size
        val rise = RISE_DB_PER_SECOND * LoudnessAnalyzer.BLOCK_SECONDS
        for (i in 1 until n) g[i] = minOf(g[i], g[i - 1] + rise)
        val fall = FALL_DB_PER_SECOND * LoudnessAnalyzer.BLOCK_SECONDS
        for (i in n - 2 downTo 0) g[i] = minOf(g[i], g[i + 1] + fall)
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
            Loudness.energyToLufs((prefix[to] - prefix[from]) / (to - from))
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

    /** ラウドネスから、[toGain] で目標のゲインを求めて制限する。ゲートより小さい部分は前後の値で埋める。 */
    private fun desiredGain(loudness: DoubleArray, toGain: (Double) -> Double, maxBoost: Double): DoubleArray {
        val n = loudness.size
        val out = DoubleArray(n) { i ->
            if (loudness[i] >= Loudness.GATE_LUFS) toGain(loudness[i]).coerceIn(0.0, maxBoost) else Double.NaN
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
