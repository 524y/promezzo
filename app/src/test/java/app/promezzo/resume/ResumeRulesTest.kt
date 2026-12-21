package app.promezzo.resume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeRulesTest {

    @Test
    fun firstMovement_recordedOnlyAfterTenSeconds() {
        assertFalse(ResumeRules.shouldRecord(isFirstTrackOfWork = true, positionMs = 9_999))
        assertTrue(ResumeRules.shouldRecord(isFirstTrackOfWork = true, positionMs = 10_000))
        assertTrue(ResumeRules.shouldRecord(isFirstTrackOfWork = false, positionMs = 0))
    }

    @Test
    fun startPosition_rewindsFiveSeconds() {
        assertEquals(195_000L, ResumeRules.startPositionMs(ResumePoint("1", 200_000, 0)))
        assertEquals(0L, ResumeRules.startPositionMs(ResumePoint("1", 3_000, 0)))
    }

    @Test
    fun encode_decode_roundTrip() {
        val p = ResumePoint("12345", 61_000, 1_700_000_000_000)
        assertEquals(p, ResumeRules.decode(ResumeRules.encode(p)))
        assertNull(ResumeRules.decode("broken"))
        assertNull(ResumeRules.decode("1,x,2"))
    }

    @Test
    fun trim_keepsNewest() {
        val points = (1..ResumeRules.MAX_ENTRIES + 5).associate { "w$it" to ResumePoint("m$it", 0, it.toLong()) }
        val trimmed = ResumeRules.trim(points)
        assertEquals(ResumeRules.MAX_ENTRIES, trimmed.size)
        assertFalse("w1" in trimmed)
        assertTrue("w${ResumeRules.MAX_ENTRIES + 5}" in trimmed)
    }

    @Test
    fun latest_picksNewestAmongWorks() {
        val points = mapOf("a" to ResumePoint("1", 0, 10), "b" to ResumePoint("2", 0, 30), "c" to ResumePoint("3", 0, 50))
        assertEquals("b", ResumeRules.latest(points, listOf("a", "b"))?.first)
        assertNull(ResumeRules.latest(points, listOf("x")))
    }

    @Test
    fun analysisLabel() {
        assertEquals("解析済み", AnalysisLabel.of(8, 8))
        assertEquals("解析 3/8 曲", AnalysisLabel.of(3, 8))
        assertEquals("未解析", AnalysisLabel.of(0, 8))
    }
}
