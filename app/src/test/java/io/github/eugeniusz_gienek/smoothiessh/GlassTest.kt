package io.github.eugeniusz_gienek.smoothiessh

import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nobody may lose a byte in a file that's too big to look at all of it */
class GlassTest {
    private class Paper : Sheet {
        val text = StringBuilder()
        override val length get() = text.length
        override fun part(from: Int, to: Int): String = text.substring(from, to)
        override fun put(from: Int, to: Int, what: String) {
            text.replace(from, to, what)
        }
    }

    /** Does what a server would do, but only looks at its own file */
    private class Server(var data: ByteArray, val code: Exact) : Helper {
        var asked = 0

        override suspend fun linesBefore(at: Long): Long {
            asked++
            return Pieces.lines(data, 0, at.toInt())
        }

        override suspend fun firstLines(count: Long): Pair<Long, Long> {
            asked++
            var lines = 0L
            for (i in data.indices) if (data[i] == Pieces.LINE && ++lines == count) return i + 1L to lines
            return (if (count == 0L) 0L else data.size.toLong()) to lines
        }

        override suspend fun find(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? {
            asked++
            // One letter for each byte, as grep sees it
            val text = String(data, from.toInt(), (to - from).toInt(), Charsets.ISO_8859_1)
            val seek = String(what, Charsets.ISO_8859_1)
            val at = if (last) text.lastIndexOf(seek, ignoreCase = !exactly) else text.indexOf(seek, ignoreCase = !exactly)
            return if (at < 0) -1 else from + at
        }
    }

    private val small = Glass.Sizes(step = 300, lines = 7, block = 200, worth = 500)

    private fun random(random: Random, size: Int, kind: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        while (out.size() < size) {
            repeat(random.nextInt(if (random.nextInt(30) == 0) 900 else 40)) {
                when (random.nextInt(if (kind == 0) 20 else 60)) {
                    0 -> out.write("ż".toByteArray())
                    1 -> out.write("🙂".toByteArray())
                    2 -> if (kind == 0) out.write(random.nextInt(256))
                    3 -> out.write("needle".toByteArray())
                    4 -> out.write("Needle".toByteArray())
                    else -> out.write('a'.code + random.nextInt(26))
                }
            }
            if (kind == 2 || kind == 0 && random.nextInt(4) == 0) out.write(13)
            out.write(10)
        }
        return out.toByteArray().copyOf(size)
    }

    @Test
    fun everythingComesBackAsItWas() {
        val random = Random(1)
        for (letters in listOf("UTF-8", "ISO-8859-1", "windows-1252", "IBM437")) {
            for (windows in listOf(true, false)) {
                val code = Exact(letters, windows)
                repeat(300) {
                    val data = if (it % 2 == 0) random.nextBytes(random.nextInt(60)) else random(random, random.nextInt(200), it % 3)
                    assertArrayEquals(data, code.write(code.read(data)))
                }
                for (one in listOf("\r\n", "\n", "\r", "\r\r\n\n", "a\r\nb\n\r")) assertEquals(one, String(code.write(code.read(one.toByteArray()))))
            }
        }
        assertEquals("a\nb", Exact("UTF-8", true).read("a\r\nb".toByteArray()))
        assertEquals("a\r\nb", String(Exact("UTF-8", true).write("a\nb")))
        assertEquals("ż🙂", Exact("UTF-8").read("ż🙂".toByteArray()))
    }

    @Test
    fun howItIsWritten() {
        fun of(text: String, letters: String = "UTF-8", usual: String = "UTF-8") = Exact.of(text.toByteArray(charset(letters)), usual)!!
        assertEquals("UTF-8", of("only plain\n").letters)
        assertFalse(of("only plain\nlines\r\nand\n").windows)
        assertTrue(of("only plain\r\nlines\r\nand\n").windows)
        assertEquals("UTF-8", of("zażółć").letters)
        assertEquals("ISO-8859-1", of("Tür zu", "ISO-8859-1").letters)
        assertEquals("ISO-8859-2", of("zażółć", "ISO-8859-2", "ISO-8859-2").letters)
        // Two bytes for a letter: nobody knows where one begins
        assertEquals("ISO-8859-1", of("日本", "Shift_JIS", "Shift_JIS").letters)
        assertNull(Exact.of("\ufeffone".toByteArray(Charsets.UTF_16LE)))
        // One broken letter in the middle of many good ones
        assertEquals("UTF-8", Exact.of("zażółć gęślą jaźń".toByteArray() + byteArrayOf(-1))!!.letters)
        assertEquals("ż", of("Tür", "ISO-8859-1").missing("ü ż ó"))
        assertNull(of("Tür", "ISO-8859-1").missing("ü ó"))
        assertNull(of("Tür").missing("ü 🙂"))
    }

