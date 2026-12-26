package app.promezzo.ui

/** 一覧（「作曲家」と「アルバム」のタブ）から開く画面。 */
sealed interface Screen {
    /** 作曲家の作品の一覧 */
    data class Composer(val key: String) : Screen

    /** 作品の演奏の一覧 */
    data class Work(val key: String) : Screen

    /** 演奏の楽章の一覧 */
    data class Performance(val workKey: String, val id: String) : Screen

    /**
     * アルバムの曲の一覧。
     *
     * @property trackId 開いたときに見える位置までスクロールする曲（MediaStore の ID）。null なら先頭から表示する
     */
    data class Album(val key: String, val trackId: Long? = null) : Screen

    /** 検索 */
    data object Search : Screen

    /** 再生キュー */
    data object Queue : Screen

    /** 同じ画面か。スクロール先の曲だけが違うアルバムは、同じ画面とみなす。 */
    fun isSame(other: Screen): Boolean =
        if (this is Album && other is Album) key == other.key else this == other
}

/**
 * 開いた画面の履歴。「戻る」で、開いた順と逆にたどる。空のときはタブの一覧を表示する。
 *
 * @property nextId 次に開く画面の [Entry.id]
 */
data class ScreenStack(val entries: List<Entry> = emptyList(), val nextId: Long = 0) {

    /** @property id 開くたびに変わる番号。スクロール位置を画面ごとに保持するのに使う */
    data class Entry(val id: Long, val screen: Screen)

    val top: Entry? get() = entries.lastOrNull()

    /**
     * 画面を開く。同じ画面が履歴にあれば取り除く（再生中の曲のアルバムと再生キューを交互に開いても、履歴が増え続けないように）。
     */
    fun push(screen: Screen) =
        ScreenStack(entries.filterNot { it.screen.isSame(screen) } + Entry(nextId, screen), nextId + 1)

    fun pop() = copy(entries = entries.dropLast(1))

    /** [exists] が false を返す画面（表示していた曲が削除された画面など）を取り除く。 */
    fun retain(exists: (Screen) -> Boolean) = copy(entries = entries.filter { exists(it.screen) })

    /** アプリのプロセスが終了しても履歴を戻せるよう、文字列の一覧に変換する。 */
    fun toStrings(): List<String> = listOf("$nextId") + entries.flatMap { (id, screen) ->
        val (type, key, sub) = when (screen) {
            is Screen.Composer -> Triple(COMPOSER, screen.key, "")
            is Screen.Work -> Triple(WORK, screen.key, "")
            is Screen.Performance -> Triple(PERFORMANCE, screen.workKey, screen.id)
            is Screen.Album -> Triple(ALBUM, screen.key, screen.trackId?.toString().orEmpty())
            Screen.Search -> Triple(SEARCH, "", "")
            Screen.Queue -> Triple(QUEUE, "", "")
        }
        listOf("$id", type, key, sub)
    }

    companion object {
        private const val COMPOSER = "composer"
        private const val WORK = "work"
        private const val PERFORMANCE = "performance"
        private const val ALBUM = "album"
        private const val SEARCH = "search"
        private const val QUEUE = "queue"

        /** [toStrings] の結果から戻す。 */
        fun fromStrings(strings: List<String>) = ScreenStack(
            entries = strings.drop(1).chunked(4).mapNotNull { (id, type, key, sub) ->
                val screen = when (type) {
                    COMPOSER -> Screen.Composer(key)
                    WORK -> Screen.Work(key)
                    PERFORMANCE -> Screen.Performance(key, sub)
                    ALBUM -> Screen.Album(key, sub.toLongOrNull())
                    SEARCH -> Screen.Search
                    QUEUE -> Screen.Queue
                    else -> return@mapNotNull null
                }
                Entry(id.toLong(), screen)
            },
            nextId = strings.first().toLong(),
        )
    }
}
