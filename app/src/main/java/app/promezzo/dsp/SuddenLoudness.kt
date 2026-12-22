package app.promezzo.dsp

import kotlin.math.pow

/**
 * 急な強音（弱い部分の直後に、だんだん大きくなる過程なしで始まる強音）の位置を求める（グラフの印に使う）。
 *
 * 続く 400 ms のラウドネスが、直前 [BEFORE_BLOCKS] の間の 400 ms ラウドネスの最大値より [JUMP_LU] 以上大きく、
 * [MIN_LUFS] 以上なら急な強音とみなす。直前の最大値と比べるので、クレッシェンドの後の強音や、
 * 短い間隔で繰り返す強音の 2 回目以降は含めない。元の音量だけで決めるので、処理の強さや「急な強音」の設定では変わらない。
 */
object SuddenLoudness {

    /** 直前の音量を調べる長さ（3 秒） */
    const val BEFORE_BLOCKS = 30

    /** 直前の最大値からの差の下限 */
    const val JUMP_LU = 10.0

    /** 強音とみなす音量の下限。弱音の中の小さな変化を除く */
    const val MIN_LUFS = -30.0

    private const val WINDOW = GainPlanner.FAST_WINDOW_BLOCKS

    /**
     * 急な強音が始まるブロックの番号（昇順）。
     *
     * @param energies 曲の先頭からの、100 ms ごとのエネルギー（途中の結果でもよい）
     */
    fun find(energies: FloatArray): List<Int> {
        val gate = lufsToEnergy(Loudness.GATE_LUFS)
        val minimum = lufsToEnergy(MIN_LUFS)
        val ratio = 10.0.pow(JUMP_LU / 10)
        val found = ArrayList<Int>()
        // 曲の初めの無音の後の最初の音は、急な強音に含めない
        val firstSound = energies.indexOfFirst { it >= gate }
        if (firstSound < 0) return found
        var i = maxOf(BEFORE_BLOCKS, firstSound + 1)
        while (i + WINDOW <= energies.size) {
            val after = mean(energies, i)
            if (after >= minimum && after >= ratio * maxOf(gate, maxBefore(energies, i))) {
                // 続く 400 ms の途中で始まることがあるので、最も大きく増えたブロックを始まりとする
                val start = (i until i + WINDOW).maxBy { energies[it] - energies[it - 1] }
                found += start
                i = start + BEFORE_BLOCKS
            } else {
                i++
            }
        }
        return found
    }

    /** [end] の直前 [BEFORE_BLOCKS] の中の、400 ms の平均エネルギーの最大値。 */
    private fun maxBefore(energies: FloatArray, end: Int): Double =
        (end - BEFORE_BLOCKS..end - WINDOW).maxOf { mean(energies, it) }

    private fun mean(energies: FloatArray, from: Int): Double {
        var sum = 0.0
        for (i in from until from + WINDOW) sum += energies[i]
        return sum / WINDOW
    }

    private fun lufsToEnergy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10)
}
