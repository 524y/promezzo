package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class LoudnessRangeTest {

    /** 電車と同じ目標と最大ブースト、幅 8 LU */
    private val params = GainParams(targetLufs = -16.0, maxBoostDb = 18.0, rangeLu = 8.0)

    private fun energy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10).toFloat()

    private fun profile(vararg sections: Pair<Double, Double>): FloatArray {
        val out = ArrayList<Float>()
        for ((seconds, lufs) in sections) repeat((seconds * 10).toInt()) { out += energy(lufs) }
        return out.toFloatArray()
    }

    private fun at(curve: FloatArray, seconds: Double) = curve[(seconds * 10).toInt()].toDouble()

    /** 弱音 -40 LUFS（120 秒）→ 強音 -20 LUFS（120 秒）。弱い部分は -40、強い部分は -20 LUFS になる */
    private val crescendo = profile(120.0 to -40.0, 120.0 to -20.0)

    @Test
    fun range_mapsWeakToStrongIntoTheWidth() {
        val g = GainPlanner.planContinuous(crescendo, params)
        // 処理後：強音 -16、弱音 -16 − 8 = -24
        assertEquals(16.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun range_keepsStrongPartsAboveTheTarget() {
        // 強い部分（-10）が目標（-16）より大きい作品：-10 は下げず、弱い部分を -10 − 8 = -18 まで上げる
        val loud = profile(120.0 to -30.0, 120.0 to -10.0)
        val g = GainPlanner.planContinuous(loud, params)
        assertEquals(12.0, at(g, 60.0), 0.05)
        assertEquals(0.0, at(g, 180.0), 0.05)
    }

    @Test
    fun range_outputFitsTheWidthForEveryPreset() {
        for (preset in Preset.entries) {
            val p = preset.params
            // 強い部分が目標より小さい作品、同じ作品、大きい作品
            for (strong in listOf(p.targetLufs - 3, p.targetLufs, p.targetLufs + 6)) {
                val range = LoudnessRange(strong - p.rangeLu - 2, strong)
                val weakGain = range.gainDb(range.weakLufs, p)
                val strongGain = range.gainDb(strong, p)
                assertTrue("$preset $strong", weakGain in 0.0..p.maxBoostDb && strongGain >= -1e-9)
                assertEquals("$preset $strong", p.rangeLu, strong + strongGain - range.weakLufs - weakGain, 1e-6)
            }
        }
    }

    @Test
    fun range_doesNotCompressNarrowWorks() {
        val narrow = profile(120.0 to -26.0, 120.0 to -20.0)
        val g = GainPlanner.planContinuous(narrow, params)
        assertEquals(4.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun gainStaysWithinZeroAndMaxBoost() {
        // 目標より大きい作品は下げない。とても小さい作品は最大ブーストまで
        val loud = profile(120.0 to -30.0, 120.0 to -8.0)
        val quiet = profile(120.0 to -60.0, 120.0 to -50.0)
        for (e in listOf(loud, quiet, crescendo)) {
            val g = GainPlanner.planContinuous(e, params)
            assertTrue(g.all { it >= -1e-4 && it <= 18.0001 })
        }
    }

    /** 間隔をあけた解析の結果（[lufs] が一定の曲） */
    private fun sampled(seconds: Double, lufs: Double) = SampledLoudness(
        SampledLoudness.offsets(seconds, 0).map { FloatArray(10) { energy(lufs) } }, (seconds * 10).toInt(), 1,
    )

    @Test
    fun plan_movesFromInitialToEstimatedToFinal() {
        val quiet = LoudnessProfile(profile(120.0 to -40.0), true)
        val loudPartial = LoudnessProfile(profile(60.0 to -20.0), false)
        val loud = LoudnessProfile(profile(120.0 to -20.0), true)
        fun plan(second: LoudnessProfile?, sample: SampledLoudness?) = GainPlanner.plan(
            listOf(quiet, second), params, listOf("w", "w"),
            samples = listOf(null, sample),
        )

        // 静かな楽章だけがわかっているときは、その楽章だけの強弱で計算しない（-16 LUFS まで持ち上げない）
        val initial = plan(null, null)[0]!!
        assertEquals(RangeStage.INITIAL, initial.stage)
        assertEquals("初期値（弱 -40、強 -16）で計算する", 16.0, at(initial.gainsDb, 60.0), 0.05)

        val estimated = plan(loudPartial, sampled(120.0, -20.0))
        assertEquals(RangeStage.ESTIMATED, estimated[0]!!.stage)
        assertEquals(16.0, at(estimated[0]!!.gainsDb, 60.0), 0.05)
        assertEquals(RangeStage.ESTIMATED, estimated[1]!!.stage)
        assertEquals("推定した強い部分を目標に合わせる", 4.0, at(estimated[1]!!.gainsDb, 30.0), 0.05)

        val done = plan(loud, null)
        assertEquals(RangeStage.FINAL, done[0]!!.stage)
        assertEquals(16.0, at(done[0]!!.gainsDb, 60.0), 0.05)
        assertEquals(4.0, at(done[1]!!.gainsDb, 60.0), 0.05)
    }

    @Test
    fun plan_otherWorksDoNotAffectTheStage() {
        val done = LoudnessProfile(profile(120.0 to -40.0), true)
        val partial = LoudnessProfile(profile(60.0 to -20.0), false)
        val curves = GainPlanner.plan(
            listOf(done, partial), params, listOf("a", "b"),
        )
        assertEquals(RangeStage.FINAL, curves[0]!!.stage)
        assertEquals(RangeStage.INITIAL, curves[1]!!.stage)
    }

    @Test
    fun plan_ignoresTracksThatCannotBeAnalyzed() {
        // 解析できない曲があっても、残りの曲がすべて解析済みなら仮の曲線のままにしない
        val done = LoudnessProfile(crescendo, true)
        val failedPartial = LoudnessProfile(profile(60.0 to -20.0), false)
        for (failed in listOf(null, failedPartial)) {
            val curves = GainPlanner.plan(
                listOf(done, failed), params, listOf("w", "w"),
                unavailable = setOf(1),
            )
            assertEquals(RangeStage.FINAL, curves[0]!!.stage)
            assertEquals(16.0, at(curves[0]!!.gainsDb, 60.0), 0.05)
        }
    }

    @Test
    fun plan_usesTheWholeWork_whenOnlyOneMovementIsQueued() {
        val quiet = LoudnessProfile(profile(120.0 to -40.0), true)
        val loud = LoudnessProfile(profile(120.0 to -20.0), true)
        val whole = GainPlanner.plan(listOf(quiet, loud), params, listOf("w", "w"))
        val members = mapOf("w" to listOf(TrackLoudness(quiet), TrackLoudness(loud)))
        val single = GainPlanner.plan(listOf(quiet), params, listOf("w"), members = members)[0]!!
        assertEquals(RangeStage.FINAL, single.stage)
        assertEquals(at(whole[0]!!.gainsDb, 60.0), at(single.gainsDb, 60.0), 1e-6)

        // キューにない曲が未解析の間は、確定にしない
        val pending = mapOf("w" to listOf(TrackLoudness(quiet), TrackLoudness(null)))
        assertEquals(RangeStage.INITIAL, GainPlanner.plan(listOf(quiet), params, listOf("w"), members = pending)[0]!!.stage)
        val failed = mapOf("w" to listOf(TrackLoudness(quiet), TrackLoudness(null, unavailable = true)))
        assertEquals(RangeStage.FINAL, GainPlanner.plan(listOf(quiet), params, listOf("w"), members = failed)[0]!!.stage)
    }

    @Test
    fun plan_reusesUnchangedWorks() {
        val a = LoudnessProfile(crescendo, true)
        val works = listOf("a", "b")
        val cache = PlanCache()
        fun plan(second: LoudnessProfile?, p: GainParams = params) =
            GainPlanner.plan(listOf(LoudnessProfile(a.energies, true), second), p, works, cache = cache)

        val first = plan(LoudnessProfile(profile(60.0 to -20.0), false))
        val next = plan(LoudnessProfile(profile(90.0 to -20.0), false))
        assertSame("作品 a は変わっていない", first[0], next[0])
        assertEquals(900 - GainPlanner.PARTIAL_MARGIN_BLOCKS, next[1]!!.gainsDb.size)
        assertNotSame("処理の強さを変えたら計算し直す", next[0], plan(null, Preset.HOME.params)[0])
    }
}
