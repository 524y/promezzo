package app.promezzo.dsp

/**
 * ブースト過大の箇所（ブーストした結果、作品の強い部分より大きくなる箇所。[GainPlanner]）で、超えた分をどれだけ下げるか。
 *
 * [lowerRatio] は、超えた分のうち下げる割合。下げる速さに制限があるので、手前の数秒も下がる。
 * ブースト過大の箇所とその前後以外のゲインは、どの設定でも同じ。
 */
enum class AccentHandling(val label: String, val lowerRatio: Double) {
    /** 超えた分を下げない。直前の弱音も小さくならない。 */
    KEEP("残す", 0.0),

    /** 超えた分の半分を下げる。 */
    BALANCED("折衷", 0.5),

    /** 超えた分をすべて下げる。 */
    PRE_LOWER("前もって下げる", 1.0),
}
