package app.promezzo.dsp

/**
 * 1 曲の事前解析の結果（100 ms ごとのエネルギー）。
 *
 * 解析は曲の先頭から進めるので、途中の結果（[complete] が false）も使う。
 */
class LoudnessProfile(val energies: FloatArray, val complete: Boolean)

/**
 * 1 曲のゲイン曲線（100 ms ごとの dB）。
 *
 * [complete] が false の曲線は解析が済んだ部分までしかなく、その先は解析が進むまで再生を待つ（[CurveHold]）。
 * [stage] は、計算に使った作品全体の弱い部分と強い部分がどの段階の値か。
 * [overBoost] は、ブースト過大の箇所のブロックの番号（表示用。[GainPlanner]）。
 */
class GainCurve(
    val gainsDb: FloatArray,
    val complete: Boolean,
    val stage: RangeStage? = null,
    val overBoost: List<Int> = emptyList(),
)
