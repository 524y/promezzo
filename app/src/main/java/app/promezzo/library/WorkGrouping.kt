package app.promezzo.library

/**
 * アルバムの中の 1 つの作品（の演奏）。[tracks] はアルバムの中で続いている曲で、[movements] は曲ごとの楽章名。
 *
 * @param fromAlbumTitle 作品名を曲名から決められず、アルバム名を作品名にした（[title] はアルバム名）
 */
data class WorkSegment(
    val title: String,
    val composer: Composer?,
    val tracks: List<Track>,
    val movements: List<String>,
    val fromAlbumTitle: Boolean,
)

/**
 * アルバムの曲を作品にまとめる。タグに作品名がないので、曲名から推定する。
 *
 * アルバムの中で続いている曲を、次のどれかに当てはまる間は同じ作品とする（作曲家が違えば別の作品）：
 * - 楽章の印（[TitleParser.parse]）の前の作品名が同じ（誤字程度の違いは同じとみなす）
 * - 楽章の印がない曲どうしで、曲名の先頭の共通部分が作品名らしい（「Symphony No1. Op.68 Allegro」「惑星(火星 …)」）
 *
 * どちらの場合も、作品番号や番号（[WorkIdentity]）が違えば別の作品にする。
 * 楽章の印だけの曲（「I. Langsam」）が続く場合と、作品名を決められない曲（ほかの曲と共通部分がない曲）が 3 曲以上続く場合は、
 * アルバム名を作品名にして 1 つにまとめる。
 * ただし番号を持つ曲（「Waltz No. 1 …, Op. 18」）は、1 曲で 1 つの作品にする。
 */
object WorkGrouping {

    private enum class Kind {
        /** 楽章の印があり、印の前に作品名がある */
        MARKED,
        /** 楽章の印があるが、作品名がない（「I. Langsam」） */
        MARKED_NO_WORK,
        /** 楽章の印がなく、前後の曲との共通部分を作品名にした */
        PREFIX,
        /** 作品名を決められない */
        NONE,
    }

    private class Item(val track: Track, val composer: Composer?) {
        val cleaned = TitleParser.clean(track.title)
        val parsed = TitleParser.parse(cleaned)
        val ids = WorkIdentity.identifiers(parsed?.work ?: cleaned)
    }

    private class Group(var kind: Kind, val items: MutableList<Item>, var work: String?)

    fun group(album: Album, composers: List<Composer?> = ComposerResolver.resolveAlbum(album.tracks)): List<WorkSegment> {
        val items = album.tracks.mapIndexed { i, t -> Item(t, composers[i]) }
        val groups = mutableListOf<Group>()
        for (item in items) {
            val last = groups.lastOrNull()
            if (last == null || !tryJoin(last, item)) groups += newGroup(item)
        }
        return mergeUnnamed(groups).map { toSegment(it, album) }
    }

    private fun newGroup(item: Item): Group = when {
        item.parsed?.work != null -> Group(Kind.MARKED, mutableListOf(item), item.parsed.work)
        item.parsed != null -> Group(Kind.MARKED_NO_WORK, mutableListOf(item), null)
        else -> Group(Kind.NONE, mutableListOf(item), null)
    }

    private fun tryJoin(group: Group, item: Item): Boolean {
        val first = group.items.first()
        if (first.composer?.key != item.composer?.key) return false
        if (WorkIdentity.conflicts(first.ids, item.ids)) return false
        return when (group.kind) {
            Kind.MARKED -> item.parsed?.work != null && similar(group.work!!, item.parsed.work)
            Kind.MARKED_NO_WORK -> item.parsed != null && item.parsed.work == null
            Kind.PREFIX -> item.parsed == null && startsWithWork(item.cleaned, group.work!!)
            Kind.NONE -> {
                if (group.items.size != 1) return false
                // 楽章の印のない 1 曲目に、印のある曲が続く（「Images #1, L 110 - Reflets…」「Images #1, L 110 - 2. Hommage…」）
                val work = item.parsed?.work
                if (work != null) {
                    if (!startsWithWork(first.cleaned, work) || first.cleaned == work) return false
                    group.kind = Kind.MARKED
                    group.work = work
                    group.items += item
                    return true
                }
                if (item.parsed != null) return false
                val prefix = commonWork(first.cleaned, item.cleaned) ?: return false
                group.kind = Kind.PREFIX
                group.work = prefix
                true
            }
        }.also { if (it) group.items += item }
    }

