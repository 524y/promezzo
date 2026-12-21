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
 * [complete] が false の曲線は解析が済んだ部分までしかなく、その先はリアルタイム AGC を使う。
 * [provisional] が true の曲線は、作品全体の解析が済んでいないので、選んだ方法の代わりに [GainMethod.TARGET] で計算した仮のもの。
 */
class GainCurve(val gainsDb: FloatArray, val complete: Boolean, val provisional: Boolean = false)
