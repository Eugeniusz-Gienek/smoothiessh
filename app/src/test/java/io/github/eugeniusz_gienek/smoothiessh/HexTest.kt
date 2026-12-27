package io.github.eugeniusz_gienek.smoothiessh

import java.io.File
import java.util.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HexTest {
    private val small = Hex.Sizes(16, 40)

    private fun ByteArray.part(at: Long, size: Int) = copyOfRange(at.toInt(), minOf(at.toInt() + size, this.size))

    private fun hex(data: ByteArray, helper: Helper? = null) = Hex(data.size.toLong(), helper, small) { at, size -> data.part(at, size) }

    private fun all(hex: Hex) = runBlocking { hex.read(0, hex.length.toInt()) }

    @Test
    fun onlyWhatsNeeded() = runBlocking {
        val data = ByteArray(100) { it.toByte() }
        var read = 0
        val hex = Hex(100, null, small) { at, size -> data.part(at, size).also { read += size } }
        assertArrayEquals(IntArray(4) { Hex.UNKNOWN }, hex.look(20, 4))
        assertTrue(hex.load(20, 4))
        assertEquals(16, read)
        assertFalse(hex.load(18, 10))
        assertArrayEquals(intArrayOf(20, 21, 22, 23), hex.look(20, 4))
        // Not in the same block any more
        assertArrayEquals(intArrayOf(31, Hex.UNKNOWN), hex.look(31, 2))
        assertTrue(hex.load(90, 50))
        assertArrayEquals(intArrayOf(98, 99), hex.look(98, 8))
    }

    @Test
    fun changesAndBack() = runBlocking {
        val data = "Hello, world".toByteArray()
        val hex = hex(data)
        assertFalse(hex.put(0, 1))
        hex.load(0, 12)
        assertTrue(hex.put(0, 'J'.code))
        assertEquals('J'.code or Hex.NEW, hex.look(0, 1)[0])
        assertTrue(hex.changed)
        hex.insert(5, "!!".toByteArray())
        assertEquals("Jello!!, world", String(all(hex)))
        hex.remove(1, 7)
        assertEquals("J, world", String(all(hex)))
        hex.write(3, "Ann and Bob".toByteArray())
        assertEquals("J, Ann and Bob", String(all(hex)))
        hex.put(hex.length, '.'.code)
        assertEquals("J, Ann and Bob.", String(all(hex)))
        repeat(5) { hex.undo() }
        assertEquals("Hello, world", String(all(hex)))
        assertFalse(hex.changed)
        assertNull(hex.undo())
        hex.untouched()
        assertTrue(hex.pieces.untouched)
        repeat(3) { hex.redo() }
        assertEquals("J, world", String(all(hex)))
        // It's saved while somebody goes on
        hex.saving()
        val then = all(hex)
        assertEquals(0L, hex.undo().let { 0L })
        hex.redo()
        hex.saved()
        assertFalse(hex.changed)
        assertEquals("J, world", String(then))
    }

    @Test
    fun savedAndUndone() = runBlocking {
        var data = "0123456789".toByteArray()
        val hex = Hex(10, null, small) { at, size -> data.part(at, size) }
        hex.load(0, 10)
        hex.put(3, 'x'.code)
        hex.insert(0, "__".toByteArray())
        hex.saving()
        data = all(hex)
        hex.saved(data.size.toLong())
        hex.saved()
        assertFalse(hex.changed)
        assertTrue(hex.pieces.untouched)
        assertEquals(0L, hex.undo())
        assertEquals("012x456789", String(all(hex)))
        assertEquals(3L, hex.undo())
        assertEquals("0123456789", String(all(hex)))
        assertTrue(hex.changed)
        // It has got longer
        data += "ab".toByteArray()
        hex.grown(data.size.toLong())
        assertEquals("0123456789ab", String(all(hex)))
    }

    @Test
    fun anythingAnywhere() = runBlocking {
        val random = Random(5)
        repeat(300) {
            val data = ByteArray(random.nextInt(200)).also(random::nextBytes)
            val hex = hex(data)
            var now = data
            val before = ArrayList<ByteArray>()
            repeat(random.nextInt(20)) {
                val at = random.nextInt(now.size + 1)
                val new = ByteArray(1 + random.nextInt(5)).also(random::nextBytes)
                val old = now
                now = when (random.nextInt(4)) {
                    0 -> {
                        hex.load(at.toLong(), 1)
                        hex.put(at.toLong(), new[0].toInt() and 0xff)
                        now.copyOf(at) + new[0] + now.copyOfRange(minOf(at + 1, now.size), now.size)
                    }
                    1 -> now.copyOf(at) + new + now.copyOfRange(at, now.size).also { hex.insert(at.toLong(), new) }
                    2 -> (at + random.nextInt(now.size - at + 1)).let { to ->
                        hex.remove(at.toLong(), to.toLong())
                        now.copyOf(at) + now.copyOfRange(to, now.size)
                    }
                    else -> now.copyOf(at) + new + now.copyOfRange(minOf(at + new.size, now.size), now.size).also { hex.write(at.toLong(), new) }
                }
                if (!old.contentEquals(now)) before += old
                assertArrayEquals(now, all(hex))
                hex.load(0, now.size)
                assertArrayEquals(now.map { it.toInt() and 0xff }.toIntArray(), hex.look(0, now.size + 5).map { it and 0xff }.toIntArray())
            }
            for (old in before.reversed()) {
                hex.undo()
                assertArrayEquals(old, all(hex))
            }
            assertFalse(hex.changed)
        }
    }

    /** What the server would say */
    private class Grep(private val data: () -> ByteArray) : Helper {
        var asked = 0
        override suspend fun linesBefore(at: Long): Long? = null
        override suspend fun firstLines(count: Long): Pair<Long, Long>? = null
        override suspend fun find(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? = null
        override suspend fun findBytes(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? {
            if (what.any { it.toInt() == 0 || it.toInt() == 10 }) return null
            asked++
            val file = File.createTempFile("hex", null)
            try {
                file.writeBytes(data())
                val run = ProcessBuilder("sh", "-c", Splice.findBytes(file.path, what, exactly, from, to, last)).redirectErrorStream(true).start()
                val said = run.inputStream.readBytes().toString(Charsets.ISO_8859_1)
                check(run.waitFor() == 0) { said }
                return Splice.found(said, from)
            } finally {
                file.delete()
            }
        }
    }

    private fun ByteArray.spots(what: ByteArray) = (0..size - what.size).filter { at -> what.indices.all { this[at + it] == what[it] } }.map { it.toLong() }

    @Test
    fun findsWhatIsThere() = runBlocking {
        val random = Random(11)
        var asked = 0
        repeat(120) { round ->
            // Only a few different ones, so there's something to find. A line and a zero are special
            val letters = byteArrayOf(0, 10, 65, 97, -1, 0x27)
            val data = ByteArray(1 + random.nextInt(300)) { letters[random.nextInt(letters.size)] }
            val grep = Grep { data }
            val hex = hex(data, grep.takeIf { round % 2 == 0 })
            if (round % 3 == 0) hex.insert(random.nextInt(data.size).toLong(), byteArrayOf(65, 0, 65))
            val now = all(hex)
            val what = ByteArray(1 + random.nextInt(3)) { letters[random.nextInt(letters.size)] }
            val spots = now.spots(what)
            val from = random.nextInt(now.size + 1).toLong()
            assertEquals(spots.firstOrNull { it >= from } ?: spots.firstOrNull() ?: -1, hex.find(what, true, from, true))
            assertEquals(spots.lastOrNull { it < from } ?: spots.lastOrNull() ?: -1, hex.find(what, true, from, false))
            asked += grep.asked
        }
        assertTrue("$asked", asked > 30)
        val hex = hex("One TWO three".toByteArray())
        assertEquals(4L, hex.find("two".toByteArray(), false, 0, true))
        assertEquals(-1L, hex.find("two".toByteArray(), true, 0, true))
        assertEquals(60L, Grep { ByteArray(60) + "X-Two".toByteArray() }.findBytes("x-two".toByteArray(), false, 0, 65, false))
    }

    /** grep has a way of its own to deal with lots of zeros */
    @Test
    fun nothingButZeros() = runBlocking {
        val data = ByteArray(3_000_000)
        "needle".toByteArray().copyInto(data, 2_000_003)
        val grep = Grep { data }
        assertEquals(2_000_003L, grep.findBytes("needle".toByteArray(), true, 0, 3_000_000, false))
        assertEquals(2_000_003L, grep.findBytes("NEEDLE".toByteArray(), false, 5_000, 2_900_000, true))
        assertEquals(-1L, grep.findBytes("needle".toByteArray(), true, 0, 2_000_008, false))
    }

    @Test
    fun howItsWritten() {
        assertArrayEquals(byteArrayOf(0x7f, 0x45, -1), Hex.bytes("7f 45 FF"))
        assertArrayEquals(byteArrayOf(0x7f, 0x45, -1), Hex.bytes("0x7f45ff"))
        assertArrayEquals(byteArrayOf(0x7f, 5), Hex.bytes("\\x7f\\x5"))
        assertNull(Hex.bytes("abc"))
        assertNull(Hex.bytes("hello"))
        assertNull(Hex.bytes(" "))
        assertEquals("00 ff 0a", Hex.text(byteArrayOf(0, -1, 10)))
    }

    @Test
    fun lettersNextToIt() {
        fun read(data: ByteArray, from: Int = 0, to: Int = data.size, letters: String = Letters.UTF) = Hex.letters(data.map { it.toInt() and 0xff }.toIntArray(), from, to, Hex.table(letters))
        assertEquals("a b·c", read(byteArrayOf(97, 32, 98, 0, 99)))
        assertEquals("Z a ż ó ł ć .", read("Zażółć.".toByteArray()).replace(" ", "").toList().joinToString(" "))
        assertEquals("aż x", read("ażx".toByteArray()))
        // It begins in the row before
        assertEquals(" x", read("ażx".toByteArray(), 2))
        assertEquals("aż", read("ażx".toByteArray(), 0, 2))
        assertEquals("·x", read(byteArrayOf(-59, 120)))
        assertEquals("··", read(byteArrayOf(-1, -2)))
        assertEquals("ї", read(byteArrayOf(-65), letters = "windows-1251"))
        assertEquals("·", read("日".toByteArray()).trim())
        assertEquals("a·", Hex.letters(intArrayOf(97, Hex.UNKNOWN), 0, 2))
        assertEquals("a", Hex.letters(intArrayOf(97 or Hex.NEW), 0, 1))
    }
}
