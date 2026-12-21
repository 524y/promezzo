package app.promezzo.dsp

import kotlin.math.log10

/**
 * 再生中の音声に適用する処理の全体（AGC → 音量上限 → リミッター）と、処理あり/なしの切り替え。
 *
 * 切り替えは処理の再構成をせず、処理した音と元の音を [CROSSFADE_SECONDS] かけてクロスフェードする。
 * 処理なしのときも AGC の測定とリミッターは動かし続けるので、処理ありに戻した瞬間から適切なゲインで鳴る。
 * 元の音はリミッターと同じだけ遅らせ、切り替えで時間がずれないようにする。
 *
 * ゲインは、事前解析のゲイン曲線（[curves]）がある曲ではその曲線を使い、ない曲ではリアルタイム AGC を使う。
 * 2 つの間は [CURVE_CROSSFADE_SECONDS] かけて切り替える（シーク直後は即座に切り替える）。
 * リアルタイム AGC は曲線を使う間も測定を続けるので、曲線がない曲に移っても適切なゲインから始められる。
 *
 * 音量上限（[volumeCeiling]）は、ゲインをかけた後の音の 400 ms ラウドネスが「目標 + [VolumeCeiling.aboveTargetLu]」を
 * 超えないよう下げる。事前解析の曲はゲイン曲線の計算でも同じ上限を考えて前もって下げる。
 *
 * [preset]、[enabled]、[volumeCeiling]、[curves] は UI などのスレッドから変更され、次のバッファの処理から反映される。
 * [requestGainReset] も同様に、次のバッファの処理の前に AGC のゲインを 0 dB に戻す。
 */
class DspChain(preset: Preset = Preset.WALK, enabled: Boolean = true) : FloatProcessor {

    @Volatile
    var preset: Preset = preset

    @Volatile
    var enabled: Boolean = enabled

    @Volatile
    var volumeCeiling: VolumeCeiling = VolumeCeiling.OFF

    /** 曲（mediaId）ごとのゲイン曲線。 */
    @Volatile
    var curves: Map<String, GainCurve> = emptyMap()

    @Volatile
    private var gainResetRequested = false

    private val agc = AutoGainControl(preset.params)
    private val ceiling = LoudnessCeiling()
    private val limiter = LookaheadLimiter(ceilingDb = -1.0)

    private val curveGain = CurveGain()

    /** リアルタイム AGC のゲイン（dB）。表示用。 */
    val agcGainDb: Double get() = agc.gainDb

    /** 実際にかけているゲイン（dB）。表示用。 */
    @Volatile
    var appliedGainDb: Double = 0.0
        private set

    /** ゲイン曲線上の位置と長さ（秒）。表示用（再生位置と合っているかの確認に使う）。 */
    @Volatile
    var curvePositionSeconds: Double = 0.0
        private set

    @Volatile
    var curveLengthSeconds: Double = 0.0
        private set

    /** ゲイン曲線を使っているかどうか。表示用。 */
    @Volatile
    var usingCurve: Boolean = false
        private set

    /** 音量上限で下げているゲイン（dB、0 以下）。表示用。 */
    val ceilingGainDb: Double get() = ceiling.gainDb

    /** リミッターのゲイン（dB、0 以下）。表示用。 */
    val limiterGainDb: Double get() = limiter.gainDb

    private var sampleRate = 0
    private var channelCount = 0

    /** 処理した音の割合（0 = 元の音、1 = 処理した音） */
    private var mix = if (enabled) 1f else 0f
    private var mixStep = 0f

    /** ゲイン曲線の割合（0 = リアルタイム AGC、1 = ゲイン曲線） */
    private var curveMix = 0f
    private var curveMixStep = 0f
    private var snapCurveMix = true
    private var heldCurveGain = 1f
    private var agcGains = FloatArray(0)
    private var curveGains = FloatArray(0)

    private var dry = FloatArray(0)
    private var dryDelay = FloatArray(0)
    private var dryDelayPos = 0

