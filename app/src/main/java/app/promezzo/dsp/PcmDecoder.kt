package app.promezzo.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** デコーダーが出力する PCM のサンプル形式。 */
enum class SampleFormat(val bytesPerSample: Int) {
    /** 8bit 符号なし整数 */
    U8(1),
    /** 16bit 符号付き整数 */
    S16(2),
    /** 24bit 符号付き整数（3 バイト詰め） */
    S24(3),
    /** 32bit 符号付き整数 */
    S32(4),
    /** 32bit 浮動小数点 */
    F32(4),
}

/**
 * PCM のバイト列を [-1, 1] の float に変換する。
 *
 * 24bit や 32bit の整数も float（仮数部 24bit）に変換するので、ハイレゾ音源の解像度を保ったまま処理できる。
 */
object PcmDecoder {

    /**
     * [src] の position から limit までを読み、[dst] の先頭から書き込む。[src] の position は変更しない。
     *
     * @return 書き込んだサンプル数（全チャンネルの合計）
     */
    fun decode(src: ByteBuffer, format: SampleFormat, order: ByteOrder, dst: FloatArray): Int {
        val buf = src.duplicate().order(order)
        val count = buf.remaining() / format.bytesPerSample
        require(dst.size >= count) { "dst が小さい（${dst.size} < $count）" }
        when (format) {
            SampleFormat.U8 -> for (i in 0 until count) {
                dst[i] = ((buf.get().toInt() and 0xFF) - 128) / 128f
            }
            SampleFormat.S16 -> for (i in 0 until count) {
                dst[i] = buf.getShort() / 32768f
            }
            SampleFormat.S24 -> {
                val bigEndian = order == ByteOrder.BIG_ENDIAN
                for (i in 0 until count) {
                    val b0 = buf.get().toInt() and 0xFF
                    val b1 = buf.get().toInt() and 0xFF
                    val b2 = buf.get().toInt()
                    // 最上位バイトは符号拡張する
                    val v = if (bigEndian) {
                        (b0.toByte().toInt() shl 16) or (b1 shl 8) or (b2 and 0xFF)
                    } else {
                        (b2 shl 16) or (b1 shl 8) or b0
                    }
                    dst[i] = v / 8388608f
                }
            }
            SampleFormat.S32 -> for (i in 0 until count) {
                dst[i] = (buf.getInt() / 2147483648.0).toFloat()
            }
            SampleFormat.F32 -> for (i in 0 until count) {
                dst[i] = buf.getFloat()
            }
        }
        return count
    }
}
