package app.promezzo.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.pow

class GainPlannerTest {

    /** 弱音（-36 LUFS）のゲインが最大ブーストに達するよう、幅を狭くする */
    private val params = GainParams(targetLufs = -18.0, maxBoostDb = 12.0, rangeLu = 4.0)

    /** ラウドネスが [lufs] のブロックのエネルギー */
    private fun energy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10).toFloat()

    /** (秒, LUFS) の区間の並びから、ブロックのエネルギーの列を作る */
    private fun profile(vararg sections: Pair<Double, Double>): FloatArray {
        val out = ArrayList<Float>()
        for ((seconds, lufs) in sections) repeat((seconds * 10).toInt()) { out += energy(lufs) }
        return out.toFloatArray()
    }

    private fun at(curve: FloatArray, seconds: Double) = curve[(seconds * 10).toInt()].toDouble()

    @Test
    fun analyzer_blocksAreIndependentOfSampleRate() {
        for (rate in listOf(44100, 96000)) {
            val analyzer = LoudnessAnalyzer(rate, 2)
            val signal = TestSignals.sine(rate, 2, 2.05, 10.0.pow(-20.0 / 20))
            analyzer.feed(signal, signal.size / 2)
            val blocks = analyzer.finish()
            assertEquals("端数のブロックも含める", 21, blocks.size)
            // 1 kHz のステレオ正弦波で振幅 -20 dBFS なら -20 LUFS 付近（最初のブロックはフィルターの立ち上がりを含む）
            assertEquals(-20.0, Loudness.energyToLufs(blocks[10].toDouble()), 0.1)
        }
    }

    @Test
    fun quietPassage_isRaisedWithoutLag() {
        // 強音 20 秒 → 弱音 40 秒
        val curve = GainPlanner.planContinuous(profile(20.0 to -14.0, 40.0 to -36.0), params, AccentHandling.BALANCED)
        assertEquals(0.0, at(curve, 5.0), 0.01)
        // 上げる速さ 2 dB/秒なので、弱音が始まって 10 秒後には上限の +12 dB
        assertEquals(12.0, at(curve, 32.0), 0.01)
    }

    @Test
    fun loudPassageAboveCeiling_keepsOriginalLevel() {
        // 弱音 40 秒 → 強音（-4 LUFS）20 秒。上限は -18 + 10 = -8 LUFS だが、元の音量より下げない
        val curve = GainPlanner.planContinuous(profile(40.0 to -36.0, 20.0 to -4.0), params, AccentHandling.KEEP)
        assertEquals(0.0, at(curve, 50.0), 0.0)
        assertEquals(12.0, at(curve, 20.0), 0.01)
        assertTrue(curve.all { it >= 0f })
    }

    @Test
    fun shortAccent_isNotRaisedAboveCeiling() {
        // 弱音の中の 2 秒の強音（-14 LUFS）。上限 -8 LUFS なので、持ち上げるのは 6 dB まで
        val p = profile(30.0 to -36.0, 2.0 to -14.0, 30.0 to -36.0)
        val keep = GainPlanner.planContinuous(p, params, AccentHandling.KEEP)
        assertEquals(6.0, at(keep, 31.0), 0.01)
        assertEquals(12.0, at(keep, 10.0), 0.01)
    }

    @Test
    fun sustainedLoudPassage_isPreLoweredBeforeOnset() {
        // 弱音 40 秒 → 強音 20 秒
        val curve = GainPlanner.planContinuous(profile(40.0 to -36.0, 20.0 to -14.0), params, AccentHandling.KEEP)
        assertEquals(12.0, at(curve, 20.0), 0.01)
        // 強音が始まる時点（40 秒）で、すでにほぼ 0 dB まで下がっている（測定窓に弱音が混ざるので、0 dB にはならない）
        assertTrue("強音の開始時 ${at(curve, 40.0)}", at(curve, 40.0) < 1.5)
        // 下げ始めるのは数秒前から（3 dB/秒で 12 dB → 約 4 秒前 + 測定窓の半分）
        assertTrue("7 秒前 ${at(curve, 33.0)}", at(curve, 33.0) > 11.0)
        assertTrue("2 秒前 ${at(curve, 38.0)}", at(curve, 38.0) < 9.0)
    }

    @Test
    fun shortAccent_handlingDependsOnSetting() {
        // 弱音の中に 0.5 秒の強音（単発の和音）
        val p = profile(30.0 to -36.0, 0.5 to -20.0, 30.0 to -36.0)
        // 作品のほかの部分に、長く続く強音（-20 LUFS）がある場合
        val range = LoudnessRange(weakLufs = -36.0, strongLufs = -20.0)
        val keep = GainPlanner.planContinuous(p, params, AccentHandling.KEEP, range)
        val balanced = GainPlanner.planContinuous(p, params, AccentHandling.BALANCED, range)
        val preLower = GainPlanner.planContinuous(p, params, AccentHandling.PRE_LOWER, range)
        val accent = 30.2
        // 弱音のゲインは +12 dB、強音を目標に合わせるゲインは +2 dB。「残す」はその中間（既定の割合 0.5）のまま
        assertEquals("残す", 7.0, at(keep, accent), 0.7)
        // 「前もって下げる」は、作品の強い部分の処理後の音量（-18 LUFS）まで下げる
        assertEquals("前もって下げる", 2.0, at(preLower, accent), 0.8)
        assertEquals("折衷", 4.5, at(balanced, accent), 0.8)
        // 強音から十分離れた弱音は、どの設定でも上限まで持ち上げる
        for (c in listOf(keep, balanced, preLower)) assertEquals(12.0, at(c, 10.0), 0.01)
    }

    private fun planOne(p: FloatArray, accent: AccentHandling, params: GainParams) =
        GainPlanner.plan(listOf(LoudnessProfile(p, true)), params, accent)[0]!!

    @Test
    fun overBoost_isMarkedAtTheAccent_regardlessOfSetting() {
        // 長く続く強音（-16）と、弱音の中の短い強音（-18）
        val p = profile(30.0 to -40.0, 20.0 to -16.0, 30.0 to -40.0, 0.5 to -18.0, 30.0 to -40.0)
        for (accent in AccentHandling.entries) {
            val marks = planOne(p, accent, Preset.TRAIN.params).overBoost
            assertEquals("$accent $marks", 1, marks.size)
            assertEquals(80.0, marks[0] / 10.0, 0.4)
        }
    }

    @Test
    fun smallRiseInQuietPassage_isNotMarked_andSettingChangesNothing() {
        // 弱音の中の -42 → -30 LUFS は、ブーストしても作品の強い部分（-16）より小さい
        val p = profile(30.0 to -42.0, 1.0 to -30.0, 30.0 to -42.0, 30.0 to -16.0, 30.0 to -28.0, 1.0 to -22.0, 20.0 to -28.0)
        val curves = AccentHandling.entries.map { planOne(p, it, Preset.TRAIN.params) }
        for (c in curves) {
            assertEquals(emptyList<Int>(), c.overBoost)
            assertArrayEquals(curves[0].gainsDb, c.gainsDb, 0f)
        }
    }

    @Test
    fun setting_changesOnlyAroundTheOverBoost() {
        val p = profile(30.0 to -40.0, 20.0 to -16.0, 30.0 to -40.0, 0.5 to -18.0, 30.0 to -40.0)
        val keep = planOne(p, AccentHandling.KEEP, Preset.TRAIN.params).gainsDb
        val lower = planOne(p, AccentHandling.PRE_LOWER, Preset.TRAIN.params).gainsDb
        assertTrue(at(lower, 80.2) < at(keep, 80.2) - 3)
        for (i in keep.indices) if (i !in 700..920) assertEquals("$i", keep[i], lower[i], 0f)
    }

    @Test
    fun sustainedLoudPassages_areNotMarked() {
        // 強い部分の中の、95% 点より大きい山
        val p = profile(60.0 to -36.0, 40.0 to -20.0, 1.0 to -15.0, 20.0 to -20.0)
        for (preset in Preset.entries) {
            assertEquals("$preset", emptyList<Int>(), planOne(p, AccentHandling.BALANCED, preset.params).overBoost)
        }
    }

    @Test
    fun overBoost_positionIsWithinItsOwnTrack() {
        val first = LoudnessProfile(profile(30.0 to -40.0, 20.0 to -16.0), true)
        val second = LoudnessProfile(profile(30.0 to -40.0, 0.5 to -18.0, 30.0 to -40.0), true)
        val curves = GainPlanner.plan(listOf(first, second), Preset.TRAIN.params, AccentHandling.BALANCED)
        assertEquals(emptyList<Int>(), curves[0]!!.overBoost)
        assertEquals(30.0, curves[1]!!.overBoost.single() / 10.0, 0.4)
    }

    @Test
    fun silenceBetweenMovements_holdsGain() {
        // 弱音で終わる楽章 → 無音 3 秒 → 弱音で始まる楽章
        val tracks = listOf(profile(30.0 to -36.0, 3.0 to -90.0), profile(30.0 to -36.0)).map { LoudnessProfile(it, true) }
        val curves = GainPlanner.plan(tracks, params, AccentHandling.BALANCED)
        assertEquals(12.0, at(curves[0]!!.gainsDb, 31.0), 0.01)
        assertEquals("次の楽章の先頭も同じゲイン", 12.0, at(curves[1]!!.gainsDb, 0.0), 0.01)
    }

    @Test
    fun plan_splitsAtWorkBoundaries() {
        // 強音で終わる作品の後に、弱音で始まる作品が続く
        val loudEnd = LoudnessProfile(profile(30.0 to -36.0, 20.0 to -14.0), true)
        val quietStart = LoudnessProfile(profile(30.0 to -36.0), true)
        val joined = GainPlanner.plan(listOf(loudEnd, quietStart), params, AccentHandling.BALANCED)
        val split = GainPlanner.plan(listOf(loudEnd, quietStart), params, AccentHandling.BALANCED, works = listOf("a", "b"))
        // つなげると次の作品の先頭は前の強音から上げる途中になるが、区切れば先頭から目標のゲインになる
        assertTrue(at(joined[1]!!.gainsDb, 0.0) < 11.0)
        assertEquals(12.0, at(split[1]!!.gainsDb, 0.0), 0.01)
        // 同じ作品ならつなげる
        val same = GainPlanner.plan(listOf(loudEnd, quietStart), params, AccentHandling.BALANCED, works = listOf("a", "a"))
        assertEquals(at(joined[1]!!.gainsDb, 0.0), at(same[1]!!.gainsDb, 0.0), 1e-6)
    }

    @Test
    fun plan_splitsAtUnanalyzedTracks() {
        val a = LoudnessProfile(profile(10.0 to -30.0), true)
        val curves = GainPlanner.plan(listOf(a, null, a), params, AccentHandling.BALANCED)
        assertEquals(a.energies.size, curves[0]!!.gainsDb.size)
        assertNull(curves[1])
        assertEquals(a.energies.size, curves[2]!!.gainsDb.size)
    }

    @Test
    fun partialProfile_isTruncatedAndEndsTheRun() {
        val partial = LoudnessProfile(profile(60.0 to -30.0), complete = false)
        val next = LoudnessProfile(profile(10.0 to -30.0), complete = true)
        val curves = GainPlanner.plan(listOf(partial, next), params, AccentHandling.BALANCED)
        val c = curves[0]!!
        assertTrue(!c.complete)
        // 先の音がわからない最後の 15 秒は使わない
        assertEquals(600 - GainPlanner.PARTIAL_MARGIN_BLOCKS, c.gainsDb.size)
        // 次の曲は別に計算される（途中の曲の後ろとはつながない）
        assertEquals(100, curves[1]!!.gainsDb.size)
        // 15 秒より短い途中の結果からは曲線を作らない
        assertNull(GainPlanner.plan(listOf(LoudnessProfile(profile(10.0 to -30.0), false)), params, AccentHandling.BALANCED)[0])
    }

    @Test
    fun gain_staysWithinRange() {
        val curve = GainPlanner.planContinuous(
            profile(10.0 to -60.0, 10.0 to -5.0, 10.0 to -45.0, 10.0 to -90.0),
            params,
            AccentHandling.KEEP,
        )
        for (g in curve) assertTrue("$g", g in 0f..12f)
    }

    @Test
    fun codec_roundTrip_andKeyCheck() {
        val data = profile(1.0 to -20.0, 0.3 to -30.0)
        val out = ByteArrayOutputStream()
        LoudnessProfileCodec.write(out, "123_456", data)
        assertArrayEquals(data, LoudnessProfileCodec.read(ByteArrayInputStream(out.toByteArray()), "123_456"), 0f)
        assertNull("ファイルが変わったら読まない", LoudnessProfileCodec.read(ByteArrayInputStream(out.toByteArray()), "999_456"))
        assertNull(LoudnessProfileCodec.read(ByteArrayInputStream(byteArrayOf(1, 2, 3)), "123_456"))
    }

    @Test
    fun stats_range() {
        val r = LoudnessStats.range(profile(80.0 to -36.0, 20.0 to -14.0, 10.0 to -90.0))!!
        assertEquals(-36.0, r.first, 0.01)
        assertEquals(-14.0, r.second, 0.01)
        assertNull(LoudnessStats.range(profile(10.0 to -90.0)))
        // 弱い部分は 5% 点、強い部分は 95% 点（どちらも、曲の 5% より短い部分には影響されない）
        val (weak, strong) = LoudnessStats.range(profile(7.0 to -40.0, 86.0 to -30.0, 7.0 to -20.0))!!
        assertEquals(-40.0, weak, 0.01)
        assertEquals(-20.0, strong, 0.01)
        val (weak2, strong2) = LoudnessStats.range(profile(3.0 to -40.0, 94.0 to -30.0, 3.0 to -20.0))!!
        assertEquals(-30.0, weak2, 0.01)
        assertEquals(-30.0, strong2, 0.01)
    }
}
