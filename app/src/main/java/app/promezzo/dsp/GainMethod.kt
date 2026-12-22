package app.promezzo.dsp

/**
 * 事前解析で、各時点の音量から目標のゲインを決める方法。再生バーで切り替えて聴き比べる。
 *
 * [TARGET] 以外は作品全体の弱い部分（400 ms ラウドネスの 5% 点）と強い部分（95% 点、[LoudnessRange]）を使う。
 * どの方法も、求めたゲインを 0 dB〜最大ブーストに制限し、その後の処理（急な強音、持ち上げた後の音量の上限、上げ下げの速さ）は共通。
 */
enum class GainMethod(val label: String) {
    /** 従来の方法。各時点の音量を目標に合わせる。強い部分が目標より小さい曲は、強弱がなくなる。 */
    TARGET("目標"),

    /** 作品全体に同じゲインをかけ、強い部分を目標に合わせる。強弱は変わらない。 */
    STATIC("固定"),

    /** 強い部分を目標に合わせ、強い部分との差を 1/[RATIO_VALUE] にする。 */
    RATIO("比率"),

    /**
     * 弱い部分〜強い部分を「上端 − 幅〜上端」に変換する（幅はプリセットの [GainParams.rangeLu]）。もとの幅が狭ければ圧縮しない。
     * 上端は目標と強い部分の大きいほう。強い部分が目標より大きい作品では、強い部分を下げずに弱い部分を近づける。
     */
    RANGE("幅"),

    /** 強い部分から [BELOW_THRESHOLD_LU] より大きい音は強弱を変えず、それより小さい音だけを 1/[BELOW_RATIO] に圧縮する。 */
    BELOW("弱音");

    /** 作品全体の弱い部分と強い部分を使うか。 */
    val usesRange: Boolean get() = this != TARGET

    /** 方法の説明（再生バーの表示用）。 */
    fun description(params: GainParams): String = when (this) {
        TARGET -> "各時点の音量を目標に合わせる（従来）"
        STATIC -> "作品全体に同じゲイン（強い部分を目標に）"
        RATIO -> "強い部分との差を 1/${RATIO_VALUE.toInt()} にする"
        RANGE -> "弱〜強を ${params.rangeLu.toInt()} LU の幅にそろえる"
        BELOW -> "強い部分 −${BELOW_THRESHOLD_LU.toInt()} LU より小さい音を 1/${BELOW_RATIO.toInt()} に圧縮"
    }

    /**
     * 音量 [loudness]（LUFS）の時点で目標とするゲイン（dB、制限前）。
     * [range] が必要な方法で [range] が null なら、[TARGET] と同じ値を返す。
     */
    fun gainDb(loudness: Double, params: GainParams, range: LoudnessRange?): Double {
        val target = params.targetLufs
        if (this == TARGET || range == null) return target - loudness
        val strong = range.strongLufs
        return when (this) {
            TARGET -> target - loudness
            STATIC -> target - strong
            RATIO -> (target - strong) + (1 - 1 / RATIO_VALUE) * (strong - loudness)
            RANGE -> {
                val span = strong - range.weakLufs
                val width = params.rangeLu
                val top = maxOf(target, strong)
                if (span <= width) {
                    top - strong
                } else {
                    top - width * (strong - loudness) / span - loudness
                }
            }
            BELOW -> {
                val threshold = strong - BELOW_THRESHOLD_LU
                if (loudness >= threshold) {
                    target - strong
                } else {
                    target - BELOW_THRESHOLD_LU - (threshold - loudness) / BELOW_RATIO - loudness
                }
            }
        }
    }

    companion object {
        const val RATIO_VALUE = 2.0
        const val BELOW_THRESHOLD_LU = 10.0
        const val BELOW_RATIO = 3.0
    }
}

/** 作品全体の弱い部分（400 ms ラウドネスの 5% 点）と強い部分（95% 点）のラウドネス（LUFS）。 */
data class LoudnessRange(val weakLufs: Double, val strongLufs: Double) {
    companion object {
        /** 作品をまだ解析していないときに使う、クラシックの一般的な値 */
        val INITIAL = LoudnessRange(weakLufs = -40.0, strongLufs = -16.0)
    }
}
