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
}
