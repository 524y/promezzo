package app.promezzo.dsp

/** 聴く場面に合わせた AGC の強さ。 */
enum class Preset(val label: String, val params: AgcParams) {
    /** 静かな室内。弱音を少しだけ持ち上げる。 */
    HOME("自宅", AgcParams(targetLufs = -23.0, maxBoostDb = 6.0)),

    /** 屋外を歩きながら。 */
    WALK("歩行", AgcParams(targetLufs = -18.0, maxBoostDb = 12.0)),

    /** 電車の中など騒音の大きい場所。弱音を大きく持ち上げる。 */
    TRAIN("電車", AgcParams(targetLufs = -16.0, maxBoostDb = 18.0)),
}
