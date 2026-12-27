package app.promezzo.browse

import app.promezzo.library.Album
import app.promezzo.library.JapaneseText
import app.promezzo.library.LibraryCatalog
import app.promezzo.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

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

    private fun tree(vararg albums: Album) = BrowseTree(albums.toList(), LibraryCatalog.build(albums.toList(), Locale.JAPANESE), JapaneseText)

    private val tree = tree(a, b)

    private fun open(vararg titles: String): List<BrowseItem> =
        titles.fold(tree.children(BrowseTree.ROOT)!!) { items, title -> tree.children(items.single { it.title == title }.id)!! }

    @Test
    fun rootHasOnlyBrowsableTabs() {
        val tabs = open()
        assertEquals(listOf("作曲家", "アルバム", "ジャンル"), tabs.map { it.title })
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
    fun genreOpensAlbumsWithThatKind() {
        val mixed = album("Mixed", "セル", "Symphony No. 7, Op. 92: I. Poco sostenuto", "Egmont Overture, Op. 84")
        val pops = album("Hits", "歌手", "Track 1", "Track 2")
        val tree = tree(a, mixed, pops)
        val kinds = tree.children(BrowseTree.GENRES)!!
        assertEquals(listOf("交響曲" to "2 枚", "管弦楽曲" to "1 枚", "その他" to "1 枚"), kinds.map { it.title to it.subtitle })
        val albums = kinds.map { kind -> tree.children(kind.id)!!.map { it.title } }
        assertEquals(listOf(listOf(a.title, "Mixed"), listOf("Mixed"), listOf("Hits")), albums)
        // 選んだ曲種の曲だけでなく、アルバム全体を再生キューにする
        val track = tree.children(tree.children(kinds[1].id)!!.single().id)!![0]
        assertEquals(BrowseSelection.InAlbum(mixed, 0), tree.select(track.id))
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

    /** 下の階層まで開いて、どの一覧も上限以内で、すべての曲を 1 回ずつ選べることを確かめる。 */
    private fun openAll(tree: BrowseTree, id: String): List<BrowseItem> {
        val items = tree.children(id)!!
        assertTrue("$id：${items.size} 件", items.size <= BrowseTree.MAX_ITEMS)
        return items.flatMap { item ->
            assertEquals(item.id, tree.item(item.id)?.id)
            if (item.playable) listOf(item) else openAll(tree, item.id)
        }
    }

    @Test
    fun longListsAreSplitWithoutLosingItems() {
        for (count in listOf(20, 21, 45, 400, 401)) {
            val albums = List(count) { album("%03d".format(it), "カラヤン", "Symphony No. 5, Op. 67: I. Allegro") }
            val tree = tree(*albums.toTypedArray())
            val tracks = openAll(tree, BrowseTree.ALBUMS).map { (tree.select(it.id) as BrowseSelection.InAlbum).album }
            assertEquals(albums, tracks)
        }
    }

    @Test
    fun listWithinLimitIsNotSplit() {
        val albums = List(20) { album("$it", "カラヤン", "A") }
        assertEquals(albums.map { it.title }, tree(*albums.toTypedArray()).children(BrowseTree.ALBUMS)!!.map { it.title })
    }

    @Test
    fun rangeTitlesDifferFromNeighbors() {
        val titles = ('A'..'J').map { "$it" } + "Mozart: Piano" + "Mozart: Requiem" + ('N'..'X').map { "$it" }
        val albums = titles.map { album(it, "カラヤン", "A") }
        val ranges = tree(*albums.toTypedArray()).children(BrowseTree.ALBUMS)!!
        // 23 件を 11 件と 12 件に分ける。境目は Mozart: Piano と Mozart: Requiem
        assertEquals(listOf("A〜Mozart: P", "Mozart: R〜X"), ranges.map { it.title })
        assertEquals("A 〜 Mozart: Piano", ranges[0].subtitle)
    }

    @Test
    fun longAlbumIsSplitByTrackNumber() {
        val long = album("L", "グールド", *Array(32) { "Goldberg Variations, BWV 988: Var. $it" })
        val tree = tree(long)
        val ranges = tree.children(tree.children(BrowseTree.ALBUMS)!!.single().id)!!
        assertEquals(listOf("1〜16 曲目", "17〜32 曲目"), ranges.map { it.title })
        // 範囲の中の曲を選んでも、再生キューはアルバム全体になる
        assertEquals(BrowseSelection.InAlbum(long, 16), tree.select(tree.children(ranges[1].id)!!.first().id))
        openAll(tree, BrowseTree.COMPOSERS)
    }

    @Test
    fun staleRangeReturnsNull() {
        for (id in listOf("range/0-30/albums", "range/2-1/albums", "range/0-1/none", "range/x/albums", "range/0-99999999999/albums", "range/")) {
            assertNull(id, tree.children(id))
            assertNull(id, tree.item(id))
        }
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
