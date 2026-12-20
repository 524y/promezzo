package app.promezzo.dsp

/**
 * 音量上限の保護の強さ。処理後の 400 ms ラウドネスが「プリセットの目標 + [aboveTargetLu]」を超えないよう、
 * ゲインを下げる（元の音量より下げるのはこの処理だけ）。
 *
 * 弱音を持ち上げるために端末の音量を上げて聴くと、元から大きい部分（強奏）が大きくなりすぎる。それを防ぐ。
 */
enum class VolumeCeiling(val label: String, val aboveTargetLu: Double?) {
    /** 上限なし（リミッターで -1 dBFS を超えないようにするだけ）。 */
    OFF("なし", null),

    /** 目標より 10 LU 大きい音を上限にする。強奏の頂点だけを抑える。 */
    LOOSE("+10 LU", 10.0),

    /** 目標より 6 LU 大きい音を上限にする。強弱の差をさらに縮める。 */
    TIGHT("+6 LU", 6.0),
    ;

    /** 上限のラウドネス（LUFS）。上限なしなら null。 */
    fun ceilingLufs(params: AgcParams): Double? = aboveTargetLu?.let { params.targetLufs + it }
}
