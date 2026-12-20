package app.promezzo.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** テスト用の信号を作るためのヘルパー。 */
object TestSignals {

    /** 振幅 [amplitude] の正弦波（全チャンネル同じ）を、インターリーブで [seconds] 秒分作る。 */
    fun sine(
        sampleRate: Int,
        channels: Int,
        seconds: Double,
        amplitude: Double,
        freq: Double = 1000.0,
        startFrame: Long = 0,
    ): FloatArray {
        val frames = (sampleRate * seconds).toInt()
        val out = FloatArray(frames * channels)
        for (f in 0 until frames) {
            val v = (amplitude * sin(2 * PI * freq * (startFrame + f) / sampleRate)).toFloat()
            for (c in 0 until channels) out[f * channels + c] = v
        }
        return out
    }

    /** [processor] に [signal] を [chunkFrames] フレームずつ渡して処理する（実際の再生と同じく小分けにする）。 */
    fun processInChunks(processor: FloatProcessor, signal: FloatArray, channels: Int, chunkFrames: Int = 1024) {
        val frames = signal.size / channels
        var pos = 0
        val chunk = FloatArray(chunkFrames * channels)
        while (pos < frames) {
            val n = minOf(chunkFrames, frames - pos)
            System.arraycopy(signal, pos * channels, chunk, 0, n * channels)
            processor.process(chunk, n)
            System.arraycopy(chunk, 0, signal, pos * channels, n * channels)
            pos += n
        }
    }

    fun peak(signal: FloatArray, from: Int = 0, to: Int = signal.size): Float {
        var p = 0f
        for (i in from until to) p = maxOf(p, abs(signal[i]))
        return p
    }
}
