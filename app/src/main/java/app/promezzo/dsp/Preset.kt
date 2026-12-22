package app.promezzo.dsp

/** ゲインの計算に使う、プリセットごとの値。 */
data class GainParams(
    /** 持ち上げた後の目標ラウドネス（LUFS）。 */
    val targetLufs: Double,
    /** 持ち上げる量の上限（dB）。 */
    val maxBoostDb: Double,
    /** 作品の弱い部分〜強い部分をそろえる幅（LU）。[LoudnessRange.gainDb] で使う。 */
    val rangeLu: Double = 12.0,
)

/** 聴く場面に合わせた処理の強さ。画面では処理の強さ 1〜4 として選ぶ（[ProcessingLevel]）。 */
enum class Preset(val label: String, val params: GainParams) {
    /** 1：静かな室内。弱音を少しだけ持ち上げる。 */
    HOME("自宅", GainParams(targetLufs = -23.0, maxBoostDb = 6.0, rangeLu = 20.0)),

    /** 2：カフェなど、話し声や BGM がある室内。自宅と歩行の中間の強さ。 */
    MID("カフェ", GainParams(targetLufs = -20.5, maxBoostDb = 9.0, rangeLu = 16.0)),

    /** 3：屋外を歩きながら。 */
    WALK("歩行", GainParams(targetLufs = -18.0, maxBoostDb = 12.0, rangeLu = 12.0)),

    /** 4：電車の中など騒音の大きい場所。弱音を大きく持ち上げる。 */
    TRAIN("電車", GainParams(targetLufs = -16.0, maxBoostDb = 18.0, rangeLu = 8.0)),
}

/**
 * 処理の強さ 0〜4。0 は処理なし（A/B 切替の B）、1〜4 は [Preset] の順。
 *
 * 設定は従来どおり「処理あり/なし」と「プリセット」で持ち、0 にしてもプリセットは残す
 * （0 から戻すときに前の強さに戻せるように）。
 */
object ProcessingLevel {
    const val OFF = 0
    val MAX: Int get() = Preset.entries.size
    val all: IntRange get() = OFF..MAX

    fun of(enabled: Boolean, preset: Preset): Int = if (enabled) preset.ordinal + 1 else OFF

    /** 段階のプリセット。0 は null。 */
    fun presetOf(level: Int): Preset? = if (level == OFF) null else Preset.entries[level - 1]

    /** 場面の名前（0 は「オフ」）。 */
    fun label(level: Int): String = presetOf(level)?.label ?: "オフ"
}
