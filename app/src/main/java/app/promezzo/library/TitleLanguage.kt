package app.promezzo.library

import java.util.Locale

/** 同じ作品の、演奏ごとに違う作品名（「Symphony No. 9」「Symphonie Nr. 9」「交響曲第9番」）から、画面の言語に合うものを選ぶ。 */
object TitleLanguage {

    /** [titles] のうち [locale] の言語に最も合う作品名。同じくらい合うものがいくつかあれば、最初のもの。 */
    fun choose(titles: List<String>, locale: Locale): String = titles.maxBy { score(it, locale) }

    private fun score(title: String, locale: Locale): Int {
        // 曲種のない名前（「第4番 ト長調」）は、何の作品かわからないので、ほかに名前があれば使わない
        if (NUMBER_ONLY.containsMatchIn(title)) return -1
        val japanese = JAPANESE.containsMatchIn(title)
        if (locale.language == Locale.JAPANESE.language) return if (japanese) 1 else 0
        return when {
            japanese -> 0
            OTHER_LANGUAGES.containsMatchIn(TextNorm.fold(title)) -> 1
            else -> 2
        }
    }

    private val JAPANESE = Regex("[\\u3041-\\u30FF\\u3005\\u4E00-\\u9FFF]")

    /** 曲種がなく、番号から始まる名前 */
    private val NUMBER_ONLY = Regex("^\\s*(?:第\\s*\\d+\\s*番|(?:no|nr)\\.?\\s*\\d+)", RegexOption.IGNORE_CASE)

    /** ドイツ語、フランス語、イタリア語の作品名によく使われ、英語の作品名には使われない語（[TextNorm.fold] した形） */
    private val OTHER_LANGUAGES = Regex(
        "\\b(?:symphonie|sinfonie|sinfonia|\\w*konzert|\\w*sonate|\\w*quartett|quatuor|klavier|violine|fur|und|nr|dur|moll|" +
            "mineur|majeur|en|et|pour|minore|maggiore|per)\\b",
    )
}
