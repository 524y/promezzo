package app.promezzo.dsp

import app.promezzo.dsp.TestSignals.processInChunks
import app.promezzo.dsp.TestSignals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class LoudnessCeilingTest {

    private val rate = 48000

    /** ステレオの 1 kHz 正弦波で、ラウドネスが [lufs] になる振幅 */
    private fun amplitudeFor(lufs: Double) = 10.0.pow(lufs / 20)

    private fun ceiling(lufs: Double?) = LoudnessCeiling().apply {
        configure(rate, 2)
        ceilingLufs = lufs
    }

    @Test
    fun belowCeiling_isUnchanged() {
        val c = ceiling(-10.0)
        val signal = sine(rate, 2, 2.0, amplitudeFor(-20.0))
        val original = signal.copyOf()
        processInChunks(c, signal, 2)
        assertEquals(0.0, c.gainDb, 0.0)
        for (i in signal.indices) assertEquals(original[i], signal[i], 0f)
    }

    @Test
    fun aboveCeiling_isLoweredByTheExcess() {
        val c = ceiling(-14.0)
        // -6 LUFS の強音は上限を 8 dB 超える。下げる速さ 30 dB/秒なので 1 秒以内に -8 dB になる
        val signal = sine(rate, 2, 2.0, amplitudeFor(-6.0))
        processInChunks(c, signal, 2)
        assertEquals(-8.0, c.gainDb, 0.3)
        // 出力の最後の 0.5 秒の振幅は上限（-14 dBFS）付近
        val tail = TestSignals.peak(signal, signal.size - rate, signal.size)
        assertEquals(amplitudeFor(-14.0), tail.toDouble(), amplitudeFor(-14.0) * 0.05)
    }

    @Test
    fun gainRecoversSlowly_afterLoudPassage() {
        val c = ceiling(-14.0)
        processInChunks(c, sine(rate, 2, 2.0, amplitudeFor(-6.0)), 2)
        // 弱音に戻ると 3 dB/秒で戻る：1 秒後は約 -5 dB、3 秒後には 0 dB
        processInChunks(c, sine(rate, 2, 1.0, amplitudeFor(-30.0)), 2)
        assertTrue("1 秒後 ${c.gainDb}", c.gainDb in -5.6..-4.4)
        processInChunks(c, sine(rate, 2, 2.0, amplitudeFor(-30.0)), 2)
        assertEquals(0.0, c.gainDb, 0.01)
    }

    @Test
    fun off_returnsToUnity() {
        val c = ceiling(-14.0)
        processInChunks(c, sine(rate, 2, 2.0, amplitudeFor(-6.0)), 2)
        c.ceilingLufs = null
        processInChunks(c, sine(rate, 2, 3.0, amplitudeFor(-6.0)), 2)
        assertEquals(0.0, c.gainDb, 0.01)
    }
}
