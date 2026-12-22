package app.promezzo.dsp

import kotlin.math.log10

/** ラウドネスの計算の共通の値。 */
object Loudness {
    /** これより小さい音（曲間の無音や録音の暗騒音）は、ゲインの計算に使わない（LUFS）。 */
    const val GATE_LUFS = -55.0

    /** K 特性で重み付けした平均二乗（全チャンネルの合計）をラウドネス（LUFS）に変換する。 */
    fun energyToLufs(meanSquareSum: Double): Double =
        if (meanSquareSum <= 1e-20) -200.0 else -0.691 + 10 * log10(meanSquareSum)
}
