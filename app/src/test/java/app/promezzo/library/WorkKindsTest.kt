package app.promezzo.library

import app.promezzo.library.WorkKind.CONCERTO
import app.promezzo.library.WorkKind.INSTRUMENTAL
import app.promezzo.library.WorkKind.ORCHESTRAL
import app.promezzo.library.WorkKind.OTHER
import app.promezzo.library.WorkKind.SYMPHONY
import app.promezzo.library.WorkKind.VOCAL
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkKindsTest {

    private fun kind(title: String, composer: String?, albumTitle: String = "Album"): WorkKind {
        val c = composer?.let { id -> ComposerDirectory.entry(id)?.let(Composer::of) ?: Composer.raw(id) }
        return WorkKinds.classify(WorkSegment(title, c, emptyList(), emptyList(), false), albumTitle)
    }

    private fun check(kind: WorkKind, composer: String?, vararg titles: String) =
        titles.forEach { assertEquals("$composer：$it", kind, kind(it, composer)) }

    @Test
    fun formInTitle() {
        check(SYMPHONY, "beethoven", "Symphony No. 5 in C minor, Op. 67", "交響曲第9番 ニ短調 作品125《合唱》", "Sinfonie Nr. 6 F-Dur")
        check(SYMPHONY, "berlioz", "幻想交響曲", "Symphonie fantastique")
        check(CONCERTO, "tchaikovsky", "Violinkonzert D-Dur", "ヴァイオリン協奏曲 ニ長調 作品35", "Piano Concerto No. 1")
        check(CONCERTO, "mozart", "Sinfonia Concertante for Violin, Viola and Orchestra, K. 364")
        check(ORCHESTRAL, "brahms", "TragicOverture, Op. 81", "Variations on a Theme by Haydn", "Hungarian Dance No. 5")
        check(INSTRUMENTAL, "brahms", "Cello Sonata No. 1", "ピアノ・ソナタ 第3番", "弦楽四重奏曲第1番", "Variations on a Theme of Paganini")
        check(VOCAL, "mozart", "Requiem in D minor, K. 626", "歌劇「魔笛」", "アヴェ・ヴェルム・コルプス（合唱）")
    }

    @Test
    fun operaOvertureIsOrchestral() {
        check(ORCHESTRAL, "rossini", "歌劇「ウィリアム・テル」 - 序曲", "William Tell: Overture")
        check(ORCHESTRAL, "wagner", "歌劇「ローエングリン」第3幕への前奏曲")
        check(VOCAL, "wagner", "Tannhäuser")
    }

    @Test
    fun titleWithoutFormDependsOnComposer() {
        check(ORCHESTRAL, "holst", "惑星", "The Planets, Op. 32")
        check(CONCERTO, "beethoven", "第5番 変ホ長調 Op.73 皇帝")
        check(INSTRUMENTAL, "debussy", "月の光", "版画", "ベルガマスク組曲")
        check(ORCHESTRAL, "debussy", "海", "Nocturnes", "Prélude à l'après-midi d'un faune")
        check(INSTRUMENTAL, "chopin", "Waltz No. 1 in E-flat major, Op. 18", "Nocturne No. 2")
        check(ORCHESTRAL, "strauss-j2", "皇帝円舞曲", "An der schönen blauen Donau")
        check(OTHER, "prokofiev", "Track 9")
    }

    @Test
    fun bwvDecidesKind() {
        check(VOCAL, "bach-js", "Jesu bleibet meine Freude, BWV 147")
        check(INSTRUMENTAL, "bach-js", "Wachet auf, BWV 645", "Suite No. 6 in D major, BWV 1012", "Aria, BWV 988", "Italian Concerto")
        check(CONCERTO, "bach-js", "Brandenburg No. 3, BWV 1048")
        check(ORCHESTRAL, "bach-js", "Suite No. 3, BWV 1068", "Air on the G String")
    }

    /** クラシックではない曲を分類しない。 */
    @Test
    fun composerNotInDirectoryNeedsNumberOrKey() {
        check(OTHER, null, "Bohemian Rhapsody", "Bitter Sweet Symphony", "Suite: Judy Blue Eyes")
        check(OTHER, "Bill Evans", "Waltz for Debby")
        check(CONCERTO, null, "Violin Concerto in D minor", "Brandenburg Concerto No. 3")
        check(INSTRUMENTAL, "Alexander Scriabin", "Piano Sonata No. 5")
    }

    @Test
    fun numberOnlyTitleUsesAlbumTitle() {
        assertEquals(CONCERTO, kind("No. 1 in D", "corelli", albumTitle = "Concerti grossi, Op. 6"))
        assertEquals(OTHER, kind("No. 1 in D", "corelli", albumTitle = "Best of Corelli"))
        // 番号だけでない作品には、アルバム名を使わない（余白に入っている別の作品）
        assertEquals(OTHER, kind("Adagio", "bruch", albumTitle = "Violin Concerto No. 1"))
    }

    /** 語の一部には一致しない（「Variations」の中の「aria」、「danced」の中の「dance」）。 */
    @Test
    fun matchesWholeWords() {
        check(INSTRUMENTAL, "beethoven", "Eroica Variations, Op. 35")
        check(OTHER, "copland", "Danced All Night")
    }

    /** 編曲は、もとの作品の曲種にしない。 */
    @Test
    fun ignoresSourceOfArrangement() {
        check(OTHER, "beethoven", "Ode (based on Ode to Joy from Symphony No. 9)")
    }
}
