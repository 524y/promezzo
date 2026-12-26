package app.promezzo.library

/** アルバムの画面の 1 行。 */
sealed interface AlbumRow {
    /** アルバムアート、アルバム名、ボタン */
    data object Header : AlbumRow

    /** 作品の見出し */
    data class Heading(val work: Performance) : AlbumRow

    /** 曲。[index] はアルバムの中の位置 */
    data class Song(val index: Int, val track: Track) : AlbumRow
}

/** アルバムの画面の行の並びと、曲まで移動するときのスクロール位置。 */
object AlbumRows {

    /** 曲より何行前までなら、作品の見出しから表示するか。これより多いと、画面が狭いときに曲が見えないことがある */
    private const val MAX_ROWS_FROM_HEADING = 3

    /** @param works アルバムの作品の区切り。見出しが必要ないアルバム（[showsHeadings]）では、曲だけを並べる */
    fun build(album: Album, works: List<Performance>): List<AlbumRow> {
        // 曲の ID から、その曲で始まる作品
        val starts = if (works.showsHeadings()) works.associateBy { it.tracks.first().id } else emptyMap()
        return listOf(AlbumRow.Header) + album.tracks.flatMapIndexed { i, track ->
            listOfNotNull(starts[track.id]?.let { AlbumRow.Heading(it) }, AlbumRow.Song(i, track))
        }
    }

    /**
     * [trackId] の曲が見えるように、画面の一番上に表示する行。曲の作品の見出しが近くにあればその見出し、なければ曲の 1 つ前の行にする。
     * 曲の指定がない、または曲がアルバムにないときは、先頭の行。
     */
    fun scrollIndex(rows: List<AlbumRow>, trackId: Long?): Int {
        val song = rows.indexOfFirst { it is AlbumRow.Song && it.track.id == trackId }
        if (song < 0) return 0
        val nearest = (song - 1 downTo (song - MAX_ROWS_FROM_HEADING).coerceAtLeast(0)).firstOrNull { rows[it] is AlbumRow.Heading }
        return nearest ?: (song - 1)
    }
}
