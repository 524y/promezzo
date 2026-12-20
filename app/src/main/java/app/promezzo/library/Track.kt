package app.promezzo.library

/** 端末内の 1 曲（1 楽章）。Android の型に依存しないので JVM の単体テストで扱える。 */
data class Track(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String?,
    val composer: String?,
    val album: String,
    val albumId: Long,
    val albumArtist: String?,
    val discNumber: Int,
    val trackNumber: Int,
    val durationMs: Long,
    val mimeType: String?,
    val bitrate: Int?,
    val relativePath: String?,
)

/** 再生の単位にするアルバム。tracks はディスク番号・トラック番号の順に並ぶ。 */
data class Album(
    val key: String,
    val title: String,
    val artist: String?,
    val tracks: List<Track>,
) {
    val durationMs: Long get() = tracks.sumOf { it.durationMs }
}
