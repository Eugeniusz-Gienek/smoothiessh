package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelnetTest {
    private val answers = mutableListOf<List<Int>>()
    private val telnet = Telnet("xterm-256color") { data -> answers += data.map { it.toInt() and 0xff } }

    private fun bytes(vararg all: Any) = all.flatMap { if (it is String) it.toByteArray().toList() else listOf((it as Int).toByte()) }.toByteArray()

    private fun read(vararg all: Any) = String(telnet.read(bytes(*all)), Charsets.ISO_8859_1)

    @Test
    fun textAndOptionsInBetween() {
        // "I'll show what you type", "I won't wait for my turn", "what's your terminal", "how big is it"
        assertEquals("login: ", read(255, 251, 1, 255, 251, 3, "log", 255, 253, 24, 255, 253, 31, "in: "))
        assertEquals(listOf(listOf(255, 253, 1), listOf(255, 253, 3), listOf(255, 251, 24), listOf(255, 251, 31), listOf(255, 250, 31, 0, 80, 0, 24, 255, 240)), answers)
        assertTrue(telnet.echoes)
        answers.clear()
        // Once more changes nothing, and nobody may be answered forever
        assertEquals("", read(255, 251, 1, 255, 253, 24))
        assertEquals(emptyList<List<Int>>(), answers)
    }

    @Test
    fun refusesWhatItDoesNotKnow() {
        read(255, 253, 39, 255, 251, 38, 255, 253, 39)
        assertEquals(listOf(listOf(255, 252, 39), listOf(255, 254, 38)), answers)
    }

    @Test
    fun saysWhatTerminalItIs() {
        read(255, 253, 24)
        answers.clear()
        read(255, 250, 24, 1)
        read(255, 240)
        assertEquals(listOf(listOf(255, 250, 24, 0) + "XTERM-256COLOR".map { it.code } + listOf(255, 240)), answers)
    }

    @Test
    fun piecesOfAnyLength() {
        val all = bytes("a", 255, 251, 1, "b", 255, 255, "c\r", 0, "d\r\n", 255, 250, 31, 255, 255, 1, 255, 240, "e", 255, 241, "f")
        val text = all.map { String(telnet.read(byteArrayOf(it)), Charsets.ISO_8859_1) }.joinToString("")
        assertEquals("ab\u00ffc\rd\r\nef", text)
    }

    @Test
    fun whatIsTyped() {
        assertArrayEquals(bytes("ls", 13, 0), telnet.write("ls\r".toByteArray()))
        assertArrayEquals(bytes(255, 255), telnet.write(bytes(255)))
        // If everything goes through as it is, that's true for this one, too
        read(255, 253, 0)
        assertArrayEquals(bytes(13), telnet.write(bytes(13)))
    }

    @Test
    fun newSizes() {
        telnet.resize(100, 30)
        assertEquals(emptyList<List<Int>>(), answers)
        read(255, 253, 31)
        telnet.resize(255, 40)
        assertEquals(listOf(listOf(255, 251, 31), listOf(255, 250, 31, 0, 100, 0, 30, 255, 240), listOf(255, 250, 31, 0, 255, 255, 0, 40, 255, 240)), answers)
    }

    @Test
    fun showsItItselfIfTheServerDoesNot() {
        assertFalse(telnet.echoes)
        assertEquals("GET /\r\n", String(TelnetLine.shown("GET /\r".toByteArray())))
        assertEquals("\b \b", String(TelnetLine.shown(byteArrayOf(0x7f))))
        assertEquals("", String(TelnetLine.shown("\u001b[A".toByteArray())))
    }
}
