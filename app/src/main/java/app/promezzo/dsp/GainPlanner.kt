package app.promezzo.dsp

/** 作品の強弱を求めるための、1 曲の解析の状態。 */
class TrackLoudness(
    /** 解析結果（途中の結果も含む）。未解析なら null */
    val profile: LoudnessProfile?,
    /** 一定の間隔で解析した結果。まだなら null */
    val sample: SampledLoudness? = null,
    /** 解析できない曲か（待っても解析済みにならないので、除いて求める） */
    val unavailable: Boolean = false,
)

/**
 * 前回の計算結果。解析の途中結果が増えるたびにキュー全体を計算し直すので、入力が同じ部分は前回の結果を使う
 * （キューが長いと、計算に時間がかかるため）。1 つのスレッドから順に使う。
 */
class PlanCache {
    /** エネルギーの列は中身ではなく、同じ配列かどうかで比べる（FloatArray の equals） */
    internal data class Key(
        val energies: List<FloatArray>,
        val complete: List<Boolean>,
        val range: LoudnessRange,
        val stage: RangeStage,
        val params: GainParams,
    )

    internal var entries: Map<Key, List<GainCurve?>> = emptyMap()
}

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

    /** 持ち上げた後の 400 ms ラウドネスの上限（目標からの差、LU） */
    const val BOOST_CEILING_LU = 10.0

    /**
     * @param tracks 曲ごとの解析結果。未解析の曲は null。
     * @param works 曲ごとの作品の ID。隣の曲と ID が違えば、そこで計算を区切る。null ならすべての曲をつなげる。
     *   作品の弱い部分と強い部分は、[members] の曲全体から求める。
     * @param unavailable 解析できない曲（解析に失敗した曲など）の位置。作品の弱い部分と強い部分は、残りの曲から求める。
     * @param samples 曲ごとの、一定の間隔で解析した結果。まだなら null（解析済みの曲では使わない）。
     * @param members 作品の ID ごとの、作品のすべての曲。[tracks] に作品の一部の曲しかなくても、作品全体の強弱を使うため。
     *   ない作品の強弱は、[tracks] の曲から求める。
     * @param cache 前回の計算結果。今回使った分だけを残す。
     * @return 曲ごとのゲイン曲線。未解析の曲は null。未解析の曲や解析が途中の曲の後と、作品の境目では、別々に計算する。
     */
    fun plan(
        tracks: List<LoudnessProfile?>,
        params: GainParams,
        works: List<String?>? = null,
        unavailable: Set<Int> = emptySet(),
        samples: List<SampledLoudness?>? = null,
        members: Map<String, List<TrackLoudness>> = emptyMap(),
        cache: PlanCache? = null,
    ): List<GainCurve?> {
        val result = arrayOfNulls<GainCurve>(tracks.size)
        val ranges = workRanges(tracks, works, unavailable, samples, members)
        val used = HashMap<PlanCache.Key, List<GainCurve?>>()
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
            val key = PlanCache.Key(run.map { it.energies }, run.map { it.complete }, range, stage, params)
            val curves = used[key] ?: cache?.entries?.get(key) ?: planRun(run, params, range, stage)
            used[key] = curves
            curves.forEachIndexed { k, curve -> result[start + k] = curve }
            start = end
        }
        cache?.entries = used
        return result.toList()
    }

    /** つながった曲（[run]）のゲイン曲線を計算し、曲ごとに分ける。 */
    private fun planRun(
        run: List<LoudnessProfile>,
        params: GainParams,
        range: LoudnessRange,
        stage: RangeStage,
    ): List<GainCurve?> {
        val gains = planContinuous(concat(run.map { it.energies }), params, range)
        var offset = 0
        return run.map { t ->
            val n = t.energies.size
            val usable = if (t.complete) n else maxOf(0, n - PARTIAL_MARGIN_BLOCKS)
            val from = offset
            offset += n
            if (usable > 0) GainCurve(gains.copyOfRange(from, from + usable), t.complete, stage) else null
        }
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
        members: Map<String, List<TrackLoudness>>,
    ): List<Pair<LoudnessRange, RangeStage>> {
        val out = ArrayList<Pair<LoudnessRange, RangeStage>>(tracks.size)
        while (out.size < tracks.size) {
            val start = out.size
            var end = start + 1
            while (end < tracks.size && (works == null || works[end] == works[start])) end++
            val all = works?.get(start)?.let { members[it] }
                ?: (start until end).map { TrackLoudness(tracks[it], samples?.get(it), it in unavailable) }
            val group = all.filter { !it.unavailable }
            val (done, rest) = group.partition { it.profile?.complete == true }
            val complete = done.map { it.profile!!.energies }
            val sampled = rest.mapNotNull { it.sample }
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
        range: LoudnessRange? = null,
    ): FloatArray {
        val n = energy.size
        if (n == 0) return FloatArray(0)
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
        return movingAverage(g, SMOOTH_BLOCKS)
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
