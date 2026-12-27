package app.promezzo.library

import java.text.Normalizer
import java.util.Locale

/** タグの文字列の正規化。作曲家や作品の照合に使う。 */
object TextNorm {

    /** 全角の英数字・記号・空白を半角にし、ノーブレークスペースを空白にし、連続する空白を 1 つにする。 */
    fun nfkc(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC)
            .replace('\u00A0', ' ')
            .replace(WHITESPACE, " ")
            .trim()

    /**
     * 照合用のキー。[nfkc] に加えて、ラテン文字のダイアクリティカルマークを取り除き（Dvořák → dvorak）、
     * 小文字にし、記号を空白にする。仮名の濁点は残す。
     * カタカナの間のハイフン類は長音符にする（「パヴァ-ヌ」→「パヴァーヌ」）。
     */
    fun fold(s: String): String {
        val decomposed = Normalizer.normalize(KATAKANA_HYPHEN.replace(nfkc(s), "ー"), Normalizer.Form.NFD)
        val stripped = LATIN_MARKS.replace(decomposed, "")
        val composed = Normalizer.normalize(stripped, Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
            .replace("ø", "o")
            .replace("æ", "ae")
            .replace("ß", "ss")
            .replace("ł", "l")
        return SYMBOLS.replace(composed, " ").replace(WHITESPACE, " ").trim()
    }

    /** 「ヴ」の書き方の違いをそろえる（「ヴァイオリン」→「バイオリン」、「ドヴォルザーク」→「ドボルザーク」）。 */
    fun unifyV(s: String): String = V_SOUND.replace(s) { V_VOWELS[it.value] ?: "ブ" }

    /** 2 つの文字列の編集距離（作品名の誤字の判定に使う）。 */
    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    private val V_SOUND = Regex("ヴ[ァィェォ]?")
    private val V_VOWELS = mapOf("ヴァ" to "バ", "ヴィ" to "ビ", "ヴェ" to "ベ", "ヴォ" to "ボ")
    private val WHITESPACE = Regex("\\s+")
    private val KATAKANA_HYPHEN = Regex("(?<=[\\u30A1-\\u30FA])[-\\u2010-\\u2015\\u2212](?=[\\u30A1-\\u30FA])")
    private val LATIN_MARKS = Regex("[\\u0300-\\u036F]")

    /** 文字・数字以外（句読点、括弧、記号）。仮名・漢字は文字として残る。 */
    private val SYMBOLS = Regex("[^\\p{L}\\p{N}]+")
}
