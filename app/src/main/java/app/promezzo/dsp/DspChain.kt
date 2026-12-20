package app.promezzo.dsp

/** 再生中の音声に適用する処理の全体。 */
class DspChain : FloatProcessor {

    override fun configure(sampleRate: Int, channelCount: Int) {}

    override fun process(samples: FloatArray, frameCount: Int) {}

    override fun flush() {}
}
