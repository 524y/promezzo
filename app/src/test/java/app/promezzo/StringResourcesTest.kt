package app.promezzo

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

/** 英語（values）と日本語（values-ja）の文言がそろっているかを確かめる。 */
class StringResourcesTest {

    private val english = read("values")
    private val japanese = read("values-ja")

    /** 名前ごとの文言。plurals は数の種類（one など）ごとの文言 */
    private fun read(dir: String): Map<String, List<String>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings.xml")).documentElement
        return (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { e ->
                val items = e.getElementsByTagName("item")
                e.getAttribute("name") to
                    if (items.length == 0) listOf(e.textContent) else List(items.length) { items.item(it).textContent }
            }
    }

    @Test
    fun bothLanguagesHaveSameNames() = assertEquals(english.keys, japanese.keys)

    @Test
    fun placeholdersMatch() {
        val placeholder = Regex("%(?:\\d\\$)?[ds]")
        for ((name, texts) in english) {
            val expected = placeholder.findAll(japanese.getValue(name).first()).map { it.value }.toList().sorted()
            for (text in texts) assertEquals(name, expected, placeholder.findAll(text).map { it.value }.toList().sorted())
        }
    }

    @Test
    fun englishHasNoJapanese() {
        for ((name, texts) in english) assertFalse(name, texts.any { Regex("[\\u3000-\\u30FF\\u4E00-\\u9FFF\\uFF00-\\uFFEF]").containsMatchIn(it) })
    }
}
