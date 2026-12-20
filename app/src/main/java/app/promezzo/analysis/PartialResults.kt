package app.promezzo.analysis

/**
 * 解析中の曲の途中結果（先頭からのブロックのエネルギー）。
 *
 * 解析は曲の先頭からしか進められないので、中断された曲は先頭からやり直しになる。
 * やり直した解析の短い途中結果で前回の長い途中結果を置き換えないよう、前回より長い場合だけ更新する。
 *
 * スレッドセーフ（解析のスレッドが書き、ゲイン曲線の計算が読む）。
 */
class PartialResults {

    private val results = HashMap<String, FloatArray>()

    /** 途中結果を記録する。前回より長い場合だけ更新し、更新したら true を返す。 */
    @Synchronized
    fun update(key: String, energies: FloatArray): Boolean {
        val previous = results[key]
        if (previous != null && previous.size >= energies.size) return false
        results[key] = energies
        return true
    }

    @Synchronized
    fun get(key: String): FloatArray? = results[key]

    /** 解析が終わった曲の途中結果を消す。 */
    @Synchronized
    fun remove(key: String) {
        results.remove(key)
    }
}
