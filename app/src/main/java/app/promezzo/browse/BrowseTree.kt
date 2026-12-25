package app.promezzo.browse

import app.promezzo.library.Album
import app.promezzo.library.Catalog
import app.promezzo.library.ComposerWorks
import app.promezzo.library.Performance
import app.promezzo.library.Track
import app.promezzo.library.Work
import app.promezzo.library.showsHeadings
import app.promezzo.ui.formatDuration
import java.net.URLDecoder
import java.net.URLEncoder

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
 *
 * 項目の ID は「種類/キー」の形式にする。再生キューの mediaId は数字だけ（MediaStore の ID）なので、必ず区別できる。
 * 曲の ID には、一覧の中の番号ではなく MediaStore の ID を使う。車が古い一覧を表示している間にライブラリが変わっても、
 * 別の曲を再生しない。1 曲は 1 つのアルバムと 1 つの演奏にだけ含まれるので、曲の ID だけで再生キューが決まる。
 */
class BrowseTree(private val albums: List<Album>, private val catalog: Catalog) {

    /** [id] の項目を開いたときの一覧。[id] の項目がなければ null。 */
    fun children(id: String): List<BrowseItem>? = when (id) {
        ROOT -> TABS
        COMPOSERS -> catalog.composers.map(::composerItem).ifEmpty { listOf(EMPTY) }
        ALBUMS -> albums.map(::albumItem).ifEmpty { listOf(EMPTY) }
        MESSAGE -> emptyList()
        else -> when (typeOf(id)) {
            COMPOSER -> composer(id)?.works?.map(::workItem)
            WORK -> work(id)?.performances?.map(::performanceItem)
            PERFORMANCE -> performance(id)?.let(::movementItems)
            ALBUM -> album(id)?.let(::trackItems)
            else -> null
        }
    }

    /** [id] の項目。なければ null。 */
    fun item(id: String): BrowseItem? = staticItem(id) ?: when (typeOf(id)) {
        COMPOSER -> composer(id)?.let(::composerItem)
        WORK -> work(id)?.let(::workItem)
        PERFORMANCE -> performance(id)?.let(::performanceItem)
        ALBUM -> album(id)?.let(::albumItem)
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

    private fun composerItem(c: ComposerWorks) =
        BrowseItem(idOf(COMPOSER, c.key), c.title, "${c.works.size} 作品")

    /** 演奏が 1 つだけの作品は、開くとその演奏の楽章の一覧になる項目にする。 */
    private fun workItem(work: Work): BrowseItem {
        val first = work.performances.first()
        val single = work.performances.size == 1
        return BrowseItem(
            id = if (single) idOf(PERFORMANCE, first.id) else idOf(WORK, work.key),
            title = work.title,
            subtitle = if (single) {
                join(first.performer, "${first.tracks.size} 曲", formatDuration(first.durationMs))
            } else {
                "${work.performances.size} 演奏"
            },
            artwork = first.tracks.first(),
        )
    }

    private fun performanceItem(p: Performance) = BrowseItem(
        id = idOf(PERFORMANCE, p.id),
        title = p.performer ?: "演奏者不明",
        subtitle = join(p.album.title, "${p.tracks.size} 曲", formatDuration(p.durationMs)),
        artwork = p.tracks.first(),
    )

    private fun movementItems(p: Performance) = p.tracks.mapIndexed { i, t ->
        BrowseItem(idOf(MOVEMENT, t.id.toString()), p.segment.movements[i], formatDuration(t.durationMs), playable = true)
    }

    private fun albumItem(album: Album) = BrowseItem(
        id = idOf(ALBUM, album.key),
        title = album.title,
        subtitle = join(album.artist, "${album.tracks.size} 曲", formatDuration(album.durationMs)),
        artwork = album.tracks.first(),
    )

    /** アルバムの曲。スマホの画面と同じく、作品の名前を見出しにして楽章名を並べる。 */
    private fun trackItems(album: Album): List<BrowseItem> {
        val works = catalog.segmentsByAlbum[album.key].orEmpty()
        val headings = works.showsHeadings()
        val movements = works.flatMap { p -> p.tracks.mapIndexed { i, t -> t.id to (p to p.segment.movements[i]) } }.toMap()
        return album.tracks.map { t ->
            val (p, movement) = movements[t.id]?.takeIf { headings } ?: (null to t.title)
            BrowseItem(idOf(TRACK, t.id.toString()), movement, formatDuration(t.durationMs), playable = true, group = p?.heading)
        }
    }

    private fun join(vararg parts: String?) = parts.filterNotNull().joinToString(" ・ ")

    companion object {
        const val ROOT = "root"
        const val COMPOSERS = "composers"
        const val ALBUMS = "albums"
        private const val MESSAGE = "message"

        private const val COMPOSER = "composer"
        private const val WORK = "work"
        private const val PERFORMANCE = "performance"
        private const val MOVEMENT = "movement"
        private const val ALBUM = "album"
        private const val TRACK = "track"

        /** 車の画面の上部に並ぶタブ（最大 4 つで、開ける項目だけを置ける）。 */
        val TABS = listOf(BrowseItem(COMPOSERS, "作曲家"), BrowseItem(ALBUMS, "アルバム"))

        private val EMPTY = message("音楽ファイルが見つかりません")

        /** 一覧の代わりに出す知らせ。選んでも再生しないよう、開くと空の一覧になる項目にする。 */
        fun message(text: String) = BrowseItem(MESSAGE, text)

        /** ライブラリを読み込まなくてもわかる項目。 */
        fun staticItem(id: String): BrowseItem? = when (id) {
            ROOT -> BrowseItem(ROOT, "promezzo")
            MESSAGE -> message("")
            else -> TABS.find { it.id == id }
        }

        /** 曲の項目の ID か。 */
        fun isTrackId(id: String): Boolean = typeOf(id).let { it == MOVEMENT || it == TRACK }

        private fun idOf(type: String, key: String) = "$type/${URLEncoder.encode(key, "UTF-8")}"

        private fun typeOf(id: String) = id.substringBefore('/', "")

        private fun keyOf(id: String): String = try {
            URLDecoder.decode(id.substringAfter('/', ""), "UTF-8")
        } catch (e: IllegalArgumentException) {
            ""
        }
    }
}
