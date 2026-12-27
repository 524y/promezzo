package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FamousWorksTest {

    private fun check(composer: String?, vararg titles: String) =
        titles.forEach { assertEquals(it, composer, FamousWorks.composerOf(it)) }

    @Test
    fun distinctiveNames() {
        check("bach-js", "Brandenburg Concerto No. 3 in G major", "Chorale Prelude \"Wachet Auf\"", "Two-Part Invention in F", "G線上のアリア", "ゴルトベルク変奏曲")
        check("vivaldi", "Concerto for Violin and Strings in F minor, Op. 8, No. 4 \"L'inverno\"", "ヴァイオリン協奏曲集「四季」")
        check("corelli", "Concerto grosso in G minor, Op. 6, No. 8 \"Fatto per la notte di Natale\"")
        check("tchaikovsky", "交響曲第6番「悲愴」", "The Nutcracker Suite", "ロココの主題による変奏曲")
        check("beethoven", "ピアノ・ソナタ第8番「悲愴」", "Für Elise", "交響曲第6番 ヘ長調「田園」", "Piano Sonata \"Moonlight\"")
        check("debussy", "Prélude à l'après-midi d'un faune", "牧神の午後への前奏曲")
        check("dvorak", "Symphony \"From the New World\"", "スラヴ舞曲 第10番", "スラブ舞曲 第10番")
        check("schubert", "さすらい人幻想曲")
        check("rachmaninoff", "Rhapsody on a Theme of Paganini", "パガニーニの主題による狂詩曲")
    }

    @Test
    fun numbersAndKeys() {
        check("sibelius", "Violin Concerto in D minor, Op. 47", "ヴァイオリン協奏曲 ニ短調 作品47", "Violinkonzert d-Moll op. 47")
        check("bruch", "Violin Concerto No. 1 in G minor, Op. 26")
        check("prokofiev", "Violin Concerto No. 2 in G minor, Op. 63")
        check("shostakovich", "Violin Concerto No. 2 in C sharp minor, Op. 129")
        check("beethoven", "Symphony No. 5, Op. 67", "Symphonie No. 6 F-Dur, Op. 68", "Violin Concerto in D, Op. 61", "Piano Sonata in C-sharp minor, Op. 27 No. 2")
        check("brahms", "Symphony No. 1 in C minor, Op. 68", "交響曲第1番 ハ短調 作品68")
        check("mozart", "Symphony No. 40 in G minor", "Piano Concerto No. 21 in C major")
        check("haydn", "Symphony No. 94 in G major", "交響曲第104番 ニ長調")
        check("bach-js", "Prelude and Fugue #2 in C minor", "Prelude and Fugue No. 8 in D-sharp minor", "Prelude and Fugue No. 7 in E-flat major")
    }

    /** 2 人以上の作品に当てはまるときは決めない。 */
    @Test
    fun ambiguousWorksStayUnknown() {
        // ブラームス、メンデルスゾーン、ブルックナー
        check(null, "Symphony No. 1 in C minor")
        // ベートーヴェンとブルックナー
        check(null, "Symphony No. 9 in D minor")
        // チャイコフスキーとコルンゴルト
        check(null, "Violin Concerto in D major, Op. 35")
        // バッハとショスタコーヴィチ
        check(null, "Prelude and Fugue No. 1 in C major")
        check(null, "Symphony No. 5", "Violin Concerto in D minor", "Requiem", "レクイエム", "Clair de lune", "Boléro", "カルメン幻想曲")
        check("beethoven", "Symphony No. 9 in D minor, Op. 125")
        // バーバーではなくアルビノーニ
        check("albinoni", "Adagio for Strings and Organ in G minor")
        check("barber", "Adagio for Strings")
    }

    /** ほかの作曲家が、その作品をもとに作った曲。 */
    @Test
    fun derivedWorksStayUnknown() {
        check(null, "Variations on Don Giovanni", "「魔笛」の主題による変奏曲", "Fantasy on Porgy and Bess")
    }

    @Test
    fun nonClassicalTitlesStayUnknown() {
        check(
            null, "Bohemian Rhapsody", "Jupiter", "The Four Seasons", "Moonlight", "威風堂々", "亜麻色の髪の乙女", "Moonlight Shadow", "Winter", "Hallelujah",
            "Track No. 5", "運命", "革命", "Emperor", "La Bohème", "New World", "Spring Symphony", "Swan", "Romeo and Juliet", "Unfinished",
        )
    }

    /** 名曲集のアルバム名では、すべての曲を 1 人の作曲にしない。 */
    @Test
    fun albumTitleMustBeOnlyTheWork() {
        assertEquals("tchaikovsky", FamousWorks.composerOf("The Nutcracker", fromAlbumTitle = true))
        assertEquals("holst", FamousWorks.composerOf("組曲「惑星」", fromAlbumTitle = true))
        assertNull(FamousWorks.composerOf("Swan Lake and Other Favorites", fromAlbumTitle = true))
        assertNull(FamousWorks.composerOf("白鳥の湖〜バレエ名曲集", fromAlbumTitle = true))
    }

    @Test
    fun findsKeyInEachLanguage() {
        val cSharpMinor = MusicKey.parse("c#")
        for (t in listOf("in C-sharp minor", "in C# minor", "cis-Moll", "嬰ハ短調", "in C sharp minor, Op. 129")) assertEquals(t, cSharpMinor, MusicKey.find(t))
        val bFlatMajor = MusicKey.parse("Bb")
        for (t in listOf("in B-flat major", "in B flat", "B-Dur", "変ロ長調", "in B♭ major")) assertEquals(t, bFlatMajor, MusicKey.find(t))
        assertEquals(MusicKey.parse("b"), MusicKey.find("h-Moll"))
        assertEquals(MusicKey.parse("Eb"), MusicKey.find("Es-Dur"))
        assertEquals(MusicKey.parse("D"), MusicKey.find("Violin Concerto In D, Op. 61"))
        assertNull(MusicKey.find("Symphony No. 5"))
        assertNull(MusicKey.find("In A Dream"))
    }
}
