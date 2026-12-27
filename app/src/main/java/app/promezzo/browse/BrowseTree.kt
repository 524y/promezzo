package app.promezzo.browse

import app.promezzo.library.Album
import app.promezzo.library.Catalog
import app.promezzo.library.ComposerWorks
import app.promezzo.library.LibraryText
import app.promezzo.library.Performance
import app.promezzo.library.Track
import app.promezzo.library.Work
import app.promezzo.library.WorkKind
import app.promezzo.library.composerName
import app.promezzo.library.heading
import app.promezzo.library.join
import app.promezzo.library.showsHeadings
import app.promezzo.ui.formatDuration

/**
 * 車の画面に出す一覧の 1 項目。
 *
 * @param playable 曲（選ぶと再生する）なら true、開いて次の一覧を出す項目なら false
 * @param artwork アルバムアートを読む曲。なければ null
 * @param group 項目の上に出す見出し。同じ見出しの項目は続けて並ぶ
 */
data class BrowseItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val playable: Boolean = false,
    val artwork: Track? = null,
    val group: String? = null,
)

/** 車の画面で選んだ曲から作る再生キュー。[index] は選んだ曲の位置。 */
sealed interface BrowseSelection {
    val index: Int

    /** アルバム全体 */
    data class InAlbum(val album: Album, override val index: Int) : BrowseSelection

    /** 作品の 1 つの演奏だけ */
    data class InPerformance(val performance: Performance, override val index: Int) : BrowseSelection
}

/**
 * Android Auto に出す一覧の階層（Android に依存しない）。スマホの画面と同じ階層にする。
 *
 * - 作曲家 → 作品 → 演奏 → 楽章（演奏が 1 つだけの作品は、演奏の一覧を飛ばす）
 * - アルバム → 曲
 * - ジャンル → アルバム → 曲（スマホの画面では、アルバムの一覧の絞り込みで選ぶ）
 *
 * 項目の ID は「種類/キー」の形式にする。再生キューの mediaId は数字だけ（MediaStore の ID）なので、必ず区別できる。
 * 曲の ID には、一覧の中の番号ではなく MediaStore の ID を使う。車が古い一覧を表示している間にライブラリが変わっても、
 * 別の曲を再生しない。1 曲は 1 つのアルバムと 1 つの演奏にだけ含まれるので、曲の ID だけで再生キューが決まる。
 *
 * [MAX_ITEMS] 件を超える一覧は、範囲の項目（「ア〜カ」など）に分ける（[split]）。
 */
class BrowseTree(private val albums: List<Album>, val catalog: Catalog, private val text: LibraryText) {

    /** [id] の項目を開いたときの一覧。[id] の項目がなければ null。 */
    fun children(id: String): List<BrowseItem>? {
        val (listId, range) = rangeOf(id) ?: (id to null)
        val all = fullList(listId) ?: return null
        return split(listId, all, range ?: all.indices)
    }

    /** [id] の項目の中身を、範囲に分ける前のすべての項目で返す。[id] の項目がなければ null。 */
    private fun fullList(id: String): List<BrowseItem>? = when (id) {
        ROOT -> tabs(text)
        COMPOSERS -> catalog.composers.map(::composerItem).ifEmpty { listOf(message(text.noMusic)) }
        ALBUMS -> albums.map(::albumItem).ifEmpty { listOf(message(text.noMusic)) }
        GENRES -> kinds.map(::kindItem).ifEmpty { listOf(message(text.noMusic)) }
        MESSAGE -> emptyList()
        else -> when (typeOf(id)) {
            COMPOSER -> composer(id)?.works?.map(::workItem)
            WORK -> work(id)?.performances?.map(::performanceItem)
            PERFORMANCE -> performance(id)?.let(::movementItems)
            ALBUM -> album(id)?.let(::trackItems)
            GENRE -> kind(id)?.let { albumsOf(it).map(::albumItem) }
            else -> null
        }
    }

    /**
     * 一覧 [listId] の全項目 [all] のうち、[range] の部分の一覧。[MAX_ITEMS] 件以内ならそのまま返し、超えるときは、
     * 項目の数がなるべく同じになるように範囲に分けて、範囲の項目を返す。範囲の中がまだ多ければ、開いたときにもう一度分ける。
     * 範囲が [all] に収まらなければ（曲が減った後の古い ID など）null。
     */
    private fun split(listId: String, all: List<BrowseItem>, range: IntRange): List<BrowseItem>? {
        if (range.isEmpty()) return emptyList()
        if (range.first < 0 || range.last > all.lastIndex) return null
        val size = range.count()
        if (size <= MAX_ITEMS) return all.slice(range)
        var capacity = MAX_ITEMS
        while (size > capacity * MAX_ITEMS) capacity *= MAX_ITEMS
        val count = (size + capacity - 1) / capacity
        return List(count) { i ->
            rangeItem(listId, all, range.first + size * i / count until range.first + size * (i + 1) / count)
        }
    }

