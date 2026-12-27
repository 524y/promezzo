package app.promezzo.library

import java.text.Collator
import java.util.Locale

/** 1 つの作品の 1 つの演奏（アルバムの中の [WorkSegment]）。 */
data class Performance(
    /** 作品の境目を表す ID。再生キューの MediaItem に入れ、ゲイン曲線を作品ごとに区切るのに使う */
    val id: String,
    val album: Album,
    val segment: WorkSegment,
) {
    val tracks: List<Track> get() = segment.tracks
    val durationMs: Long get() = tracks.sumOf { it.durationMs }

    /** 演奏者の表示。アルバムアーティストか、曲のアーティスト（作曲家名の場合は除く） */
    val performer: String?
        get() {
            val first = tracks.first()
            return first.albumArtist ?: first.artist?.takeIf { ComposerDirectory.findIn(it).isEmpty() }
        }
}

/** アルバムの曲の一覧に、作品の見出しを出すか。作品が 1 つで、作品名がアルバム名と同じなら出さない。 */
fun List<Performance>.showsHeadings(): Boolean = size > 1 || singleOrNull()?.segment?.fromAlbumTitle == false

data class Work(val key: String, val title: String, val composer: Composer?, val performances: List<Performance>, val kind: WorkKind)

data class ComposerWorks(val composer: Composer?, val works: List<Work>) {
    /** 一覧の項目のキー（作曲家不明は固定の文字列） */
    val key: String get() = composer?.key ?: UNKNOWN_KEY

    companion object {
        const val UNKNOWN_KEY = "unknown"
    }
}

/**
 * ライブラリ全体の、作曲家 → 作品 → 演奏 の一覧。
 *
 * @param segmentsByAlbum アルバムごとの作品の区切り（アルバムのタブから再生するときも、ゲイン曲線を作品ごとに区切る）
 * @param kindsByAlbum アルバムごとの、含まれる作品の曲種
 */
class Catalog(
    val composers: List<ComposerWorks>,
    val segmentsByAlbum: Map<String, List<Performance>>,
    private val kindsByAlbum: Map<String, Set<WorkKind>>,
) {
    /** アルバムの曲種。複数の曲種の作品があれば、すべて含む。[WorkKind.OTHER] は、曲種のわかる作品が 1 つもないときだけ。 */
    fun kinds(album: Album): Set<WorkKind> =
        kindsByAlbum[album.key].orEmpty().minus(WorkKind.OTHER).ifEmpty { setOf(WorkKind.OTHER) }

    /** アルバムの曲ごとの作品の ID（[Performance.id]）。 */
    fun workIds(album: Album): List<String> {
        val byTrack = segmentsByAlbum[album.key].orEmpty().flatMap { p -> p.tracks.map { it.id to p.id } }.toMap()
        return album.tracks.map { byTrack[it.id] ?: "${album.key}#${it.id}" }
    }
}

/**
 * アルバムの一覧から [Catalog] を作る。
 *
 * - 作品は [WorkGrouping] でアルバムごとに推定し、同じ作曲家の同じ作品を別のアルバムからまとめる（[sameWork]）。
 * - 作曲家がわからない作品は、有名な作品なら [FamousWorks] で作曲家を決める。作品の区切りと演奏の ID は変えない。
 * - それでもわからない作品は、作品番号と曲種が同じ作品が、ほかのアルバムで 1 人の作曲家にだけあれば、その作曲家とする
 *   （「Symphonie No. 5 c-Moll, Op. 67」をベートーヴェンの「Symphony #5 In C Minor, Op. 67」から）。
 * - 同じ録音が別のフォルダに重複して入っている場合（曲数と各曲の長さが一致）、作品の演奏の一覧には 1 つだけ出す
 *   （ハイレゾのほう、同じならタグの多いほう）。
 */
object LibraryCatalog {

    /** 重複した録音とみなす、曲の長さの差の上限 */
    private const val DUPLICATE_TOLERANCE_MS = 2000L

    /** @param locale 画面の言語。作曲家の表示名、作品名の選び方、一覧の並び順に使う */
    fun build(albums: List<Album>, locale: Locale): Catalog {
        val collator = Collator.getInstance(locale)
        val performances = albums.flatMap { album ->
            WorkGrouping.group(album).mapIndexed { i, seg -> Performance("${album.key}#$i", album, seg) }
        }
        val resolved = inferComposers(performances).map { it.copy(segment = it.segment.copy(composer = it.segment.composer?.localized(locale))) }
        val byAlbum = resolved.groupBy { it.album.key }

        val kinds = mutableMapOf<String, MutableSet<WorkKind>>()
        val composers = resolved.groupBy { it.segment.composer?.key }.map { (_, list) ->
            val composer = list.first().segment.composer
            ComposerWorks(composer, mergeWorks(list, collator, locale) { p, kind -> kinds.getOrPut(p.album.key) { mutableSetOf() } += kind })
        }.sortedWith(
            compareBy<ComposerWorks> { it.composer == null }.thenBy(collator) { it.composer?.displayName.orEmpty() },
        )
        return Catalog(composers, byAlbum, kinds)
    }

