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

    /** 検索語での再生（[findPlayable]）で選んだもの。 */
    sealed interface Playable {
        /** 作品の 1 つの演奏 */
        data class InPerformance(val performance: Performance) : Playable

        /** アルバム。[index] は再生を始める曲の、アルバムの中の位置 */
        data class InAlbum(val album: Album, val index: Int) : Playable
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

    /** 検索語での再生に使う、作品の演奏。アルバム名では一致させない（アルバム名を言われたときは、アルバムを選ぶため） */
    private val performanceEntries: List<Entry<Playable>>

    /** [performanceEntries] のうち、ほかの作品の抜粋や編曲 */
    private val excerpts: Set<Playable>

    init {
        // 同じ作品の別の演奏の作品名でも見つかるようにする（「Symphony No. 5」の演奏を「運命」で）
        val works = catalog.composers.flatMap { it.works }
        val workTerms = works.associateWith { w -> w.performances.map { it.segment.title }.distinct().flatMap { titleTerms(it) } }
        val termsByPerformance = workTerms.flatMap { (w, terms) -> w.performances.map { it.id to terms } }.toMap()

        // 作曲家がわからない作品は、アルバム名にある作曲家（「Sibelius & Bruch」）の名前でも見つかるようにする
        val hintsByAlbum = albums.associate { album ->
            val unknown = catalog.segmentsByAlbum[album.key].orEmpty().any { it.segment.composer == null }
            album.key to if (unknown) ComposerDirectory.findIn(album.title).map { Composer.of(it) } else emptyList()
        }
        fun composersOf(p: Performance): List<Composer> =
            p.segment.composer?.let { listOf(it) } ?: hintsByAlbum[p.album.key].orEmpty()

        albumEntries = albums.map { album ->
            val composers = catalog.segmentsByAlbum[album.key].orEmpty().flatMap { composersOf(it) }.distinct()
            val terms = listOf(album.title, album.artist) + album.tracks.map { it.artist }.distinct() + composers.flatMap { composerTerms(it) }
            Entry(album, key(album.title), listOf(text(terms)))
        }
        workEntries = works.map { work ->
            val terms = workTerms.getValue(work)
            Entry(
                work,
                key(work.title),
                work.performances.map { p -> text(terms + composersOf(p).flatMap { composerTerms(it) } + p.performer + p.album.title) },
            )
        }
        val excerpts = mutableSetOf<Playable>()
        performanceEntries = works.flatMap { work ->
            work.performances.map { p ->
                val hints = hintsByAlbum[p.album.key].orEmpty()
                val inferred = p.segment.composer == null && hints.isNotEmpty()
                val composers = if (inferred) likelyComposers(p, catalog.segmentsByAlbum[p.album.key].orEmpty(), hints) else composersOf(p)
                // 作曲家を推定した作品は、違っていても頼まれた作品がキューに入るよう、アルバムの中のその作品から再生する
                val playable = if (inferred) {
                    Playable.InAlbum(p.album, p.album.tracks.indexOf(p.tracks.first()))
                } else {
                    Playable.InPerformance(p)
                }
                if (WorkIdentity.isExcerpt(p.segment.title)) excerpts += playable
                Entry(playable, key(work.title), listOf(text(workTerms.getValue(work) + composers.flatMap { composerTerms(it) } + p.performer)))
            }
        }
        this.excerpts = excerpts
        songEntries = albums.flatMap { album ->
            val performances = catalog.segmentsByAlbum[album.key].orEmpty().flatMap { p -> p.tracks.map { it.id to p } }.toMap()
            album.tracks.mapIndexed { i, track ->
                val p = performances[track.id]
                // 重複した録音は作品の一覧に入っていないので、その演奏の作品名だけを使う
                val work = p?.let { termsByPerformance[it.id] ?: titleTerms(it.segment.title) }.orEmpty()
                val terms = listOf(track.title, track.artist, track.composer, track.albumArtist, album.title) +
                    work + p?.let { composersOf(it) }.orEmpty().flatMap { composerTerms(it) }
                Entry(Song(album, i), key(track.title), listOf(text(terms)))
            }
        }
    }

    fun search(query: String): Result {
        val words = words(query)
        if (words.isEmpty()) return Result(query)
        return Result(query, find(albumEntries, words), find(workEntries, words), find(songEntries, words))
    }

    /**
     * 音声などの検索語 [query] で再生するものを 1 つ選ぶ。作品（作曲家、作品名、演奏者）、アルバム、曲の順に探す。なければ null。
     *
     * 音声の検索語は語の間に空白がないことがあるので（「ベートーヴェンの交響曲第5番」）、そのままで見つからなければ、
     * 「の」と文字の種類の境目で区切って探す。
     * それでも見つからなければ、英語の言い方として読み替えて探す（[EnglishQuery]）。
     */
    fun findPlayable(query: String): Playable? {
        val spoken = SPOKEN_END.replace(SPOKEN_START.replace(query, ""), "")
        val split = spoken.replace('の', ' ')
        val japanese = listOf(query, spoken, split, SCRIPT_BOUNDARY.replace(split, " "))
        return (japanese + EnglishQuery.candidates(query)).distinct().firstNotNullOfOrNull { q ->
            val words = words(q)
            if (words.isEmpty()) return@firstNotNullOfOrNull null
            // 「Symphony No. 9」を頼まれたときに、それを元にした曲（「… from Symphony No. 9」）より、作品そのものを選ぶ
            find(performanceEntries, words).minByOrNull { if (it in excerpts) 1 else 0 }
                ?: find(albumEntries, words).firstOrNull()?.let { Playable.InAlbum(it, 0) }
                ?: find(songEntries, words).firstOrNull()?.let { Playable.InAlbum(it.album, it.index) }
        }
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

        /** 検索語を、照合用の語に分ける。「K331」は「k」と「331」に分け、「K. 331」にも一致させる。英語の序数（「5th」）は分けない。 */
        private fun words(query: String): List<String> =
            key(query, joinJapanese = false).split(' ').flatMap { LETTER_AND_DIGIT.split(it) }.filter { it.isNotEmpty() }.distinct()

        private fun text(terms: List<String?>): String = terms.filterNotNull().map { key(it) }.distinct().joinToString("\n")

        private fun composerTerms(composer: Composer?): List<String> {
            if (composer == null) return emptyList()
            val entry = composer.entry ?: return listOf(composer.displayName)
            // どの言語の画面でも、日本語と英語のどちらの名前でも見つかるようにする
            return listOf(entry.japaneseName, entry.englishName) + entry.aliases
        }

        /**
         * 作曲家がわからない作品 [performance] の作曲家の候補。アルバム名の作曲家 [hints] と、アルバムの中の作曲家のわからない作品の
         * 数が同じなら、並び順が対応しているとみなして 1 人に絞る（「Sibelius & Bruch」の 1 つ目はシベリウス）。
         */
        private fun likelyComposers(performance: Performance, albumWorks: List<Performance>, hints: List<Composer>): List<Composer> {
            val unknown = albumWorks.filter { it.segment.composer == null }
            return if (unknown.size == hints.size) listOf(hints[unknown.indexOf(performance)]) else hints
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

        /** 音声の検索語に残っていることがある、アプリへの指示の部分 */
        private val SPOKEN_START = Regex("^\\s*promezzo\\s*で\\s*", RegexOption.IGNORE_CASE)
        private val SPOKEN_END = Regex("\\s*を?\\s*(?:再生|かけて|流して|聴かせて|聞かせて)(?:して|する)?(?:ください)?\\s*$")

        /** カタカナと、漢字・英数字の境目（「ベートーヴェン交響曲」） */
        private val SCRIPT_BOUNDARY = Regex("(?<=[\\u30A1-\\u30FF])(?=[\\u4E00-\\u9FFFA-Za-z0-9])|(?<=[\\u4E00-\\u9FFFA-Za-z0-9])(?=[\\u30A1-\\u30FA])")
        private val LETTER_AND_DIGIT = Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])(?!(?:st|nd|rd|th)$)")
    }
}
