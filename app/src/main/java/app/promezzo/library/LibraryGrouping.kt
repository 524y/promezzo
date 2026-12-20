package app.promezzo.library

import java.text.Collator
import java.util.Locale

object LibraryGrouping {

    /**
     * "3/12" や "3" の先頭の整数を返す。数値がなければ null。
     * MediaStore の CD_TRACK_NUMBER と DISC_NUMBER はこの形式の文字列になっている。
     */
    fun parseLeadingInt(value: String?): Int? {
        if (value == null) return null
        val digits = value.trim().takeWhile { it.isDigit() }
        return digits.toIntOrNull()
    }

    /**
     * MediaStore の TRACK 列（ディスク番号 × 1000 ＋ トラック番号）を (ディスク, トラック) に分解する。
     * CD_TRACK_NUMBER と DISC_NUMBER が空のときに使う。
     */
    fun splitLegacyTrack(track: Int): Pair<Int, Int> {
        if (track < 1000) return 1 to track
        return track / 1000 to track % 1000
    }

    /** 音楽ではないフォルダ（通知音・着信音・アラーム音）。MediaStore の IS_MUSIC が付いていることがある */
    private val NON_MUSIC_FOLDERS = setOf("notifications", "ringtones", "alarms")

    /** 一覧に出す曲か。通知音などのフォルダ（とその下のフォルダ）の曲は除く。 */
    fun isMusic(track: Track): Boolean {
        val top = track.relativePath.orEmpty().trim('/').substringBefore('/').lowercase()
        return top !in NON_MUSIC_FOLDERS
    }

    /**
     * 曲をアルバムにまとめる。
     *
     * MediaStore の album_id はアルバム名が同じなら別のフォルダの録音でも同じ値になる。
     * クラシックでは「交響曲第5番」のような同名アルバムが多いため、フォルダも合わせてキーにする。
     */
    fun groupIntoAlbums(tracks: List<Track>, locale: Locale = Locale.getDefault()): List<Album> {
        val collator = Collator.getInstance(locale)
        return tracks
            .groupBy { "${it.albumId}|${it.relativePath.orEmpty()}" }
            .map { (key, albumTracks) ->
                val sorted = albumTracks.sortedWith(
                    compareBy<Track>({ it.discNumber }, { it.trackNumber })
                        .thenBy(collator) { it.title },
                )
                val first = sorted.first()
                Album(
                    key = key,
                    title = first.album,
                    artist = first.albumArtist ?: commonArtist(sorted),
                    tracks = sorted,
                )
            }
            .sortedWith(compareBy(collator) { it.title })
    }

    private fun commonArtist(tracks: List<Track>): String? =
        tracks.mapNotNull { it.artist }.distinct().singleOrNull()
}
