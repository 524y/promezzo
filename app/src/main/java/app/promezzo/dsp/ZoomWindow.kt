package app.promezzo.dsp

import kotlin.math.roundToLong

/** グラフで拡大して表示する範囲（曲の中の時刻、ミリ秒）。曲の外にはみ出さず、短い曲では曲全体になる。 */
data class ZoomWindow(val startMs: Long, val endMs: Long) {

    val centerMs: Long get() = (startMs + endMs) / 2

    /**
     * 拡大のグラフをスワイプした後の中央の位置。右へのスワイプ（[fraction] が正）で前の部分に送る。
     * 端で止まった分をためないよう（逆向きのスワイプがすぐ効くように）、範囲が曲に収まる位置までにする。
     *
     * @param centerMs スワイプする前の中央の位置
     * @param fraction 移動量（グラフの幅に対する割合）
     */
    fun scrolledCenterMs(centerMs: Long, fraction: Float, durationMs: Long): Long {
        val length = endMs - startMs
        val min = length / 2
        return (centerMs - (fraction * length).roundToLong()).coerceIn(min, maxOf(min, durationMs - min))
    }

    companion object {
        const val LENGTH_MS = 60_000L

        /** 再生位置より前に表示する長さ。これから来る強音とゲインの変化が見えるよう、先を長くする */
        const val BEFORE_PLAYHEAD_MS = 20_000L

        /** 再生位置の周辺。 */
        fun aroundPlayhead(positionMs: Long, durationMs: Long): ZoomWindow =
            startingAt(positionMs - BEFORE_PLAYHEAD_MS, durationMs)

        /** [centerMs] を中央にした範囲（停止中にグラフを操作したとき）。 */
        fun centeredAt(centerMs: Long, durationMs: Long): ZoomWindow =
            startingAt(centerMs - LENGTH_MS / 2, durationMs)

        private fun startingAt(startMs: Long, durationMs: Long): ZoomWindow {
            val duration = durationMs.coerceAtLeast(0)
            val start = startMs.coerceIn(0, (duration - LENGTH_MS).coerceAtLeast(0))
            return ZoomWindow(start, minOf(start + LENGTH_MS, duration))
        }
    }
}
