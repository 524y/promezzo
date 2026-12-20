package app.promezzo.dsp

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.tan

/**
 * ITU-R BS.1770 の K 特性フィルター（高域シェルフと高域通過の 2 段の双二次フィルター）。
 *
 * 係数は 48 kHz 用の固定値ではなく、任意のサンプリング周波数に対して設計式から求める。
 */
class KWeightingFilter(sampleRate: Int) {

    private val b0s: Double
    private val b1s: Double
    private val b2s: Double
    private val a1s: Double
    private val a2s: Double
    private val a1h: Double
    private val a2h: Double

    // 状態（Direct Form II transposed）
    private var s1 = 0.0
    private var s2 = 0.0
    private var h1 = 0.0
    private var h2 = 0.0

    init {
        val fs = sampleRate.toDouble()

        // 1 段目：高域シェルフ（頭部の影響を模擬）
        val k1 = tan(PI * 1681.974450955533 / fs)
        val q1 = 0.7071752369554196
        val vh = 10.0.pow(3.999843853973347 / 20)
        val vb = vh.pow(0.4996667741545416)
        val a01 = 1 + k1 / q1 + k1 * k1
        b0s = (vh + vb * k1 / q1 + k1 * k1) / a01
        b1s = 2 * (k1 * k1 - vh) / a01
        b2s = (vh - vb * k1 / q1 + k1 * k1) / a01
        a1s = 2 * (k1 * k1 - 1) / a01
        a2s = (1 - k1 / q1 + k1 * k1) / a01

        // 2 段目：高域通過（RLB 特性）。分子は 1, -2, 1
        val k2 = tan(PI * 38.13547087602444 / fs)
        val q2 = 0.5003270373238773
        val a02 = 1 + k2 / q2 + k2 * k2
        a1h = 2 * (k2 * k2 - 1) / a02
        a2h = (1 - k2 / q2 + k2 * k2) / a02
    }

    fun process(x: Double): Double {
        val y1 = b0s * x + s1
        s1 = b1s * x - a1s * y1 + s2
        s2 = b2s * x - a2s * y1
        val y2 = y1 + h1
        h1 = -2 * y1 - a1h * y2 + h2
        h2 = y1 - a2h * y2
        return y2
    }

    fun reset() {
        s1 = 0.0; s2 = 0.0; h1 = 0.0; h2 = 0.0
    }
}
