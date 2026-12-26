package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AlbumRowsTest {

    private fun album(vararg titles: String) = Album(
        key = "a", title = "Album", artist = null,
        tracks = titles.mapIndexed { i, t ->
            Track(
                id = i + 1L, uri = "u", title = t, artist = null, composer = "Beethoven", album = "Album", albumId = 1,
                albumArtist = null, discNumber = 1, trackNumber = i + 1, durationMs = 60_000, mimeType = null,
                bitrate = null, relativePath = "Music/A/",
            )
        },
    )

    private fun rows(album: Album) = AlbumRows.build(album, LibraryCatalog.build(listOf(album), Locale.JAPANESE).segmentsByAlbum.getValue(album.key))

    private val symphonies = rows(
        album(
            "Symphony No. 5, Op. 67: I. Allegro", "Symphony No. 5, Op. 67: II. Andante",
            "Symphony No. 6, Op. 68: I. Allegro", "Symphony No. 6, Op. 68: II. Andante", "Symphony No. 6, Op. 68: III. Allegro",
            "Symphony No. 6, Op. 68: IV. Allegro", "Symphony No. 6, Op. 68: V. Allegretto",
        ),
    )

    @Test
    fun build_putsHeadingBeforeEachWork() {
        val kinds = symphonies.map {
            when (it) {
                AlbumRow.Header -> "header"
                is AlbumRow.Heading -> "work"
                is AlbumRow.Song -> "${it.index}"
            }
        }
        assertEquals(listOf("header", "work", "0", "1", "work", "2", "3", "4", "5", "6"), kinds)
    }

    @Test
    fun scrollIndex_startsFromTheHeadingWhenItIsNear() {
        assertEquals(1, AlbumRows.scrollIndex(symphonies, 1))
        assertEquals(4, AlbumRows.scrollIndex(symphonies, 3))
        assertEquals(4, AlbumRows.scrollIndex(symphonies, 5))
    }

    @Test
    fun scrollIndex_startsFromThePreviousTrackWhenTheHeadingIsFar() {
        assertEquals(7, AlbumRows.scrollIndex(symphonies, 6))
        assertEquals(8, AlbumRows.scrollIndex(symphonies, 7))
    }

    @Test
    fun scrollIndex_isTopWithoutTrack() {
        assertEquals(0, AlbumRows.scrollIndex(symphonies, null))
        assertEquals(0, AlbumRows.scrollIndex(symphonies, 99))
    }

    @Test
    fun scrollIndex_withoutHeadings() {
        val album = album("A", "B", "C")
        val rows = AlbumRows.build(album, emptyList())
        assertEquals(4, rows.size)
        assertEquals(0, AlbumRows.scrollIndex(rows, 1))
        assertEquals(2, AlbumRows.scrollIndex(rows, 3))
    }
}
