package app.promezzo.library

import android.content.res.Resources
import app.promezzo.R

/** 作曲家、作品、アルバムの一覧に出す文言。JVM のテストで差し替えられるよう、Android のリソースと分ける。 */
interface LibraryText {
    val composers: String
    val albums: String
    val genres: String
    val unknownComposer: String
    val unknownPerformer: String
    val noMusic: String

    /** 1 行に並べる項目の区切り */
    val separator: String

    fun kind(kind: WorkKind): String
    fun albumCount(count: Int): String
    fun works(count: Int): String
    fun performances(count: Int): String
    fun tracks(count: Int): String

    /** 曲の範囲。[first] と [last] は 1 から始まる番号 */
    fun trackRange(first: Int, last: Int): String

    /** 名前の初めの部分で示す範囲 */
    fun nameRange(first: String, last: String): String

    /** 省略しない名前で示す範囲 */
    fun fullNameRange(first: String, last: String): String

    fun composerAndWork(composer: String, work: String): String

    /** 作品名の代わりにアルバム名を使った作品の見出し */
    fun fromAlbumTitle(heading: String): String
}

/** [parts] のうち null でないものを、1 行に並べる。 */
fun LibraryText.join(vararg parts: String?): String = parts.filterNotNull().joinToString(separator)

/** 作曲家の名前。[composer] が null なら「作曲家不明」 */
fun LibraryText.composerName(composer: Composer?): String = composer?.displayName ?: unknownComposer

/** 作曲家と作品名。作曲家がわからなければ作品名だけ */
fun LibraryText.workTitle(composer: Composer?, title: String): String =
    composer?.let { composerAndWork(it.displayName, title) } ?: title

/** アルバムの曲の一覧に出す、作品の見出し */
fun LibraryText.heading(performance: Performance): String =
    workTitle(performance.segment.composer, performance.segment.title)
        .let { if (performance.segment.fromAlbumTitle) fromAlbumTitle(it) else it }

/** 文言は呼ばれるたびに読むので、[resources] の言語が変わると新しい言語になる。 */
class ResourceLibraryText(private val resources: Resources) : LibraryText {
    override val composers get() = resources.getString(R.string.composers)
    override val albums get() = resources.getString(R.string.albums)
    override val genres get() = resources.getString(R.string.genres)
    override val unknownComposer get() = resources.getString(R.string.unknown_composer)
    override val unknownPerformer get() = resources.getString(R.string.unknown_performer)
    override val noMusic get() = resources.getString(R.string.no_music)
    override val separator get() = resources.getString(R.string.separator)

    override fun kind(kind: WorkKind) = resources.getString(
        when (kind) {
            WorkKind.SYMPHONY -> R.string.kind_symphony
            WorkKind.CONCERTO -> R.string.kind_concerto
            WorkKind.ORCHESTRAL -> R.string.kind_orchestral
            WorkKind.INSTRUMENTAL -> R.string.kind_instrumental
            WorkKind.VOCAL -> R.string.kind_vocal
            WorkKind.OTHER -> R.string.kind_other
        },
    )

    override fun albumCount(count: Int) = resources.getQuantityString(R.plurals.album_count, count, count)
    override fun works(count: Int) = resources.getQuantityString(R.plurals.work_count, count, count)
    override fun performances(count: Int) = resources.getQuantityString(R.plurals.performance_count, count, count)
    override fun tracks(count: Int) = resources.getQuantityString(R.plurals.track_count, count, count)
    override fun trackRange(first: Int, last: Int) = resources.getString(R.string.track_range, first, last)
    override fun nameRange(first: String, last: String) = resources.getString(R.string.name_range, first, last)
    override fun fullNameRange(first: String, last: String) = resources.getString(R.string.full_name_range, first, last)
    override fun composerAndWork(composer: String, work: String) = resources.getString(R.string.composer_and_work, composer, work)
    override fun fromAlbumTitle(heading: String) = resources.getString(R.string.work_from_album_title, heading)
}
