package app.promezzo.dsp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveHoldTest {

    private var now = 0L
    private val hold = CurveHold { now }

    private fun partial(seconds: Int) = GainCurve(FloatArray(seconds * 10 + 1), complete = false)
    private val complete = GainCurve(FloatArray(100), complete = true)
    private fun us(seconds: Double) = (seconds * 1e6).toLong()

    @Test
    fun partialCurve_holdsNearItsEnd_andResumesWithMargin() {
        assertFalse(hold.shouldHold("a", partial(10), us(8.5)))
        assertTrue("曲線の終わりまで 1 秒未満", hold.shouldHold("a", partial(10), us(9.5)))
        assertTrue(hold.holding)
        // 再開には 3 秒先までの曲線が必要
        assertTrue(hold.shouldHold("a", partial(12), us(9.5)))
        assertFalse(hold.shouldHold("a", partial(13), us(9.5)))
        assertFalse(hold.holding)
    }

    @Test
    fun completeCurve_neverHolds() {
        assertFalse(hold.shouldHold("a", complete, us(9.9)))
        assertTrue(hold.isReady("a", complete, us(9.9)))
    }

    @Test
    fun seekBeyondAnalyzedPart_isNotReady() {
        assertTrue(hold.isReady("a", partial(60), us(30.0)))
        assertFalse(hold.isReady("a", partial(60), us(600.0)))
    }

    @Test
    fun unavailableTrack_isNotHeld() {
        assertTrue(hold.shouldHold("a", null, 0))
        hold.unavailable = setOf("a")
        assertFalse(hold.shouldHold("a", null, 0))
        assertTrue(hold.isReady("a", null, 0))
    }

    @Test
    fun givesUpAfterLimit_onlyForThatTrack_untilRetry() {
        assertTrue(hold.shouldHold("a", null, 0))
        now = CurveHold.LIMIT_MS - 1
        assertTrue(hold.shouldHold("a", null, 0))
        now = CurveHold.LIMIT_MS
        assertFalse(hold.shouldHold("a", null, 0))
        assertFalse(hold.holding)
        assertTrue(hold.isReady("a", null, 0))
        // 別の曲では改めて待つ
        assertTrue(hold.shouldHold("b", null, 0))
        // 選び直す・シークすると、同じ曲でも改めて待つ
        hold.retry()
        assertFalse(hold.isReady("a", null, 0))
        assertTrue(hold.shouldHold("a", null, 0))
    }

    @Test
    fun paused_doesNotCountTowardTheLimit() {
        assertTrue(hold.shouldHold("a", null, 0))
        now = 5_000
        hold.paused = true
        assertTrue(hold.shouldHold("a", null, 0))
        now = 100_000
        assertTrue("一時停止中は待つのをやめない", hold.shouldHold("a", null, 0))
        assertFalse(hold.isReady("a", null, 0))
        // 再生したら、そこから上限まで待つ
        hold.paused = false
        now = 100_000 + CurveHold.LIMIT_MS - 1
        assertTrue(hold.shouldHold("a", null, 0))
        now = 100_000 + CurveHold.LIMIT_MS
        assertFalse(hold.shouldHold("a", null, 0))
    }

    @Test
    fun release_restartsTheTimer() {
        assertTrue(hold.shouldHold("a", null, 0))
        now = 20_000
        hold.release()
        assertFalse(hold.holding)
        assertTrue(hold.shouldHold("a", null, 0))
        now = 40_000
        assertTrue(hold.shouldHold("a", null, 0))
    }
}