    /**
     * 作品名を決められない曲（[Kind.NONE] の 1 曲だけのグループ）が続いていれば、アルバム名の作品 1 つにまとめる。
     * 番号を持つ曲はまとめない。
     */
    private fun mergeUnnamed(groups: List<Group>): List<Group> {
        val out = mutableListOf<Group>()
        for (g in groups) {
            val prev = out.lastOrNull()
            val unnamed = g.kind == Kind.NONE && g.items.first().ids.isEmpty()
            if (unnamed && prev != null && prev.kind == Kind.NONE && prev.work == ALBUM &&
                prev.items.first().composer?.key == g.items.first().composer?.key
            ) {
                prev.items += g.items
            } else if (unnamed) {
                out += Group(Kind.NONE, g.items.toMutableList(), ALBUM)
            } else {
                out += g
            }
        }
        // アルバム名にまとめた結果が [MIN_ALBUM_RUN] 曲より少なければ、1 曲ずつ曲名を作品名にする
        return out.flatMap { g ->
            if (g.kind == Kind.NONE && g.work == ALBUM && g.items.size < MIN_ALBUM_RUN) {
                g.items.map { Group(Kind.NONE, mutableListOf(it), null) }
            } else {
                listOf(g)
            }
        }
    }

    private fun toSegment(g: Group, album: Album): WorkSegment {
        val tracks = g.items.map { it.track }
        val composer = g.items.first().composer
        return when (g.kind) {
            Kind.MARKED -> WorkSegment(
                display(g.work!!), composer, tracks,
                g.items.map { item ->
                    display(item.parsed?.movement ?: TitleParser.trimWork(item.cleaned.substring(g.work!!.length)) ?: item.cleaned)
                },
                false,
            )
            Kind.PREFIX -> WorkSegment(
                display(g.work!!), composer, tracks,
                g.items.map { item ->
                    val rest = TitleParser.trimWork(item.cleaned.substring(minOf(g.work!!.length, item.cleaned.length)))
                        ?.let { if (it.endsWith(")") && it.count { c -> c == '(' } < it.count { c -> c == ')' }) it.dropLast(1).trim() else it }
                    display(rest ?: item.cleaned)
                },
                false,
            )
            Kind.MARKED_NO_WORK -> WorkSegment(albumWorkTitle(album), composer, tracks, g.items.map { display(it.parsed!!.movement) }, true)
            Kind.NONE ->
                if (g.work == ALBUM) {
                    WorkSegment(albumWorkTitle(album), composer, tracks, g.items.map { display(it.cleaned) }, true)
                } else {
                    val title = display(g.items.first().cleaned)
                    WorkSegment(title, composer, tracks, listOf(title), false)
                }
        }
    }

    /** 2 つの作品名が同じか。誤字程度（長さの 1 割以下）の違いは同じとみなす。 */
    fun similar(a: String, b: String): Boolean {
        val fa = TextNorm.fold(a)
        val fb = TextNorm.fold(b)
        if (fa == fb) return true
        if (WorkIdentity.conflicts(WorkIdentity.identifiers(a), WorkIdentity.identifiers(b))) return false
        return TextNorm.editDistance(fa, fb) <= maxOf(1, minOf(fa.length, fb.length) / 10)
    }

    private fun startsWithWork(cleaned: String, work: String): Boolean =
        cleaned == work || (cleaned.startsWith(work) && (isSeparator(cleaned[work.length]) || isSeparator(work.last())))

