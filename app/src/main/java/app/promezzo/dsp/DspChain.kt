package app.promezzo.dsp

/**
 * 再生中の音声に適用する処理の全体（AGC → リミッター）と、処理あり/なしの切り替え。
 *
 * 切り替えは処理の再構成をせず、処理した音と元の音を [CROSSFADE_SECONDS] かけてクロスフェードする。
 * 処理なしのときも AGC の測定とリミッターは動かし続けるので、処理ありに戻した瞬間から適切なゲインで鳴る。
 * 元の音はリミッターと同じだけ遅らせ、切り替えで時間がずれないようにする。
 *
 * [preset] と [enabled] は UI のスレッドから変更され、次のバッファの処理から反映される。
 * [requestGainReset] も同様に、次のバッファの処理の前に AGC のゲインを 0 dB に戻す。
 */
class DspChain(preset: Preset = Preset.WALK, enabled: Boolean = true) : FloatProcessor {

    @Volatile
    var preset: Preset = preset

    @Volatile
    var enabled: Boolean = enabled

    @Volatile
    private var gainResetRequested = false

    private val agc = AutoGainControl(preset.params)
    private val limiter = LookaheadLimiter(ceilingDb = -1.0)

    /** AGC のゲイン（dB）。表示用。 */
    val agcGainDb: Double get() = agc.gainDb

    /** リミッターのゲイン（dB、0 以下）。表示用。 */
    val limiterGainDb: Double get() = limiter.gainDb

    private var sampleRate = 0
    private var channelCount = 0

    /** 処理した音の割合（0 = 元の音、1 = 処理した音） */
    private var mix = if (enabled) 1f else 0f
    private var mixStep = 0f

    private var dry = FloatArray(0)
    private var dryDelay = FloatArray(0)
    private var dryDelayPos = 0

    override fun configure(sampleRate: Int, channelCount: Int) {
        agc.configure(sampleRate, channelCount)
        limiter.configure(sampleRate, channelCount)
        if (sampleRate == this.sampleRate && channelCount == this.channelCount) return
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        mixStep = 1f / (CROSSFADE_SECONDS * sampleRate).toFloat()
        dryDelay = FloatArray(limiter.latencyFrames * channelCount)
        dryDelayPos = 0
    }

    /** AGC のゲインを 0 dB に戻すよう要求する（ユーザーが別の曲を選んだとき）。どのスレッドからでも呼べる。 */
    fun requestGainReset() {
        gainResetRequested = true
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        if (gainResetRequested) {
            gainResetRequested = false
            agc.resetGain()
        }
        agc.params = preset.params
        val target = if (enabled) 1f else 0f
        val n = frameCount * channelCount

        // 元の音を残してから処理する
        if (dry.size < n) dry = FloatArray(n)
        System.arraycopy(samples, 0, dry, 0, n)
        agc.process(samples, frameCount)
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
        limiter.flush()
        dryDelay.fill(0f)
        dryDelayPos = 0
    }

    companion object {
        const val CROSSFADE_SECONDS = 0.05
    }
}
