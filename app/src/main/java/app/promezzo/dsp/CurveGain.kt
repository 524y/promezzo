package app.promezzo.dsp

import kotlin.math.pow

/**
 * 事前解析のゲイン曲線（100 ms ごとの dB）から、再生位置に合わせてフレームごとのゲインを求める。
 * ブロックの間は線形に補間する。
 *
 * 同じ曲の再生中に曲線が置き換わったとき（方法やプリセットの変更、作品全体の解析が済んだときなど）は、
 * ゲインが急に変わらないよう、前の曲線から新しい曲線へ [REPLACE_FADE_SECONDS] かけて移る。
 * 移っている途中でさらに置き換わったときは、その時点のゲインから移り始める。
 * 曲が変わったときと [flush]（シーク）の後は、すぐに新しい曲線を使う。
 */
class CurveGain {

    private var curve: GainCurve? = null
    private var linear = FloatArray(0)
    private var mediaId: String? = null

    /** 置き換わる前の曲線（線形）と、移り終わるまでの残りのフレーム数 */
    private var previous = FloatArray(0)
    private var fadeRemaining = 0
    private var fadeFrames = 0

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
        fadeFrames = (REPLACE_FADE_SECONDS * sampleRate).toInt()
    }

    /** 曲（[mediaId]）の曲線と位置を設定する。[curve] が null なら曲線を使わない。 */
    fun set(mediaId: String, curve: GainCurve?, positionUs: Long) {
        if (mediaId != this.mediaId) {
            this.mediaId = mediaId
            fadeRemaining = 0
        } else if (curve !== this.curve && curve != null && linear.isNotEmpty()) {
            // 他の曲の解析が進んだだけでも曲線は作り直される。内容が同じなら、移っている途中の状態を続ける
            if (this.curve?.gainsDb.contentEquals(curve.gainsDb)) {
                this.curve = curve
            } else {
                previous = if (fadeRemaining > 0) blended() else linear
                fadeRemaining = fadeFrames
            }
        }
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

    /** 移っている途中の、現在の割合で混ぜた曲線。途中で別の曲線に置き換わったとき、実際のゲインから移り始めるために使う。 */
    private fun blended(): FloatArray {
        val t = fadeRemaining.toFloat() / fadeFrames
        return FloatArray(maxOf(previous.size, linear.size)) { i ->
            val g = linear[minOf(i, linear.size - 1)]
            g + (previous[minOf(i, previous.size - 1)] - g) * t
        }
    }

    /** シークなどで再生位置が飛んだとき。曲線の置き換えの途中なら、すぐに新しい曲線にする。 */
    fun flush() {
        fadeRemaining = 0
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
            fadeRemaining = 0
            return false
        }
        val last = linear.size - 1
        var pos = position
        for (f in 0 until frameCount) {
            var g = interpolate(linear, pos)
            if (fadeRemaining > 0) {
                val t = fadeRemaining.toFloat() / fadeFrames
                g += (interpolate(previous, pos) - g) * t
                fadeRemaining--
            }
            gains[f] = g
            pos += blocksPerFrame
        }
        position = pos
        lastGainDb = c.gainsDb[pos.toInt().coerceIn(0, last)].toDouble()
        return true
    }

    /** 曲線 [x] の位置 [pos]（ブロック単位）の値。範囲の外は端の値。 */
    private fun interpolate(x: FloatArray, pos: Double): Float {
        val last = x.size - 1
        val i = pos.toInt()
        return when {
            i >= last -> x[last]
            pos < 0 -> x[0]
            else -> {
                val t = (pos - i).toFloat()
                x[i] + (x[i + 1] - x[i]) * t
            }
        }
    }

    private companion object {
        const val REPLACE_FADE_SECONDS = 2.0

        /** 完了した曲線の終わりを超えても許す長さ（20 ブロック = 2 秒） */
        const val OUT_OF_RANGE_BLOCKS = 20
    }
}