    private fun inferComposers(all: List<Performance>): List<Performance> {
        val performances = all.map { p ->
            if (p.segment.composer != null) return@map p
            val entry = FamousWorks.composerOf(p.segment.title, p.segment.fromAlbumTitle)?.let(ComposerDirectory::entry) ?: return@map p
            p.copy(segment = p.segment.copy(composer = Composer.of(entry)))
        }
        val known = performances.filter { it.segment.composer != null }
        return performances.map { p ->
            if (p.segment.composer != null) return@map p
            val ids = WorkIdentity.identifiers(p.segment.title)
            val genre = WorkIdentity.genre(p.segment.title)
            val candidates = known.filter { k ->
                val kIds = WorkIdentity.identifiers(k.segment.title)
                WorkIdentity.sameCatalog(ids, kIds) && !WorkIdentity.conflicts(ids, kIds) &&
                    genre != null && genre == WorkIdentity.genre(k.segment.title)
            }.mapNotNull { it.segment.composer }.distinctBy { it.key }
            val composer = candidates.singleOrNull() ?: return@map p
            p.copy(segment = p.segment.copy(composer = composer))
        }
    }

    /**
     * 同じ作曲家の演奏を作品にまとめる。
     *
     * @param onKind 演奏ごとに、作品の曲種を渡す（一覧から除く重複した演奏も含む）
     */
    private fun mergeWorks(list: List<Performance>, collator: Collator, locale: Locale, onKind: (Performance, WorkKind) -> Unit): List<Work> {
        val groups = mutableListOf<MutableList<Performance>>()
        for (p in list) {
            val g = groups.firstOrNull { g -> g.any { sameWork(it.segment, p.segment) } }
            if (g != null) g += p else groups += mutableListOf(p)
        }
        return groups.map { g ->
            val first = g.first()
            // 名前の書き方によっては曲種がわからない（「第5番 変ホ長調」）ので、どれかの演奏でわかればその曲種にする
            val kind = g.map { WorkKinds.classify(it.segment, it.album.title) }.firstOrNull { it != WorkKind.OTHER } ?: WorkKind.OTHER
            g.forEach { onKind(it, kind) }
            Work(
                // アルバムの並び順は言語で変わるので、最初の演奏ではなく、並び順によらない演奏の ID を使う
                key = "${first.segment.composer?.key ?: ComposerWorks.UNKNOWN_KEY}|${g.minOf { it.id }}",
                title = TitleLanguage.choose(g.map { it.segment.title }, locale),
                composer = first.segment.composer,
                performances = removeDuplicates(g).sortedWith(compareBy(collator) { it.performer.orEmpty() }),
                kind = kind,
            )
        }.sortedWith(compareBy(collator) { it.title })
    }

    /**
     * 同じ作曲家の 2 つの作品名が同じ作品か。正規化した名前が同じか、作品番号が同じか、曲種と番号が同じ場合（どれも番号が食い違わない場合だけ）。
     */
    private fun sameWork(a: WorkSegment, b: WorkSegment): Boolean {
        // アルバム名を作品名にした演奏は、名前が同じ場合だけまとめる（アルバム名の番号は作品の番号ではない）
        if (a.fromAlbumTitle || b.fromAlbumTitle) return titleKey(a.title) == titleKey(b.title)
        return sameWork(a.title, b.title)
    }

    /** 作品名の照合用のキー。[TextNorm.fold] に加えて、先頭の英語の冠詞を取り除く（「The Grand Canyon Suite」）。 */
    private fun titleKey(title: String): String = LEADING_ARTICLE.replace(TextNorm.fold(title), "")

    private val LEADING_ARTICLE = Regex("^(?:the|a|an) ")

    fun sameWork(a: String, b: String): Boolean {
        val ia = WorkIdentity.identifiers(a)
        val ib = WorkIdentity.identifiers(b)
        if (WorkIdentity.conflicts(ia, ib)) return false
        if (titleKey(a) == titleKey(b)) return true
        if (WorkIdentity.sameCatalog(ia, ib)) return true
        val genre = WorkIdentity.genre(a)
        return genre != null && genre == WorkIdentity.genre(b) && ia["no"] != null && ia["no"] == ib["no"]
    }

    /** 同じ録音の重複を取り除く。 */
    private fun removeDuplicates(list: List<Performance>): List<Performance> {
        val kept = mutableListOf<Performance>()
        for (p in list.sortedByDescending { quality(it) }) {
            if (kept.none { isDuplicate(it, p) }) kept += p
        }
        return kept
    }

    private fun isDuplicate(a: Performance, b: Performance): Boolean =
        a.album.key != b.album.key && a.tracks.size == b.tracks.size &&
            a.tracks.zip(b.tracks).all { (x, y) -> kotlin.math.abs(x.durationMs - y.durationMs) <= DUPLICATE_TOLERANCE_MS }

    private fun quality(p: Performance): Long {
        val t = p.tracks.first()
        val resolution = (t.sampleRate ?: 0).toLong() * (t.bitsPerSample ?: 16)
        val tags = listOfNotNull(t.composer, t.albumArtist).size
        return resolution * 10 + tags
    }
}
