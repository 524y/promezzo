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

    /**
     * 次の [process] に渡すバッファの先頭が、どの曲（[mediaId]）のどの位置（[positionUs]）かを知らせる。
     * 位置がわからないときは呼ばれない。
     */
    fun setPosition(mediaId: String, positionUs: Long) {}

    /**
     * 曲（[mediaId]）の [positionUs] から始まるバッファを、まだ処理できない（準備ができるまで待つ）か。
     * true の間、呼び出し元は [setPosition] と [process] を呼ばず、同じバッファでもう一度調べる。
     */
    fun shouldHold(mediaId: String, positionUs: Long): Boolean = false
}
