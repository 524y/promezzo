package app.promezzo.playback

import app.promezzo.playback.PlayGate.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayGateTest {

    @Test
    fun playWithCurvePlaysNow() {
        val g = PlayGate()
        assertEquals(Action.PLAY, g.onPlay(curveReady = true))
        assertFalse(g.waiting)
    }

    @Test
    fun playWithoutCurveWaitsThenPlays() {
        val g = PlayGate()
        assertEquals(Action.WAIT, g.onPlay(curveReady = false))
        assertTrue(g.waiting)
        assertEquals(Action.PLAY, g.onWaitEnded())
        assertFalse(g.waiting)
    }

    @Test
    fun switchWhilePlayingToTrackWithoutCurvePausesAndWaits() {
        val g = PlayGate()
        val wants = g.wantsToPlay(playWhenReady = true)
        assertEquals(Action.PAUSE_AND_WAIT, g.afterManualSwitch(wants, playWhenReady = true, curveReady = false))
        assertEquals(Action.PLAY, g.onWaitEnded())
    }

    @Test
    fun switchWhilePlayingToTrackWithCurveKeepsPlaying() {
        val g = PlayGate()
        val wants = g.wantsToPlay(playWhenReady = true)
        assertEquals(Action.NONE, g.afterManualSwitch(wants, playWhenReady = true, curveReady = true))
    }

    @Test
    fun switchWhilePausedDoesNotStartPlayback() {
        val g = PlayGate()
        val wants = g.wantsToPlay(playWhenReady = false)
        assertEquals(Action.NONE, g.afterManualSwitch(wants, playWhenReady = false, curveReady = false))
        assertEquals(Action.NONE, g.onWaitEnded())
    }

    @Test
    fun pauseWhileWaitingCancelsPlayback() {
        val g = PlayGate()
        g.onPlay(curveReady = false)
        g.onPause()
        assertEquals(Action.NONE, g.onWaitEnded())
    }

    @Test
    fun switchWhileWaitingKeepsIntentToPlay() {
        val g = PlayGate()
        // 曲 A に切り替えて待っている（Player は止めてある）間に、曲 B に切り替えた
        g.afterManualSwitch(g.wantsToPlay(true), playWhenReady = true, curveReady = false)
        val wants = g.wantsToPlay(playWhenReady = false)
        assertTrue(wants)
        // 曲 B に曲線があれば、すぐ再生する
        assertEquals(Action.PLAY, g.afterManualSwitch(wants, playWhenReady = false, curveReady = true))
        assertFalse(g.waiting)
    }

    @Test
    fun switchWhileWaitingToTrackWithoutCurveWaitsAgain() {
        val g = PlayGate()
        g.afterManualSwitch(g.wantsToPlay(true), playWhenReady = true, curveReady = false)
        val wants = g.wantsToPlay(playWhenReady = false)
        assertEquals(Action.WAIT, g.afterManualSwitch(wants, playWhenReady = false, curveReady = false))
        assertEquals(Action.PLAY, g.onWaitEnded())
    }

    @Test
    fun reportsPlayWhenReadyWhileWaiting() {
        val g = PlayGate()
        assertFalse(g.reportedPlayWhenReady(false))
        // 再生中に曲線のない曲へ切り替えて、Player を止めて待っている
        g.afterManualSwitch(g.wantsToPlay(true), playWhenReady = true, curveReady = false)
        assertTrue(g.reportedPlayWhenReady(false))
        // 待っている間に一時停止すると、再生する意図はなくなる
        g.onPause()
        assertFalse(g.reportedPlayWhenReady(false))
    }

    @Test
    fun reportsPlayWhenReadyAfterWaitEnds() {
        val g = PlayGate()
        g.onPlay(curveReady = false)
        assertTrue(g.reportedPlayWhenReady(false))
        g.onWaitEnded()
        assertTrue(g.reportedPlayWhenReady(true))
    }
}
