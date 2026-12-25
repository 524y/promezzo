package app.promezzo.playback

import androidx.media3.common.Player
import app.promezzo.dsp.DspChain
import app.promezzo.dsp.GainCurve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ゲイン曲線を待っている間（Player は止まっている）に起きたことの扱い。 */
class CurveWaitingPlayerTest {

    private val fake = FakePlayer(listOf(FakePlayer.item("1")))
    private val chain = DspChain()
    private var externalOutput = true

    /** 再生中にシークして、ゲイン曲線を待っている状態から始める。 */
    private fun whileWaiting(block: suspend (CurveWaitingPlayer) -> Unit) = withPlayer { player ->
        makeCurve()
        player.play()
        assertTrue(fake.playWhenReady)
        chain.curves = emptyMap()
        player.seekTo(60_000)
        assertFalse(fake.playWhenReady)
        assertTrue("待っている間は、再生中と伝える", player.playWhenReady)
        block(player)
    }

    private fun withPlayer(block: suspend (CurveWaitingPlayer) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + kotlinx.coroutines.Job(coroutineContext.job))
        val lock = object : CurveWaitingPlayer.WaitLock {
            override fun acquire(timeoutMs: Long) {}
            override fun release() {}
        }
        val player = CurveWaitingPlayer(fake.player, chain, scope, lock) { externalOutput }
        player.canAnalyze = { true }
        block(player)
        scope.cancel()
    }

    private fun makeCurve() {
        chain.curves = mapOf("1" to GainCurve(FloatArray(10_000), complete = true))
    }

    private suspend fun waitForPoll() = delay(200)

    @Test
    fun startsWhenCurveIsReady() = whileWaiting {
        makeCurve()
        waitForPoll()
        assertTrue(fake.playWhenReady)
    }

    @Test
    fun headphonesDisconnected_doesNotStart() = whileWaiting { player ->
        fake.setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        assertFalse("すぐに一時停止と伝える", player.playWhenReady)
        makeCurve()
        waitForPoll()
        assertFalse(fake.playWhenReady)
    }

    @Test
    fun headphonesDisconnected_withoutNotice_doesNotStart() = whileWaiting { player ->
        externalOutput = false
        makeCurve()
        waitForPoll()
        assertFalse(fake.playWhenReady)
        assertFalse(player.playWhenReady)
    }

    @Test
    fun otherAppStartedPlaying_doesNotStart() = whileWaiting { player ->
        fake.setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        assertFalse(player.playWhenReady)
        makeCurve()
        waitForPoll()
        assertFalse(fake.playWhenReady)
    }

    /** ほかのアプリの再生やイヤホンの切断の知らせは、音声フォーカスを取得していないと届かない。 */
    @Test
    fun firstPlay_takesAudioFocusBeforeWaiting() = withPlayer { player ->
        player.play()
        assertTrue(fake.hasAudioFocus)
        assertFalse("曲線ができるまで鳴らさない", fake.playWhenReady)
        assertTrue(player.playWhenReady)
        makeCurve()
        waitForPoll()
        assertTrue(fake.playWhenReady)
    }

    /** エラーで止まると、ExoPlayer は音声フォーカスを手放す。 */
    @Test
    fun skippingFailedTrack_takesAudioFocusAgain() = withPlayer { player ->
        fake.items = listOf(FakePlayer.item("0"), FakePlayer.item("1"))
        chain.curves = mapOf("0" to GainCurve(FloatArray(10_000), complete = true))
        player.play()
        fake.state = Player.STATE_IDLE
        fake.hasAudioFocus = false
        player.seekToNextMediaItem()
        player.prepare()
        assertTrue(fake.hasAudioFocus)
        assertFalse(fake.playWhenReady)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun playAfterDisconnect_startsAgain() = whileWaiting { player ->
        externalOutput = false
        fake.setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        player.play()
        makeCurve()
        waitForPoll()
        assertTrue("ユーザーが再生を押したときは、スピーカーで鳴らす", fake.playWhenReady)
    }
}
