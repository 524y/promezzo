package app.promezzo.dsp

import app.promezzo.dsp.TestSignals.processInChunks
import app.promezzo.dsp.TestSignals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

class DspChainTest {

    private val rate = 48000
    private val latency = 240 // リミッターの遅延（48 kHz で 5 ms）

    private fun quiet(seconds: Double, startFrame: Long = 0) =
        sine(rate, 2, seconds, 10.0.pow(-40.0 / 20), startFrame = startFrame)

    private fun flat(db: Float, blocks: Int = 1000, complete: Boolean = true) =
        GainCurve(FloatArray(blocks) { db }, complete)

    private fun chain(enabled: Boolean = true, vararg curves: Pair<String, GainCurve>) =
        DspChain(enabled).apply {
            configure(rate, 2)
            this.curves = mapOf(*curves)
            setPosition("1", 0)
        }

    @Test
    fun disabled_outputsOriginalDelayedByLatency() {
        val chain = chain(enabled = false, "1" to flat(18f))
        val input = quiet(3.0)
        val output = input.copyOf()
        processInChunks(chain, output, 2)
        for (i in latency * 2 until output.size) assertEquals(input[i - latency * 2], output[i], 0f)
        // 処理なしでも、処理ありに戻すときのためにゲインは求めている
        assertEquals(18.0, chain.appliedGainDb, 1e-3)
    }

    @Test
    fun toggling_crossfadesWithoutJumps() {
        val chain = chain(enabled = true, "1" to flat(18f))
        processInChunks(chain, quiet(60.0), 2)

        // 切り替えの前後を含む 4 秒を、途中で処理なしにして出力の連続性を見る
        val frames = 4 * rate
        val input = quiet(4.0, startFrame = 60L * rate)
        val output = input.copyOf()
        val chunk = 480
        var pos = 0
        while (pos < frames) {
            if (pos == rate) chain.enabled = false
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
    fun enabling_raisesTheLevelEvenlyInDecibels() {
        val chain = chain(enabled = false, "1" to flat(18f))
        processInChunks(chain, quiet(1.0), 2)
        chain.enabled = true
        // 2 秒かけて +18 dB まで上がる。0.5 秒ごとの終わりのゲインは、4.5 dB ずつ増える
        for (step in 1..4) {
            val input = quiet(0.5, startFrame = rate + (step - 1) * rate / 2L)
            val output = input.copyOf()
            processInChunks(chain, output, 2)
            // 終わりの 10 ms（1 kHz の 10 周期）のピークで比べる
            val peak = (output.size - 960 until output.size).maxOf { abs(output[it]) }
            assertEquals("${step * 0.5} 秒後", -40.0 + 4.5 * step, 20 * log10(peak.toDouble()), 0.2)
        }
    }

    @Test
    fun applied_reportsPositionAndGainIncludingTheFade() {
        val chain = chain(enabled = false, "1" to flat(18f))
        chain.setPosition("1", 10_000_000)
        processInChunks(chain, quiet(1.0), 2)
        assertEquals("1", chain.applied!!.mediaId)
        assertEquals(11_000.0, chain.applied!!.positionMs.toDouble(), 2.0)
        assertEquals("処理なしでは 0 dB", 0.0, chain.applied!!.gainDb, 1e-6)
        chain.enabled = true
        processInChunks(chain, quiet(1.0), 2)
        assertEquals("切り替えの途中", 9.0, chain.applied!!.gainDb, 0.1)
        processInChunks(chain, quiet(1.5), 2)
        assertEquals(18.0, chain.applied!!.gainDb, 1e-3)
        // シークの後は、次のバッファを処理するまで前の位置の値を出さない
        chain.flush()
        assertNull(chain.applied)
    }

    @Test
    fun curve_isApplied() {
        val chain = chain(enabled = true, "1" to flat(3f))
        val input = quiet(3.0)
        val output = input.copyOf()
        processInChunks(chain, output, 2)
        assertTrue(chain.usingCurve)
        assertEquals(3.0, chain.appliedGainDb, 1e-3)
        val i = output.size - 2
        assertEquals(input[i - latency * 2] * 10.0.pow(3.0 / 20).toFloat(), output[i], 1e-6f)
    }

    @Test
    fun switchingToTrackWithoutCurve_fadesToOriginalLevel() {
        val chain = chain(enabled = true, "1" to flat(12f))
        processInChunks(chain, quiet(3.0), 2)
        // ギャップレスで、解析できない曲 "2" へ（flush なし）
        chain.setPosition("2", 0)
        processInChunks(chain, quiet(1.0), 2)
        assertTrue("切り替えの途中 ${chain.appliedGainDb}", chain.appliedGainDb > 1.0 && chain.appliedGainDb < 11.0)
        processInChunks(chain, quiet(1.5), 2)
        assertEquals(0.0, chain.appliedGainDb, 1e-3)
        assertTrue(!chain.usingCurve)
    }

    @Test
    fun seek_snapsToCurveImmediately() {
        val chain = chain()
        processInChunks(chain, quiet(3.0), 2)
        assertEquals(0.0, chain.appliedGainDb, 1e-9)
        chain.curves = mapOf("1" to GainCurve(FloatArray(600) { if (it < 300) 1f else 5f }, complete = true))
        chain.flush()
        chain.setPosition("1", 40_000_000) // 40 秒の位置（+5 dB の区間）
        chain.process(FloatArray(480 * 2), 480)
        assertEquals(5.0, chain.appliedGainDb, 1e-3)
    }

    @Test
    fun missingCurve_holdsUntilCurveArrives() {
        val chain = chain()
        assertTrue(chain.shouldHold("1", 0))
        assertTrue(!chain.isReady("1", 0))
        chain.curves = mapOf("1" to flat(3f, blocks = 50, complete = false))
        assertTrue(!chain.shouldHold("1", 0))
        assertTrue(chain.isReady("1", 0))
    }

    @Test
    fun disabled_neverHolds() {
        val chain = chain(enabled = true)
        assertTrue(chain.shouldHold("1", 0))
        chain.enabled = false
        assertTrue(!chain.shouldHold("1", 0))
        assertTrue(!chain.hold.holding)
        assertTrue(chain.isReady("1", 0))
    }
}
