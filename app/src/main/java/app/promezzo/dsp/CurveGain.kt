package app.promezzo.dsp

import kotlin.math.pow

/**
 * 事前解析のゲイン曲線（100 ms ごとの dB）から、再生位置に合わせてフレームごとのゲインを求める。
 * ブロックの間は線形に補間する。
 */
class CurveGain {

    private var curve: FloatArray? = null
    private var linear = FloatArray(0)

    /** 曲線上の現在位置（ブロック単位、小数あり） */
    private var position = 0.0
    private var blocksPerFrame = 0.0

    /** 直近のゲイン（dB）。表示用。 */
    var lastGainDb = 0.0
        private set

    fun configure(sampleRate: Int) {
        blocksPerFrame = 1.0 / (sampleRate * LoudnessAnalyzer.BLOCK_SECONDS)
    }

    /** 曲線と位置を設定する。[curve] が null なら曲線を使わない。 */
    fun set(curve: FloatArray?, positionUs: Long) {
        if (curve !== this.curve) {
            this.curve = curve
            linear = if (curve == null) FloatArray(0) else FloatArray(curve.size) { 10.0.pow(curve[it] / 20.0).toFloat() }
        }
        position = positionUs / 1e6 / LoudnessAnalyzer.BLOCK_SECONDS
    }

    val hasCurve: Boolean get() = curve != null

    /** [frameCount] フレーム分のゲイン（線形）を [gains] に書き込み、位置を進める。曲線がなければ false。 */
    fun fill(gains: FloatArray, frameCount: Int): Boolean {
        val c = curve ?: return false
        if (linear.isEmpty()) return false
        val last = linear.size - 1
        var pos = position
        for (f in 0 until frameCount) {
            val i = pos.toInt()
            gains[f] = when {
                i >= last -> linear[last]
                i < 0 -> linear[0]
                else -> {
                    val t = (pos - i).toFloat()
                    linear[i] + (linear[i + 1] - linear[i]) * t
                }
            }
            pos += blocksPerFrame
        }
        position = pos
        lastGainDb = c[pos.toInt().coerceIn(0, last)].toDouble()
        return true
    }
}
