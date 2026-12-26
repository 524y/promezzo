package app.promezzo.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisStateTest {

    @Test
    fun stateFollowsAnalyzedCount() {
        assertEquals(AnalysisState.DONE, AnalysisState.of(8, 8))
        assertEquals(AnalysisState.PARTIAL, AnalysisState.of(3, 8))
        assertEquals(AnalysisState.NONE, AnalysisState.of(0, 8))
        assertEquals(AnalysisState.NONE, AnalysisState.of(0, 0))
    }
}
