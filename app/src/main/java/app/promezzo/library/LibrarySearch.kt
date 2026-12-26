package app.promezzo.library

/**
 * アルバム、作品、曲の検索。
 *
 * 検索語を空白で区切り、すべての語を含むものを探す。語の順番は問わない。曲名のほかに、作品名、作曲家（辞書の別名も）、演奏者、
 * アルバム名も調べる。表記の違いは [key] と [identityTerms] で吸収する。
 *
 * 作るときにライブラリ全体の照合用の文字列を用意するので、メインスレッドでは作らない。
 */
class LibrarySearch(albums: List<Album>, catalog: Catalog) {

    /** 見つかった曲。[index] はアルバムの中の位置。 */
    data class Song(val album: Album, val index: Int) {
        val track: Track get() = album.tracks[index]
    }

    /** 検索の結果。どの一覧も、名前にすべての語を含むものが先で、同じなら元の一覧の順。 */
    data class Result(
        val query: String,
        val albums: List<Album> = emptyList(),
        val works: List<Work> = emptyList(),
        val songs: List<Song> = emptyList(),
    ) {
        val isEmpty: Boolean get() = albums.isEmpty() && works.isEmpty() && songs.isEmpty()
    }

    /**
     * @property name 名前だけの、照合用の文字列
     * @property texts 調べる文字列。どれか 1 つがすべての語を含めば一致とする（作品では演奏ごとに 1 つ。別々の演奏の
     *   演奏者とアルバム名の組み合わせで一致しないように分ける）
     */
    private class Entry<T>(val item: T, val name: String, val texts: List<String>)

    private val albumEntries: List<Entry<Album>>
    private val workEntries: List<Entry<Work>>
    private val songEntries: List<Entry<Song>>

    init {
        // 同じ作品の別の演奏の作品名でも見つかるようにする（「Symphony No. 5」の演奏を「運命」で）
        val works = catalog.composers.flatMap { it.works }
        val workTerms = works.associateWith { w -> w.performances.map { it.segment.title }.distinct().flatMap { titleTerms(it) } }
        val termsByPerformance = workTerms.flatMap { (w, terms) -> w.performances.map { it.id to terms } }.toMap()

        albumEntries = albums.map { album ->
            val composers = catalog.segmentsByAlbum[album.key].orEmpty().mapNotNull { it.segment.composer }.distinct()
            val terms = listOf(album.title, album.artist) + album.tracks.map { it.artist }.distinct() + composers.flatMap { composerTerms(it) }
            Entry(album, key(album.title), listOf(text(terms)))
        }
        workEntries = works.map { work ->
            val common = workTerms.getValue(work) + composerTerms(work.composer)
            Entry(work, key(work.title), work.performances.map { p -> text(common + p.performer + p.album.title) })
        }
        songEntries = albums.flatMap { album ->
            val performances = catalog.segmentsByAlbum[album.key].orEmpty().flatMap { p -> p.tracks.map { it.id to p } }.toMap()
            album.tracks.mapIndexed { i, track ->
                val p = performances[track.id]
                // 重複した録音は作品の一覧に入っていないので、その演奏の作品名だけを使う
                val work = p?.let { termsByPerformance[it.id] ?: titleTerms(it.segment.title) }.orEmpty()
                val terms = listOf(track.title, track.artist, track.composer, track.albumArtist, album.title) +
                    work + composerTerms(p?.segment?.composer)
                Entry(Song(album, i), key(track.title), listOf(text(terms)))
            }
        }
    }

    fun search(query: String): Result {
        val words = words(query)
        if (words.isEmpty()) return Result(query)
        return Result(query, find(albumEntries, words), find(workEntries, words), find(songEntries, words))
    }

    private fun <T> find(entries: List<Entry<T>>, words: List<String>): List<T> =
        entries.filter { e -> e.texts.any { containsAll(it, words) } }
            .sortedBy { if (containsAll(it.name, words)) 0 else 1 }
            .map { it.item }