    @Test
    fun onlyWholeLetters() {
        val text = "aż🙂€b"
        val data = text.toByteArray()
        for (size in 1..data.size) {
            val cut = Glass.boundary(data.copyOf(size))
            assertTrue(cut in 1..size)
            assertTrue("$size", text.startsWith(String(data.copyOf(cut))))
        }
        assertEquals(1, Glass.boundary("a\r".toByteArray()))
    }

    /** Somebody who does everything in a wild order, and somebody else who does the same with the whole file */
    @Test
    fun nothingGetsLost() = runBlocking {
        for (seed in 1..400) {
            val random = Random(seed)
            val kind = seed % 3
            var data = random(random, random.nextInt(1, 6000), kind)
            val code = Exact("UTF-8", kind == 2)
            val paper = Paper()
            val server = Server(data, code)
            val helper = if (seed % 2 == 0) server else null
            fun glass() = Glass(paper, code, data.size.toLong(), helper, small) { at, size -> data.copyOfRange(at.toInt(), minOf(data.size, at.toInt() + size)) }
            var glass = glass()
            var model = data
            val history = History { 0 }
            val models = ArrayList<ByteArray>()
            assertTrue(glass.go(0))

            suspend fun check(what: String) {
                glass.fold()
                assertArrayEquals("$seed: $what", model, glass.read(glass.pieces, 0, model.size + 5))
                val end = (glass.from + code.write(paper.text.toString()).size).toInt()
                assertArrayEquals("$seed: $what, the sheet", model.copyOfRange(glass.from.toInt(), end), code.write(paper.text.toString()))
                assertEquals("$seed: $what", model.size - end, glass.behind.toInt())
                glass.before?.let { assertEquals("$seed: $what, lines", Pieces.lines(model, 0, glass.from.toInt()), it) }
            }

            /** The same in the whole file */
            fun change(from: Int, to: Int, new: String) {
                val begin = glass.from.toInt()
                val end = begin + code.write(paper.text.toString()).size
                paper.put(from, to, new)
                glass.changed(paper.text, from, from + new.length)
                model = model.copyOf(begin) + code.write(paper.text.toString()) + model.copyOfRange(end, model.size)
            }

            suspend fun step(back: Boolean) {
                val next = history.next(back) ?: return
                if (next.base.at != glass.from || next.at + next.before.length > paper.length) {
                    if (glass.leave()) return history.forget()
                    assertTrue(glass.go(next.base.at, next.at + next.before.length, next.base.line))
                }
                val step = (if (back) history.undo() else history.redo())!!
                assertEquals(next, step)
                assertEquals("$seed", step.before, paper.text.substring(step.at, step.at + step.before.length))
                change(step.at, step.at + step.before.length, step.after)
            }

            repeat(60) { round ->
                when (val what = random.nextInt(14)) {
                    in 0..4 -> {
                        val from = random.nextInt(paper.length + 1)
                        val to = minOf(paper.length, from + if (random.nextBoolean()) 0 else random.nextInt(if (random.nextInt(5) == 0) 300 else 10))
                        // Not in the middle of a pair, as in a real one
                        val inside = { i: Int -> i > 0 && i < paper.length && paper.text[i - 1].isHighSurrogate() }
                        if (!inside(from) && !inside(to)) {
                            val new = listOf("", "x", "\n", "one\ntwo\n", "ż", "needle", "🙂\n\n").random(random)
                            history.add(from, paper.text.substring(from, to), new, History.Base(glass.from, glass.before))
                            change(from, to, new)
                            check("typed $from $to '$new'")
                        }
                    }
                    5, 6, 7 -> {
                        val below = random.nextBoolean()
                        val more = glass.fetch(below)
                        // Somebody types while it's on its way
                        if (random.nextBoolean()) {
                            history.add(0, "", "typed", History.Base(glass.from, glass.before))
                            change(0, 0, "typed")
                        }
                        if (more == null) {
                            assertTrue("$seed", if (below) glass.atEnd else glass.atBegin)
                        } else {
                            val before = paper.text.toString()
                            val top = glass.add(more)
                            assertEquals("$seed", before, if (below) paper.text.substring(0, before.length) else paper.text.substring(top))
                            check(if (below) "below" else "above")
                            val lines = paper.text.indices.filter { paper.text[it] == '\n' }
                            if (lines.size > 12 && glass.leave()) history.forget()
                            if (lines.size > 12) if (below) glass.dropTop(lines[lines.size - 12] + 1) else glass.dropBottom(lines[12] + 1)
                        }
                        history.cut()
                        check("moved")
                    }
                    8 -> {
                        if (glass.leave()) history.forget()
                        val at = glass.begin(random.nextLong(model.size + 1L))
                        assertTrue(at == 0L || model[at.toInt() - 1] == Pieces.LINE || model.copyOfRange(maxOf(0, at.toInt() - 290), at.toInt()).none { it == Pieces.LINE })
                        assertTrue(if (random.nextInt(4) == 0) glass.goToEnd() else glass.go(at))
                        history.cut()
                        check("somewhere else")
                        assertTrue("$seed", glass.number() || helper == null)
                        check("numbers")
                    }
                    9 -> step(true).also { check("undo") }
                    10 -> step(false).also { check("redo") }
                    11 -> {
                        val number = random.nextLong(Pieces.lines(model) + 3)
                        val (at, really) = glass.line(number)
                        assertEquals("$seed", minOf(number, Pieces.lines(model)), really)
                        assertEquals("$seed", really, Pieces.lines(model, 0, at.toInt()))
                        assertTrue("$seed", at == 0L || model[at.toInt() - 1] == Pieces.LINE)
                    }
                    12 -> {
                        val exactly = random.nextBoolean()
                        val ahead = random.nextBoolean()
                        val start = random.nextLong(model.size + 1L)
                        // Only plain letters: each byte is one then
                        val text = String(model, Charsets.ISO_8859_1)
                        val found = glass.find("needle", exactly, start, ahead)
                        val right = if (ahead) {
                            text.indexOf("needle", start.toInt(), !exactly).let { if (it < 0) text.indexOf("needle", 0, !exactly) else it }
                        } else {
                            (if (start == 0L) -1 else text.lastIndexOf("needle", start.toInt() - 1, !exactly)).let { if (it < 0) text.lastIndexOf("needle", ignoreCase = !exactly) else it }
                        }
                        assertEquals("$seed: ${if (ahead) "ahead" else "back"} from $start of ${model.size}", right.toLong(), found?.at ?: -1L)
                        if (found != null) assertEquals(6, found.size)
                    }
                    else -> if (random.nextBoolean()) {
                        // Saved, and the file on the server is the new one
                        glass.fold()
                        data = model
                        server.data = model
                        if (random.nextBoolean()) {
                            data = model + "more\nin the log\n".toByteArray()
                            server.data = data
                            model = data
                        }
                        glass.saved(data.size.toLong())
                        check("saved")
                    } else {
                        // Closed, and opened again tomorrow
                        glass.fold()
                        val (plan, news, at) = Triple(glass.pieces.plan(), glass.pieces.news(), glass.from)
                        if (glass.leave()) history.forget()
                        paper.text.setLength(0)
                        glass = glass()
                        glass.restore(Pieces.from(plan, news))
                        assertTrue(glass.go(at))
                        history.cut()
                        check("tomorrow")
                    }
                }
            }
            // All the way back
            while (history.canUndo) step(true)
            check("everything undone")
            while (history.canRedo) step(false)
            check("everything done again")
        }
    }

