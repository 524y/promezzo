package app.promezzo.library

import java.util.Locale

/** 作曲家。辞書にある作曲家は id で、辞書にない作曲家はタグの表記を正規化した文字列で区別する。 */
data class Composer(val key: String, val displayName: String) {

    /** 表示名を [locale] の言語にしたもの。辞書にない作曲家はタグの表記のまま */
    fun localized(locale: Locale): Composer =
        entry?.let { copy(displayName = if (locale.language == Locale.JAPANESE.language) it.japaneseName else it.englishName) } ?: this

    /** 辞書の項目。辞書にない作曲家は null */
    val entry: ComposerDirectory.Entry?
        get() = if (key.startsWith(ID_PREFIX)) ComposerDirectory.entry(key.removePrefix(ID_PREFIX)) else null

    companion object {
        private const val ID_PREFIX = "id:"

        /** 表示名は日本語。一覧を作るときに、画面の言語にする（[localized]） */
        fun of(entry: ComposerDirectory.Entry) = Composer("$ID_PREFIX${entry.id}", entry.japaneseName)

        /** 辞書にない作曲家。生没年を取り除き、「/」で同じ名前を併記していれば 1 つにする。 */
        fun raw(tag: String): Composer? {
            val parts = tag.split('/')
                .map { TextNorm.nfkc(LIFE_YEARS.replace(it, "")).trim(' ', ',') }
                .filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            val name = if (parts.map { TextNorm.fold(it) }.distinct().size == 1) parts[0] else parts.joinToString(" / ")
            return Composer("raw:${TextNorm.fold(name)}", name)
        }

        private val LIFE_YEARS = Regex("\\(\\s*\\d{3,4}\\s*[-–]\\s*\\d{0,4}\\s*\\)")
    }
}

/**
 * 曲の作曲家を、タグがない曲も含めて推定する。
 *
 * 1 曲ごとに次の順で調べ、最初に見つかったものを使う：
 * 1. 曲名の断片（「Mozart: …」「カノン - パッヘルベル」「…(ドビュッシー)」「シベリウス　ヴァイオリン協奏曲」「Mendelssohn-…」）。
 *    コンピレーションでは全曲に同じ COMPOSER が入っていることがあるので、COMPOSER より優先する
 * 2. COMPOSER（辞書の作曲家が 1 人だけ含まれていればその作曲家、それ以外はタグの表記のまま）
 * 3. ARTIST が作曲家名（「Bruckner, Anton」「Gustav Mahler」「Wolfgang Amadeus Mozart (1756-1791)」）
 * 4. 曲名の作品番号（BWV ならバッハ、K. ならモーツァルトなど）
 * 5. アルバム名とフォルダ名の断片（「ホルスト:惑星」「Gustav Mahler - Symphony No. 4」）。
 *    複数の作曲家の名前があれば（「Sibelius & Bruch」）使わない
 *
 * それでも決まらない曲は、アルバムのほかの曲の作曲家が 1 人だけなら、その作曲家とする。
 */
object ComposerResolver {

    /** アルバムの曲（[tracks]）の作曲家を、同じ順に返す。わからない曲は null。 */
    fun resolveAlbum(tracks: List<Track>): List<Composer?> {
        val own = tracks.map { resolveTrack(it) }
        val distinct = own.filterNotNull().distinctBy { it.key }
        val albumComposer = distinct.singleOrNull()
        return own.map { it ?: albumComposer }
    }

    fun resolveTrack(track: Track): Composer? {
        titlePieces(track.title).firstNotNullOfOrNull { ComposerDirectory.matchPiece(it) }?.let { return Composer.of(it) }
        track.composer?.takeIf { it.isNotBlank() }?.let { tag ->
            val found = ComposerDirectory.findIn(tag)
            return if (found.size == 1) Composer.of(found[0]) else Composer.raw(tag)
        }
        track.artist?.let { artist ->
            val name = LIFE_YEARS.replace(artist, " ")
            val found = ComposerDirectory.findIn(name)
            if (found.size == 1 && TextNorm.fold(name).split(' ').size <= MAX_ARTIST_TOKENS) return Composer.of(found[0])
        }
        val ids = WorkIdentity.identifiers(track.title)
        CATALOG_COMPOSERS.firstNotNullOfOrNull { (kind, id) -> if (kind in ids) ComposerDirectory.entry(id) else null }
            ?.let { return Composer.of(it) }
        val albumFirstWord = TextNorm.nfkc(track.album).substringBefore(' ')
        val hints = (namePieces(track.album) + albumFirstWord + folderPieces(track.relativePath))
            .mapNotNull { ComposerDirectory.matchPiece(it) }
            .distinct()
        return hints.singleOrNull()?.let { Composer.of(it) }
    }

    /** 曲名を作曲家名が入りうる断片に分ける。最初の空白までの語と、最初の「-」までの語も加える。 */
    fun titlePieces(title: String): List<String> {
        val s = TextNorm.nfkc(title)
        val pieces = PIECE_SEPARATORS.split(s).map { it.trim() }.filter { it.isNotEmpty() }
        return pieces + listOf(s.substringBefore(' '), s.substringBefore('-'))
    }

    /**
     * アルバム名やフォルダ名の断片。「作曲家:」「作曲家 - 」の部分と、そこに並んだ名前（「Sibelius & Bruch」は 2 つ）。
     */
    private fun namePieces(name: String): List<String> {
        val s = TextNorm.nfkc(name)
        val parts = s.split(Regex("\\s*[:：]\\s*|\\s+[-–]\\s+|_\\s+")).dropLast(1).ifEmpty { listOf(s) }
        return parts.flatMap { it.split(Regex("\\s*(?:&|/|,|;| and | und )\\s*")) }.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** アルバムのフォルダとその親のフォルダの名前の断片。 */
    private fun folderPieces(relativePath: String?): List<String> =
        relativePath.orEmpty().trimEnd('/').split('/').takeLast(2).flatMap { namePieces(it) }

    private val LIFE_YEARS = Regex("\\(\\s*\\d{3,4}\\s*[-–]\\s*\\d{0,4}\\s*\\)")

    /** 作品番号の種類と、その番号を使う作曲家 */
    private val CATALOG_COMPOSERS = listOf("bwv" to "bach-js", "k" to "mozart", "rv" to "vivaldi", "hwv" to "handel", "hob" to "haydn")

    /** ARTIST が作曲家名かどうかを判断する語の数の上限（演奏者の長い表記を除く） */
    private const val MAX_ARTIST_TOKENS = 4

    private val PIECE_SEPARATORS = Regex("\\s*[:：()（）～~「」《》『』]\\s*|\\s+[-–]\\s+")
}
