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
}
