package app.promezzo.dsp

/** 再生中の音声に適用する処理の全体（AGC → リミッター）。 */
class DspChain : FloatProcessor {

    val agc = AutoGainControl(AgcParams(targetLufs = -18.0, maxBoostDb = 12.0))
    val limiter = LookaheadLimiter(ceilingDb = -1.0)

    override fun configure(sampleRate: Int, channelCount: Int) {
        agc.configure(sampleRate, channelCount)
        limiter.configure(sampleRate, channelCount)
    }

    override fun process(samples: FloatArray, frameCount: Int) {
        agc.process(samples, frameCount)
        limiter.process(samples, frameCount)
    }

    override fun flush() {
        agc.flush()
        limiter.flush()
    }
}
