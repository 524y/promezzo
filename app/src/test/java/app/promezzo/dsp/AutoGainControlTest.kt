package app.promezzo.dsp

import app.promezzo.dsp.TestSignals.processInChunks
import app.promezzo.dsp.TestSignals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

class AutoGainControlTest {

    private val rate = 48000
    private val params = AgcParams(targetLufs = -18.0, maxBoostDb = 12.0)

    /** ステレオの 1 kHz 正弦波で、ラウドネスが [lufs] になる振幅（K 特性の 1 kHz での利得は約 +0.69 dB）。 */
    private fun amplitudeFor(lufs: Double) = 10.0.pow(lufs / 20)

    private fun agc(sampleRate: Int = rate, p: AgcParams = params) =
        AutoGainControl(p).apply { configure(sampleRate, 2) }

    @Test
    fun kWeighting_matchesBs1770ReferenceLevel() {
        // BS.1770 の確認用信号：ステレオの 1 kHz 正弦波で、振幅 -18 dBFS のとき -18 LUFS 付近になる
        for (sampleRate in listOf(44100, 48000, 96000, 192000)) {
            val filters = Array(2) { KWeightingFilter(sampleRate) }
            val signal = sine(sampleRate, 2, 2.0, amplitudeFor(-18.0))
            var energy = 0.0
            val skip = sampleRate / 2 // フィルターが落ち着くまでの部分は除く
            val frames = signal.size / 2
            for (f in 0 until frames) {
                for (c in 0..1) {
                    val y = filters[c].process(signal[f * 2 + c].toDouble())
                    if (f >= skip) energy += y * y
                }
            }
            val lufs = AutoGainControl.energyToLufs(energy / (frames - skip))
            assertEquals("fs=$sampleRate", -18.0, lufs, 0.1)
        }
    }

    @Test
    fun quietPassage_isRaisedSlowlyUpToMaxBoost() {
        val a = agc()
        // -40 LUFS の弱音。目標 -18 との差は 22 dB だが、上限の +12 dB で止まる
        val signal = sine(rate, 2, 5.0, amplitudeFor(-40.0))
        processInChunks(a, signal, 2)
        // 1 秒の待ち（測定がたまるまで）の後、1 dB / 1 秒で上がるので、5 秒後は 4 dB 程度
        assertTrue("5 秒後のゲイン ${a.gainDb}", a.gainDb in 3.5..4.2)

        processInChunks(a, sine(rate, 2, 30.0, amplitudeFor(-40.0)), 2)
        assertEquals(12.0, a.gainDb, 1e-9)
    }

    @Test
    fun gain_convergesToTargetMinusLoudness() {
        val a = agc()
        processInChunks(a, sine(rate, 2, 30.0, amplitudeFor(-24.0)), 2)
        // 目標 -18 − ラウドネス -24 = +6 dB
        assertEquals(6.0, a.gainDb, 0.15)
        // 出力のレベルも約 6 dB 上がっている
        val out = sine(rate, 2, 1.0, amplitudeFor(-24.0))
        processInChunks(a, out, 2)
        val gainMeasured = 20 * log10(TestSignals.peak(out) / amplitudeFor(-24.0))
        assertEquals(6.0, gainMeasured, 0.2)
    }

    @Test
    fun loudPassage_isNotAttenuated() {
        val a = agc()
        val signal = sine(rate, 2, 5.0, amplitudeFor(-10.0))
        val original = signal.copyOf()
        processInChunks(a, signal, 2)
        assertEquals(0.0, a.gainDb, 0.0)
        for (i in signal.indices) assertEquals(original[i], signal[i], 1e-6f)
    }

    @Test
    fun gainFalls_quicklyWhenLoudPassageArrives() {
        val a = agc()
        processInChunks(a, sine(rate, 2, 40.0, amplitudeFor(-40.0)), 2)
        assertEquals(12.0, a.gainDb, 1e-9)
        // 強音が来ると 1 dB / 0.2 秒で下がる。12 dB 下がるのに約 2.4 秒（測定窓 3 秒の遅れを含めて 6 秒以内）
        processInChunks(a, sine(rate, 2, 6.0, amplitudeFor(-12.0)), 2)
        assertEquals(0.0, a.gainDb, 1e-9)
    }

    @Test
    fun silence_doesNotRaiseGain() {
        val a = agc()
        processInChunks(a, FloatArray(rate * 2 * 20), 2)
        assertEquals(0.0, a.gainDb, 0.0)
        // ゲートより小さい音（-60 LUFS の暗騒音）でも上げない
        processInChunks(a, sine(rate, 2, 20.0, amplitudeFor(-60.0)), 2)
        assertEquals(0.0, a.gainDb, 0.0)
    }

    @Test
    fun gain_isKeptAcrossFlushAndSameFormatConfigure() {
        val a = agc()
        processInChunks(a, sine(rate, 2, 30.0, amplitudeFor(-40.0)), 2)
        val before = a.gainDb
        a.configure(rate, 2) // ギャップレス再生で同じ形式の次の曲
        assertEquals(before, a.gainDb, 0.0)
        a.flush() // シーク
        assertEquals(before, a.gainDb, 0.0)
        // シーク直後の数ブロックは測定がたまっていないので、ゲインを上げも下げもしない（同じ音量が続く場合）
        processInChunks(a, sine(rate, 2, 0.5, amplitudeFor(-40.0)), 2)
        assertEquals(before, a.gainDb, 0.0)
        // 別の形式に変わってもゲインは保つ
        a.configure(44100, 2)
        assertEquals(before, a.gainDb, 0.0)
    }

    @Test
    fun resetGain_returnsToZeroAndRisesAgain() {
        val a = agc()
        processInChunks(a, sine(rate, 2, 30.0, amplitudeFor(-40.0)), 2)
        assertEquals(12.0, a.gainDb, 1e-9)
        a.resetGain()
        assertEquals(0.0, a.gainDb, 0.0)
        // リセット直後の出力は元の音量（ゲインが急に戻らない）
        val out = sine(rate, 2, 0.5, amplitudeFor(-40.0))
        processInChunks(a, out, 2)
        assertEquals(amplitudeFor(-40.0), TestSignals.peak(out).toDouble(), 1e-4)
        processInChunks(a, sine(rate, 2, 15.0, amplitudeFor(-40.0)), 2)
        assertEquals(12.0, a.gainDb, 1e-9)
    }

    @Test
    fun gainChange_hasNoSteps() {
        val a = agc()
        // 弱音で持ち上げている途中の出力を見て、サンプル間のゲインの変化が小さいことを確認する
        val tone = sine(rate, 2, 10.0, amplitudeFor(-40.0))
        processInChunks(a, tone, 2)
        val original = sine(rate, 2, 10.0, amplitudeFor(-40.0))
        var maxStep = 0.0
        var prevGain = Double.NaN
        for (i in 0 until tone.size step 2) {
            if (abs(original[i]) < 1e-3f) continue
            val g = tone[i].toDouble() / original[i]
            if (!prevGain.isNaN()) maxStep = maxOf(maxStep, abs(g - prevGain))
            prevGain = g
        }
        assertTrue("サンプル間のゲイン変化 $maxStep", maxStep < 1e-4)
        assertTrue("持ち上げの途中であること", a.gainDb > 1.0)
    }
}
