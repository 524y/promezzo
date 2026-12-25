package app.promezzo.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailedTrackSkipperTest {

    private val fake = FakePlayer((1..20).map { FakePlayer.item("$it") })
    private val reports = ArrayList<PlaybackFailure>()
    private val skipper = FailedTrackSkipper(fake.player) { reports += it }

    private fun fail(code: Int = PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) {
        fake.state = Player.STATE_IDLE
        skipper.onPlayerError(PlaybackException("test", null, code))
    }

    @Test
    fun missingFileWhilePlaying_movesToNextAndContinues() {
        fake.player.play()
        fail()
        assertEquals(1, fake.index)
        assertEquals(Player.STATE_BUFFERING, fake.state)
        assertTrue(fake.playWhenReady)
        assertEquals("1", reports.single().mediaId)
        assertEquals(FailureReason.FILE_NOT_FOUND, reports.single().reason)
        assertTrue(reports.single().skipped)
    }

    @Test
    fun whilePaused_staysOnTrack() {
        fail()
        assertEquals(0, fake.index)
        assertEquals(Player.STATE_IDLE, fake.state)
        assertFalse(reports.single().skipped)
    }

    @Test
    fun lastTrack_stops() {
        fake.items = listOf(FakePlayer.item("1"))
        fake.player.play()
        fail()
        assertEquals(Player.STATE_IDLE, fake.state)
        assertFalse(reports.single().skipped)
    }

    @Test
    fun problemNotSpecificToTrack_stops() {
        fake.player.play()
        fail(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED)
        assertEquals(0, fake.index)
        assertFalse(reports.single().skipped)
    }

    @Test
    fun stopsAfterConsecutiveFailures_andCanTryAgain() {
        fake.player.play()
        repeat(FailedTrackSkipper.LIMIT) { fail() }
        assertEquals(FailedTrackSkipper.LIMIT - 1, fake.index)
        assertFalse(reports.last().skipped)
        // ユーザーがもう一度再生を押したら、また先に進む
        fail()
        assertTrue(reports.last().skipped)
    }

    @Test
    fun playingTrackResetsConsecutiveFailures() {
        fake.player.play()
        repeat(FailedTrackSkipper.LIMIT * 2) {
            fail()
            skipper.onIsPlayingChanged(true)
        }
        assertTrue(reports.all { it.skipped })
    }

    @Test
    fun reasons() {
        assertEquals(FailureReason.UNSUPPORTED, FailureReason.of(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertEquals(FailureReason.UNSUPPORTED, FailureReason.of(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(FailureReason.UNREADABLE, FailureReason.of(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertEquals(FailureReason.NO_PERMISSION, FailureReason.of(PlaybackException.ERROR_CODE_IO_NO_PERMISSION))
        assertEquals(FailureReason.OTHER, FailureReason.of(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED))
        assertEquals(FailureReason.OTHER, FailureReason.of(PlaybackException.ERROR_CODE_TIMEOUT))
    }

    @Test
    fun failures_countTracksUntilDismissed() {
        fun failure(id: String) = PlaybackFailure(id, "曲$id", FailureReason.FILE_NOT_FOUND, skipped = true)
        PlaybackFailures.report(failure("1"))
        assertEquals(
            "「曲1」を再生できないため、次の曲に進みました（ファイルが見つかりません）",
            PlaybackFailures.latest.value!!.message,
        )
        PlaybackFailures.report(failure("2"))
        val shown = PlaybackFailures.latest.value!!
        PlaybackFailures.report(failure("2").copy(skipped = false))
        val latest = PlaybackFailures.latest.value!!
        assertEquals("「曲2」など 2 曲を再生できません（ファイルが見つかりません）", latest.message)
        PlaybackFailures.dismiss(shown)
        assertEquals("閉じる間に変わった知らせは残す", latest, PlaybackFailures.latest.value)
        PlaybackFailures.dismiss(latest)
        assertNull(PlaybackFailures.latest.value)
    }
}
