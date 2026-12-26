package io.github.eugeniusz_gienek.smoothiessh

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Whoever changes one line of a file has changed one line, and nothing else */
class WritingTest {
    private fun there(data: ByteArray, usual: String = Letters.UTF): Pair<String, Writing> {
        val (text, writing) = Writing.read(data, usual)!!
        assertArrayEquals(data, writing.write(text))
        return text to writing
    }

    @Test
    fun usualFiles() {
        assertEquals("" to Writing(), there(ByteArray(0)))
        assertEquals("listen 80;\n\t# żółć ї 🙂\n" to Writing(), there("listen 80;\n\t# żółć ї 🙂\n".toByteArray()))
        // Without a new line at the end, it stays without one
        assertEquals("a\nb" to Writing(), there("a\nb".toByteArray()))
    }

    @Test
    fun filesFromWindows() {
        assertEquals("a\nb\n" to Writing(windows = true), there("a\r\nb\r\n".toByteArray()))
        assertEquals("a\nb" to Writing(mark = true, windows = true), there("\ufeffa\r\nb".toByteArray()))
        for (letters in listOf("UTF-16LE", "UTF-16BE")) {
            assertEquals("ż\nb" to Writing(letters, mark = true, windows = true), there("\ufeffż\r\nb".toByteArray(Charset.forName(letters))))
        }
        // New lines get the same end as all the others
        assertEquals("a\r\nnew\r\nb\r\n", String(Writing(windows = true).write("a\nnew\nb\n")!!))
    }

    @Test
    fun aMixtureStaysOne() {
        for (text in listOf("a\r\nb\nc\r\n", "a\rb\r", "a\r\r\nb\r\n", "\n\r\n")) assertEquals(text to Writing(), there(text.toByteArray()))
    }

    @Test
    fun otherEncodings() {
        val old = "# żółć\nname = łąka\n".toByteArray(Charset.forName("ISO-8859-2"))
        assertEquals("# żółć\nname = łąka\n" to Writing("ISO-8859-2"), there(old, "ISO-8859-2"))
        // Without a hint it looks wrong, but nothing is lost
        assertEquals("ISO-8859-1", there(old).second.letters)
        // These two have places nothing belongs to
        assertEquals("ISO-8859-1", there(byteArrayOf(65, 0x81.toByte(), 66), "windows-1252").second.letters)
    }

    @Test
    fun lettersThatDoNotFit() {
        assertNull(Writing("ISO-8859-1").write("zł"))
        assertEquals("zł", String(Writing("ISO-8859-1").copy(letters = Letters.UTF).write("zł")!!))
    }

    @Test
    fun noText() {
        assertNull(Writing.read(byteArrayOf(0x7f, 69, 76, 70, 2, 1, 1, 0, 0)))
        assertNull(Writing.read(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(Random(1).nextBytes(500)) } }.toByteArray()))
        // Colours in a log are fine
        assertEquals("\u001b[32mok\u001b[0m\n", there("\u001b[32mok\u001b[0m\n".toByteArray()).first)
    }

    @Test
    fun whateverItIs() {
        val random = Random(7)
        val pieces = listOf("a", "ż", "\n", "\r\n", "\r", "\t", " ", "🙂", "\ufeff", "x = 1")
        repeat(2_000) {
            val text = (0..random.nextInt(12)).joinToString("") { pieces.random(random) }
            for (letters in listOf(Letters.UTF, "UTF-16LE", "ISO-8859-2")) {
                val data = text.toByteArray(Charset.forName(letters))
                Writing.read(data, "ISO-8859-2")?.let { (text, writing) -> assertArrayEquals(data, writing.write(text)) }
            }
        }
    }
}
