package app.promezzo.dsp

/** グラフで拡大して表示する範囲（曲の中の時刻、ミリ秒）。曲の外にはみ出さず、短い曲では曲全体になる。 */
data class ZoomWindow(val startMs: Long, val endMs: Long) {

    companion object {
        const val LENGTH_MS = 60_000L

        /** 再生位置より前に表示する長さ。これから来る強音とゲインの変化が見えるよう、先を長くする */
        const val BEFORE_PLAYHEAD_MS = 20_000L

        /** 再生位置の周辺。 */
        fun aroundPlayhead(positionMs: Long, durationMs: Long): ZoomWindow =
            startingAt(positionMs - BEFORE_PLAYHEAD_MS, durationMs)

        /** [centerMs] を中央にした範囲（通しのグラフをタップしたとき）。 */
        fun centeredAt(centerMs: Long, durationMs: Long): ZoomWindow =
            startingAt(centerMs - LENGTH_MS / 2, durationMs)

        private fun startingAt(startMs: Long, durationMs: Long): ZoomWindow {
            val duration = durationMs.coerceAtLeast(0)
            val start = startMs.coerceIn(0, (duration - LENGTH_MS).coerceAtLeast(0))
            return ZoomWindow(start, minOf(start + LENGTH_MS, duration))
        }
    }
}
