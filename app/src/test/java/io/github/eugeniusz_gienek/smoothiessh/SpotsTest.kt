package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotsTest {
    @Test
    fun findsAll() {
        val text = "Listen 80; listen 443; LISTEN"
        assertEquals(listOf(0, 11, 23), text.spots("listen").toList())
        assertEquals(listOf(11), text.spots("listen", exactly = true).toList())
        assertEquals(emptyList<Int>(), text.spots("").toList())
        assertEquals(listOf(0, 2), "aaaaa".spots("aa").toList())
        assertEquals(500, "ab".repeat(500).spots("b").size)
    }

    @Test
    fun goesAround() {
        val spots = intArrayOf(5, 10, 20)
        assertEquals(listOf(0, 0, 1, 2, 0), listOf(0, 5, 6, 11, 21).map(spots::nextSpot))
        assertEquals(listOf(2, 2, 0, 1, 2), listOf(0, 5, 6, 20, 21).map(spots::spotBefore))
        assertEquals(-1, IntArray(0).nextSpot(3))
        assertEquals(-1, IntArray(0).spotBefore(3))
    }

    @Test
    fun whatLinesBeginWith() {
        assertEquals("\t", "server {\n\tlisten 80;\n}\n".indent())
        assertEquals("  ", "a:\n  b:\n    c: 1\n  d:\n    - 2\n".indent())
        assertEquals("    ", "if x:\n    y\n    if z:\n        a\n\nb\n".indent())
        assertNull("a\nb\n c\n".indent())
        assertNull("".indent())
    }
}
