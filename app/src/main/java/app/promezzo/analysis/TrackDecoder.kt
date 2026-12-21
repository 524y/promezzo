package app.promezzo.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.promezzo.dsp.LoudnessAnalyzer
import app.promezzo.dsp.PcmDecoder
import app.promezzo.dsp.SampledLoudness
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
        return withDecoder(uri) { extractor, decoder, _ ->
            decode(extractor, decoder, maxBlocks, onProgress, checkpoint)
        }
    }

    /**
     * 曲を一定の間隔で短く解析する（[SampledLoudness]）。[previous] は前の巡までの結果で、次の巡の結果を加えて返す。
     *
     * @param checkpoint 区間ごとに呼ばれる。
     */
    suspend fun sample(uri: Uri, previous: SampledLoudness?, checkpoint: suspend () -> Unit): SampledLoudness =
        withDecoder(uri) { extractor, decoder, format ->
            if (!format.containsKey(MediaFormat.KEY_DURATION)) throw IOException("曲の長さがわからない: $uri")
            val seconds = format.getLong(MediaFormat.KEY_DURATION) / 1e6
            val pass = previous?.passes ?: 0
            val windows = ArrayList(previous?.windows.orEmpty())
            for ((i, offset) in SampledLoudness.offsets(seconds, pass).withIndex()) {
                currentCoroutineContext().ensureActive()
                checkpoint()
                extractor.seekTo((offset * 1e6).toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                // 開始の直後に flush すると、デコーダーの初期化の情報が失われることがあるので、最初の区間では行わない
                if (i > 0) decoder.flush()
                val window = decodeWindow(extractor, decoder)
                validate(window)
                if (window.isNotEmpty()) windows += window
            }
            SampledLoudness(windows, (seconds / LoudnessAnalyzer.BLOCK_SECONDS).toInt(), pass + 1)
        }

    /** 現在の位置から 1 区間を解析する。初めの安定していない部分は除く。曲の終わりに達したら、そこまでの結果。 */
    private suspend fun decodeWindow(extractor: MediaExtractor, codec: MediaCodec): FloatArray {
        val info = MediaCodec.BufferInfo()
        var pcm: PcmOutput? = null
        var analyzer: LoudnessAnalyzer? = null
        var inputDone = false
        while (analyzer == null || analyzer.blocksAnalyzed < SampledLoudness.READ_BLOCKS) {
            currentCoroutineContext().ensureActive()
            if (!inputDone) inputDone = queueInput(extractor, codec)
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index < 0) continue
            val output = pcm ?: PcmOutput(codec.outputFormat).also { pcm = it }
            val a = analyzer ?: LoudnessAnalyzer(output.sampleRate, output.channels).also { analyzer = it }
            if (info.size > 0) {
                val frames = output.read(codec, index, info)
                a.feed(output.samples, frames)
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        val blocks = analyzer?.snapshot() ?: return FloatArray(0)
        val end = minOf(blocks.size, SampledLoudness.READ_BLOCKS)
        return if (end <= SampledLoudness.SKIP_BLOCKS) FloatArray(0) else blocks.copyOfRange(SampledLoudness.SKIP_BLOCKS, end)
    }

    /** 音声トラックのデコーダーを開いて [block] を実行し、終わったら解放する。 */
    private inline fun <T> withDecoder(uri: Uri, block: (MediaExtractor, MediaCodec, MediaFormat) -> T): T {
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
            return block(extractor, decoder, format)
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    /** デコーダーに入力を 1 つ渡す。曲の終わりに達したら true。 */
    private fun queueInput(extractor: MediaExtractor, codec: MediaCodec): Boolean {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return false
        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            return true
        }
        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
        extractor.advance()
        return false
    }

    /** デコーダーの出力を float に変換する。 */
    private inner class PcmOutput(format: MediaFormat) {
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        private val sampleFormat: SampleFormat
        var samples = FloatArray(0)
            private set

        init {
            val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
            sampleFormat = sampleFormatOf(encoding) ?: throw IOException("対応していない PCM 形式: $encoding")
        }

        /** 出力を [samples] に読み込み、フレーム数を返す。 */
        fun read(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo): Int {
            val buffer = codec.getOutputBuffer(index)!!
            buffer.position(info.offset)
            buffer.limit(info.offset + info.size)
            val count = info.size / sampleFormat.bytesPerSample
            if (samples.size < count) samples = FloatArray(count)
            PcmDecoder.decode(buffer, sampleFormat, ByteOrder.LITTLE_ENDIAN, samples)
            return count / channels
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
        var pcm: PcmOutput? = null
        var inputDone = false
        while (true) {
            currentCoroutineContext().ensureActive()
            checkpoint()
            if (!inputDone) inputDone = queueInput(extractor, codec)
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index < 0) continue
            val output = pcm ?: PcmOutput(codec.outputFormat).also { pcm = it }
            if (analyzer == null) analyzer = LoudnessAnalyzer(output.sampleRate, output.channels)
            if (info.size > 0) {
                val frames = output.read(codec, index, info)
                analyzer.feed(output.samples, frames)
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