    @Test
    fun aServerDoesTheLongPart() = runBlocking {
        val data = (1..200_000).joinToString("\n", postfix = "\n") { "line $it" }.toByteArray()
        val code = Exact("UTF-8")
        val server = Server(data, code)
        var read = 0L
        val paper = Paper()
        val glass = Glass(paper, code, data.size.toLong(), server) { at, size -> data.copyOfRange(at.toInt(), minOf(data.size, at.toInt() + size)).also { read += it.size } }
        assertTrue(glass.go(0))
        assertEquals(500, paper.text.count { it == '\n' })
        val (at, line) = glass.line(150_000)
        assertEquals(150_000, line)
        assertTrue(glass.go(at, 0, line))
        assertTrue(paper.text.startsWith("line 150001\n"))
        val found = glass.find("LINE 199999", false, 0, true)!!
        assertTrue(String(data, found.at.toInt(), 12) == "line 199999\n")
        val before = glass.find("line 7\n", true, found.at, false)
        assertEquals(String(data).indexOf("line 7\n").toLong(), before!!.at)
        assertTrue(glass.goToEnd())
        assertNull(glass.before)
        assertTrue(glass.number())
        assertEquals(200_000L - 500, glass.before)
        assertTrue("$read of ${data.size}", read < 2_000_000 && server.asked >= 4)
        // One line in the middle. Only that has to go to the server
        paper.put(0, 4, "LINE")
        glass.fold()
        assertEquals(4, glass.pieces.news().size)
        assertEquals(3, glass.pieces.all.size)
    }
}
