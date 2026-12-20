package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LibraryGroupingTest {

    private fun track(
        id: Long,
        title: String,
        album: String = "Album",
        albumId: Long = 1,
        path: String = "Music/A/",
        disc: Int = 1,
        no: Int = id.toInt(),
        artist: String? = "Artist",
        albumArtist: String? = null,
    ) = Track(
        id = id, uri = "content://media/$id", title = title, artist = artist, composer = null,
        album = album, albumId = albumId, albumArtist = albumArtist, discNumber = disc, trackNumber = no,
        durationMs = 1000, mimeType = "audio/flac", bitrate = null, relativePath = path,
    )

    @Test
    fun isMusic_excludesNotificationFolders() {
        assertEquals(false, LibraryGrouping.isMusic(track(1, "Ping", path = "Notifications/")))
        assertEquals(false, LibraryGrouping.isMusic(track(2, "Knock", path = "Notifications/Slack/")))
        assertEquals(true, LibraryGrouping.isMusic(track(3, "Mars", path = "Music/flac/Holst/")))
    }

    @Test
    fun parseLeadingInt_readsNumberBeforeSlash() {
        assertEquals(3, LibraryGrouping.parseLeadingInt("3/12"))
        assertEquals(7, LibraryGrouping.parseLeadingInt(" 7"))
        assertNull(LibraryGrouping.parseLeadingInt(""))
        assertNull(LibraryGrouping.parseLeadingInt("A"))
        assertNull(LibraryGrouping.parseLeadingInt(null))
    }

    @Test
    fun splitLegacyTrack_separatesDiscFromTrack() {
        assertEquals(1 to 5, LibraryGrouping.splitLegacyTrack(5))
        assertEquals(2 to 3, LibraryGrouping.splitLegacyTrack(2003))
    }

    @Test
    fun tracksAreOrderedByDiscThenTrack() {
        val album = LibraryGrouping.groupIntoAlbums(
            listOf(
                track(1, "II", disc = 2, no = 1),
                track(2, "III", disc = 2, no = 2),
                track(3, "I-b", disc = 1, no = 2),
                track(4, "I-a", disc = 1, no = 1),
            ),
            Locale.ROOT,
        ).single()
        assertEquals(listOf("I-a", "I-b", "II", "III"), album.tracks.map { it.title })
    }

    @Test
    fun sameAlbumTitleInDifferentFoldersIsKeptSeparate() {
        // MediaStore は同名アルバムに同じ album_id を割り当てるので、フォルダで区別する
        val albums = LibraryGrouping.groupIntoAlbums(
            listOf(
                track(1, "I", album = "Symphony No. 5", path = "Music/Kleiber/"),
                track(2, "I", album = "Symphony No. 5", path = "Music/Furtwangler/"),
            ),
            Locale.ROOT,
        )
        assertEquals(2, albums.size)
    }

    @Test
    fun albumArtistFallsBackToCommonTrackArtist() {
        val single = LibraryGrouping.groupIntoAlbums(listOf(track(1, "a"), track(2, "b")), Locale.ROOT).single()
        assertEquals("Artist", single.artist)

        val mixed = LibraryGrouping.groupIntoAlbums(
            listOf(track(1, "a", artist = "X"), track(2, "b", artist = "Y")),
            Locale.ROOT,
        ).single()
        assertNull(mixed.artist)

        val tagged = LibraryGrouping.groupIntoAlbums(
            listOf(track(1, "a", albumArtist = "Orchestra")),
            Locale.ROOT,
        ).single()
        assertEquals("Orchestra", tagged.artist)
    }

    @Test
    fun albumsAreSortedByTitle() {
        val albums = LibraryGrouping.groupIntoAlbums(
            listOf(
                track(1, "x", album = "Mahler", albumId = 2, path = "M/"),
                track(2, "x", album = "Bach", albumId = 1, path = "B/"),
            ),
            Locale.ROOT,
        )
        assertEquals(listOf("Bach", "Mahler"), albums.map { it.title })
    }
}
