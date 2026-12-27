package io.github.eugeniusz_gienek.smoothiessh

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class RowsTest {
    private fun all(rows: Rows) = List(rows.size, rows::start)

    private fun right(text: String) = listOf(0) + text.indices.filter { text[it] == '\n' }.map { it + 1 }

    @Test
    fun knowsTheNumbers() {
        val rows = Rows()
        rows.reset("one\n\nthree")
        assertEquals(listOf(0, 4, 5), all(rows))
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(0, 3, 4, 5, 10).map(rows::rowAt))
        assertEquals(5, rows.longest(10))
        rows.reset("one and more\ntwo")
        assertEquals(13, rows.longest(16))
        rows.reset("")
        assertEquals(listOf(0), all(rows))
        assertEquals(0, rows.longest(0))
        val big = "x\n".repeat(20_000)
        rows.reset(big)
        assertEquals(right(big), all(rows))
    }

    @Test
    fun whateverIsTyped() {
        val random = Random(11)
        val rows = Rows()
        var text = ""
        rows.reset(text)
        repeat(20_000) {
            val at = random.nextInt(text.length + 1)
            val gone = random.nextInt(minOf(6, text.length - at) + 1)
            val new = List(random.nextInt(if (text.length > 300) 3 else 12)) { "a\n"[random.nextInt(2)] }.joinToString("")
            text = text.replaceRange(at, at + gone, new)
            rows.change(text, at, gone, new.length)
            assertEquals(right(text), all(rows))
        }
    }
}
