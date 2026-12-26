package io.github.eugeniusz_gienek.smoothiessh

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private var time = 0L
    private val history = History { time }
    private var text = "listen 80;\n"

    private fun change(at: Int, before: Int, after: String) {
        val old = text.substring(at, at + before)
        text = text.replaceRange(at, at + before, after)
        history.add(at, old, after)
    }

    private fun type(at: Int, what: String) = what.forEachIndexed { i, c -> change(at + i, 0, c.toString()) }

    private fun go(step: History.Step?) {
        text = text.replaceRange(step!!.at, step.at + step.before.length, step.after)
    }

    @Test
    fun aWordAtATime() {
        type(0, "server name\n")
        assertEquals("server name\nlisten 80;\n", text)
        go(history.undo())
        assertEquals("server namelisten 80;\n", text)
        go(history.undo())
        assertEquals("serverlisten 80;\n", text)
        go(history.undo())
        assertEquals("listen 80;\n", text)
        assertNull(history.undo())
        repeat(3) { go(history.redo()) }
        assertEquals("server name\nlisten 80;\n", text)
        assertNull(history.redo())
    }

    @Test
    fun keyboardsReplaceWholeWords() {
        change(0, 0, "s")
        change(0, 1, "se")
        change(0, 2, "ser")
        assertEquals("serlisten 80;\n", text)
        go(history.undo())
        assertEquals("listen 80;\n", text)
        // Nothing has changed
        history.add(3, "abc", "abc")
        assertTrue(history.canRedo)
    }

    @Test
    fun deletingLetterByLetter() {
        for (at in 5 downTo 3) change(at, 1, "")
        repeat(2) { change(0, 1, "") }
        assertEquals("s 80;\n", text)
        go(history.undo())
        assertEquals("lis 80;\n", text)
        go(history.undo())
        assertEquals("listen 80;\n", text)
    }

    @Test
    fun aPauseIsABreak() {
        type(0, "ab")
        time += 5_000
        type(2, "cd")
        go(history.undo())
        assertEquals("ablisten 80;\n", text)
    }

    @Test
    fun theSameAsTheFile() {
        assertFalse(history.changed)
        type(0, "ab")
        assertTrue(history.changed)
        go(history.undo())
        assertFalse(history.changed)
        go(history.redo())
        history.saving()
        // Somebody types on while it's being saved
        type(2, "c")
        history.saved()
        assertTrue(history.changed)
        go(history.undo())
        assertEquals("ablisten 80;\n", text)
        assertFalse(history.changed)
        // There's no way back to it from here
        go(history.undo())
        type(0, "x")
        assertTrue(history.changed)
        go(history.undo())
        assertTrue(history.changed)
    }

    @Test
    fun savingWhatIsUndoneThen() {
        type(0, "ab")
        history.saving()
        go(history.undo())
        type(0, "x")
        history.saved()
        assertTrue(history.changed)
        history.saving()
        history.saved()
        assertFalse(history.changed)
    }

    @Test
    fun whateverSomebodyDoes() {
        val random = Random(3)
        repeat(200) {
            text = "one\ntwo\nthree\n"
            val history = History { time }
            val before = mutableListOf(text)
            var saved = text
            repeat(60) {
                time += random.nextLong(4_000)
                when (random.nextInt(6)) {
                    0 -> history.undo()?.let(::go)
                    1 -> history.redo()?.let(::go)
                    2 -> {
                        history.saving()
                        history.saved()
                        saved = text
                    }
                    else -> {
                        val at = random.nextInt(text.length + 1)
                        val gone = random.nextInt(minOf(4, text.length - at) + 1)
                        val new = List(random.nextInt(4)) { "ab \n"[random.nextInt(4)] }.joinToString("")
                        val old = text.substring(at, at + gone)
                        text = text.replaceRange(at, at + gone, new)
                        history.add(at, old, new)
                    }
                }
                if (!history.changed) assertEquals(saved, text)
                before += text
            }
            while (history.canUndo) go(history.undo())
            assertEquals("one\ntwo\nthree\n", text)
            while (history.canRedo) go(history.redo())
        }
    }

    @Test
    fun notMoreThanFits() {
        repeat(3_000) {
            time += 5_000
            change(0, 0, "x")
        }
        var steps = 0
        while (history.canUndo) {
            go(history.undo())
            steps++
        }
        assertEquals(1_000, steps)
        assertTrue(history.changed)
    }
}
