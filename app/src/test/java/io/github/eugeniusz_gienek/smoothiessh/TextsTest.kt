package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Android only notices a mistake in a translation when somebody gets to that text, and then the app is gone */
class TextsTest {
    private val folder = File("src/main/res")
    private val places = Regex("%(\\d\\$)?[sd%]")
    private val usual = read("values")

    /** What a language needs so that every number sounds right */
    private val forms = mapOf(
        "pl" to setOf("one", "few", "many", "other"), "uk" to setOf("one", "few", "many", "other"),
        "de" to setOf("one", "other"), "fi" to setOf("one", "other"),
        "es" to setOf("one", "many", "other"), "fr" to setOf("one", "many", "other"), "pt" to setOf("one", "many", "other"),
    )

    private fun elements(file: File, name: String): List<Element> = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName(name).let { all ->
        (0 until all.length).map { all.item(it) as Element }
    }

    /** All texts, those for a number with its form behind the name */
    private fun read(values: String): Map<String, String> {
        val file = File(folder, "$values/strings.xml")
        val texts = elements(file, "string").filter { it.getAttribute("translatable") != "false" }.associate { it.getAttribute("name") to it.textContent }
        return texts + elements(file, "item").associate { (it.parentNode as Element).getAttribute("name") + "." + it.getAttribute("quantity") to it.textContent }
    }

    private fun places(text: String) = places.findAll(text).map { it.value }.sorted().toList()

    @Test
    fun `the languages are the same everywhere`() {
        val there = folder.list()!!.filter { it.startsWith("values-") && File(folder, "$it/strings.xml").exists() }.map { it.removePrefix("values-") }
        assertEquals(forms.keys, there.toSet())
        assertEquals(there.toSet() + "en", Language.ALL.toSet())
        assertEquals(Language.ALL, elements(File(folder, "xml/languages.xml"), "locale").map { it.getAttribute("android:name") })
    }

    @Test
    fun `nothing is missing and everything has its place`() {
        val plain = usual.filterKeys { '.' !in it }
        val counted = usual.keys.filter { '.' in it }.map { it.substringBefore('.') }.toSet()
        for ((language, forms) in forms) {
            val texts = read("values-$language")
            assertEquals(language, plain.keys + counted.flatMap { name -> forms.map { "$name.$it" } }, texts.keys)
            for ((name, text) in texts) {
                val example = usual[name] ?: usual.getValue(name.substringBefore('.') + ".other")
                val fine = places(text) == places(example) || name.endsWith(".one") && places(text) == places(usual.getValue(name.substringBefore('.') + ".other"))
                assertTrue("$language, $name: $text", fine && text.isNotBlank())
                // Without it, everything after it would be cut off, or it wouldn't be there at all
                assertTrue("$language, $name: $text", Regex("(?<!\\\\)['\"]").find(text) == null)
            }
        }
    }
}