    companion object {

        private fun containsAll(text: String, words: List<String>) = words.all { contains(text, it) }

        /** 語を含むか。数字の途中では一致させない（「5」は「No. 5」に一致し、「No. 15」や「Op. 55」には一致しない）。 */
        private fun contains(text: String, word: String): Boolean {
            var pos = text.indexOf(word)
            while (pos >= 0) {
                val end = pos + word.length
                val splitsNumber = (word.first().isDigit() && pos > 0 && text[pos - 1].isDigit()) ||
                    (word.last().isDigit() && end < text.length && text[end].isDigit())
                if (!splitsNumber) return true
                pos = text.indexOf(word, pos + 1)
            }
            return false
        }

        /** 検索語を、照合用の語に分ける。「K331」は「k」と「331」に分け、「K. 331」にも一致させる。 */
        private fun words(query: String): List<String> =
            key(query, joinJapanese = false).split(' ').flatMap { LETTER_AND_DIGIT.split(it) }.filter { it.isNotEmpty() }.distinct()

        private fun text(terms: List<String?>): String = terms.filterNotNull().map { key(it) }.distinct().joinToString("\n")

        private fun composerTerms(composer: Composer?): List<String> {
            if (composer == null) return emptyList()
            return listOf(composer.displayName) + composer.entry?.aliases.orEmpty()
        }

        private fun titleTerms(title: String): List<String> = listOf(title) + identityTerms(title)

        /** 曲種と番号の、ほかの言語や表記での書き方（「Symphony #9」なら「交響曲第9番」「symphony no 9」など）。 */
        private fun identityTerms(title: String): List<String> {
            val names = WorkIdentity.genreNames(title)
            val number = WorkIdentity.identifiers(title)["no"] ?: return names
            return listOf("第${number}番", "no $number") + names.flatMap { listOf("${it}第${number}番", "$it no $number") }
        }

        /**
         * 照合用の文字列。[TextNorm.fold] に加えて、日本語の入力と表記の違いをそろえる：
         * 漢数字の番号（「第九」→「第9」）、ひらがな（カタカナに）、「ヴ」（「ヴァイオリン」→「バイオリン」）、
         * 日本語の間の空白と中黒（[joinJapanese]。「ピアノ・ソナタ」→「ピアノソナタ」）。
         */
        private fun key(s: String, joinJapanese: Boolean = true): String {
            var k = KANJI_NUMBER.replace(TextNorm.fold(s)) { "第${kanjiNumber(it.groupValues[1])}" }
            k = String(CharArray(k.length) { i -> if (k[i] in 'ぁ'..'ゖ') k[i] + ('ァ' - 'ぁ') else k[i] })
            k = V_SOUND.replace(k) { V_VOWELS[it.value] ?: "ブ" }
            return if (joinJapanese) JAPANESE_SPACE.replace(k, "") else k
        }

        /** 99 までの漢数字。 */
        private fun kanjiNumber(s: String): Int {
            fun digit(c: Char) = "一二三四五六七八九".indexOf(c) + 1
            val ten = s.indexOf('十')
            if (ten < 0) return s.fold(0) { n, c -> n * 10 + digit(c) }
            val tens = if (ten == 0) 1 else digit(s[ten - 1])
            return tens * 10 + (s.getOrNull(ten + 1)?.let { digit(it) } ?: 0)
        }

        private val KANJI_NUMBER = Regex("第([一二三四五六七八九]{1,2}|[一二三四五六七八九]?十[一二三四五六七八九]?)(?![一二三四五六七八九十])")
        private val V_SOUND = Regex("ヴ[ァィェォ]?")
        private val V_VOWELS = mapOf("ヴァ" to "バ", "ヴィ" to "ビ", "ヴェ" to "ベ", "ヴォ" to "ボ")
        private const val JAPANESE = "[\\u3041-\\u30FF\\u3005\\u4E00-\\u9FFF]"
        private val JAPANESE_SPACE = Regex("(?<=$JAPANESE) (?=$JAPANESE)")
        private val LETTER_AND_DIGIT = Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])")
    }
}
