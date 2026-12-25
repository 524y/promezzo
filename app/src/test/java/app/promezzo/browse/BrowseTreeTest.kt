package app.promezzo.browse

import app.promezzo.library.Album
import app.promezzo.library.LibraryCatalog
import app.promezzo.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseTreeTest {

    private var nextId = 100L

    private fun album(key: String, artist: String, vararg titles: String, length: Long = 60_000) = Album(
        key = key, title = key, artist = artist,
        tracks = titles.mapIndexed { i, t ->
            Track(
                id = nextId++, uri = "u", title = t, artist = artist, composer = "Ludwig van Beethoven", album = key,
                albumId = 1, albumArtist = artist, discNumber = 1, trackNumber = i + 1, durationMs = length * (i + 1),
                mimeType = "audio/flac", bitrate = null, relativePath = "Music/$key/",
            )
        },
    )

    // キーには「|」「/」「%」「+」と日本語が入る
    private val a = album(
        "1|Music/交響曲 100%+/", "カラヤン",
        "Symphony No. 5, Op. 67: I. Allegro", "Symphony No. 5, Op. 67: II. Andante",
        "Symphony No. 6, Op. 68: I. Allegro", "Symphony No. 6, Op. 68: II. Andante",
    )
    private val b = album("2|Music/B/", "クライバー", "Symphony No. 5, Op. 67: I. Allegro", "Symphony No. 5, Op. 67: II. Andante", length = 90_000)

    private fun tree(vararg albums: Album) = BrowseTree(albums.toList(), LibraryCatalog.build(albums.toList()))

    private val tree = tree(a, b)

    private fun open(vararg titles: String): List<BrowseItem> =
        titles.fold(tree.children(BrowseTree.ROOT)!!) { items, title -> tree.children(items.single { it.title == title }.id)!! }

    @Test
    fun rootHasOnlyBrowsableTabs() {
        val tabs = open()
        assertEquals(listOf("作曲家", "アルバム"), tabs.map { it.title })
        assertTrue(tabs.none { it.playable })
    }

    @Test
    fun workWithSeveralPerformancesOpensPerformanceList() {
        val works = open("作曲家", "ベートーヴェン")
        assertEquals(2, works.size)
        val performances = open("作曲家", "ベートーヴェン", "Symphony No. 5, Op. 67")
        assertEquals(setOf("カラヤン", "クライバー"), performances.map { it.title }.toSet())
        val movements = open("作曲家", "ベートーヴェン", "Symphony No. 5, Op. 67", "クライバー")
        assertTrue(movements.all { it.playable })
        val selected = tree.select(movements[1].id) as BrowseSelection.InPerformance
        assertEquals(b.tracks, selected.performance.tracks)
        assertEquals(1, selected.index)
    }

    @Test
    fun workWithOnePerformanceOpensMovements() {
        val movements = open("作曲家", "ベートーヴェン", "Symphony No. 6, Op. 68")
        assertEquals(2, movements.size)
        val selected = tree.select(movements[1].id) as BrowseSelection.InPerformance
        assertEquals(a.tracks.subList(2, 4), selected.performance.tracks)
        assertEquals(1, selected.index)
    }

    @Test
    fun albumTrackSelectsWholeAlbum() {
        val tracks = open("アルバム", a.title)
        assertEquals(4, tracks.size)
        assertEquals(2, tracks.map { it.group }.distinct().size)
        assertEquals(BrowseSelection.InAlbum(a, 2), tree.select(tracks[2].id))
    }

    @Test
    fun everyListedItemCanBeLookedUp() {
        fun check(items: List<BrowseItem>) {
            for (item in items) {
                assertNull("数字だけの ID は再生キューの曲と区別できない", item.id.toLongOrNull())
                assertEquals(item.id, tree.item(item.id)?.id)
                assertEquals(item.playable, BrowseTree.isTrackId(item.id))
                if (item.playable) assertNotNull(tree.select(item.id)) else check(tree.children(item.id)!!)
            }
        }
        check(tree.children(BrowseTree.ROOT)!!)
    }

    @Test
    fun staleTrackIdNeverSelectsAnotherTrack() {
        val id = open("アルバム", a.title)[2].id
        val shorter = a.copy(tracks = a.tracks.drop(1))
        assertEquals(BrowseSelection.InAlbum(shorter, 1), tree(shorter, b).select(id))
        assertNull(tree(b).select(id))
    }

    @Test
    fun unknownIdsReturnNull() {
        for (id in listOf("", "123", "album/none", "work/%", "track/x", "track/1", "movement/", "other/1")) {
            assertNull(id, tree.children(id))
            assertNull(id, tree.item(id))
            assertNull(id, tree.select(id))
        }
        assertFalse(BrowseTree.isTrackId("123"))
    }

    @Test
    fun emptyLibraryShowsMessage() {
        val message = tree().children(BrowseTree.ALBUMS)!!.single()
        assertFalse(message.playable)
        assertEquals(emptyList<BrowseItem>(), tree().children(message.id))
    }
}
