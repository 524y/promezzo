package app.promezzo.dsp

import app.promezzo.dsp.TestSignals.processInChunks
import app.promezzo.dsp.TestSignals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.random.Random

class LookaheadLimiterTest {

    private val ceiling = 10.0.pow(-1.0 / 20).toFloat()

    private fun limiter(rate: Int = 48000, channels: Int = 2) =
        LookaheadLimiter(-1.0).apply { configure(rate, channels) }

    @Test
    fun quietSignal_isOnlyDelayed() {
        val lim = limiter()
        val input = sine(48000, 2, 1.0, 0.5)
        val output = input.copyOf()
        processInChunks(lim, output, 2, chunkFrames = 333)
        val lat = lim.latencyFrames
        assertEquals(240, lat) // 48 kHz で 5 ms
        for (f in 0 until lat * 2) assertEquals(0f, output[f], 0f)
        for (i in lat * 2 until output.size) assertEquals(input[i - lat * 2], output[i], 0f)
    }

    @Test
    fun peaks_neverExceedCeiling() {
        for (rate in listOf(44100, 48000, 96000, 192000)) {
            val lim = limiter(rate)
            val random = Random(rate)
            // 振幅が急に変わる雑音と、単発のパルス（最大 +12 dBFS）
            val frames = rate * 3
            val signal = FloatArray(frames * 2) { i ->
                val f = i / 2
                val level = if ((f / (rate / 7)) % 2 == 0) 0.2f else 4f
                (random.nextFloat() * 2 - 1) * level
            }
            for (k in 0 until 20) signal[random.nextInt(signal.size)] = 4f
            processInChunks(lim, signal, 2, chunkFrames = 512)
            val peak = TestSignals.peak(signal)
            assertTrue("fs=$rate peak=$peak", peak <= ceiling * (1 + 1e-6f))
        }
    }

    @Test
    fun gainRecovers_afterTransient() {
        val lim = limiter()
        val signal = sine(48000, 2, 1.0, 0.5)
        signal[48000] = 3f // 0.5 秒の位置に単発のピーク
        processInChunks(lim, signal, 2)
        // ピークの後、時定数 100 ms で戻るので、0.5 秒後（終端）にはほぼ元の音量
        assertTrue("終端のゲイン ${lim.gainDb} dB", lim.gainDb > -0.05)
        val lat = lim.latencyFrames
        // ピーク直前の音は先読みで下がり始めているが、上限は超えない
        assertTrue(TestSignals.peak(signal) <= ceiling * (1 + 1e-6f))
        // ピークより十分前（先読みの範囲外）は変化しない
        val before = sine(48000, 2, 1.0, 0.5)
        for (i in (lat * 2) until (48000 - lat * 4)) {
            assertEquals(before[i - lat * 2], signal[i], 1e-7f)
        }
    }

    @Test
    fun flush_clearsDelayedAudio() {
        val lim = limiter()
        processInChunks(lim, sine(48000, 2, 0.1, 0.5), 2)
        lim.flush()
        val out = FloatArray(lim.latencyFrames * 2)
        lim.process(out, lim.latencyFrames)
        assertEquals(0f, TestSignals.peak(out), 0f)
    }
}
