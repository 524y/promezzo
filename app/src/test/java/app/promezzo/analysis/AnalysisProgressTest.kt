package app.promezzo.analysis

import app.promezzo.dsp.GainPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisProgressTest {

    @Test
    fun firstProgressLeavesUsableCurve() {
        val first = AnalysisProgress.next(0)
        assertEquals(200, first)
        // 最後の 15 秒を除いても、曲線が残る
        assertTrue(first - GainPlanner.PARTIAL_MARGIN_BLOCKS >= 50)
    }

    @Test
    fun thenEvery30Seconds() {
        val points = generateSequence(AnalysisProgress.next(0)) { AnalysisProgress.next(it) }.take(5).toList()
        assertEquals(listOf(200, 300, 600, 900, 1200), points)
    }

    @Test
    fun nextIsAlwaysAhead() {
        for (b in 0..2000) assertTrue(AnalysisProgress.next(b) > b)
    }
}
