package app.promezzo.analysis

/**
 * 再生キューが変わったときに、事前解析の順番と、解析中の曲を続けるかどうかを決める。
 *
 * 解析は曲の先頭からしか進められないので、解析中の曲を中断すると、その曲は先頭からやり直しになる。
 * そのため、新しい順番で最初に解析する曲がすでに解析中なら、中断せずに続ける。
 */
object AnalysisQueue {

    /**
     * 次の曲の頭の部分として先に解析するブロック数（60 秒分）。
     * 途中結果の最後の 15 秒は使わないので、次の曲の初めの 45 秒分のゲイン曲線ができる。
     */
    const val HEAD_BLOCKS = 600

    /**
     * @param continueCurrent 解析中の曲を中断せずに続けるか。false なら中断して [pending] の先頭から解析する。
     * @param pending これから解析する曲（[continueCurrent] が true なら、解析中の曲を含まない）。
     */
    data class Plan<T>(val continueCurrent: Boolean, val pending: List<T>)

    /**
     * @param targets キューの曲（解析できない曲は null）
     * @param currentIndex 再生中の曲の位置。この曲から後ろへ、その後で前の曲を解析する
     * @param inProgress 解析中の曲（なければ null）
     * @param works 曲ごとの作品の ID。再生中の曲と同じ作品の曲は、前の曲も含めて別の作品より先に解析する
     *   （作品の曲がすべて解析済みになるまで、作品全体の強弱を使う曲線を計算できないため）
     * @param extra キューにない、作品の残りの曲（作品全体の強弱を求めるのに使う）。再生には使わないので最後に解析する
     * @param needsAnalysis 曲が未解析か（解析済みと、解析に失敗した曲は false）
     */
    fun <T : Any> plan(
        targets: List<T?>,
        currentIndex: Int,
        inProgress: T?,
        works: List<String?>? = null,
        extra: List<T> = emptyList(),
        needsAnalysis: (T) -> Boolean,
    ): Plan<T> {
        val current = currentIndex.coerceIn(0, maxOf(0, targets.size - 1))
        val inOrder = playOrder(targets.size, current)
        val work = workRange(targets.size, current, works)
        val (sameWork, others) = inOrder.partition { it in work }
        val order = sameWork + others
        val pending = (order.mapNotNull { targets.getOrNull(it) } + extra)
            .distinct()
            .filter { it == inProgress || needsAnalysis(it) }
        return if (inProgress != null && pending.firstOrNull() == inProgress) {
            Plan(continueCurrent = true, pending = pending.drop(1))
        } else {
            Plan(continueCurrent = false, pending = pending)
        }
    }

    /** キューの位置を、再生中の曲（[currentIndex]）から後ろへ、その後で前の曲の順に並べる。 */
    fun playOrder(size: Int, currentIndex: Int): List<Int> {
        val current = currentIndex.coerceIn(0, maxOf(0, size - 1))
        return (current until size) + (0 until current)
    }

    /**
     * [index] の曲と同じ作品の範囲（ゲイン曲線の計算と同じく、ID が同じで隣り合う曲）。
     * [works] が null なら、すべての曲を同じ作品とみなす。
     */
    fun workRange(size: Int, index: Int, works: List<String?>?): IntRange {
        var from = index
        var to = index
        while (from > 0 && works?.getOrNull(from - 1) == works?.getOrNull(index)) from--
        while (to < size - 1 && works?.getOrNull(to + 1) == works?.getOrNull(index)) to++
        return from..to
    }

    /**
     * 頭の部分だけを先に解析する曲（再生中の曲の次の曲）。解析の順番は
     * 「再生中の曲の頭 → 次の曲の頭 → 再生中の曲の残り → 次の曲の残り」とし、
     * 次の曲の頭は、再生中の曲の頭（[headBlocks] ブロック）の解析が済んでから解析する（[isHeadReady]）。
     *
     * 次の曲がない、解析済み、全体の解析中（[inProgress]）、頭の部分の途中結果がすでにある場合は null。
     *
     * @param analyzedBlocks 曲の途中結果のブロック数
     */
    fun <T : Any> headTarget(
        targets: List<T?>,
        currentIndex: Int,
        inProgress: T?,
        needsAnalysis: (T) -> Boolean,
        analyzedBlocks: (T) -> Int,
        headBlocks: Int = HEAD_BLOCKS,
    ): T? {
        val next = targets.getOrNull(currentIndex + 1) ?: return null
        if (next == inProgress || next == targets.getOrNull(currentIndex)) return null
        if (!needsAnalysis(next) || analyzedBlocks(next) >= headBlocks) return null
        return next
    }

    /**
     * 再生中の曲（[current]）の頭の解析が済んだか。解析できない曲、解析済みの曲、解析に失敗した曲も true。
     */
    fun <T : Any> isHeadReady(
        current: T?,
        needsAnalysis: (T) -> Boolean,
        analyzedBlocks: (T) -> Int,
        headBlocks: Int = HEAD_BLOCKS,
    ): Boolean = current == null || !needsAnalysis(current) || analyzedBlocks(current) >= headBlocks
}
