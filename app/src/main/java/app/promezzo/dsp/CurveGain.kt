package app.promezzo.dsp

import kotlin.math.pow

/**
 * 事前解析のゲイン曲線（100 ms ごとの dB）から、再生位置に合わせてフレームごとのゲインを求める。
 * ブロックの間は線形に補間する。
 */
class CurveGain {

    private var curve: GainCurve? = null
    private var linear = FloatArray(0)

    /** 曲線上の現在位置（ブロック単位、小数あり） */
    private var position = 0.0
    private var blocksPerFrame = 0.0

    /** 曲線上の現在位置（秒）と曲線の長さ（秒）。表示用。 */
    val positionSeconds: Double get() = position * LoudnessAnalyzer.BLOCK_SECONDS
    val lengthSeconds: Double get() = linear.size * LoudnessAnalyzer.BLOCK_SECONDS

    /** 直近のゲイン（dB）。表示用。 */
    var lastGainDb = 0.0
        private set

    fun configure(sampleRate: Int) {
        blocksPerFrame = 1.0 / (sampleRate * LoudnessAnalyzer.BLOCK_SECONDS)
    }

    /** 曲線と位置を設定する。[curve] が null なら曲線を使わない。 */
    fun set(curve: GainCurve?, positionUs: Long) {
        if (curve !== this.curve) {
            this.curve = curve
            linear = if (curve == null) {
                FloatArray(0)
            } else {
                FloatArray(curve.gainsDb.size) { 10.0.pow(curve.gainsDb[it] / 20.0).toFloat() }
            }
        }
        position = positionUs / 1e6 / LoudnessAnalyzer.BLOCK_SECONDS
    }

    val hasCurve: Boolean get() = curve != null

    /**
     * [frameCount] フレーム分のゲイン（線形）を [gains] に書き込み、位置を進める。
     * 曲線がない、または解析が途中の曲線の範囲を過ぎたら false（位置は進める）。
     */
    fun fill(gains: FloatArray, frameCount: Int): Boolean {
        val c = curve
        // 解析が途中の曲線は範囲を過ぎたら使わない。完了した曲線も、曲の長さを大きく超えた位置
        // （位置の対応がずれた場合）ではゲインを固定せず、リアルタイム AGC に任せる
        val end = if (c != null && c.complete) linear.size - 1 + OUT_OF_RANGE_BLOCKS else linear.size - 1
        if (c == null || linear.isEmpty() || position >= end || position < -OUT_OF_RANGE_BLOCKS) {
            position += blocksPerFrame * frameCount
            return false
        }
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
        lastGainDb = c.gainsDb[pos.toInt().coerceIn(0, last)].toDouble()
        return true
    }

    private companion object {
        /** 完了した曲線の終わりを超えても許す長さ（20 ブロック = 2 秒） */
        const val OUT_OF_RANGE_BLOCKS = 20
    }
}
