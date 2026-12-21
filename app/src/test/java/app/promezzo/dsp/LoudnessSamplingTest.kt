package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.pow

class LoudnessSamplingTest {

    private fun energy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10).toFloat()

    /** 通しの結果 [energies] から、間隔をあけて解析した結果を作る（TrackDecoder.sample と同じ区間）。 */
    private fun sample(energies: FloatArray, passes: Int): SampledLoudness {
        val windows = (0 until passes).flatMap { SampledLoudness.offsets(energies.size / 10.0, it) }.map {
            val from = (it * 10).toInt()
            energies.copyOfRange(from + SampledLoudness.SKIP_BLOCKS, from + SampledLoudness.READ_BLOCKS)
        }
        return SampledLoudness(windows, energies.size, passes)
    }

    @Test
    fun offsets_secondPassFillsTheMiddleOfTheFirst() {
        assertEquals(listOf(5.0, 25.0, 45.0), SampledLoudness.offsets(60.0, 0))
        assertEquals(listOf(15.0, 35.0, 55.0), SampledLoudness.offsets(60.0, 1))
    }

    @Test
    fun offsets_shortTrackHasOneWindow() {
        assertEquals(1.4, SampledLoudness.offsets(4.0, 0).single(), 1e-6)
        assertEquals(0.0, SampledLoudness.offsets(0.5, 0).single(), 1e-6)
        assertTrue(SampledLoudness.offsets(4.0, 1).isEmpty())
    }

    @Test
    fun estimate_isCloseToTheWholeTrack() {
        // 20〜60 秒ごとに音量が変わる 15 分の曲
        val errors = (0L until 20L).map { seed ->
            val random = Random(seed)
            val e = ArrayList<Float>()
            while (e.size < 9000) {
                val lufs = (-28 + 7 * random.nextGaussian()).coerceIn(-48.0, -14.0)
                repeat(200 + random.nextInt(400)) { e += energy(lufs + 2 * random.nextGaussian()) }
            }
            val energies = e.toFloatArray()
            val (weak, strong) = LoudnessStats.range(energies)!!
            val estimated = LoudnessStats.estimateRange(emptyList(), listOf(sample(energies, 2)))!!
            maxOf(abs(estimated.weakLufs - weak), abs(estimated.strongLufs - strong))
        }
        assertTrue("平均の誤差 ${errors.average()}", errors.average() < 1.5)
    }

    @Test
    fun estimate_weightsSampledTracksByDuration() {
        // 解析済みの 1 分の弱音と、間隔をあけて解析した 19 分の強音。長さどおりなら弱音は 5% なので、10% 点も強音になる
        val quiet = FloatArray(600) { energy(-40.0) }
        val loud = sample(FloatArray(11400) { energy(-20.0) }, 1)
        val range = LoudnessStats.estimateRange(listOf(quiet), listOf(loud))!!
        assertEquals(-20.0, range.weakLufs, 0.01)
        assertEquals(-20.0, range.strongLufs, 0.01)
    }

    @Test
    fun estimate_ignoresFailedTracks() {
        val failed = SampledLoudness(emptyList(), 0, SampledLoudness.PASSES)
        assertNull(LoudnessStats.estimateRange(emptyList(), listOf(failed)))
        val quiet = FloatArray(600) { energy(-40.0) }
        assertEquals(-40.0, LoudnessStats.estimateRange(listOf(quiet), listOf(failed))!!.weakLufs, 0.01)
    }
}
