package app.promezzo.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * 実際にかけたゲインと、それをかけた位置（表示用）。値の組がずれないよう、1 つのオブジェクトで渡す。
 *
 * @property positionMs 曲の中の位置。先のバッファを処理しているので、聞こえている位置より少し先になる
 * @property gainDb 処理あり/なしの切り替えの途中なら、途中のゲイン。処理なしなら 0
 */
class AppliedGain(val mediaId: String, val positionMs: Long, val gainDb: Double)

/**
 * 再生中の音声に適用する処理の全体（ゲイン曲線 → リミッター）と、処理あり/なしの切り替え。
 *
 * 切り替えは処理の再構成をせず、処理した音と元の音を [CROSSFADE_SECONDS] かけてクロスフェードする。
 * 音量が急に変わって聞こえないよう、ゲインが dB で一定の速さで変わる割合で混ぜる（[wetRatio]）。
 * 処理なしのときもゲイン曲線とリミッターは動かし続けるので、処理ありに戻した瞬間から適切なゲインで鳴る。
 * 元の音はリミッターと同じだけ遅らせ、切り替えで時間がずれないようにする。
 *
 * ゲインは事前解析のゲイン曲線（[curves]）を使う。曲線がまだない位置では、できるまで処理を保留する（[shouldHold]）。
 * 解析できない曲と、待つ時間の上限を超えた曲は 0 dB（元の音量）で再生する。曲線と 0 dB の間は
 * [CURVE_CROSSFADE_SECONDS] かけて切り替える（シーク直後は即座に切り替える）。
 *
 * [enabled]、[curves] は UI などのスレッドから変更され、次のバッファの処理から反映される。
 */
class DspChain(enabled: Boolean = true) : FloatProcessor {

    @Volatile
    var enabled: Boolean = enabled

    /** 曲（mediaId）ごとのゲイン曲線。 */
    @Volatile
    var curves: Map<String, GainCurve> = emptyMap()

    /** 曲線ができるのを待つかの判断 */
    val hold = CurveHold()

    private val limiter = LookaheadLimiter(ceilingDb = -1.0)

    private val curveGain = CurveGain()

    /** 最後に処理したバッファの終わりの位置とゲイン。シークの後、次のバッファを処理するまでは null。 */
    @Volatile
    var applied: AppliedGain? = null
        private set

    /** ゲイン曲線によるゲイン（dB）。処理なしのときも求めている値。 */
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

    /** リミッターのゲイン（dB、0 以下）。表示用。 */
    val limiterGainDb: Double get() = limiter.gainDb

    /** 処理しているバッファの曲。再生スレッドからだけ使う */
    private var mediaId: String? = null

    private var sampleRate = 0
    private var channelCount = 0

    /** 切り替えの進み具合（0 = 元の音、1 = 処理した音） */
    private var mix = if (enabled) 1f else 0f
    private var mixStep = 0f

    /** ゲイン曲線の割合（0 = 0 dB、1 = ゲイン曲線） */
    private var curveMix = 0f
    private var curveMixStep = 0f
    private var snapCurveMix = true
    private var heldCurveGain = 1f
    private var curveGains = FloatArray(0)

    private var dry = FloatArray(0)
    private var dryDelay = FloatArray(0)
    private var dryDelayPos = 0

    override fun configure(sampleRate: Int, channelCount: Int) {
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

    /** 曲（[mediaId]）の [positionUs] から再生を始めてよいか。処理なしなら曲線は不要なので待たない。 */
    fun isReady(mediaId: String, positionUs: Long): Boolean =
        !enabled || hold.isReady(mediaId, curves[mediaId], positionUs)

    override fun shouldHold(mediaId: String, positionUs: Long): Boolean {
        if (!enabled) {
            hold.release()
            return false
        }
        return hold.shouldHold(mediaId, curves[mediaId], positionUs)
    }

    override fun setPosition(mediaId: String, positionUs: Long) {
        this.mediaId = mediaId
        curveGain.set(mediaId, curves[mediaId], positionUs)
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        val n = frameCount * channelCount

        // 元の音を残してから処理する
        if (dry.size < n) dry = FloatArray(n)
        System.arraycopy(samples, 0, dry, 0, n)
        applyGain(samples, frameCount)
        limiter.process(samples, frameCount)
        delayDry(n)
        mixDry(samples, frameCount)
        // 切り替えの途中のゲインは、dB で mix 倍になる（wetRatio）
        applied = mediaId?.let { AppliedGain(it, (curveGain.positionSeconds * 1000).toLong(), appliedGainDb * mix) }
    }

    /** 処理した音に、切り替えの進み具合に応じて元の音（[dry]）を混ぜる。 */
    private fun mixDry(samples: FloatArray, frameCount: Int) {
        val target = if (enabled) 1f else 0f
        val n = frameCount * channelCount
        if (mix == target && mix == 1f) return
        if (mix == target && mix == 0f) {
            System.arraycopy(dry, 0, samples, 0, n)
            return
        }
        var i = 0
        for (frame in 0 until frameCount) {
            mix = if (mix < target) minOf(target, mix + mixStep) else maxOf(target, mix - mixStep)
            val wet = wetRatio(curveGains[frame], mix)
            for (c in 0 until channelCount) {
                val d = dry[i]
                samples[i] = d + (samples[i] - d) * wet
                i++
            }
        }
    }

    /**
     * 切り替えの進み具合が [progress] のときに混ぜる、処理した音の割合。
     *
     * 割合を一定の速さで変えると、ゲインが大きいときは初めの一瞬で音量が大きく上がる。混ぜた結果のゲインが
     * [gain] の [progress] 乗（dB では [progress] 倍）になる割合を求める。
     */
    private fun wetRatio(gain: Float, progress: Float): Float =
        if (abs(gain - 1f) < 1e-3f) progress else (gain.pow(progress) - 1f) / (gain - 1f)

    /** ゲイン曲線のゲインをかけ、かけたゲインを [curveGains] に残す。曲線を使えないときは 0 dB にし、切り替え中は 2 つを混ぜる。 */
    private fun applyGain(samples: FloatArray, frameCount: Int) {
        if (curveGains.size < frameCount) curveGains = FloatArray(frameCount)
        val hasCurve = curveGain.fill(curveGains, frameCount)
        if (hasCurve) {
            heldCurveGain = curveGains[frameCount - 1]
        } else {
            // 曲線を使えない曲に移ったら、最後の曲線のゲインから 0 dB へ移る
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
            g = 1f + (curveGains[f] - 1f) * curveMix
            curveGains[f] = g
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
        hold.release()
        applied = null
        limiter.flush()
        dryDelay.fill(0f)
        dryDelayPos = 0
        snapCurveMix = true
        curveGain.flush()
    }

    companion object {
        const val CROSSFADE_SECONDS = 2.0
        const val CURVE_CROSSFADE_SECONDS = 2.0
    }
}
