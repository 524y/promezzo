package app.promezzo.dsp

/**
 * 事前解析で、短い強音（単発の和音など）の手前でゲインをどれだけ下げておくか。
 *
 * [preLowerRatio] は、短い強音のために必要な分のうち、前もって下げる割合。残りはリミッターが抑える。
 * 数秒以上続く強音は、どの設定でも手前から下げておく。
 */
enum class AccentHandling(val label: String, val preLowerRatio: Double) {
    /** 短い強音は下げない。驚かせる効果が残り、直前の弱音も小さくならない。 */
    KEEP("残す", 0.0),

    /** 必要な分の半分だけ前もって下げる。 */
    BALANCED("折衷", 0.5),

    /** 短い強音も、必要な分をすべて前もって下げる。 */
    PRE_LOWER("前もって下げる", 1.0),
}
