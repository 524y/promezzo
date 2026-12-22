package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class GainMethodTest {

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

    private fun plan(method: GainMethod) =
        GainPlanner.planContinuous(crescendo, params, AccentHandling.KEEP, method = method)

    @Test
    fun target_flattensDynamics() {
        val g = plan(GainMethod.TARGET)
        assertEquals("弱音は最大ブーストで止まる", 18.0, at(g, 60.0), 0.05)
        assertEquals("強音も目標まで上げる", 4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun static_keepsDynamics() {
        val g = plan(GainMethod.STATIC)
        assertEquals(4.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun ratio_halvesTheDistanceFromTheStrongPart() {
        val g = plan(GainMethod.RATIO)
        // 処理後：強音 -16、弱音 -16 − 20 / 2 = -26
        assertEquals(14.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun range_mapsWeakToStrongIntoTheWidth() {
        val g = plan(GainMethod.RANGE)
        // 処理後：強音 -16、弱音 -16 − 8 = -24
        assertEquals(16.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun range_keepsStrongPartsAboveTheTarget() {
        // 強い部分（-10）が目標（-16）より大きい作品：-10 は下げず、弱い部分を -10 − 8 = -18 まで上げる
        val loud = profile(120.0 to -30.0, 120.0 to -10.0)
        val g = GainPlanner.planContinuous(loud, params, AccentHandling.KEEP, method = GainMethod.RANGE)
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
                val weakGain = GainMethod.RANGE.gainDb(range.weakLufs, p, range)
                val strongGain = GainMethod.RANGE.gainDb(strong, p, range)
                assertTrue("$preset $strong", weakGain in 0.0..p.maxBoostDb && strongGain >= -1e-9)
                assertEquals("$preset $strong", p.rangeLu, strong + strongGain - range.weakLufs - weakGain, 1e-6)
            }
        }
    }

    @Test
    fun range_doesNotCompressNarrowWorks() {
        val narrow = profile(120.0 to -26.0, 120.0 to -20.0)
        val g = GainPlanner.planContinuous(narrow, params, AccentHandling.KEEP, method = GainMethod.RANGE)
        assertEquals(4.0, at(g, 60.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
    }

    @Test
    fun below_compressesOnlyBelowTheThreshold() {
        // しきい値は -30 LUFS。-25 LUFS の部分は強音と同じゲイン、-40 LUFS は -26 − 10 / 3 にする
        val e = profile(120.0 to -40.0, 120.0 to -25.0, 120.0 to -20.0)
        val g = GainPlanner.planContinuous(e, params, AccentHandling.KEEP, method = GainMethod.BELOW)
        assertEquals(4.0, at(g, 300.0), 0.05)
        assertEquals(4.0, at(g, 180.0), 0.05)
        assertEquals(-26.0 - 10.0 / 3 + 40.0, at(g, 60.0), 0.05)
    }

    @Test
    fun gainStaysWithinZeroAndMaxBoost() {
        // 目標より大きい作品は下げない。とても小さい作品は最大ブーストまで
        val loud = profile(120.0 to -30.0, 120.0 to -8.0)
        val quiet = profile(120.0 to -60.0, 120.0 to -50.0)
        for (method in GainMethod.entries) {
            for (e in listOf(loud, quiet, crescendo)) {
                val g = GainPlanner.planContinuous(e, params, AccentHandling.KEEP, method = method)
                assertTrue("$method", g.all { it >= -1e-4 && it <= 18.0001 })
            }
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
            listOf(quiet, second), params, AccentHandling.KEEP, listOf("w", "w"),
            method = GainMethod.RANGE, samples = listOf(null, sample),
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
            listOf(done, partial), params, AccentHandling.KEEP, listOf("a", "b"), method = GainMethod.STATIC,
        )
        assertEquals(RangeStage.FINAL, curves[0]!!.stage)
        assertEquals(RangeStage.INITIAL, curves[1]!!.stage)
    }

    @Test
    fun plan_targetHasNoStage() {
        val partial = LoudnessProfile(profile(60.0 to -20.0), false)
        assertNull(GainPlanner.plan(listOf(partial), params, AccentHandling.KEEP)[0]!!.stage)
    }

    @Test
    fun plan_ignoresTracksThatCannotBeAnalyzed() {
        // 解析できない曲があっても、残りの曲がすべて解析済みなら仮の曲線のままにしない
        val done = LoudnessProfile(crescendo, true)
        val failedPartial = LoudnessProfile(profile(60.0 to -20.0), false)
        for (failed in listOf(null, failedPartial)) {
            val curves = GainPlanner.plan(
                listOf(done, failed), params, AccentHandling.KEEP, listOf("w", "w"),
                method = GainMethod.RANGE, unavailable = setOf(1),
            )
            assertEquals(RangeStage.FINAL, curves[0]!!.stage)
            assertEquals(16.0, at(curves[0]!!.gainsDb, 60.0), 0.05)
        }
    }
}
