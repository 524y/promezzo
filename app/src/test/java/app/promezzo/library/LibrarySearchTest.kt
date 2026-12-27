package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LibrarySearchTest {

    private var nextId = 1L

    private fun album(title: String, artist: String, composer: String?, vararg titles: String) = Album(
        key = title, title = title, artist = artist,
        tracks = titles.mapIndexed { i, t ->
            Track(
                id = nextId, uri = "u", title = t, artist = artist, composer = composer, album = title, albumId = 1,
                albumArtist = artist, discNumber = 1, trackNumber = i + 1, durationMs = 60_000L * nextId++, mimeType = null,
                bitrate = null, relativePath = "Music/$title/",
            )
        },
    )

    private val ninth = album(
        "Complete Symphonies", "Herbert von Karajan", "Ludwig van Beethoven",
        "Symphony No. 9 in D minor, Op. 125: I. Allegro", "Symphony No. 9 in D minor, Op. 125: II. Molto vivace",
    )
    private val fifth = album(
        "運命・田園", "小澤征爾", "ベートーヴェン",
        "交響曲第5番 ハ短調 作品67 第1楽章", "交響曲第5番 ハ短調 作品67 第2楽章",
    )
    private val fifthEnglish = album(
        "Beethoven", "Carlos Kleiber", "Beethoven",
        "Symphony No. 5 in C minor, Op. 67: I. Allegro", "Symphony No. 5 in C minor, Op. 67: II. Andante",
    )
    private val sonata = album(
        "Piano Works", "内田光子", "Mozart",
        "ピアノ・ソナタ第11番 K.331 第1楽章", "ピアノ・ソナタ第11番 K.331 第2楽章",
    )
    private val dvorak = album("ヴァイオリン名曲集", "Josef Suk", null, "Dvořák: Romance", "Bach: Partita No. 15")

    private val albums = listOf(ninth, fifth, fifthEnglish, sonata, dvorak)
    private val search = LibrarySearch(albums, LibraryCatalog.build(albums, Locale.JAPANESE))

    private fun albumsOf(query: String) = search.search(query).albums.map { it.title }
    private fun songsOf(query: String) = search.search(query).songs.map { it.album.title to it.index }
    private fun workCount(query: String) = search.search(query).works.size

    @Test
    fun findsByEveryWordInAnyOrderAndField() {
        assertEquals(listOf("Complete Symphonies" to 1), songsOf("vivace karajan"))
        assertEquals(1, workCount("karajan symphony"))
        assertTrue(search.search("karajan mozart").isEmpty)
    }

    @Test
    fun findsComposerByAlias() {
        val expected = setOf("Complete Symphonies", "運命・田園", "Beethoven")
        for (q in listOf("beethoven", "ベートーヴェン", "ベートーベン", "べーとーべん", "ＢＥＥＴＨＯＶＥＮ")) {
            assertEquals(q, expected, albumsOf(q).toSet())
        }
        assertEquals(listOf("ヴァイオリン名曲集" to 0), songsOf("dvorak"))
        assertEquals(listOf("ヴァイオリン名曲集" to 0), songsOf("ドヴォルザーク"))
    }

    @Test
    fun findsNumberInOtherNotations() {
        for (q in listOf("第九", "第9", "交響曲第9番", "交響曲 9", "symphony 9", "No.9", "karajan 第九")) {
            assertEquals(q, listOf("Complete Symphonies" to 0, "Complete Symphonies" to 1), songsOf(q))
            assertEquals(q, 1, workCount(q))
        }
    }

    @Test
    fun digitsMatchOnlyWholeNumbers() {
        assertTrue(songsOf("symphony 5").none { it.first == "Complete Symphonies" })
        assertTrue(songsOf("partita 5").isEmpty())
        assertEquals(listOf("ヴァイオリン名曲集" to 1), songsOf("partita 15"))
    }

    @Test
    fun findsJapaneseWithDifferentSeparators() {
        for (q in listOf("ピアノソナタ", "ピアノ・ソナタ", "ぴあのそなた", "K331", "k.331", "K 331", "piano sonata")) {
            assertEquals(q, listOf("Piano Works" to 0, "Piano Works" to 1), songsOf(q))
        }
        assertEquals(listOf("ヴァイオリン名曲集"), albumsOf("バイオリン"))
    }

    @Test
    fun mergesPerformancesIntoOneWork() {
        val works = search.search("運命").works
        assertEquals(setOf("運命・田園", "Beethoven"), works.single().performances.map { it.album.title }.toSet())
        // 別々の演奏の演奏者とアルバム名の組み合わせでは一致しない
        assertEquals(0, workCount("運命 kleiber"))
        assertEquals(1, workCount("交響曲第5番 kleiber"))
    }

    @Test
    fun putsNameMatchesFirst() {
        assertEquals("Beethoven", albumsOf("beethoven").first())
    }

    @Test
    fun blankQueryFindsNothing() {
        assertTrue(search.search(" 　").isEmpty)
        assertTrue(search.search("・").isEmpty)
    }

    /** 選んだものを「アルバム名/始める曲の番号」で表す。作品の演奏なら先頭に「作品:」を付ける。 */
    private fun played(query: String): String? = when (val p = search.findPlayable(query)) {
        is LibrarySearch.Playable.InPerformance -> "作品:${p.performance.album.title}"
        is LibrarySearch.Playable.InAlbum -> "${p.album.title}/${p.index}"
        null -> null
    }

    @Test
    fun findsPlayableFromSpokenQuery() {
        for (q in listOf(
            "ベートーヴェン 交響曲第9番", "ベートーヴェンの交響曲第9番", "ベートーヴェン交響曲第9番", "Karajanの第九",
            "promezzo でベートーヴェンの交響曲第9番を再生して", "ベートーヴェンの第九をかけて", "Beethoven Symphony No. 9",
            "ベートーヴェンの交響曲第９番", // Gemini は番号を全角で送ってくることがある
        )) {
            assertEquals(q, "作品:Complete Symphonies", played(q))
        }
        // 作品名に「運命」がなく、アルバム名にだけあるので、アルバムを選ぶ
        assertEquals("運命・田園/0", played("小澤征爾の運命"))
        assertEquals("作品:Beethoven", played("Carlos Kleiber 交響曲第5番"))
        assertEquals("作品:Piano Works", played("モーツァルトのピアノソナタ第11番"))
    }

    @Test
    fun findsAlbumOrSongWhenNoWorkMatches() {
        assertEquals("Complete Symphonies/0", played("Complete Symphonies"))
        assertEquals("ヴァイオリン名曲集/0", played("ヴァイオリン名曲集"))
        assertEquals("運命・田園/1", played("ベートーヴェンの交響曲第5番の第2楽章"))
    }

    @Test
    fun playsNothingWhenNothingMatches() {
        for (q in listOf("", "マーラーの交響曲第5番", "ベートーヴェンの交響曲第8番", "を再生して")) assertEquals(q, null, played(q))
    }

    /** 作曲家のタグがなく、アルバム名に 2 人の名前があるアルバム。作品名だけでは [FamousWorks] でも作曲家が決まらない */
    private val concertos = album(
        "Sibelius & Bruch: Violin Concertos", "London Symphony Orchestra", null,
        "Violin Concerto in D Minor/ 1.Allegro moderato", "Violin Concerto in D Minor/ 2.Adagio di molto",
        "Violin Concerto No.1/ 1.Vorspiel", "Violin Concerto No.1/ 2.Adagio",
    )

    @Test
    fun findsUnknownComposerByAlbumTitle() {
        val search = (albums + concertos).let { LibrarySearch(it, LibraryCatalog.build(it, Locale.JAPANESE)) }
        fun start(query: String) = search.findPlayable(query)
        for (q in listOf("シベリウス ヴァイオリン協奏曲", "シベリウス バイオリン協奏曲", "シベリウスのヴァイオリン協奏曲")) {
            assertEquals(q, LibrarySearch.Playable.InAlbum(concertos, 0), start(q))
        }
        assertEquals(LibrarySearch.Playable.InAlbum(concertos, 2), start("ブルッフ ヴァイオリン協奏曲"))
        assertEquals(LibrarySearch.Playable.InAlbum(concertos, 0), start("Sibelius & Bruch: Violin Concertos"))
        assertEquals(null, start("メンデルスゾーン ヴァイオリン協奏曲"))
        // 画面の検索では、どちらの作曲家の作品かわからないので、両方を出す
        assertEquals(listOf(concertos), search.search("シベリウス").albums)
        assertEquals(2, search.search("シベリウス").works.size)
        assertEquals(4, search.search("シベリウス").songs.size)
    }

    /** 有名な作品なら、作曲家のタグがなくても、その作品だけを再生する。 */
    @Test
    fun findsFamousWorkWithoutComposerTag() {
        val album = album(
            "Violin Concertos", "London Symphony Orchestra", null,
            "Violin Concerto in D Minor, Op.47/ 1.Allegro moderato", "Violin Concerto in D Minor, Op.47/ 2.Adagio di molto",
            "Violin Concerto No.1 in G Minor, Op.26/ 1.Vorspiel", "Violin Concerto No.1 in G Minor, Op.26/ 2.Adagio",
        )
        val search = LibrarySearch(listOf(album), LibraryCatalog.build(listOf(album), Locale.JAPANESE))
        val found = search.findPlayable("ブルッフのヴァイオリン協奏曲") as LibrarySearch.Playable.InPerformance
        assertEquals(album.tracks.subList(2, 4), found.performance.tracks)
    }

    @Test
    fun composersAreFoundByEitherLanguageInEitherLanguage() {
        val liszt = album("Etudes", "Pianist", "Franz Liszt", "La campanella")
        for (locale in listOf(Locale.JAPANESE, Locale.ENGLISH)) {
            val search = LibrarySearch(listOf(liszt), LibraryCatalog.build(listOf(liszt), locale))
            for (query in listOf("リスト", "liszt")) assertEquals("$locale $query", 1, search.search(query).works.size)
        }
    }

    @Test
    fun findsPlayableFromEnglishSpokenQuery() {
        for (q in listOf(
            "Symphony No. 9 by Beethoven", "Play Beethoven's Ninth Symphony on promezzo", "Beethoven’s 9th symphony",
            "play symphony number 9 by Ludwig van Beethoven, please", "Symphony Number Nine by Beethoven", "Beethoven Symphony 9",
            "the Symphony No. 9 in D minor by Beethoven conducted by Karajan", "play the Beethoven symphony opus 125",
        )) {
            assertEquals(q, "作品:Complete Symphonies", played(q))
        }
        // 日本語のタグの作品も、英語の調を付けた言い方で見つかる
        assertEquals("作品:Piano Works", played("play Mozart's Piano Sonata No. 11 in A major"))
        assertEquals("作品:Beethoven", played("Beethoven's Fifth Symphony by Carlos Kleiber"))
        assertEquals("Complete Symphonies/0", played("play the album Complete Symphonies"))
    }

    @Test
    fun englishQueryDoesNotMatchAnotherWork() {
        for (q in listOf(
            "Beethoven's Eighth Symphony", "Symphony No. 5 by Mahler", "Beethoven's 67th symphony", "play music", "play", "play some music on promezzo",
        )) {
            assertEquals(q, null, played(q))
        }
    }

    @Test
    fun originalWorkIsPlayedBeforeArrangement() {
        val ode = album("Beethoven Or Bust", "Don Dorsey", "Beethoven", "Ode to Ludwig (based on Ode to Joy from Symphony No. 9)")
        val ninth = album("Ninth", "Karajan", "Beethoven", "Symphonie no 9 en ré mineur op. 125: I. Allegro")
        for (locale in listOf(Locale.ENGLISH, Locale.JAPANESE)) {
            for (albums in listOf(listOf(ode, ninth), listOf(ninth, ode))) {
                val search = LibrarySearch(albums, LibraryCatalog.build(albums, locale))
                fun played(q: String) = (search.findPlayable(q) as LibrarySearch.Playable.InPerformance).performance.album
                for (q in listOf("Play Beethoven's Ninth Symphony on promezzo", "Symphony No. 9 by Beethoven", "Beethoven Symphony No. 9", "ベートーヴェンの交響曲第9番")) {
                    assertEquals("$locale $q", ninth, played(q))
                }
                // 編曲のほうを頼まれたら、編曲を選ぶ
                assertEquals(ode, played("Ode to Ludwig"))
            }
        }
    }
}
