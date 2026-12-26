package app.promezzo.library

import java.util.Locale

/** 音源の種類（形式・量子化ビット数・サンプリング周波数）を表示用の文字列にする。 */
object AudioFormatLabel {

    /** 形式の名前。M4A は ALAC（可逆）と AAC（非可逆）を区別できないので、ビットレートで推定する。 */
    fun codec(mimeType: String?, bitrate: Int?): String? {
        val mime = mimeType?.lowercase(Locale.ROOT) ?: return null
        return when (mime) {
            "audio/flac", "audio/x-flac" -> "FLAC"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "WAV"
            "audio/aiff", "audio/x-aiff" -> "AIFF"
            "audio/alac" -> "ALAC"
            "audio/aac", "audio/mp4a-latm" -> "AAC"
            "audio/mp4", "audio/x-m4a", "audio/m4a" ->
                if (bitrate != null && bitrate >= LOSSLESS_BITRATE_THRESHOLD) "ALAC" else "AAC"
            "audio/mpeg", "audio/mp3" -> "MP3"
            "audio/ogg", "application/ogg", "audio/vorbis" -> "Ogg"
            "audio/opus" -> "Opus"
            else -> mime.substringAfter('/').removePrefix("x-").uppercase(Locale.ROOT)
        }
    }

    fun isLossless(codec: String?): Boolean = codec in setOf("FLAC", "WAV", "AIFF", "ALAC")

    /** ハイレゾ（量子化ビット数が 16 より大きいか、サンプリング周波数が 48 kHz より高い）かどうか。 */
    fun isHiRes(track: Track): Boolean =
        (track.bitsPerSample ?: 0) > 16 || (track.sampleRate ?: 0) > 48000

    /**
     * 1 曲の表示用の文字列。例：「FLAC 24bit/96kHz」「AAC 256kbps」。
     * 可逆形式でサンプリング周波数がわからない（Android 13）ときは、ビットレートを付ける。
     */
    fun of(track: Track): String? {
        val codec = codec(track.mimeType, track.bitrate) ?: return null
        val parts = mutableListOf(codec)
        if (isLossless(codec) && track.sampleRate != null) {
            val rate = formatKhz(track.sampleRate)
            parts += track.bitsPerSample?.let { "${it}bit/$rate" } ?: rate
        } else if (track.bitrate != null) {
            parts += "${track.bitrate / 1000}kbps"
        }
        return parts.joinToString(" ")
    }

    /** 複数の曲の音源の種類。[more] は、[labels] のほかにも種類があるか */
    data class Summary(val labels: List<String>, val more: Boolean = false)

    /** アルバムの音源の種類。曲によって違う場合は 2 種類まで。 */
    fun summary(tracks: List<Track>): Summary? {
        val labels = tracks.mapNotNull { of(it) }.distinct()
        if (labels.isEmpty()) return null
        // ビットレートだけが違う場合（Android 13 の可逆形式や非可逆形式）は、形式の名前だけにまとめる
        val codecs = tracks.mapNotNull { codec(it.mimeType, it.bitrate) }.distinct()
        val sameFormat = tracks.map { it.sampleRate to it.bitsPerSample }.distinct().size == 1
        return when {
            labels.size == 1 -> Summary(labels)
            codecs.size == 1 && sameFormat && tracks.first().sampleRate == null -> Summary(codecs)
            else -> Summary(labels.take(2), more = labels.size > 2)
        }
    }

    private fun formatKhz(hz: Int): String {
        val khz = hz / 1000.0
        return if (hz % 1000 == 0) "${hz / 1000}kHz" else String.format(Locale.ROOT, "%.1fkHz", khz)
    }

    /** これ以上のビットレートの M4A は ALAC とみなす（AAC は通常 320 kbps 以下）。 */
    private const val LOSSLESS_BITRATE_THRESHOLD = 500_000
}
