package app.promezzo.library

/**
 * 曲名を作品名と楽章名に分ける。
 *
 * 1. [clean]：作曲家名（「Mozart: 」「 - パッヘルベル」「(ドビュッシー)」など）、演奏者名の前置き
 *    （「Andre Previn, London Symphony Orchestra - 」）、音源の形式（「(96kHz/24bit)」）を取り除く。
 * 2. [parse]：楽章の印（「: I. 」「 - 1. 」「/ 1.」「 I: 」「-I 」「第1楽章」「メヌエット～ビゼー:」）で分ける。
 *    印がない曲は、アルバムの前後の曲との共通部分で分ける（[WorkGrouping]）。
 */
object TitleParser {

    /** 楽章の印で分けた結果。[work] は印の前の部分で、空なら null（「I. Langsam」「第1楽章: 夢と情熱」）。 */
    data class Parsed(val work: String?, val movement: String, val number: Int?)

    /**
     * 全角の空白の代わりに入れる区切り文字。日本語の曲名では全角の空白が作品名と楽章名の区切りになっているので
     * （「３つのジムノペディ　Lent et douloureux」）、[TextNorm.nfkc] で半角の空白にせず、区切りとして残す。
     */
    const val SEP = '\u001F'

    fun clean(title: String): String {
        var s = TextNorm.nfkc(title.replace(Regex("\u3000+"), SEP.toString()))
        s = FORMAT_NOTE.replace(s, "").trim()
        // 先頭の作曲家名（「Mozart: 」「ムソルグスキー「展覧会の絵」」「シベリウス ヴァイオリン協奏曲」「Mendelssohn-…」）
        for (pattern in LEADING_PIECES) {
            val m = pattern.find(s) ?: continue
            if (ComposerDirectory.matchPiece(m.groupValues[1]) != null && m.value.length < s.length) {
                s = s.substring(m.value.length).trim()
                break
            }
        }
        // 末尾の作曲家名（「カノン - パッヘルベル」「二つのアラベスク(ドビュッシー)」）
        while (true) {
            val m = TRAILING_PAREN.find(s) ?: TRAILING_DASH.find(s) ?: break
            if (ComposerDirectory.matchPiece(m.groupValues[1]) == null || m.range.first == 0) break
            s = s.substring(0, m.range.first).trim()
        }
        // 演奏者名の前置き
        PERFORMER_PREFIX.find(s)?.let { m ->
            if (ENSEMBLE_WORDS.containsMatchIn(m.groupValues[1])) s = s.substring(m.range.last + 1).trim()
        }
        return s
    }

    /** [clean] した曲名を、楽章の印で分ける。印がなければ null。 */
    fun parse(cleaned: String): Parsed? {
        // 「メヌエット～ビゼー:「アルルの女」 第1組曲」：楽章名が先にある
        MOVEMENT_FIRST.find(cleaned)?.let { m ->
            if (ComposerDirectory.matchPiece(m.groupValues[2]) != null) {
                return Parsed(trimWork(m.groupValues[3]), m.groupValues[1].trim(), null)
            }
        }
        val candidates = listOfNotNull(
            JP_MOVEMENT.find(cleaned)?.let { m ->
                val name = m.groupValues[3].trim().trimEnd(')').trim()
                m.range.first + m.groupValues[1].length to
                    Parsed(trimWork(m.groupValues[1]), name.ifEmpty { "第${m.groupValues[2]}楽章" }, m.groupValues[2].toInt())
            },
            ROMAN.find(cleaned)?.takeIf { isRomanMarker(it) }?.let { m ->
                m.groupValues[1].length to Parsed(trimWork(m.groupValues[1]), m.groupValues[4].trim(), romanToInt(m.groupValues[3]))
            },
            ARABIC.find(cleaned)?.let { m ->
                m.groupValues[1].length to Parsed(trimWork(m.groupValues[1]), m.groupValues[3].trim(), m.groupValues[2].toInt())
            },
        )
        val (_, parsed) = candidates.minByOrNull { it.first } ?: return null
        // 「- 1. 2. Andante」のような重複した番号
        val dup = Regex("^(\\d{1,2})\\.\\s*(\\S.*)$").find(parsed.movement)
        val result = if (dup != null) parsed.copy(movement = dup.groupValues[2], number = dup.groupValues[1].toInt()) else parsed
        return if (result.movement.isEmpty()) result.copy(movement = cleaned) else result
    }

    /** 作品名の前後の区切り文字を取り除く。空なら null。 */
    fun trimWork(s: String): String? =
        s.trim().trim(':', '：', '-', '–', ',', '/', '(', '（', '~', '～', ';', SEP).trim().ifEmpty { null }

    /**
     * ローマ数字が楽章の印か。前後が空白だけの場合（「I Want to Hold Your Hand」「Just As I Am」）は印とみなさない。
     * 前に区切り（「-I 」「 - I 」）があるか、後ろに「.」「:」がある（「I. 」「 I: 」）場合だけ。
     */
    private fun isRomanMarker(m: MatchResult): Boolean {
        val before = m.groupValues[2]
        val after = m.value.substring(m.groups[3]!!.range.last + 1 - m.range.first).take(2)
        return before.isNotBlank() || after.trimStart().startsWith(".") || after.trimStart().startsWith(":")
    }

    private fun romanToInt(s: String): Int? {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10)
        var total = 0
        for ((i, c) in s.withIndex()) {
            val v = values[c] ?: return null
            val next = s.getOrNull(i + 1)?.let { values[it] } ?: 0
            total += if (v < next) -v else v
        }
        return total.takeIf { it > 0 }
    }

    private val FORMAT_NOTE = Regex("\\(\\s*\\d+(?:\\.\\d+)?\\s*kHz\\s*/\\s*\\d+\\s*bit\\s*\\)", RegexOption.IGNORE_CASE)
    /** 先頭の作曲家名の候補：「…:」の前、最初の「「」の前、最初の空白の前、最初の「-」の前 */
    private val LEADING_PIECES = listOf(
        Regex("^([^:：「(]+?)\\s*[:：]\\s*"),
        Regex("^([^「\\s\\u001F]+)(?=「)"),
        Regex("^([^\\u001F]+)\\u001F"),
        Regex("^(\\S+)\\s+"),
        Regex("^([^-\\s]+)-(?=\\S)"),
    )
    private val TRAILING_PAREN = Regex("\\(([^()]+)\\)$")
    private val TRAILING_DASH = Regex("\\s+[-–]\\s+([^-–]+)$")
    private val PERFORMER_PREFIX = Regex("^(.+?)\\s+[-–]\\s+")
    private val ENSEMBLE_WORDS = Regex("orchestra|orchester|philharmoni|ensemble|choir|quartet", RegexOption.IGNORE_CASE)

    private val MOVEMENT_FIRST = Regex("^(.+?)[～~](.+?)[:：](.+)$")
    private val JP_MOVEMENT = Regex("^(.*?)[\\s(\\-–:：\\u001F]*第\\s*(\\d+)\\s*楽章[\\s):：\\u001F]*(.*)$")
    private val ROMAN = Regex("^(.*?)(\\s*[:：,/\\-–\\u001F]\\s*|\\s+|^)([IVX]{1,5})\\s?(?:\\.|:|\\s)\\s*(.*)$")
    private val ARABIC = Regex("^(.*?)(?:\\s*[:：/\\-–\\u001F]\\s*|\\s+|^)(\\d{1,2})\\.\\s*(\\S.*)$")
}
