package app.promezzo.analysis

/**
 * 再生キューが変わったときに、事前解析の順番と、解析中の曲を続けるかどうかを決める。
 *
 * 解析は曲の先頭からしか進められないので、解析中の曲を中断すると、その曲は先頭からやり直しになる。
 * そのため、新しい順番で最初に解析する曲がすでに解析中なら、中断せずに続ける。
 */
object AnalysisQueue {

    /**
     * @param continueCurrent 解析中の曲を中断せずに続けるか。false なら中断して [pending] の先頭から解析する。
     * @param pending これから解析する曲（[continueCurrent] が true なら、解析中の曲を含まない）。
     */
    data class Plan<T>(val continueCurrent: Boolean, val pending: List<T>)

    /**
     * @param targets キューの曲（解析できない曲は null）
     * @param currentIndex 再生中の曲の位置。この曲から後ろへ、その後で前の曲を解析する
     * @param inProgress 解析中の曲（なければ null）
     * @param needsAnalysis 曲が未解析か（解析済みと、解析に失敗した曲は false）
     */
    fun <T : Any> plan(
        targets: List<T?>,
        currentIndex: Int,
        inProgress: T?,
        needsAnalysis: (T) -> Boolean,
    ): Plan<T> {
        val current = currentIndex.coerceIn(0, maxOf(0, targets.size - 1))
        val order = (current until targets.size) + (0 until current)
        val pending = order.mapNotNull { targets.getOrNull(it) }
            .distinct()
            .filter { it == inProgress || needsAnalysis(it) }
        return if (inProgress != null && pending.firstOrNull() == inProgress) {
            Plan(continueCurrent = true, pending = pending.drop(1))
        } else {
            Plan(continueCurrent = false, pending = pending)
        }
    }
}
