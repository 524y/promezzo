package app.promezzo.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisQueueTest {

    private val album = listOf("1", "2", "3", "4", "5")

    private fun plan(
        currentIndex: Int,
        inProgress: String?,
        analyzed: Set<String> = emptySet(),
        targets: List<String?> = album,
    ) = AnalysisQueue.plan(targets, currentIndex, inProgress) { it !in analyzed }

    @Test
    fun startsFromCurrentTrackThenWrapsAround() {
        assertEquals(AnalysisQueue.Plan(false, listOf("3", "4", "5", "1", "2")), plan(2, null))
    }

    @Test
    fun skipsAnalyzedAndUnanalyzableTracks() {
        val p = plan(0, null, analyzed = setOf("2"), targets = listOf("1", null, "2", "3"))
        assertEquals(AnalysisQueue.Plan(false, listOf("1", "3")), p)
    }

    @Test
    fun reselectingTrackInProgressContinuesIt() {
        // 曲 3 を解析中に、同じアルバムの曲 3 を選び直した
        val p = plan(2, "3", analyzed = setOf("1", "2"))
        assertEquals(AnalysisQueue.Plan(true, listOf("4", "5")), p)
    }

    @Test
    fun selectingAnalyzedTrackBeforeTrackInProgressContinuesIt() {
        // 曲 3 を解析中に、解析済みの曲 2 を選んだ。曲 2 の次の未解析の曲は 3
        val p = plan(1, "3", analyzed = setOf("1", "2"))
        assertEquals(AnalysisQueue.Plan(true, listOf("4", "5")), p)
    }

    @Test
    fun remainingTracksFollowNewOrder() {
        // 曲 3 を解析中に曲 3 を選び直した。曲 1 は未解析のまま、新しい順番では最後になる
        val p = plan(2, "3", analyzed = setOf("2"))
        assertEquals(AnalysisQueue.Plan(true, listOf("4", "5", "1")), p)
    }

    @Test
    fun selectingOtherUnanalyzedTrackRestartsFromIt() {
        // 曲 3 を解析中に、未解析の曲 5 を選んだ。曲 5 を先に解析し、曲 3 は後で先頭からやり直す
        val p = plan(4, "3", analyzed = setOf("1", "2"))
        assertEquals(AnalysisQueue.Plan(false, listOf("5", "3", "4")), p)
    }

    @Test
    fun skippingToNextTrackPrioritizesIt() {
        // 曲 1 を再生中で曲 1 を解析中に、「次の曲」で曲 2 に移った。曲 1 は後で先頭からやり直す
        val p = plan(1, "1")
        assertEquals(AnalysisQueue.Plan(false, listOf("2", "3", "4", "5", "1")), p)
    }

    @Test
    fun trackInProgressNotInNewQueueRestarts() {
        // 別のアルバムに切り替えた
        val p = plan(0, "x", targets = listOf("a", "b"))
        assertEquals(AnalysisQueue.Plan(false, listOf("a", "b")), p)
    }

    @Test
    fun emptyQueue() {
        assertEquals(AnalysisQueue.Plan(false, emptyList<String>()), plan(0, "3", targets = emptyList()))
    }

    private fun head(
        currentIndex: Int,
        inProgress: String?,
        analyzed: Set<String> = emptySet(),
        blocks: Map<String, Int> = emptyMap(),
        targets: List<String?> = album,
    ) = AnalysisQueue.headTarget(targets, currentIndex, inProgress, { it !in analyzed }, { blocks[it] ?: 0 })

    @Test
    fun headTargetIsNextTrack() {
        // 曲 2 を再生中で、曲 2 の全体を解析中
        assertEquals("3", head(1, "2", analyzed = setOf("1")))
    }

    @Test
    fun noHeadTargetWhenNextIsAnalyzedOrInProgress() {
        assertEquals(null, head(1, "2", analyzed = setOf("3")))
        // 再生中の曲が解析済みで、全体の解析がすでに次の曲に進んでいる
        assertEquals(null, head(1, "3", analyzed = setOf("2")))
    }

    @Test
    fun noHeadTargetWhenHeadAlreadyAnalyzed() {
        assertEquals(null, head(1, "2", blocks = mapOf("3" to AnalysisQueue.HEAD_BLOCKS)))
        // 途中結果が頭の長さに足りなければ、頭を解析する
        assertEquals("3", head(1, "2", blocks = mapOf("3" to 300)))
    }

    @Test
    fun noHeadTargetAtEndOfQueueOrUnanalyzableNext() {
        assertEquals(null, head(4, "5"))
        assertEquals(null, head(0, "a", targets = listOf("a", null, "c")))
    }

    @Test
    fun headOfNextWaitsForHeadOfCurrent() {
        val needs = { _: String -> true }
        assertEquals(false, AnalysisQueue.isHeadReady("2", needs, { 300 }))
        assertEquals(true, AnalysisQueue.isHeadReady("2", needs, { AnalysisQueue.HEAD_BLOCKS }))
        // 再生中の曲が解析済み・解析に失敗した・解析できない場合は待たない
        assertEquals(true, AnalysisQueue.isHeadReady("2", { false }, { 0 }))
        assertEquals(true, AnalysisQueue.isHeadReady(null, needs, { 0 }))
    }

    @Test
    fun restOfTheSameWorkComesBeforeOtherWorks() {
        // 曲 1 は別の作品、曲 2〜4 が 1 つの作品、曲 5 は次の作品。作品の途中の曲 3 から再生する
        val works = listOf("a", "b", "b", "b", "c")
        val p = AnalysisQueue.plan(album, 2, null, works) { true }
        assertEquals(AnalysisQueue.Plan(false, listOf("3", "4", "2", "5", "1")), p)
    }

    @Test
    fun tracksOutsideTheQueueComeLast() {
        // 作品 b の曲 3 だけをキューに追加した。作品の残りの曲（2 と 4）は、キューの曲の後で解析する
        val works = listOf("a", "b", "c")
        val p = AnalysisQueue.plan(listOf("1", "3", "5"), 1, null, works, extra = listOf("2", "4")) { it != "4" }
        assertEquals(AnalysisQueue.Plan(false, listOf("3", "5", "1", "2")), p)
    }

    @Test
    fun playOrder_startsFromCurrent() {
        assertEquals(listOf(2, 3, 0, 1), AnalysisQueue.playOrder(4, 2))
        assertEquals(emptyList<Int>(), AnalysisQueue.playOrder(0, 0))
    }
}
