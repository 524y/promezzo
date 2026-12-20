package app.promezzo.analysis

/**
 * 解析の途中結果を知らせる時点（ブロック数。1 ブロック = 100 ms）。
 *
 * 途中結果の最後の 15 秒（[app.promezzo.dsp.GainPlanner.PARTIAL_MARGIN_BLOCKS]）はゲイン曲線に使わないので、
 * 曲の 20 秒分で最初の途中結果を出す（曲線は 5 秒分）。曲を選んでから再生を始めるまでの待ち時間を短くするため。
 * その後は 30 秒分、以降は 30 秒分ごとに出す（途中結果を出すたびにゲイン曲線を計算し直すので、間隔を短くしすぎない）。
 */
object AnalysisProgress {

    const val FIRST_BLOCKS = 200
    const val INTERVAL_BLOCKS = 300

    /** [blocks] ブロックまで途中結果を出した後、次に途中結果を出すブロック数。 */
    fun next(blocks: Int): Int = when {
        blocks < FIRST_BLOCKS -> FIRST_BLOCKS
        else -> (blocks / INTERVAL_BLOCKS + 1) * INTERVAL_BLOCKS
    }
}
