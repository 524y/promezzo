package app.promezzo.library

/**
 * 作品を区別する手がかり：作品番号（Op.、BWV、K. など）と番号（No. 5、#40、第9番）、曲種（交響曲、協奏曲など）。
 *
 * アルバムの中で作品の境目を決めるとき（番号が違えば別の作品）と、別のアルバムの同じ作品をまとめるときに使う。
 */
object WorkIdentity {

    /** 曲名や作品名に含まれる番号。キーは種類（"op"、"bwv"、"no" など）、値は番号。 */
    fun identifiers(text: String): Map<String, String> {
        val s = TextNorm.nfkc(text)
        val result = LinkedHashMap<String, String>()
        for ((kind, regex) in CATALOGS) {
            val m = regex.find(s) ?: continue
            val sub = if (m.groupValues.size > 2) m.groupValues[2].ifEmpty { null } else null
            result.putIfAbsent(kind, m.groupValues[1].lowercase() + (sub?.let { "-$it" } ?: ""))
        }
        NUMBER.find(s)?.let { result.putIfAbsent("no", it.groupValues[1]) }
        JP_NUMBER.find(s)?.let { result.putIfAbsent("no", it.groupValues[1]) }
        return result
    }

    /** 同じ種類の番号が両方にあり、値が違うか（違えば別の作品）。 */
    fun conflicts(a: Map<String, String>, b: Map<String, String>): Boolean =
        a.any { (kind, value) -> b[kind]?.let { it != value } == true }

    /** 作品番号（"op" 以外も含む）が両方にあって一致するか。 */
    fun sameCatalog(a: Map<String, String>, b: Map<String, String>): Boolean =
        a.any { (kind, value) -> kind != "no" && b[kind] == value }

    /** 番号の付いた曲種（組曲のように、番号だけでは作品を区別できない曲種は含めない）。言語の違う作品名（「Symphony No. 5」と「交響曲第5番」）を同じ作品とみなすために使う。 */
    fun genre(text: String): String? = findGenre(text)?.first

    /** [genre] の曲種の、ほかの言語や表記での名前（「交響曲」なら「symphony」など）。曲種がわからなければ空。 */
    fun genreNames(text: String): List<String> = findGenre(text)?.second.orEmpty().map { it.trim() }

    /** ほかの作品の抜粋や編曲（「… from Symphony No. 9」「交響曲第9番より」）か。その作品とはみなさない。 */
    fun isExcerpt(text: String): Boolean = EXCERPT.containsMatchIn(TextNorm.fold(text))

    private fun findGenre(text: String): Pair<String, List<String>>? {
        val folded = TextNorm.fold(text)
        if (isExcerpt(text)) return null
        return GENRES.firstOrNull { (_, words) -> words.any { folded.contains(it) } }
    }

    private val CATALOGS: List<Pair<String, Regex>> = listOf(
        "op" to Regex("(?i)\\b(?:op|opus)\\.?\\s*(\\d+[a-z]?)(?:\\s*(?:/|,?\\s*no\\.?|,?\\s*nr\\.?)\\s*(\\d+))?"),
        "op" to Regex("作品\\s*(\\d+)(?:\\s*[-の/]\\s*(\\d+))?"),
        "bwv" to Regex("(?i)\\bbwv\\.?\\s*(\\d+[a-z]?)"),
        "k" to Regex("(?i)\\bkv?\\.?\\s*(\\d+[a-z]?)\\b"),
        "rv" to Regex("(?i)\\brv\\.?\\s*(\\d+)"),
        "hob" to Regex("(?i)\\bhob\\.?\\s*([ivxl]+[a-z]?\\s*:\\s*\\d+)"),
        "d" to Regex("\\bD\\.?\\s*(\\d{2,3})\\b"),
        "b" to Regex("\\bB\\.\\s*(\\d+)"),
        "l" to Regex("\\bL\\.?\\s*(\\d+)\\b"),
        "s" to Regex("\\bS\\.\\s*(\\d+)"),
        "hwv" to Regex("(?i)\\bhwv\\.?\\s*(\\d+)"),
        "wwv" to Regex("(?i)\\bwwv\\.?\\s*(\\d+)"),
    )
    private val NUMBER = Regex("(?i)(?:\\bno\\.?|\\bnr\\.?|n[º°]\\.?|#)\\s*(\\d+)")
    private val JP_NUMBER = Regex("第\\s*(\\d+)\\s*(?:番|組曲|集|巻)")

    private val GENRES: List<Pair<String, List<String>>> = listOf(
        "piano-concerto" to listOf("piano concerto", "klavierkonzert", "concerto for piano", "ピアノ協奏曲"),
        "violin-concerto" to listOf("violin concerto", "violinkonzert", "violinkoncert", "konzert fur violine", "concerto for violin",
            "ヴァイオリン協奏曲", "バイオリン協奏曲"),
        "cello-concerto" to listOf("cello concerto", "cellokonzert", "チェロ協奏曲"),
        "symphony" to listOf("symphony", "symphonie", "sinfonie", "sym ", "交響曲"),
        "piano-sonata" to listOf("piano sonata", "klaviersonate", "ピアノソナタ", "ピアノ ソナタ"),
        "string-quartet" to listOf("string quartet", "streichquartett", "弦楽四重奏曲"),
        "concerto" to listOf("concerto", "konzert", "協奏曲"),
        "sonata" to listOf("sonata", "sonate", "ソナタ"),
    )
    private val EXCERPT = Regex("\\b(?:from|based on|aus)\\b|より")
}
