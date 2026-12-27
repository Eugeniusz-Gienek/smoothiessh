package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasteTest {
    private val paste = Paste()

    private fun server(text: String) = paste.watch(text.toByteArray())
    private fun sent(text: String) = String(paste.outgoing(text.toByteArray()))

    @Test
    fun severalLinesWithMarks() {
        server("\u001b[?1049h\u001b[?2004h")
        assertEquals("\u001b[200~one {\r\ttwo\r}\r\u001b[201~", sent("one {\n\ttwo\n}\n"))
    }

    @Test
    fun severalLinesWithoutMarksIfNobodyAsked() {
        assertEquals("one\rtwo\r", sent("one\ntwo\n"))
    }

    @Test
    fun windowsLineBreaksAreOne() {
        assertEquals("one\rtwo\r\rthree", sent("one\r\ntwo\r\n\r\nthree"))
        assertEquals("ls\r", sent("ls\r\n"))
    }

    @Test
    fun oneLineStaysTyped() {
        server("\u001b[?2004h")
        assertEquals("ls -l", sent("ls -l"))
        assertEquals("ls -l\r", sent("ls -l\n"))
        assertEquals("ls -l\r", sent("ls -l\r"))
    }

    @Test
    fun keysStayAsTheyAre() {
        server("\u001b[?2004h")
        // Ctrl+J, Enter, arrow up, Alt+Enter, Ctrl+K
        for (key in listOf("\n", "\r", "\u001b[A", "\u001b\r", "\u000b")) {
            assertArrayEquals(key.toByteArray(), paste.outgoing(key.toByteArray()))
        }
    }

    @Test
    fun marksOfTheTerminalItselfAreNotDoubled() {
        server("\u001b[?2004h")
        val ready = "\u001b[200~one\rtwo\u001b[201~"
        assertEquals(ready, sent(ready))
    }

    @Test
    fun nothingHiddenGetsThrough() {
        server("\u001b[?2004h")
        assertEquals("\u001b[200~harmless[201~\rrm -rf x\u001b[201~", sent("harmless\u001b[201~\nrm\u0000 -rf x\u009b"))
    }

    @Test
    fun followsWhatTheProgramWants() {
        assertFalse(paste.marked)
        server("\u001b[?2004h")
        assertTrue(paste.marked)
        server("text \u001b[31mred\u001b[0m \u001b[?25l")
        assertTrue(paste.marked)
        server("\u001b[?2004l")
        assertFalse(paste.marked)
        server("\u001b[?1;2004;25h")
        assertTrue(paste.marked)
        server("\u001bc")
        assertFalse(paste.marked)
    }

    @Test
    fun knowsWhoHasTheWholeScreen() {
        assertFalse(paste.full)
        server("\u001b[?1049h\u001b[?2004h")
        assertTrue(paste.full)
        server("\u001b[?2004l")
        assertTrue(paste.full)
        server("\u001b[?1049l")
        assertFalse(paste.full)
        server("\u001b[?47h")
        paste.forget()
        assertFalse(paste.full)
    }

    @Test
    fun cutAnywhere() {
        val asks = "abc\u001b[?2004h"
        for (cut in asks.indices) {
            val paste = Paste()
            paste.watch(asks.substring(0, cut).toByteArray())
            paste.watch(asks.substring(cut).toByteArray())
            assertTrue("cut at $cut", paste.marked)
        }
    }

    @Test
    fun otherLettersSurvive() {
        assertEquals("Żółć\rїжак 🍓\r漢字", sent("Żółć\nїжак 🍓\n漢字"))
    }
}
