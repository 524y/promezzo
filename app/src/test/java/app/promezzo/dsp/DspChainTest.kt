package app.promezzo.dsp

import app.promezzo.dsp.TestSignals.processInChunks
import app.promezzo.dsp.TestSignals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class DspChainTest {

    private val rate = 48000
    private val latency = 240 // リミッターの遅延（48 kHz で 5 ms）

    private fun quiet(seconds: Double, startFrame: Long = 0) =
        sine(rate, 2, seconds, 10.0.pow(-40.0 / 20), startFrame = startFrame)

    @Test
    fun disabled_outputsOriginalDelayedByLatency() {
        val chain = DspChain(Preset.TRAIN, enabled = false).apply { configure(rate, 2) }
        // +18 dB まで上がるのに、測定の待ち 1 秒と 1 dB / 1 秒で 19 秒かかる
        val input = quiet(25.0)
        val output = input.copyOf()
        processInChunks(chain, output, 2)
        for (i in latency * 2 until output.size) assertEquals(input[i - latency * 2], output[i], 0f)
        // 処理なしでも AGC は測定を続けている
        assertEquals(18.0, chain.agcGainDb, 1e-9)
    }

    @Test
    fun presets_limitBoost() {
        for ((preset, expected) in listOf(Preset.HOME to 6.0, Preset.MID to 9.0, Preset.WALK to 12.0, Preset.TRAIN to 18.0)) {
            val chain = DspChain(preset).apply { configure(rate, 2) }
            processInChunks(chain, quiet(60.0), 2)
            assertEquals(preset.name, expected, chain.agcGainDb, 1e-9)
        }
    }

    @Test
    fun presetChange_isAppliedWithoutReconfigure() {
        val chain = DspChain(Preset.TRAIN).apply { configure(rate, 2) }
        processInChunks(chain, quiet(60.0), 2)
        assertEquals(18.0, chain.agcGainDb, 1e-9)
        chain.preset = Preset.HOME
        // 1 dB / 0.2 秒で下がるので、12 dB 下がるのに 2.4 秒
        processInChunks(chain, quiet(3.0), 2)
        assertEquals(6.0, chain.agcGainDb, 1e-9)
    }

    @Test
    fun requestGainReset_isAppliedBeforeNextBuffer() {
        val chain = DspChain(Preset.TRAIN).apply { configure(rate, 2) }
        processInChunks(chain, quiet(30.0), 2)
        assertEquals(18.0, chain.agcGainDb, 1e-9)
        chain.requestGainReset()
        assertEquals("要求しただけでは変わらない", 18.0, chain.agcGainDb, 1e-9)
        chain.process(FloatArray(2 * 480), 480)
        assertEquals(0.0, chain.agcGainDb, 0.0)
    }

    @Test
    fun toggling_crossfadesWithoutJumps() {
        val chain = DspChain(Preset.TRAIN).apply { configure(rate, 2) }
        processInChunks(chain, quiet(60.0), 2)

        // 切り替えの前後を含む 1 秒を、途中で処理なしにして出力の連続性を見る
        val frames = rate
        val input = quiet(1.0, startFrame = 60L * rate)
        val output = input.copyOf()
        val chunk = 480
        var pos = 0
        while (pos < frames) {
            if (pos == frames / 2) chain.enabled = false
            val buf = output.copyOfRange(pos * 2, (pos + chunk) * 2)
            chain.process(buf, chunk)
            System.arraycopy(buf, 0, output, pos * 2, chunk * 2)
            pos += chunk
        }
        // 1 kHz・-40 dBFS の正弦波を +18 dB した信号のサンプル間の差は最大でも約 0.08。
        // ゲインが段差で切り替わると、それより大きな差が出る
        val amplitude = 10.0.pow((-40.0 + 18.0) / 20)
        val maxNaturalStep = amplitude * 2 * Math.PI * 1000 / rate
        var maxStep = 0.0
        for (i in 2 until output.size step 2) maxStep = maxOf(maxStep, abs(output[i] - output[i - 2]).toDouble())
        assertTrue("最大の差 $maxStep", maxStep <= maxNaturalStep * 1.01)
        // 終わりは元の音（遅延あり）になっている
        val last = output.size - 2
        assertEquals(input[last - latency * 2], output[last], 1e-7f)
    }

    @Test
    fun curve_isUsedWhenAvailable_andAgcKeepsMeasuring() {
        val chain = DspChain(Preset.WALK).apply { configure(rate, 2) }
        // 曲 "1" には +3 dB の一定のゲイン曲線を用意する
        chain.curves = mapOf("1" to GainCurve(FloatArray(600) { 3f }, complete = true))
        chain.setPosition("1", 0)
        val input = quiet(30.0)
        val output = input.copyOf()
        processInChunks(chain, output, 2)
        assertTrue(chain.usingCurve)
        assertEquals(3.0, chain.appliedGainDb, 1e-3)
        // 出力は +3 dB（遅延あり）
        val i = output.size - 2
        assertEquals(input[i - latency * 2] * 10.0.pow(3.0 / 20).toFloat(), output[i], 1e-6f)
        // リアルタイム AGC は測定を続けていて、+12 dB まで上がっている
        assertEquals(12.0, chain.agcGainDb, 1e-9)
    }

    @Test
    fun switchingToTrackWithoutCurve_crossfadesToAgc() {
        val chain = DspChain(Preset.WALK).apply { configure(rate, 2) }
        chain.curves = mapOf("1" to GainCurve(FloatArray(600) { 3f }, complete = true))
        chain.setPosition("1", 0)
        processInChunks(chain, quiet(30.0), 2)
        // ギャップレスで曲線のない曲 "2" へ（flush なし）
        chain.setPosition("2", 0)
        processInChunks(chain, quiet(1.0), 2)
        assertTrue("切り替えの途中 ${chain.appliedGainDb}", chain.appliedGainDb > 3.5 && chain.appliedGainDb < 11.5)
        processInChunks(chain, quiet(1.5), 2)
        assertEquals(12.0, chain.appliedGainDb, 1e-3)
        assertTrue(!chain.usingCurve)
    }

    @Test
    fun seek_snapsToCurveImmediately() {
        val chain = DspChain(Preset.WALK).apply { configure(rate, 2) }
        processInChunks(chain, quiet(30.0), 2)
        chain.curves = mapOf("1" to GainCurve(FloatArray(600) { if (it < 300) 1f else 5f }, complete = true))
        chain.flush()
        chain.setPosition("1", 40_000_000) // 40 秒の位置（+5 dB の区間）
        chain.process(FloatArray(480 * 2), 480)
        assertEquals(5.0, chain.appliedGainDb, 1e-3)
    }

    @Test
    fun partialCurve_fallsBackToAgcBeyondAnalyzedPart() {
        val chain = DspChain(Preset.WALK).apply { configure(rate, 2) }
        processInChunks(chain, quiet(30.0), 2) // AGC は +12 dB
        chain.flush()
        // 解析が途中で、最初の 5 秒分だけ +3 dB の曲線がある
        chain.curves = mapOf("1" to GainCurve(FloatArray(50) { 3f }, complete = false))
        chain.setPosition("1", 0)
        processInChunks(chain, quiet(4.0), 2)
        assertEquals(3.0, chain.appliedGainDb, 1e-3)
        // 曲線の範囲を過ぎると、リアルタイム AGC へ 2 秒で移る
        processInChunks(chain, quiet(4.0), 2)
        assertEquals(12.0, chain.appliedGainDb, 1e-3)
    }
}
