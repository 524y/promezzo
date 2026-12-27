package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LibraryCatalogTest {

    private var nextId = 1L

    private fun album(
        key: String,
        titles: List<String>,
        composer: String? = null,
        artist: String? = null,
        durations: List<Long> = titles.indices.map { 60_000L * (it + 1) },
        sampleRate: Int? = 44100,
        bits: Int? = 16,
    ) = Album(
        key = key, title = key, artist = artist,
        tracks = titles.mapIndexed { i, t ->
            Track(
                id = nextId++, uri = "u", title = t, artist = artist, composer = composer, album = key, albumId = 1,
                albumArtist = null, discNumber = 1, trackNumber = i + 1, durationMs = durations[i], mimeType = "audio/flac",
                bitrate = null, relativePath = "Music/$key/", sampleRate = sampleRate, bitsPerSample = bits,
            )
        },
    )

    @Test
    fun mergesSameWorkAcrossAlbumsAndLanguages() {
        val a = album("A", listOf("Symphony #5 In C Minor, Op. 67 - 1. Allegro", "Symphony #5 In C Minor, Op. 67 - 2. Andante"),
            composer = "Ludwig van Beethoven", artist = "Karajan")
        val b = album("B", listOf("交響曲第5番 ハ短調 作品67 第1楽章", "交響曲第5番 ハ短調 作品67 第2楽章"), artist = "ベートーヴェン",
            durations = listOf(500_000, 560_000))
        val c = album("C", listOf("Symphony No. 6 in F, Op. 68: I. Allegro", "Symphony No. 6 in F, Op. 68: II. Andante"),
            composer = "Beethoven")
        val catalog = LibraryCatalog.build(listOf(a, b, c), Locale.JAPANESE)
        val works = catalog.composers.single().works
        assertEquals(2, works.size)
        assertEquals(setOf("A", "B"), works.first { it.title.contains("5") }.performances.map { it.album.key }.toSet())
    }

    @Test
    fun sameWork_ignoresArticleAndKatakanaHyphen() {
        assertTrue(LibraryCatalog.sameWork("Grand Canyon Suite", "The Grand Canyon Suite"))
        assertTrue(LibraryCatalog.sameWork("なき王女のためのパヴァ-ヌ", "なき王女のためのパヴァーヌ"))
        assertFalse(LibraryCatalog.sameWork("Grand Canyon Suite", "Mississippi Suite"))
    }

    @Test
    fun excerptsAreNotTheWork() {
        assertFalse(LibraryCatalog.sameWork("Ode to Ludwig (based on Ode to Joy from Symphony No. 9)", "交響曲第9番 ニ短調 作品125"))
        assertFalse(LibraryCatalog.sameWork("「アルルの女」 第1組曲", "「カルメン」 第1組曲"))
        assertTrue(LibraryCatalog.sameWork("ヴァイオリン協奏曲 ニ長調 作品35", "Violin Concerto in D, Op. 35"))
    }

    @Test
    fun infersComposerFromSameCatalogNumberInAnotherAlbum() {
        val known = album("K", listOf("Beethoven: Symphony #5 In C Minor, Op. 67 - 1. Allegro"), composer = "Beethoven")
        val unknown = album("U", listOf("Symphonie No. 5 c-Moll, Op. 67: I. Allegro con brio", "Symphonie No. 5 c-Moll, Op. 67: II. Andante"),
            artist = "Berliner Philharmoniker")
        val catalog = LibraryCatalog.build(listOf(known, unknown), Locale.JAPANESE)
        assertEquals(1, catalog.composers.size)
        assertEquals(2, catalog.composers.single().works.single().performances.size)
    }

    @Test
    fun duplicateRecordingsAreShownOncePreferringHiRes() {
        val titles = listOf("Symphony No. 9 in E Minor, Op.95: I. Adagio", "Symphony No. 9 in E Minor, Op.95: II. Largo")
        val cd = album("CD", titles, composer = "Dvorak", durations = listOf(600_000, 720_000))
        val hd = album("HD", titles, composer = "Dvorak", durations = listOf(600_900, 719_500), sampleRate = 96000, bits = 24)
        val catalog = LibraryCatalog.build(listOf(cd, hd), Locale.JAPANESE)
        assertEquals(listOf("HD"), catalog.composers.single().works.single().performances.map { it.album.key })
        // アルバムの作品の区切りは両方とも残る
        assertEquals(setOf("CD", "HD"), catalog.segmentsByAlbum.keys)
    }

    @Test
    fun unknownComposerIsLastAndWorkIdsFollowSegments() {
        val pop = album("Pop", listOf("Love me do", "Please please me", "From me to you"), artist = "The Beatles")
        val classic = album("Planets", listOf("Mars", "Venus", "Mercury"), composer = "Gustav Holst")
        val catalog = LibraryCatalog.build(listOf(pop, classic), Locale.JAPANESE)
        assertEquals(listOf("ホルスト", null), catalog.composers.map { it.composer?.displayName })
        val ids = catalog.workIds(classic)
        assertEquals(1, ids.distinct().size)
    }

    @Test
    fun composerNamesAndOrderFollowLanguage() {
        val albums = listOf("Richard Strauss", "Antonin Dvorak", "Johann Sebastian Bach", "Nobody Known")
            .mapIndexed { i, composer -> album("$i", listOf("Piece $i"), composer = composer) }
        fun names(locale: Locale) = LibraryCatalog.build(albums, locale).composers.map { it.composer?.displayName }
        assertEquals(listOf("Bach", "Dvořák", "Nobody Known", "Strauss, Richard"), names(Locale.ENGLISH))
        assertEquals(setOf("バッハ", "ドヴォルザーク", "Nobody Known", "リヒャルト・シュトラウス"), names(Locale.JAPANESE).toSet())
        // 言語が変わっても、開いている画面と再生キューが同じものを指すよう、ID は変えない
        fun ids(locale: Locale) = LibraryCatalog.build(albums, locale).composers.flatMap { c -> c.works.map { Triple(c.key, it.key, it.performances.single().id) } }.toSet()
        assertEquals(ids(Locale.ENGLISH), ids(Locale.JAPANESE))
    }

    @Test
    fun workKeyDoesNotDependOnAlbumOrder() {
        val albums = listOf("運命", "Fifth").map { album(it, listOf("Symphony No. 5, Op. 67"), composer = "Beethoven") }
        fun key(list: List<Album>) = LibraryCatalog.build(list, Locale.ENGLISH).composers.single().works.single().key
        assertEquals(key(albums), key(albums.reversed()))
    }

    @Test
    fun workTitleFollowsLanguage() {
        val french = "Symphonie no 9 en ré mineur op. 125"
        val german = "Symphonie Nr. 9 d-Moll op. 125"
        val english = "Symphony No. 9 in D minor, Op. 125"
        val japanese = "交響曲第9番 ニ短調 作品125"
        fun title(locale: Locale, vararg titles: String): String {
            val albums = titles.mapIndexed { i, t -> album("$i", listOf(t), composer = "Beethoven") }
            return LibraryCatalog.build(albums, locale).composers.single().works.single().title
        }
        assertEquals(english, title(Locale.ENGLISH, french, japanese, german, english))
        assertEquals(japanese, title(Locale.JAPANESE, french, japanese, german, english))
        // 合う言語の作品名がなければ、最初のもの。英語の画面では、日本語より欧文の作品名を優先する
        assertEquals(french, title(Locale.ENGLISH, japanese, french, german))
        assertEquals(french, title(Locale.JAPANESE, french, german, english))
        assertEquals(japanese, title(Locale.ENGLISH, japanese))
        // 曲種のない名前は、ほかに名前がないときだけ使う
        val numberOnly = "第4番 ト長調 Op.58"
        val concerto = "Piano Concerto No. 4 in G Major, Op. 58"
        assertEquals(concerto, title(Locale.JAPANESE, numberOnly, concerto))
        assertEquals(numberOnly, title(Locale.JAPANESE, numberOnly))
    }

    @Test
    fun kindIsSharedByPerformancesOfSameWork() {
        val numbered = album("A", listOf("第4番 ト長調 Op.58 第1楽章", "第4番 ト長調 Op.58 第2楽章"), composer = "Beethoven")
        val named = album("B", listOf("Piano Concerto No. 4, Op. 58: I. Allegro", "Piano Concerto No. 4, Op. 58: II. Andante"), composer = "Beethoven",
            durations = listOf(500_000, 560_000))
        val catalog = LibraryCatalog.build(listOf(numbered, named), Locale.JAPANESE)
        assertEquals(WorkKind.CONCERTO, catalog.composers.single().works.single().kind)
        assertEquals(setOf(WorkKind.CONCERTO), catalog.kinds(numbered))
    }

    @Test
    fun albumHasKindsOfAllWorks() {
        val mixed = album("A", listOf("Symphony No. 5, Op. 67: I. Allegro", "Symphony No. 5, Op. 67: II. Andante", "Egmont Overture, Op. 84", "Track 4"),
            composer = "Beethoven")
        val unknown = album("B", listOf("Track 1", "Track 2"))
        val catalog = LibraryCatalog.build(listOf(mixed, unknown), Locale.JAPANESE)
        assertEquals(setOf(WorkKind.SYMPHONY, WorkKind.ORCHESTRAL), catalog.kinds(mixed))
        assertEquals(setOf(WorkKind.OTHER), catalog.kinds(unknown))
    }

    /** 作曲家は作品ごとに決めるので、名前に手がかりのない楽章があっても、作品の区切りは変わらない。 */
    @Test
    fun infersComposerOfFamousWorkWithoutSplittingIt() {
        val titles = listOf("Mars, the Bringer of War", "Venus, the Bringer of Peace", "Neptune, the Mystic")
        val catalog = LibraryCatalog.build(listOf(album("The Planets", titles)), Locale.JAPANESE)
        val works = catalog.composers.single()
        assertEquals("ホルスト", works.composer?.displayName)
        assertEquals(3, works.works.single().performances.single().tracks.size)
        assertEquals(WorkKind.ORCHESTRAL, works.works.single().kind)
    }

    @Test
    fun taggedComposerWinsOverFamousWork() {
        val catalog = LibraryCatalog.build(listOf(album("A", listOf("Rhapsody in Blue"), composer = "Someone Else")), Locale.JAPANESE)
        assertEquals("Someone Else", catalog.composers.single().composer?.displayName)
    }
}
