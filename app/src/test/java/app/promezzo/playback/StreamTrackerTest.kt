package app.promezzo.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamTrackerTest {

    private val base = 1_000_000_000_000L

    @Test
    fun resolvesPositionWithinStream() {
        val t = StreamTracker()
        assertNull(t.resolve(0))
        t.onStreamChanged(startPositionUs = base, offsetUs = base, mediaId = "a")
        assertEquals(StreamTracker.Position("a", 5_000_000), t.resolve(base + 5_000_000))
    }

    @Test
    fun gapless_keepsPreviousTrackUntilNextStarts() {
        val t = StreamTracker()
        t.onStreamChanged(base, base, "a")
        // 曲 a（長さ 300 秒）の終わりの前に、次の曲 b の情報が届く
        val bStart = base + 300_000_000
        t.onStreamChanged(bStart, bStart, "b")
        assertEquals(StreamTracker.Position("a", 299_900_000), t.resolve(base + 299_900_000))
        assertEquals(StreamTracker.Position("b", 100_000), t.resolve(bStart + 100_000))
    }

    @Test
    fun rendererTimeGoingBack_clearsOldStreams() {
        val t = StreamTracker()
        t.onStreamChanged(base + 300_000_000, base + 300_000_000, "b")
        // シークで作り直され、レンダラー時刻が戻る
        t.onStreamChanged(base, base - 60_000_000, "c")
        assertEquals(StreamTracker.Position("c", 70_000_000), t.resolve(base + 10_000_000))
        assertEquals("c", t.resolve(base + 400_000_000)!!.mediaId)
    }
}
