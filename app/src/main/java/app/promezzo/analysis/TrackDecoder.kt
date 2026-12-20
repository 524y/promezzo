package app.promezzo.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.promezzo.dsp.LoudnessAnalyzer
import app.promezzo.dsp.PcmDecoder
import app.promezzo.dsp.SampleFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.pow

/** 曲を最後までデコードして、[LoudnessAnalyzer] で解析する。 */
class TrackDecoder(private val context: Context) {

    /**
     * @param maxBlocks このブロック数まで解析したら、曲の途中でも終える（曲の頭の部分だけの解析）。
     * @param onProgress 解析の途中結果（先頭からのブロックのエネルギー）。[AnalysisProgress] の時点で呼ばれる。
     * @param checkpoint 処理の区切り（デコーダーとのバッファのやり取りの前）ごとに呼ばれる。ここで一時停止できる。
     * @return ブロックごとのエネルギー。音声トラックがない場合などは [IOException]。
     */
    suspend fun analyze(
        uri: Uri,
        maxBlocks: Int = Int.MAX_VALUE,
        onProgress: (FloatArray) -> Unit = {},
        checkpoint: suspend () -> Unit = {},
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("音声トラックがない: $uri")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            // 出力形式は指定しない。KEY_PCM_ENCODING を指定しない場合、デコーダーは 16bit で出力するか、
            // 別の形式なら出力形式に明記する。ラウドネスの測定には 16bit で十分な精度がある
            decoder.configure(format, null, null, 0)
            decoder.start()
            return decode(extractor, decoder, maxBlocks, onProgress, checkpoint)
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    private suspend fun decode(
        extractor: MediaExtractor,
        codec: MediaCodec,
        maxBlocks: Int,
        onProgress: (FloatArray) -> Unit,
        checkpoint: suspend () -> Unit,
    ): FloatArray {
        var nextProgress = AnalysisProgress.next(0)
        val info = MediaCodec.BufferInfo()
        var analyzer: LoudnessAnalyzer? = null
        var sampleFormat = SampleFormat.S16
        var channels = 0
        var samples = FloatArray(0)
        var inputDone = false
        while (true) {
            currentCoroutineContext().ensureActive()
            checkpoint()
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index < 0) continue
            if (analyzer == null) {
                val out = codec.outputFormat
                val rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val encoding = if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                sampleFormat = sampleFormatOf(encoding) ?: throw IOException("対応していない PCM 形式: $encoding")
                analyzer = LoudnessAnalyzer(rate, channels)
            }
            if (info.size > 0) {
                val buffer = codec.getOutputBuffer(index)!!
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                val count = info.size / sampleFormat.bytesPerSample
                if (samples.size < count) samples = FloatArray(count)
                PcmDecoder.decode(buffer, sampleFormat, ByteOrder.LITTLE_ENDIAN, samples)
                analyzer.feed(samples, count / channels)
                if (analyzer.blocksAnalyzed >= nextProgress) {
                    onProgress(analyzer.snapshot())
                    nextProgress = AnalysisProgress.next(analyzer.blocksAnalyzed)
                }
            }
            codec.releaseOutputBuffer(index, false)
            if (analyzer.blocksAnalyzed >= maxBlocks) {
                val head = analyzer.snapshot()
                validate(head)
                return head
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        val energies = analyzer?.finish() ?: FloatArray(0)
        validate(energies)
        return energies
    }

    /** 形式の取り違えなどで異常な値になっていないかを調べる。異常なら [IOException]。 */
    private fun validate(energies: FloatArray) {
        // +6 LUFS を超えるブロックは、正しくデコードされた音ではありえない
        val limit = 10.0.pow((6.0 + 0.691) / 10).toFloat()
        for (e in energies) {
            if (e.isNaN() || e.isInfinite() || e > limit) throw IOException("解析結果が異常（エネルギー $e）")
        }
    }

    private fun sampleFormatOf(encoding: Int): SampleFormat? = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> SampleFormat.U8
        AudioFormat.ENCODING_PCM_16BIT -> SampleFormat.S16
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> SampleFormat.S24
        AudioFormat.ENCODING_PCM_32BIT -> SampleFormat.S32
        AudioFormat.ENCODING_PCM_FLOAT -> SampleFormat.F32
        else -> null
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
