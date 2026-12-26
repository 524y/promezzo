package app.promezzo.library

/**
 * 英語で話した検索語（「Play Beethoven's Fifth Symphony on promezzo」）を、[LibrarySearch] の照合に使える形にする。
 *
 * 番号は「第5番」の形にする。検索では、どの言語の作品名にもこの形の番号を加えてあるので、作品番号（Op. 5）と区別できる。
 */
object EnglishQuery {

    /** 順に試す検索語。最後は調（「in C minor」）を除いたもの（日本語のタグの作品名には、英語の調がないため）。 */
    fun candidates(query: String): List<String> {
        var s = END.replace(START.replace(TextNorm.nfkc(query), ""), "")
        s = POSSESSIVE.replace(s, "")
        s = NUMBER.replace(s) { m -> numberOf(m.groupValues[1])?.let { " 第${it}番 " } ?: m.value }
        s = ORDINAL.replace(s) { m -> " 第${m.groupValues[1].ifEmpty { "${ORDINALS.indexOf(m.groupValues[2].lowercase()) + 1}" }}番 " }
        s = GENRE_AND_NUMBER.replace(s) { m -> "${m.groupValues[1]} 第${m.groupValues[2]}番 " }
        s = OPUS.replace(s, "op ")
        return listOf(s, MUSICAL_KEY.replace(s, " ")).map { withoutFillers(it) }.filter { it.isNotEmpty() }.distinct()
    }

    private fun withoutFillers(s: String): String =
        s.split(SPACES).filter { it.isNotEmpty() && it.lowercase().trim(',', '.') !in FILLERS }.joinToString(" ")

    private fun numberOf(s: String): Int? =
        s.toIntOrNull() ?: NUMBERS.indexOf(s.lowercase()).takeIf { it >= 0 }?.plus(1)

    private val NUMBERS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private val ORDINALS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")

    private val START = Regex("^\\s*(?:please\\s+)?(?:play|listen to)\\s+", RegexOption.IGNORE_CASE)
    private val END = Regex("(?:\\s+(?:on|in|with|using)\\s+promezzo)?(?:,?\\s+please)?[.!]?\\s*$", RegexOption.IGNORE_CASE)
    private val POSSESSIVE = Regex("['’]s?(?=\\s|$)")
    private val NUMBER = Regex("(?:\\bnumber\\s+|\\bno\\.?\\s*|#\\s*)(\\d+\\b|${NUMBERS.joinToString("|")})", RegexOption.IGNORE_CASE)
    private val ORDINAL = Regex("\\b(?:(\\d+)(?:st|nd|rd|th)|(${ORDINALS.joinToString("|")}))\\b", RegexOption.IGNORE_CASE)

    /** 「Symphony 5」のように、番号だけを続けた言い方 */
    private val GENRE_AND_NUMBER = Regex("\\b(symphony|concerto|sonata|quartet)\\s+(\\d+)\\b", RegexOption.IGNORE_CASE)
    private val OPUS = Regex("\\bopus\\s+(?=\\d)", RegexOption.IGNORE_CASE)
    private val MUSICAL_KEY = Regex("\\s+in\\s+[a-g](?:[\\s-]*(?:flat|sharp)|[♭♯#])?(?:\\s+(?:major|minor))?(?=\\s|$)", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")

    /** 作品や演奏者の名前を区別しない語 */
    private val FILLERS = setOf(
        "a", "an", "the", "by", "of", "from", "and", "with", "some", "music", "album", "performed", "conducted", "played", "recorded",
    )
}
