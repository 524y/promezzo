package app.promezzo.dsp

/**
 * 曲を一定の間隔で短く解析した結果。通しの解析が終わる前に、作品全体の弱い部分と強い部分を推定するために使う。
 *
 * [WINDOW_SECONDS] 秒の区間を [SPACING_SECONDS] 秒ごとに解析する。合計が同じ長さなら、短い区間を多くの場所で
 * 解析するほうが、近い時刻の似た音を重ねて測らずに済み、推定の誤差が小さい。
 * 区間の初めの [SKIP_BLOCKS] ブロックは、デコーダーと K 特性フィルターが安定していないので捨てる。
 *
 * 1 巡目（pass 0）は 2 倍の間隔で曲全体を、2 巡目（pass 1）はその中間を解析する。
 *
 * @property windows 区間ごとのブロックのエネルギー。解析できなかった曲は空
 * @property durationBlocks 曲の長さ（ブロック）
 * @property passes 済んだ巡の数
 */
class SampledLoudness(val windows: List<FloatArray>, val durationBlocks: Int, val passes: Int) {

    companion object {
        const val WINDOW_SECONDS = 1.0
        const val SPACING_SECONDS = 10.0
        const val SKIP_BLOCKS = 2
        const val PASSES = 2

        /** 区間ごとに読むブロック数（捨てる部分を含む） */
        const val READ_BLOCKS = SKIP_BLOCKS + 10

        /** [pass] 巡目に解析する区間の開始位置（秒）。短い曲は 1 巡目に中央の 1 区間だけを解析する。 */
        fun offsets(durationSeconds: Double, pass: Int): List<Double> {
            val length = READ_BLOCKS * LoudnessAnalyzer.BLOCK_SECONDS
            val step = SPACING_SECONDS * PASSES
            val first = SPACING_SECONDS / 2 + SPACING_SECONDS * pass
            val out = generateSequence(first) { it + step }.takeWhile { it + length <= durationSeconds }.toList()
            return if (out.isEmpty() && pass == 0) listOf(maxOf(0.0, (durationSeconds - length) / 2)) else out
        }
    }
}

/** 作品全体の弱い部分と強い部分（[LoudnessRange]）が、どの段階の値か。 */
enum class RangeStage(val label: String) {
    /** 作品をまだ解析していないので、一般的な値（[LoudnessRange.INITIAL]）を使っている */
    INITIAL("初期値"),

    /** 一定の間隔で解析した結果（[SampledLoudness]）と、通しの解析が済んだ曲の結果から推定した値 */
    ESTIMATED("推定"),

    /** 作品のすべての曲の、通しの解析の結果から求めた値 */
    FINAL("確定"),
}