    /** 一覧の一部の範囲を開く項目。曲は並び順の番号で、ほかの項目は名前の初めの部分で範囲を示す。 */
    private fun rangeItem(listId: String, all: List<BrowseItem>, range: IntRange): BrowseItem {
        val first = all[range.first]
        val last = all[range.last]
        val id = idOf(RANGE, "${range.first}-${range.last}/$listId")
        if (first.playable) return BrowseItem(id, text.trackRange(range.first + 1, range.last + 1), first.group ?: first.title)
        return BrowseItem(
            id = id,
            title = text.nameRange(
                headOf(first.title, all.getOrNull(range.first - 1)?.title),
                headOf(last.title, all.getOrNull(range.last + 1)?.title),
            ),
            subtitle = text.fullNameRange(first.title, last.title),
            artwork = first.artwork,
        )
    }

    /** [title] の初めの部分。隣の範囲の端の項目 [neighbor] と区別できる長さにする（[MAX_HEAD] 文字まで）。 */
    private fun headOf(title: String, neighbor: String?): String {
        val common = neighbor?.let { title.commonPrefixWith(it, ignoreCase = true).length } ?: 0
        val length = (common + 1).coerceAtMost(MAX_HEAD)
        if (length >= title.length) return title
        // サロゲートペアの途中で切らない
        val end = if (title[length - 1].isHighSurrogate()) length + 1 else length
        return title.substring(0, end).trimEnd()
    }

    /** 範囲の項目の ID [id] が指す一覧の ID と範囲。範囲の項目の ID でなければ null。 */
    private fun rangeOf(id: String): Pair<String, IntRange>? {
        if (typeOf(id) != RANGE) return null
        val (first, last) = RANGE_KEY.matchEntire(keyOf(id).substringBefore('/'))?.destructured ?: return null
        val range = (first.toIntOrNull() ?: return null)..(last.toIntOrNull() ?: return null)
        return if (range.isEmpty()) null else keyOf(id).substringAfter('/', "") to range
    }

    /** [id] の項目。なければ null。 */
    fun item(id: String): BrowseItem? = staticItem(id, text) ?: when (typeOf(id)) {
        COMPOSER -> composer(id)?.let(::composerItem)
        WORK -> work(id)?.let(::workItem)
        PERFORMANCE -> performance(id)?.let(::performanceItem)
        ALBUM -> album(id)?.let(::albumItem)
        GENRE -> kind(id)?.let(::kindItem)
        RANGE -> rangeOf(id)?.let { (listId, range) ->
            fullList(listId)?.takeIf { range.last <= it.lastIndex }?.let { rangeItem(listId, it, range) }
        }
        MOVEMENT, TRACK -> when (val s = select(id)) {
            is BrowseSelection.InPerformance -> movementItems(s.performance)[s.index]
            is BrowseSelection.InAlbum -> trackItems(s.album)[s.index]
            null -> null
        }
        else -> null
    }

    /** 曲の項目 [id] を選んだときの再生キュー。曲が見つからなければ（削除されたなど）null。 */
    fun select(id: String): BrowseSelection? {
        val trackId = keyOf(id).toLongOrNull() ?: return null
        return when (typeOf(id)) {
            MOVEMENT -> catalog.segmentsByAlbum.values.firstNotNullOfOrNull { list ->
                list.firstNotNullOfOrNull { p ->
                    p.tracks.indexOfId(trackId)?.let { BrowseSelection.InPerformance(p, it) }
                }
            }
            TRACK -> albums.firstNotNullOfOrNull { a -> a.tracks.indexOfId(trackId)?.let { BrowseSelection.InAlbum(a, it) } }
            else -> null
        }
    }

    private fun List<Track>.indexOfId(id: Long): Int? = indexOfFirst { it.id == id }.takeIf { it >= 0 }

    private fun composer(id: String) = keyOf(id).let { key -> catalog.composers.find { it.key == key } }

    private fun work(id: String): Work? =
        keyOf(id).let { key -> catalog.composers.firstNotNullOfOrNull { c -> c.works.find { it.key == key } } }

    private fun performance(id: String): Performance? =
        keyOf(id).let { key -> catalog.segmentsByAlbum.values.firstNotNullOfOrNull { list -> list.find { it.id == key } } }

    private fun album(id: String): Album? = keyOf(id).let { key -> albums.find { it.key == key } }

    /** アルバムのある曲種 */
    private val kinds: List<WorkKind> get() = WorkKind.entries.filter { kind -> albums.any { kind in catalog.kinds(it) } }

    private fun kind(id: String): WorkKind? = keyOf(id).let { key -> kinds.find { it.name == key } }

