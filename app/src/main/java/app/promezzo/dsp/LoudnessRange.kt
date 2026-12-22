package app.promezzo.dsp

/**
 * 作品全体の弱い部分（400 ms ラウドネスの 5% 点）と強い部分（95% 点）のラウドネス（LUFS）。
 * 事前解析で、各時点の音量から目標のゲインを決めるために使う（[gainDb]）。
 */
data class LoudnessRange(val weakLufs: Double, val strongLufs: Double) {

    /** 強い部分の処理後の音量（最大ブーストで止まらない場合、LUFS）。 */
    fun topLufs(params: GainParams): Double = maxOf(params.targetLufs, strongLufs)

    /**
     * 音量 [loudness]（LUFS）の時点で目標とするゲイン（dB、制限前）。
     *
     * 弱い部分〜強い部分を「上端 − 幅〜上端」に変換する（幅はプリセットの [GainParams.rangeLu]）。もとの幅が狭ければ圧縮しない。
     * 上端は目標と強い部分の大きいほう。強い部分が目標より大きい作品では、強い部分を下げずに弱い部分を近づける。
     */
    fun gainDb(loudness: Double, params: GainParams): Double {
        val top = topLufs(params)
        val span = strongLufs - weakLufs
        val width = params.rangeLu
        return if (span <= width) top - strongLufs else top - width * (strongLufs - loudness) / span - loudness
    }

    companion object {
        /** 作品をまだ解析していないときに使う、クラシックの一般的な値 */
        val INITIAL = LoudnessRange(weakLufs = -40.0, strongLufs = -16.0)
    }
}
