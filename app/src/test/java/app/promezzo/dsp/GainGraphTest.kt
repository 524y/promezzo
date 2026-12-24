package app.promezzo.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class GainGraphTest {

    private fun energy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10).toFloat()

    @Test
    fun inputAndOutput_followTheCurve() {
        // 10 秒の弱音（-36 LUFS）→ 10 秒の強音（-14 LUFS）。曲線は弱音で +12 dB、強音で 0 dB
        val energies = FloatArray(200) { if (it < 100) energy(-36.0) else energy(-14.0) }
        val gains = FloatArray(200) { if (it < 100) 12f else 0f }
        val g = GainGraph.build(energies, gains, durationSeconds = 20.0, points = 4)
        assertEquals(-36.0, g.inputLufs[0].toDouble(), 0.01)
        assertEquals(-24.0, g.outputLufs[0].toDouble(), 0.01)
        assertEquals(12.0, g.gainDb[0].toDouble(), 0.01)
        assertEquals(-14.0, g.outputLufs[3].toDouble(), 0.01)
        assertEquals(1f, g.analyzedFraction, 0f)
    }

    @Test
    fun partialAnalysis_leavesTheRestEmpty() {
        // 60 秒の曲の、最初の 15 秒だけ解析済み。曲線は最初の 10 秒だけ
        val energies = FloatArray(150) { energy(-30.0) }
        val gains = FloatArray(100) { 6f }
        val g = GainGraph.build(energies, gains, durationSeconds = 60.0, points = 6)
        assertEquals(-30.0, g.inputLufs[0].toDouble(), 0.01)
        assertEquals(-24.0, g.outputLufs[0].toDouble(), 0.01)
        // 10〜20 秒の区間：解析は 15 秒まで、曲線はない
        assertEquals(-30.0, g.inputLufs[1].toDouble(), 0.01)
        assertTrue(g.outputLufs[1].isNaN())
        assertTrue(g.inputLufs[2].isNaN())
        assertEquals(0.25f, g.analyzedFraction, 0.001f)
    }

    @Test
    fun overBoost_isPlacedOnTheWholeTrack() {
        // 40 秒の曲の、最初の 20 秒だけ解析済み。10 秒の位置にブースト過大がある
        val energies = FloatArray(200) { if (it < 100) energy(-36.0) else energy(-14.0) }
        val g = GainGraph.build(energies, null, durationSeconds = 40.0, points = 4, overBoost = listOf(100))
        assertEquals(1, g.overBoost.size)
        assertEquals(0.25f, g.overBoost[0], 0.001f)
    }

    @Test
    fun unprocessed_outputEqualsInput_withZeroGain() {
        // 20 秒の曲の、最初の 10 秒だけ解析済み
        val energies = FloatArray(100) { if (it < 50) energy(-36.0) else energy(-14.0) }
        val g = GainGraph.unprocessed(energies, durationSeconds = 20.0, points = 4)
        assertArrayEquals(g.inputLufs, g.outputLufs, 0.01f)
        assertEquals(-36.0, g.outputLufs[0].toDouble(), 0.01)
        assertEquals(0f, g.gainDb[0], 0f)
        assertEquals(0f, g.gainDb[1], 0f)
        assertTrue(g.gainDb[2].isNaN())
        assertEquals(0, g.overBoost.size)
    }

    @Test
    fun silence_isNotPlotted() {
        val energies = FloatArray(100) { 0f }
        val g = GainGraph.build(energies, FloatArray(100), durationSeconds = 10.0, points = 5)
        assertTrue(g.inputLufs.all { it.isNaN() })
        assertTrue(g.outputLufs.all { it.isNaN() })
    }

    @Test
    fun zoomPoints_coverTheWholeTrack() {
        assertEquals(150, GainGraph.zoomPoints(blocks = 100, durationSeconds = 60.0))
        // 解析した長さのほうが長ければ、そちらに合わせる
        assertEquals(200, GainGraph.zoomPoints(blocks = 800, durationSeconds = 60.0))
        assertEquals(1, GainGraph.zoomPoints(blocks = 0, durationSeconds = 0.0))
    }

    @Test
    fun history_fillsShortGaps_butNotSeeks() {
        val h = GainHistory()
        h.record("a", positionMs = 0, durationMs = 100_000, gainDb = 3.0)
        h.record("a", positionMs = 800, durationMs = 100_000, gainDb = 5.0)
        h.record("a", positionMs = 40_000, durationMs = 100_000, gainDb = 6.0)
        h.record("a", positionMs = 20_000, durationMs = 100_000, gainDb = 2.0)
        val a = h.snapshot()
        assertEquals(250, a.size)
        assertEquals(3f, a[0], 0f)
        assertEquals(4f, a[1], 0.001f)
        assertEquals(5f, a[2], 0f)
        assertTrue(a[3].isNaN())
        assertTrue(a[99].isNaN())
        assertEquals(6f, a[100], 0f)
        assertEquals(2f, a[50], 0f)
        assertTrue(a[51].isNaN())
    }

    @Test
    fun history_resetsOnTrackChange() {
        val h = GainHistory()
        h.record("a", positionMs = 0, durationMs = 100_000, gainDb = 3.0)
        h.record("b", positionMs = 400, durationMs = 100_000, gainDb = 1.0)
        val b = h.snapshot()
        assertTrue(b[0].isNaN())
        assertEquals(1f, b[1], 0f)
    }
}
