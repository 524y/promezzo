package app.promezzo.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisLabelTest {

    @Test
    fun label_showsAnalyzedCount() {
        assertEquals("解析済み", AnalysisLabel.of(8, 8))
        assertEquals("解析 3/8 曲", AnalysisLabel.of(3, 8))
        assertEquals("未解析", AnalysisLabel.of(0, 8))
    }
}
