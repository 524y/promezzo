package app.promezzo.ui

import java.util.Locale

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
}

/** dB の値を「+6.0 dB」の形式にする。 */
fun formatDb(db: Double): String {
    // -0.0 を「-0.0 dB」と表示しないよう、0 にそろえる
    val rounded = (Math.round(db * 10) / 10.0).let { if (it == 0.0) 0.0 else it }
    return (if (rounded > 0) "+" else "") + String.format(Locale.ROOT, "%.1f dB", rounded)
}

/** ラウドネスを「-23.4 LUFS」の形式にする。 */
fun formatLufs(lufs: Double): String = String.format(Locale.ROOT, "%.1f LUFS", lufs)
