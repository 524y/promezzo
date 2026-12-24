package app.promezzo.dsp

/**
 * ゲイン曲線がまだない位置の音を、曲線ができるまで出さずに待つかを判断する。
 *
 * - 再生スレッドは [shouldHold] で、次のバッファの処理を保留するかを調べる。
 * - メインスレッドは [isReady] で、再生を始めてよいかを調べる（曲の選択やシークの後）。
 * - 解析できない曲（[unavailable]）は待たない。待つ時間が [LIMIT_MS] を超えた曲も、待つのをやめる（[giveUp]）。
 *   どちらもゲイン 0 dB（元の音量）で再生する。
 *
 * 待つ・再開するを短い間隔で繰り返さないよう、再開には [RESUME_MARGIN_BLOCKS] 先までの曲線を必要とする。
 */
class CurveHold(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {

    /** 待っても曲線ができない曲（解析に失敗した曲と、解析できない曲）の mediaId。 */
    @Volatile
    var unavailable: Set<String> = emptySet()

    /**
     * 一時停止中か（再生する意図がないか）。その間も再生スレッドはバッファの処理を試みるが、ユーザーは待っていないので、
     * 待つ時間に数えない。数えると、一時停止が長いだけで待つのをやめ、再生したときに曲線なしで始まる。
     */
    @Volatile
    var paused = false

    /** 待つのをやめた曲。ユーザーが曲を選び直すかシークするまで保つ。 */
    @Volatile
    private var gaveUp: String? = null

    /** 再生スレッドが、曲線ができるのを待ってバッファの処理を保留しているか。表示用。 */
    @Volatile
    var holding = false
        private set

    // 再生スレッドからだけ使う
    private var heldId: String? = null
    private var heldSinceMs = 0L

    /** 曲（[mediaId]）の [positionUs] から再生を始めてよいか。 */
    fun isReady(mediaId: String, curve: GainCurve?, positionUs: Long): Boolean =
        mediaId in unavailable || mediaId == gaveUp || covers(curve, positionUs, RESUME_MARGIN_BLOCKS)

    /** 曲（[mediaId]）の [positionUs] からのバッファの処理を保留するか。再生スレッドから呼ぶ。 */
    fun shouldHold(mediaId: String, curve: GainCurve?, positionUs: Long): Boolean {
        val wasHolding = heldId == mediaId
        val margin = if (wasHolding) RESUME_MARGIN_BLOCKS else MIN_MARGIN_BLOCKS
        if (mediaId in unavailable || mediaId == gaveUp || covers(curve, positionUs, margin)) {
            release()
            return false
        }
        val now = nowMs()
        if (!wasHolding || paused) {
            heldId = mediaId
            heldSinceMs = now
        } else if (now - heldSinceMs >= LIMIT_MS) {
            giveUp(mediaId)
            release()
            return false
        }
        holding = true
        return true
    }

    /** 保留をやめる（処理なしにした、シークで音が破棄されたなど）。再生スレッドから呼ぶ。 */
    fun release() {
        heldId = null
        holding = false
    }

    /** 曲（[mediaId]）の曲線を待つのをやめる。 */
    fun giveUp(mediaId: String) {
        gaveUp = mediaId
    }

    /** ユーザーが曲を選んだ・シークしたので、待つのをやめた曲でも改めて待つ。 */
    fun retry() {
        gaveUp = null
    }

    private fun covers(curve: GainCurve?, positionUs: Long, marginBlocks: Int): Boolean {
        if (curve == null) return false
        if (curve.complete) return true
        return positionUs / 1e6 / LoudnessAnalyzer.BLOCK_SECONDS + marginBlocks <= curve.gainsDb.size - 1
    }

    companion object {
        /** 曲線ができるのを待つ時間の上限 */
        const val LIMIT_MS = 30_000L

        /** 再生を続けるのに必要な、位置より先の曲線の長さ（1 秒。1 つのバッファより十分に長くする） */
        const val MIN_MARGIN_BLOCKS = 10

        /** 再生を始める・再開するのに必要な、位置より先の曲線の長さ（3 秒） */
        const val RESUME_MARGIN_BLOCKS = 30
    }
}
