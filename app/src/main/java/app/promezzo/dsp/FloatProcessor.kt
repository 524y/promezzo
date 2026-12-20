package app.promezzo.dsp

/**
 * インターリーブされた float の PCM を、その場で書き換えて処理するクラスの共通インターフェース。
 *
 * 出力するフレーム数は入力と同じ（時間の伸縮はしない）。内部に遅延を持つ場合は、その分だけ音が遅れて出る。
 */
interface FloatProcessor {

    /**
     * サンプリング周波数とチャンネル数を設定する。値が前回と同じなら内部の状態を保つ
     * （ギャップレス再生で、同じ形式の曲が続くときにゲインを引き継ぐため）。
     */
    fun configure(sampleRate: Int, channelCount: Int)

    /** [samples] の先頭 [frameCount] フレームを処理する。 */
    fun process(samples: FloatArray, frameCount: Int)

    /** シークなどで音が不連続になるときに呼ぶ。遅延バッファに残った音を捨てる。 */
    fun flush()
}
