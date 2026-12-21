package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

class CurveGainTest {

    private val rate = 1000

    private fun curve(db: Float) = GainCurve(FloatArray(600) { db }, complete = true)

    private fun db(linear: Float) = 20 * log10(linear.toDouble())

    private fun CurveGain.next(frames: Int): FloatArray {
        val g = FloatArray(frames)
        assertTrue(fill(g, frames))
        return g
    }

    @Test
    fun replacedCurveOfTheSameTrack_fadesOverTwoSeconds() {
        val c = CurveGain()
        c.configure(rate)
        c.set("1", curve(0f), 0)
        c.next(100)
        c.set("1", curve(12f), 100_000)
        val first = c.next(1000)
        assertTrue("すぐには変わらない ${db(first[0])}", db(first[0]) < 0.1)
        assertTrue("1 秒後は途中 ${db(first[999])}", db(first[999]) in 3.0..9.0)
        val second = c.next(1000)
        assertEquals("2 秒で移り終わる", 12.0, db(second[999]), 0.05)
    }

    @Test
    fun anotherTrack_usesTheNewCurveAtOnce() {
        val c = CurveGain()
        c.configure(rate)
        c.set("1", curve(0f), 0)
        c.next(100)
        c.set("2", curve(12f), 0)
        assertEquals(12.0, db(c.next(10)[0]), 0.05)
    }

    @Test
    fun flush_endsTheFade() {
        val c = CurveGain()
        c.configure(rate)
        c.set("1", curve(0f), 0)
        c.next(100)
        c.set("1", curve(12f), 100_000)
        c.flush()
        assertEquals(12.0, db(c.next(10)[0]), 0.05)
    }

    @Test
    fun replacedDuringTheFade_continuesWithoutAJump() {
        // 曲の解析が終わって新しい曲線に移る途中で、次の曲の途中結果が届き、同じ内容の曲線がもう一度届く
        val c = CurveGain()
        c.configure(rate)
        c.set("1", curve(0f), 0)
        c.next(100)
        c.set("1", curve(12f), 100_000)
        val before = c.next(1000)
        c.set("1", curve(12f), 1_100_000)
        val after = c.next(1000)
        assertEquals("ゲインが飛ばない", db(before[999]), db(after[0]), 0.1)
        assertEquals("移る時間は延びない", 12.0, db(after[999]), 0.05)
    }

    @Test
    fun replacedByADifferentCurveDuringTheFade_startsFromTheCurrentGain() {
        val c = CurveGain()
        c.configure(rate)
        c.set("1", curve(0f), 0)
        c.next(100)
        c.set("1", curve(12f), 100_000)
        val before = c.next(1000)
        c.set("1", curve(3f), 1_100_000)
        val after = c.next(2000)
        assertEquals("ゲインが飛ばない", db(before[999]), db(after[0]), 0.1)
        assertEquals("最後の曲線に移り終わる", 3.0, db(after[1999]), 0.05)
    }
}
