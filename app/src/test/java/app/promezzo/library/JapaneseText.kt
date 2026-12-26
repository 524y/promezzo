package app.promezzo.library

/** テスト用の、日本語の文言。 */
object JapaneseText : LibraryText {
    override val composers = "作曲家"
    override val albums = "アルバム"
    override val unknownComposer = "作曲家不明"
    override val unknownPerformer = "演奏者不明"
    override val noMusic = "音楽ファイルが見つかりません"
    override val separator = " ・ "
    override fun works(count: Int) = "$count 作品"
    override fun performances(count: Int) = "$count 演奏"
    override fun tracks(count: Int) = "$count 曲"
    override fun trackRange(first: Int, last: Int) = "$first〜$last 曲目"
    override fun nameRange(first: String, last: String) = "$first〜$last"
    override fun fullNameRange(first: String, last: String) = "$first 〜 $last"
    override fun composerAndWork(composer: String, work: String) = "$composer：$work"
    override fun fromAlbumTitle(heading: String) = "$heading（アルバム名）"
}
