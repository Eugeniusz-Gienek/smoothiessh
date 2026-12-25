package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.nio.charset.Charset

class LettersTest {
    private fun bytes(vararg all: Int) = ByteArray(all.size) { all[it].toByte() }

    @Test
    fun nothingToDoForUtf() {
        val data = "żółć".toByteArray()
        assertSame(data, Letters(null).incoming(data))
        assertSame(data, Letters(Letters.UTF).outgoing(data))
    }

    @Test
    fun polishOnAnOldServer() {
        val letters = Letters("ISO-8859-2")
        assertEquals("żółć\u001b[0m", String(letters.incoming(bytes(0xbf, 0xf3, 0xb3, 0xe6) + "\u001b[0m".toByteArray())))
        assertArrayEquals(bytes(0xbf, 0xf3, 0xb3, 0xe6), letters.outgoing("żółć".toByteArray()))
        assertArrayEquals("?".toByteArray(), letters.outgoing("ї".toByteArray()))
    }

    @Test
    fun ukrainian() {
        val letters = Letters("KOI8-U")
        val text = "Їжак і ґанок"
        assertEquals(text, String(letters.incoming(text.toByteArray(Charset.forName("KOI8-U")))))
        assertArrayEquals(text.toByteArray(Charset.forName("KOI8-U")), letters.outgoing(text.toByteArray()))
    }

    @Test
    fun boxesOfDos() = assertEquals("╔═╗ü", String(Letters("IBM437").incoming(bytes(0xc9, 0xcd, 0xbb, 0x81))))

    @Test
    fun lettersInPieces() {
        val letters = Letters("windows-1250")
        val out = "zażółć 😀 gęślą".toByteArray().flatMap { letters.outgoing(byteArrayOf(it)).toList() }.toByteArray()
        assertArrayEquals("zażółć ? gęślą".toByteArray(Charset.forName("windows-1250")), out)
    }

    @Test
    fun allOfThemExist() = Letters.ALL.forEach { assertEquals("abc", String(Letters(it).incoming("abc".toByteArray()))) }
}
