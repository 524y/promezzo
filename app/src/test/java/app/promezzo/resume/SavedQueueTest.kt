package app.promezzo.resume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedQueueTest {

    private val queue = SavedQueue(
        listOf(SavedItem("1", "A#0"), SavedItem("2", "A#0"), SavedItem("3", null), SavedItem("4", "A#1")),
        index = 1,
        positionMs = 61_000,
    )

    @Test
    fun encode_decode_roundTrip() {
        assertEquals(queue, SavedQueue.decode(queue.encode()))
        assertNull(SavedQueue.decode(""))
        assertNull(SavedQueue.decode("1\t5\t0\n1\tA"))  // 位置がキューの外
        assertNull(SavedQueue.decode("9\t0\t0\n1\tA"))  // 形式のバージョンが違う
    }

    @Test
    fun restore_keepsPosition_whenCurrentTrackExists() {
        val restored = queue.restore(setOf("2", "3", "4"))!!
        assertEquals(listOf("2", "3", "4"), restored.items.map { it.mediaId })
        assertEquals(0, restored.index)
        assertEquals(61_000L, restored.positionMs)
    }

    @Test
    fun restore_movesToNextTrack_whenCurrentTrackIsGone() {
        val restored = queue.restore(setOf("1", "3"))!!
        assertEquals(listOf("1", "3"), restored.items.map { it.mediaId })
        assertEquals(1, restored.index)
        assertEquals(0L, restored.positionMs)
        // 後ろに曲がなければ、最後に残っている曲
        assertEquals(0, queue.restore(setOf("1"))!!.index)
        assertNull(queue.restore(emptySet()))
    }
}
