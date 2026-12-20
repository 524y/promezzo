package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkGroupingTest {

    private fun album(title: String, vararg titles: String, composer: String? = null, artist: String? = null, key: String = title) =
        Album(
            key = key, title = title, artist = artist,
            tracks = titles.mapIndexed { i, t ->
                Track(
                    id = i.toLong() + 1, uri = "u$i", title = t, artist = artist, composer = composer, album = title,
                    albumId = 1, albumArtist = null, discNumber = 1, trackNumber = i + 1, durationMs = 60_000L * (i + 1),
                    mimeType = "audio/flac", bitrate = null, relativePath = "Music/$key/",
                )
            },
        )

    private fun summary(a: Album) = WorkGrouping.group(a).map { "${it.title}=${it.movements.joinToString("|")}" }

    @Test
    fun parse_movementMarkers() {
        fun p(t: String) = TitleParser.parse(TitleParser.clean(t))
        assertEquals(TitleParser.Parsed("Symphony No. 5 in C minor, Op. 67", "Allegro con brio", 1),
            p("Symphony No. 5 in C minor, Op. 67: I. Allegro con brio"))
        assertEquals(TitleParser.Parsed("Symphony #40 In G Minor, K 550", "Molto Allegro", 1),
            p("Mozart: Symphony #40 In G Minor, K 550 - 1. Molto Allegro"))
        assertEquals(TitleParser.Parsed("Symphony 25 in G minor K183", "Allegro con brio", 1),
            p("Symphony 25 in G minor K183 - 1.Allegro con brio"))
        assertEquals(TitleParser.Parsed("Violin Concerto in D Minor, Op.47", "Allegro moderato", 1),
            p("Andre Previn, London Symphony Orchestra - Violin Concerto in D Minor, Op.47/ 1.Allegro moderato"))
        assertEquals(TitleParser.Parsed("Concerto No. 1 in F Major, BWV 1046", "Adagio", 2),
            p("Concerto No. 1 in F Major, BWV 1046,II. Adagio"))
        assertEquals(TitleParser.Parsed("Konzert Für Violine Und Orchester Nr. 3 G-dur KV 216", "Allegro", 1),
            p("Konzert Für Violine Und Orchester Nr. 3 G-dur KV 216 I: Allegro"))
        assertEquals(TitleParser.Parsed("ViolinKoncert", "Andante", 2), p("Mendelssohn-ViolinKoncert-II Andante"))
        assertEquals(TitleParser.Parsed("ヴァイオリン協奏曲 ニ長調 作品35", "Allegro moderato", 1),
            p("チャイコフスキー：ヴァイオリン協奏曲 ニ長調 作品35(第1楽章  Allegro moderato)"))
        assertEquals(TitleParser.Parsed("交響曲第9番 ニ短調 作品125 《合唱》", "Molto vivace", 2),
            p("交響曲第9番 ニ短調 作品125 《合唱》 第2楽章 Molto vivace (96kHz/24bit)"))
        assertEquals(TitleParser.Parsed("ベルガマスク組曲", "メヌエット", 2), p("ベルガマスク組曲 2.メヌエット"))
        assertEquals(TitleParser.Parsed("「アルルの女」 第1組曲", "メヌエット", null), p("メヌエット～ビゼー:「アルルの女」 第1組曲"))
        assertEquals(TitleParser.Parsed(null, "Langsam. Schleppend.", 1), p("I. Langsam. Schleppend."))
        assertEquals(TitleParser.Parsed(null, "夢と情熱", 1), p("第1楽章: 夢と情熱"))
        assertEquals("Andante Assai", p("Prokofiev: Violin Concerto #2 In G Minor, Op. 63 - 1. 2. Andante Assai")?.movement)
    }

    @Test
    fun parse_pronounIIsNotAMovement() {
        assertNull(TitleParser.parse("I Want to Hold Your Hand"))
        assertNull(TitleParser.parse("Just As I Am"))
        assertNull(TitleParser.parse("El Condor Pasa (If I Could)"))
    }

    @Test
    fun group_markedMovementsAndTypos() {
        val a = album(
            "Symphony No. 4",
            "Synphony No. 4 - I. Bedaechtig. Nicht eilen.",
            "Synphony No. 4 - II. In gemaechlicher Bewegung.",
            "Symphony No. 4 - IV. Sehr behaglich.",
        )
        assertEquals(listOf("Synphony No. 4=Bedaechtig. Nicht eilen.|In gemaechlicher Bewegung.|Sehr behaglich."), summary(a))
    }

    @Test
    fun group_splitsAtDifferentNumbers() {
        val a = album(
            "Beethoven",
            "Symphony #5 In C Minor, Op. 67 - 1. Allegro Con Brio",
            "Symphony #5 In C Minor, Op. 67 - 2. Andante Con Moto",
            "Symphony #6 In F, Op. 68, \"Pastoral\" - 1. Allegro Ma Non Troppo",
            composer = "Ludwig van Beethoven",
        )
        assertEquals(2, WorkGrouping.group(a).size)
    }

    @Test
    fun group_commonPrefixWithoutMarkers() {
        assertEquals(
            listOf("Symphony No1. Op.68=Un poco sostenuto|Allegro", "TragicOverture, Op.81=TragicOverture, Op.81"),
            summary(album("Brahms", "Symphony No1. Op.68 Un poco sostenuto", "Symphony No1. Op.68 Allegro", "TragicOverture, Op.81", artist = "Brahms")),
        )
        assertEquals(
            listOf("惑星=火星 戦いをもたらすもの|金星 平和をもたらすもの"),
            summary(album("ホルスト:惑星", "惑星(火星 戦いをもたらすもの)", "惑星(金星 平和をもたらすもの)")),
        )
        assertEquals(
            listOf("3つのジムノペディ=Lent et douloureux|Lent et triste"),
            summary(album("SATIE", "３つのジムノペディ　Lent et douloureux", "３つのジムノペディ　Lent et triste", artist = "Satie")),
        )
        assertEquals(
            listOf("Concerto no7 in D=Vivace-Allegro-Adagio|Allegro", "Concerto no8 in G minor=Vivace-Grave|Allegro"),
            summary(album(
                "Concerti Grossi",
                "Concerto nº7 in D (Vivace-Allegro-Adagio)", "Concerto nº7 in D (Allegro)",
                "Concerto nº8 in G minor (Vivace-Grave)", "Concerto nº8 in G minor (Allegro)",
                artist = "Arcangelo Corelli",
            )),
        )
        assertEquals(
            listOf("No. 4 in D=Adagio - Allegro|Adagio - Vivace|Allegro - Allegro"),
            summary(album("Op. 6", "No. 4 in D -- Adagio - Allegro", "No. 4 in D -- Adagio - Vivace", "No. 4 in D -- Allegro - Allegro", artist = "Corelli")),
        )
        // 同じ曲名が続く
        assertEquals(1, WorkGrouping.group(album("Bizet", "L'ARLESIENNE No.1", "L'ARLESIENNE No.1", "L'ARLESIENNE No.1", artist = "Bizet")).size)
    }

    @Test
    fun group_unnamedRunsUseAlbumTitle() {
        val planets = WorkGrouping.group(album(
            "The Planets Op.32", "Mars, The Bringer Of War", "Venus, The Bringer Of Peace", "Mercury, The Winged Messenger",
            composer = "Gustav Holst",
        ))
        assertEquals(1, planets.size)
        assertEquals("The Planets Op.32", planets[0].title)
        assertTrue(planets[0].fromAlbumTitle)

        val mahler = WorkGrouping.group(album("Mahler - Symphony no. 1 [Disc 1]", "I. Langsam", "II . Andante", artist = "Gustav Mahler"))
        assertEquals(listOf("Symphony no. 1"), mahler.map { it.title })

        // 番号を持つ曲は 1 曲で 1 つの作品
        val chopin = WorkGrouping.group(album(
            "Chopin", "Waltz No. 1 in E-Flat Major, Op. 18", "Waltz No. 6 in D-Flat Major, Op. 64 No. 1", "Barcarolle in F-Sharp Major, Op. 60",
            artist = "Chopin",
        ))
        assertEquals(3, chopin.size)
        assertFalse(chopin.any { it.fromAlbumTitle })

        // 作品名を決められない曲が 2 曲だけなら、1 曲ずつの作品にする
        assertEquals(2, WorkGrouping.group(album("Baroque", "カノン - パッヘルベル", "ジーク - パッヘルベル")).size)
    }

    @Test
    fun group_firstTrackWithoutMarkerJoinsMarkedTracks() {
        assertEquals(
            listOf("Images #1, L 110=Reflets Dans L'Eau|Hommage A Rameau|Mouvement"),
            summary(album(
                "Debussy", "Debussy: Images #1, L 110 - Reflets Dans L'Eau", "Debussy: Images #1, L 110 - 2. Hommage A Rameau",
                "Debussy: Images #1, L 110 - 3. Mouvement",
            )),
        )
    }

    @Test
    fun group_splitsAtComposerChange() {
        val a = album(
            "Violin Concertos",
            "Prokofiev: Violin Concerto #2 In G Minor, Op. 63 - 1. Allegro Moderato",
            "Shostakovich: Violin Concerto #2 In C Sharp Minor, Op. 129 - 1. Moderato",
        )
        assertEquals(listOf("プロコフィエフ", "ショスタコーヴィチ"), WorkGrouping.group(a).map { it.composer?.displayName })
    }
}