    /**
     * 2 つの曲名の先頭の共通部分から、作品名を決める。共通部分の中の区切り（[CUT_SEPARATORS] の順に優先する）で切り、
     * 区切りがなければ最後の空白で切る。作品名らしくない（短い、残りが番号だけ）場合は null。
     */
    fun commonWork(a: String, b: String): String? {
        if (a == b) return a
        var n = 0
        while (n < a.length && n < b.length && a[n] == b[n]) n++
        val common = a.substring(0, n)
        // 共通部分の直後が両方とも区切りなら、共通部分の末尾も区切りの候補にする（「… -- Adagio」と「… -- Adagio - Allegro」）
        val searchIn = if ((n == a.length || isSeparator(a[n])) && (n == b.length || isSeparator(b[n]))) common + " " else common
        var cut = -1
        for (sep in CUT_SEPARATORS) {
            val pos = searchIn.lastIndexOf(sep)
            if (pos > 0) {
                // 閉じ括弧は括弧の後で切る
                cut = if (sep in CLOSING) pos + sep.length else pos
                break
            }
        }
        if (cut < 0) cut = common.lastIndexOf(' ').takeIf { it > 0 } ?: return null
        cut = minOf(cut, n)
        val work = TitleParser.trimWork(a.substring(0, cut)) ?: return null
        val restOfA = TitleParser.trimWork(a.substring(cut)) ?: ""
        val restOfB = TitleParser.trimWork(b.substring(cut)) ?: ""
        if (PURE_NUMBER.matches(restOfA) && PURE_NUMBER.matches(restOfB)) return null
        val cjk = work.any { it.code >= 0x3000 }
        if (work.length < if (cjk) 2 else 8) return null
        return work
    }

    private fun isSeparator(c: Char): Boolean = c.isWhitespace() || c in SEPARATOR_CHARS

    private fun albumWorkTitle(album: Album): String {
        var s = TextNorm.nfkc(album.title)
        for (r in ALBUM_NOISE) s = r.replace(s, "").trim()
        // 先頭の作曲家名（「ホルスト:惑星」「Mahler - Symphony no. 1」）
        ALBUM_COMPOSER_PREFIX.find(s)?.let { m ->
            if (ComposerDirectory.matchPiece(m.groupValues[1]) != null && m.value.length < s.length) s = s.substring(m.value.length).trim()
        }
        return display(s.ifEmpty { album.title })
    }

    private fun display(s: String): String = s.replace(TitleParser.SEP, ' ').replace(Regex("\\s+"), " ").trim()

    private const val ALBUM = "\u0000album"

    /** 作品名を決められない曲がこの数以上続いたら、アルバム名の作品にまとめる（「惑星」「くるみ割り人形」） */
    private const val MIN_ALBUM_RUN = 3
    private val SEPARATOR_CHARS = setOf(':', '：', '-', '–', '(', ')', '（', '）', '「', '」', '《', '》', '/', ',', ';', '・', TitleParser.SEP)
    /** 共通部分を切る区切り。前のものほど優先する。 */
    private val CUT_SEPARATORS = listOf(
        TitleParser.SEP.toString(), " -- ", ":", "：", " - ", " – ", "」", "》", "(", "（", ";", "/", ",",
    )
    private val CLOSING = setOf("」", "》")
    private val PURE_NUMBER = Regex("[#\\d\\s.]*")
    private val ALBUM_COMPOSER_PREFIX = Regex("^([^:：]+?)\\s*(?:[:：]|\\s[-–]\\s)\\s*")
    private val ALBUM_NOISE = listOf(
        Regex("\\[[^\\]]*\\]"),
        Regex("(?i)\\((?:[^()]*remaster[^()]*|dis[ck]\\s*\\d+|\\d+(?:\\.\\d+)?\\s*khz\\s*/\\s*\\d+\\s*bit)\\)"),
        Regex("(?i)\\b(?:dis[ck])\\s*\\d+\\b"),
    )
}
