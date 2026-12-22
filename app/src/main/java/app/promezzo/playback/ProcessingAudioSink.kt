package app.promezzo.playback

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import app.promezzo.dsp.FloatProcessor
import app.promezzo.dsp.PcmDecoder
import app.promezzo.dsp.SampleFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * デコード後の PCM を 32bit float に変換して [processor] で処理し、float のまま [sink] に渡す AudioSink。
 *
 * Media3 の DefaultAudioSink は、float 出力を有効にするとハイレゾ音源のときに独自の AudioProcessor を
 * 処理に含めず、float 出力を無効にすると 16bit に変換してから処理する。どちらでもハイレゾの解像度を保って
 * 処理できないため、DefaultAudioSink の手前でこのクラスが処理を行う。
 * [sink] は float 出力を有効にした DefaultAudioSink を想定している。
 */
@UnstableApi
class ProcessingAudioSink(
    sink: AudioSink,
    private val processor: FloatProcessor,
    private val tracker: StreamTracker,
) : ForwardingAudioSink(sink) {

    /** 処理対象の入力形式。null のときは処理せずにそのまま [sink] に渡す。 */
    private var inputFormat: SampleFormat? = null
    private var inputOrder: ByteOrder = ByteOrder.LITTLE_ENDIAN
    private var channelCount = 0

    /** 処理済みで、まだ [sink] が受け取り終えていない出力。 */
    private var pendingOutput: ByteBuffer? = null
    private var outputBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var samples = FloatArray(0)

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val format = config.format
        val decoded = if (format.sampleMimeType == MimeTypes.AUDIO_RAW) sampleFormatOf(format.pcmEncoding) else null
        if (decoded == null) {
            inputFormat = null
            super.configure(config)
            return
        }
        inputFormat = decoded.first
        inputOrder = decoded.second
        channelCount = format.channelCount
        processor.configure(format.sampleRate, format.channelCount)

        val floatFormat = format.buildUpon().setPcmEncoding(C.ENCODING_PCM_FLOAT).build()
        val builder = AudioSink.AudioSinkConfig.Builder(floatFormat)
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
            .setOutputChannelMapping(config.outputChannelMapping)
            .setTimeline(config.timeline)
        config.mediaPeriodId?.let { builder.setMediaPeriodId(it) }
        super.configure(builder.build())
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val format = inputFormat
        if (format == null || (pendingOutput == null && !buffer.hasRemaining())) {
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        // ゲイン曲線がまだない位置のバッファは、できるまで受け取らない。呼び出し元が同じ buffer で再度呼ぶ。
        // その間、書き込み済みの音は最後まで鳴り、Player の再生位置はそこで止まる
        val position = if (pendingOutput == null) tracker.resolve(presentationTimeUs) else null
        if (position != null && processor.shouldHold(position.mediaId, position.positionUs)) return false
        // sink がバッファを一度に受け取りきれないと、呼び出し元は同じ buffer で再度呼ぶ。
        // 処理は最初の 1 回だけ行い、以降は処理済みの出力を渡し続ける。
        val output = pendingOutput ?: process(buffer, format, position).also {
            buffer.position(buffer.limit())
            pendingOutput = it
        }
        val consumed = super.handleBuffer(output, presentationTimeUs, encodedAccessUnitCount)
        if (consumed) pendingOutput = null
        return consumed
    }

    private fun process(buffer: ByteBuffer, format: SampleFormat, position: StreamTracker.Position?): ByteBuffer {
        position?.let { processor.setPosition(it.mediaId, it.positionUs) }
        val sampleCount = buffer.remaining() / format.bytesPerSample
        if (samples.size < sampleCount) samples = FloatArray(sampleCount)
        PcmDecoder.decode(buffer, format, inputOrder, samples)
        processor.process(samples, sampleCount / channelCount)

        val bytes = sampleCount * 4
        if (outputBuffer.capacity() < bytes) {
            outputBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        }
        outputBuffer.clear()
        outputBuffer.asFloatBuffer().put(samples, 0, sampleCount)
        outputBuffer.limit(bytes)
        return outputBuffer
    }

    override fun flush() {
        pendingOutput = null
        processor.flush()
        super.flush()
    }

    override fun reset() {
        pendingOutput = null
        processor.flush()
        super.reset()
    }

    private companion object {
        fun sampleFormatOf(encoding: Int): Pair<SampleFormat, ByteOrder>? = when (encoding) {
            C.ENCODING_PCM_8BIT -> SampleFormat.U8 to ByteOrder.LITTLE_ENDIAN
            C.ENCODING_PCM_16BIT -> SampleFormat.S16 to ByteOrder.LITTLE_ENDIAN
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> SampleFormat.S16 to ByteOrder.BIG_ENDIAN
            C.ENCODING_PCM_24BIT -> SampleFormat.S24 to ByteOrder.LITTLE_ENDIAN
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> SampleFormat.S24 to ByteOrder.BIG_ENDIAN
            C.ENCODING_PCM_32BIT -> SampleFormat.S32 to ByteOrder.LITTLE_ENDIAN
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> SampleFormat.S32 to ByteOrder.BIG_ENDIAN
            C.ENCODING_PCM_FLOAT -> SampleFormat.F32 to ByteOrder.LITTLE_ENDIAN
            C.ENCODING_PCM_FLOAT_BIG_ENDIAN -> SampleFormat.F32 to ByteOrder.BIG_ENDIAN
            else -> null
        }
    }
}