    override fun configure(sampleRate: Int, channelCount: Int) {
        agc.configure(sampleRate, channelCount)
        ceiling.configure(sampleRate, channelCount)
        limiter.configure(sampleRate, channelCount)
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        mixStep = 1f / (CROSSFADE_SECONDS * sampleRate).toFloat()
        curveMixStep = 1f / (CURVE_CROSSFADE_SECONDS * sampleRate).toFloat()
        curveGain.configure(sampleRate)
        dryDelay = FloatArray(limiter.latencyFrames * channelCount)
        dryDelayPos = 0
    }

    /** AGC のゲインを 0 dB に戻すよう要求する（ユーザーが別の曲を選んだとき）。どのスレッドからでも呼べる。 */
    fun requestGainReset() {
        gainResetRequested = true
    }

    override fun setPosition(mediaId: String, positionUs: Long) {
        curveGain.set(mediaId, curves[mediaId], positionUs)
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        if (gainResetRequested) {
            gainResetRequested = false
            agc.resetGain()
        }
        val p = preset.params
        agc.params = p
        ceiling.ceilingLufs = volumeCeiling.ceilingLufs(p)
        val target = if (enabled) 1f else 0f
        val n = frameCount * channelCount

        // 元の音を残してから処理する
        if (dry.size < n) dry = FloatArray(n)
        System.arraycopy(samples, 0, dry, 0, n)
        applyGain(samples, frameCount)
        ceiling.process(samples, frameCount)
        limiter.process(samples, frameCount)
        delayDry(n)

        if (mix == target && mix == 1f) return
        if (mix == target && mix == 0f) {
            System.arraycopy(dry, 0, samples, 0, n)
            return
        }
        var i = 0
        for (frame in 0 until frameCount) {
            mix = if (mix < target) minOf(target, mix + mixStep) else maxOf(target, mix - mixStep)
            for (c in 0 until channelCount) {
                val d = dry[i]
                samples[i] = d + (samples[i] - d) * mix
                i++
            }
        }
    }

    /** リアルタイム AGC とゲイン曲線のゲインを、切り替え中は混ぜてかける。 */
    private fun applyGain(samples: FloatArray, frameCount: Int) {
        if (agcGains.size < frameCount) {
            agcGains = FloatArray(frameCount)
            curveGains = FloatArray(frameCount)
        }
        agc.computeGains(samples, frameCount, agcGains)
        val hasCurve = curveGain.fill(curveGains, frameCount)
        if (hasCurve) {
            heldCurveGain = curveGains[frameCount - 1]
        } else {
            // 曲線がない曲に移ったら、最後の曲線のゲインからリアルタイム AGC へ移る
            curveGains.fill(heldCurveGain, 0, frameCount)
        }
        val target = if (hasCurve) 1f else 0f
        if (snapCurveMix) {
            curveMix = target
            snapCurveMix = false
        }
        val ch = channelCount
        var i = 0
        var g = 1f
        for (f in 0 until frameCount) {
            if (curveMix != target) {
                curveMix = if (curveMix < target) minOf(target, curveMix + curveMixStep) else maxOf(target, curveMix - curveMixStep)
            }
            val a = agcGains[f]
            g = a + (curveGains[f] - a) * curveMix
            for (c in 0 until ch) samples[i + c] *= g
            i += ch
        }
        appliedGainDb = 20 * log10(g.toDouble().coerceAtLeast(1e-6))
        usingCurve = curveMix >= 0.5f
        curvePositionSeconds = curveGain.positionSeconds
        curveLengthSeconds = curveGain.lengthSeconds
    }

    /** [dry] をリミッターの遅延と同じだけ遅らせる。 */
    private fun delayDry(n: Int) {
        val len = dryDelay.size
        if (len == 0) return
        var pos = dryDelayPos
        for (i in 0 until n) {
            val v = dryDelay[pos]
            dryDelay[pos] = dry[i]
            dry[i] = v
            if (++pos == len) pos = 0
        }
        dryDelayPos = pos
    }

    override fun flush() {
        agc.flush()
        ceiling.flush()
        limiter.flush()
        dryDelay.fill(0f)
        dryDelayPos = 0
        snapCurveMix = true
        curveGain.flush()
    }

    companion object {
        const val CROSSFADE_SECONDS = 0.05
        const val CURVE_CROSSFADE_SECONDS = 2.0
    }
}
