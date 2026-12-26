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

/** 処理の強さ。画面では「Low」「High」として選ぶ（[ProcessingLevel]）。 */
enum class Preset(val label: String, val params: GainParams) {
    /** 弱音をほどほどに持ち上げ、強弱の差を残す。 */
    LOW("Low", GainParams(targetLufs = -19.0, maxBoostDb = 11.0, rangeLu = 14.0)),

    /** 騒音の大きい場所でも聞こえるように、弱音を大きく持ち上げる。 */
    HIGH("High", GainParams(targetLufs = -16.0, maxBoostDb = 18.0, rangeLu = 8.0)),
    ;

    companion object {
        /** 保存した名前のプリセット。4 段階だったときの名前は、値の近いほうに読み替える。 */
        fun fromStoredName(name: String?): Preset = when (name) {
            HIGH.name, "TRAIN" -> HIGH
            else -> LOW // LOW、以前の HOME・MID・WALK、未保存
        }
    }
}

/**
 * 処理の強さの段階：0 OFF（処理なし、A/B 切替の B）、1 Low、2 High（[Preset] の順）。
 *
 * 設定は「処理あり/なし」と「プリセット」で持ち、OFF にしてもプリセットは残す。
 */
object ProcessingLevel {
    const val OFF = 0
    val MAX: Int get() = Preset.entries.size
    val all: IntRange get() = OFF..MAX

    fun of(enabled: Boolean, preset: Preset): Int = if (enabled) preset.ordinal + 1 else OFF

    /** 段階のプリセット。OFF は null。 */
    fun presetOf(level: Int): Preset? = if (level == OFF) null else Preset.entries[level - 1]

    /** 1 つのボタンで切り替えるときの次の段階。最後の段階の次は OFF に戻る。 */
    fun next(level: Int): Int = if (level >= MAX) OFF else level + 1

    /** 画面に表示する名前。 */
    fun label(level: Int): String = presetOf(level)?.label ?: "OFF"
}
