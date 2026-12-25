package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

class LinesTest {
    private fun read(vararg parts: ByteArray): List<String> {
        val all = mutableListOf<String>()
        Lines(all::add).apply {
            parts.forEach(::add)
            end()
        }
        return all
    }

    @Test
    fun `cut anywhere`() {
        val text = "zażółć\r\n\ngęślą jaźń\nlast"
        val whole = listOf("zażółć", "", "gęślą jaźń", "last")
        val data = text.toByteArray()
        assertEquals(whole, read(data))
        for (at in 1..<data.size) assertEquals(whole, read(data.copyOfRange(0, at), data.copyOfRange(at, data.size)))
        assertEquals(whole, read(*data.map { byteArrayOf(it) }.toTypedArray()))
    }

    @Test
    fun `nothing more than there was`() {
        assertEquals(emptyList<String>(), read())
        assertEquals(listOf("one"), read("one\n".toByteArray()))
        // It has to get through to another app
        assertEquals(listOf(65536, 65536, 10), read(ByteArray(131082) { 'a'.code.toByte() }).map { it.length })
    }

    @Test
    fun `no longer than the screen`() {
        assertEquals(listOf("one two", "three", "four"), Lines.wrap("one two three four", 9))
        assertEquals(listOf("a", "averylongword", "b", "", "c"), Lines.wrap("a averylongword b\n\nc", 5))
        assertEquals(listOf(""), Lines.wrap("", 5))
    }
}