    private fun albumsOf(kind: WorkKind) = albums.filter { kind in catalog.kinds(it) }

    private fun kindItem(kind: WorkKind) = BrowseItem(idOf(GENRE, kind.name), text.kind(kind), text.albumCount(albumsOf(kind).size))

    private fun composerItem(c: ComposerWorks) =
        BrowseItem(idOf(COMPOSER, c.key), text.composerName(c.composer), text.works(c.works.size))

    /** 演奏が 1 つだけの作品は、開くとその演奏の楽章の一覧になる項目にする。 */
    private fun workItem(work: Work): BrowseItem {
        val first = work.performances.first()
        val single = work.performances.size == 1
        return BrowseItem(
            id = if (single) idOf(PERFORMANCE, first.id) else idOf(WORK, work.key),
            title = work.title,
            subtitle = if (single) {
                text.join(first.performer, text.tracks(first.tracks.size), formatDuration(first.durationMs))
            } else {
                text.performances(work.performances.size)
            },
            artwork = first.tracks.first(),
        )
    }

    private fun performanceItem(p: Performance) = BrowseItem(
        id = idOf(PERFORMANCE, p.id),
        title = p.performer ?: text.unknownPerformer,
        subtitle = text.join(p.album.title, text.tracks(p.tracks.size), formatDuration(p.durationMs)),
        artwork = p.tracks.first(),
    )

    private fun movementItems(p: Performance) = p.tracks.mapIndexed { i, t ->
        BrowseItem(idOf(MOVEMENT, t.id.toString()), p.segment.movements[i], formatDuration(t.durationMs), playable = true)
    }

    private fun albumItem(album: Album) = BrowseItem(
        id = idOf(ALBUM, album.key),
        title = album.title,
        subtitle = text.join(album.artist, text.tracks(album.tracks.size), formatDuration(album.durationMs)),
        artwork = album.tracks.first(),
    )

    /** アルバムの曲。スマホの画面と同じく、作品の名前を見出しにして楽章名を並べる。 */
    private fun trackItems(album: Album): List<BrowseItem> {
        val works = catalog.segmentsByAlbum[album.key].orEmpty()
        val headings = works.showsHeadings()
        val movements = works.flatMap { p -> p.tracks.mapIndexed { i, t -> t.id to (p to p.segment.movements[i]) } }.toMap()
        return album.tracks.map { t ->
            val (p, movement) = movements[t.id]?.takeIf { headings } ?: (null to t.title)
            BrowseItem(idOf(TRACK, t.id.toString()), movement, formatDuration(t.durationMs), playable = true, group = p?.let(text::heading))
        }
    }

    companion object {
        const val ROOT = "root"
        const val COMPOSERS = "composers"
        const val ALBUMS = "albums"
        const val GENRES = "genres"
        private const val MESSAGE = "message"

        private const val COMPOSER = "composer"
        private const val WORK = "work"
        private const val PERFORMANCE = "performance"
        private const val MOVEMENT = "movement"
        private const val ALBUM = "album"
        private const val TRACK = "track"
        private const val GENRE = "genre"
        private const val RANGE = "range"
        private val RANGE_KEY = Regex("(\\d+)-(\\d+)")

        /** 一覧 1 つの項目の上限。Android Auto は、これを超えた項目を知らせずに表示しないことがある（車で確認した）。 */
        const val MAX_ITEMS = 20

        /** 範囲の項目に出す、名前の初めの部分の最大の文字数 */
        private const val MAX_HEAD = 10

        /** 車の画面の上部に並ぶタブ（最大 4 つで、開ける項目だけを置ける）。 */
        fun tabs(text: LibraryText) =
            listOf(BrowseItem(COMPOSERS, text.composers), BrowseItem(ALBUMS, text.albums), BrowseItem(GENRES, text.genres))

        /** 一覧の代わりに出す知らせ。選んでも再生しないよう、開くと空の一覧になる項目にする。 */
        fun message(text: String) = BrowseItem(MESSAGE, text)

        /** ライブラリを読み込まなくてもわかる項目。 */
        fun staticItem(id: String, text: LibraryText): BrowseItem? = when (id) {
            ROOT -> BrowseItem(ROOT, "promezzo")
            MESSAGE -> message("")
            else -> tabs(text).find { it.id == id }
        }

        /** 曲の項目の ID か。 */
        fun isTrackId(id: String): Boolean = typeOf(id).let { it == MOVEMENT || it == TRACK }

        /** キーにも「/」が入ることがあるので、最初の「/」で分ける。一覧の大きさに上限があるので、長くなるエンコードはしない。 */
        private fun idOf(type: String, key: String) = "$type/$key"

        private fun typeOf(id: String) = id.substringBefore('/', "")

        private fun keyOf(id: String) = id.substringAfter('/', "")
    }
}
