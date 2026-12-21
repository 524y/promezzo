package app.promezzo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposerResolverTest {

    private fun track(
        title: String,
        composer: String? = null,
        artist: String? = null,
        album: String = "Album",
        path: String = "Music/A/",
        id: Long = 1,
    ) = Track(
        id = id, uri = "content://media/$id", title = title, artist = artist, composer = composer,
        album = album, albumId = 1, albumArtist = null, discNumber = 1, trackNumber = id.toInt(),
        durationMs = 1000, mimeType = "audio/flac", bitrate = null, relativePath = path,
    )

    private fun name(t: Track) = ComposerResolver.resolveTrack(t)?.displayName

    @Test
    fun findIn_mergesSpellingVariants() {
        for (tag in listOf(
            "Beethoven, Ludwig Van (1770 - 1827)/Ludwig Van Beethoven",
            "Ludwig van Beethoven",
            "ベートーベン",
        )) {
            assertEquals(tag, listOf("beethoven"), ComposerDirectory.findIn(tag).map { it.id })
        }
        assertEquals(listOf("dvorak"), ComposerDirectory.findIn("Antonín Dvořák/Antonín Dvořák").map { it.id })
        assertEquals(listOf("bach-js"), ComposerDirectory.findIn("J. S. Bach\u00A0/Johann Sebastian Bach").map { it.id })
        assertEquals(listOf("sibelius", "bruch"), ComposerDirectory.findIn("シベリウス＆ブルッフ").map { it.id })
        assertEquals(listOf("bach-cpe"), ComposerDirectory.findIn("C.P.E. Bach").map { it.id })
    }

    @Test
    fun findIn_addedComposers() {
        assertEquals(listOf("kodaly"), ComposerDirectory.findIn("Zoltan Kodály (1882-1967)").map { it.id })
        assertEquals(listOf("williams-j"), ComposerDirectory.findIn("John Williams").map { it.id })
        assertEquals(listOf("lerner-loewe"), ComposerDirectory.findIn("Lerner/Loewe").map { it.id })
        assertEquals(listOf("vaughan-williams"), ComposerDirectory.findIn("Ralph Vaughan Williams").map { it.id })
    }

    @Test
    fun matchPiece_requiresWholeName() {
        assertEquals("grofe", ComposerDirectory.matchPiece("F. グローフェ")?.id)
        assertEquals("bach-js", ComposerDirectory.matchPiece("J.S.バッハ")?.id)
        assertEquals("mozart", ComposerDirectory.matchPiece("WA Mozart")?.id)
        assertNull(ComposerDirectory.matchPiece("Variations on a Theme by Haydn"))
        assertNull(ComposerDirectory.matchPiece("Strauss"))
    }

    @Test
    fun rawComposer_removesLifeYearsAndDuplicates() {
        assertEquals("Lerner / Loewe", Composer.raw("Lerner/Loewe")?.displayName)
        assertEquals("Zoltan Kodály", Composer.raw("Zoltan Kodály (1882-1967)")?.displayName)
    }

    @Test
    fun titleHint_winsOverComposerTag() {
        // コンピレーションでは全曲に同じ COMPOSER が入っていることがある
        assertEquals("グローフェ", name(track("Grofé: Grand Canyon Suite - 1. Sunrise", composer = "George Gershwin")))
        assertEquals("パッヘルベル", name(track("カノン - パッヘルベル")))
        assertEquals("ドビュッシー", name(track("二つのアラベスク(ドビュッシー)")))
        assertEquals("ビゼー", name(track("メヌエット～ビゼー:「アルルの女」 第1組曲")))
        assertEquals("シベリウス", name(track("シベリウス　ヴァイオリン協奏曲　第１楽章", composer = "シベリウス＆ブルッフ")))
        assertEquals("メンデルスゾーン", name(track("Mendelssohn-ViolinKoncert-I Allegro Molto Apassionato")))
    }

    @Test
    fun otherSources_artistCatalogAlbumAndFolder() {
        assertEquals("ブルックナー", name(track("Symphony No.4 - 1. Bewegt", artist = "Bruckner, Anton")))
        assertEquals("モーツァルト", name(track("Piano Concerto No.20 K 466: Allegro", artist = "Wolfgang Amadeus Mozart (1756-1791)")))
        assertEquals("バッハ", name(track("Italian Concerto: I. allegro, BWV 971", artist = "Don Dorsey")))
        assertEquals("ホルスト", name(track("惑星(火星 戦いをもたらすもの)", album = "ホルスト:惑星")))
        assertEquals("マーラー", name(track("Synphony No. 4 - I. Bedaechtig", path = "Music/Gustav Mahler - Symphony No. 4/")))
        // アルバム名に 2 人の名前があれば決めない
        assertNull(name(track("Violin Concerto in D Minor, Op.47/ 1.Allegro", album = "Sibelius & Bruch: Violin Concertos")))
        // 演奏者の名前は作曲家ではない
        assertNull(name(track("Symphony No. 4 - I.", artist = "Frankfurt Radio Symphony Orchestra & Eliahu Inbal")))
    }

    @Test
    fun resolveAlbum_fillsUnknownTracksWithTheOnlyComposer() {
        val tracks = listOf(
            track("第1楽章: 夢と情熱", artist = "Berlioz", id = 1),
            track("序曲「海賊」、Op.21", id = 2),
        )
        assertEquals(listOf("ベルリオーズ", "ベルリオーズ"), ComposerResolver.resolveAlbum(tracks).map { it?.displayName })
    }
}
