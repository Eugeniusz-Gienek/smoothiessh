package io.github.eugeniusz_gienek.smoothiessh

import java.nio.charset.Charset
import kotlin.math.max
import kotlin.math.min

/**
 * A file byte by byte, for everything that isn't a text. It stays on the server, no matter how small it is: only what's on
 * the screen comes to the phone. What was changed is in [pieces].
 *
 * Everything here has to be called on the same thread.
 *
 * @param file reads from the file on the server: a place, and how many bytes
 */
class Hex(size: Long, private val helper: Helper?, private val sizes: Sizes = Sizes(), private val file: suspend (Long, Int) -> ByteArray) : Changes, Past {
    /**
     * @property block how much is read at once
     * @property worth from here on, it's faster if the server looks for something
     */
    class Sizes(val block: Int = 32 * 1024, val worth: Long = 4L * 1024 * 1024)

    /** From [at] on, [before] became [after] */
    private class Step(val at: Long, val before: ByteArray, val after: ByteArray)

    override var pieces = Pieces(size)
        private set
    val length get() = pieces.length

    /** Parts of the file, by their number */
    private val blocks = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = this.size > 64
    }
    private val steps = ArrayList<Step>()

    /** How many of them are done. Those behind it were undone */
    private var place = 0

    /** Where it was the same as the file, or -1 if there's no way back to that. And the same for what's being saved now */
    private var saved = 0
    private var asked = 0
    override val canUndo get() = place > 0
    override val canRedo get() = place < steps.size
    override val changed get() = place != saved

    /**
     * What's there right now, as far as it's known already.
     *
     * @return for each byte its value, plus [NEW] if it isn't like that in the file, or [UNKNOWN]
     */
    fun look(at: Long, count: Int): IntArray {
        val out = IntArray(max(0, min(count.toLong(), length - at)).toInt()) { UNKNOWN }
        each(at, out.size) { piece, skip, to, size ->
            for (i in 0 until size) {
                out[to + i] = if (piece.new != null) {
                    (piece.new[(skip + i).toInt()].toInt() and 0xff) or NEW
                } else {
                    val where = piece.at + skip + i
                    blocks[where / sizes.block]?.getOrNull((where % sizes.block).toInt())?.let { it.toInt() and 0xff } ?: UNKNOWN
                }
            }
        }
        return out
    }

    /** All pieces in this part: where it begins in the piece and in the part, and how much of it */
    private inline fun each(at: Long, count: Int, what: (Pieces.Piece, Long, Int, Int) -> Unit) {
        var start = 0L
        for (piece in pieces.all) {
            val from = max(start, at)
            val to = min(start + piece.size, at + count)
            if (from < to) what(piece, from - start, (from - at).toInt(), (to - from).toInt())
            start += piece.size
            if (start >= at + count) break
        }
    }

    /** Gets what's missing there. Returns if anything did */
    suspend fun load(at: Long, count: Int): Boolean {
        val wanted = LinkedHashSet<Long>()
        each(at, count) { piece, skip, _, size -> if (piece.new == null) for (number in (piece.at + skip) / sizes.block..(piece.at + skip + size - 1) / sizes.block) wanted += number }
        wanted -= blocks.keys
        for (number in wanted) {
            val begin = number * sizes.block
            val whole = pieces.whole
            val size = min(sizes.block.toLong(), whole - begin).toInt()
            if (size <= 0) continue
            val data = file(begin, size)
            if (data.size < size) throw Pieces.Shorter()
            // It could have been saved in the meantime, and be another one now
            if (whole == pieces.whole) blocks[number] = data
        }
        return wanted.isNotEmpty()
    }

    suspend fun read(at: Long, count: Int): ByteArray = pieces.read(at, count, file)

    // Changing it

    private fun change(at: Long, before: ByteArray, after: ByteArray) {
        if (before.contentEquals(after)) return
        while (steps.size > place) steps.removeAt(steps.lastIndex)
        if (saved > place) saved = -1
        if (asked > place) asked = -1
        steps += Step(at, before, after)
        place++
        apply(at, before, after)
        while (steps.size > 1 && (steps.size > MOST || steps.sumOf { it.before.size + it.after.size } > HEAVIEST)) {
            steps.removeAt(0)
            place--
            if (saved >= 0) saved--
            if (asked >= 0) asked--
        }
    }

    private fun apply(at: Long, before: ByteArray, after: ByteArray) {
        pieces = pieces.replace(at, at + before.size, after, before)
    }

    /** Another value for this byte, or one more at the end. Returns false if nobody knows yet what's there */
    fun put(at: Long, value: Int): Boolean {
        val new = byteArrayOf(value.toByte())
        if (at == length) {
            change(at, ByteArray(0), new)
            return true
        }
        val now = look(at, 1)[0]
        if (now == UNKNOWN) return false
        change(at, byteArrayOf(now.toByte()), new)
        return true
    }

    /** Everything behind it moves */
    fun insert(at: Long, data: ByteArray) = change(at, ByteArray(0), data)

    /** Instead of what's there. If it doesn't fit, the file gets longer */
    suspend fun write(at: Long, data: ByteArray) = change(at, read(at, data.size), data)

    suspend fun remove(from: Long, to: Long) = change(from, read(from, (to - from).toInt()), ByteArray(0))

    /** Returns where that was, or null */
    fun undo(): Long? {
        if (!canUndo) return null
        val step = steps[--place]
        apply(step.at, step.after, step.before)
        return step.at
    }

    fun redo(): Long? {
        if (!canRedo) return null
        val step = steps[place++]
        apply(step.at, step.before, step.after)
        return step.at
    }

    override fun saving() {
        asked = place
    }

    override fun saved() {
        saved = asked
    }

    override fun different() {
        saved = -1
        asked = -1
    }

    /** From an earlier time */
    fun restore(before: Pieces) {
        pieces = before
        different()
    }

    /** It's always up to date */
    override fun fold() = Unit

    override fun untouched() {
        if (pieces.length == pieces.whole) pieces = Pieces(pieces.whole)
    }

    override fun saved(size: Long) {
        pieces = Pieces(size)
        blocks.clear()
    }

    override fun grown(size: Long) {
        pieces = pieces.grown(size)
        // The last one wasn't full
        blocks.clear()
    }

    // Looking for something

    /** The next place where these bytes are, or the one before. At the end, it goes on at the beginning. Returns -1 if there's none */
    suspend fun find(what: ByteArray, exactly: Boolean, start: Long, ahead: Boolean, progress: (Long) -> Unit = { }): Long {
        if (what.isEmpty() || what.size > length) return -1
        val all = pieces
        val seek = Seek(all, what, exactly, progress)
        val first = if (ahead) seek.ahead(start, all.length) else seek.back(0, min(all.length, start + what.size - 1))
        if (first >= 0) return first
        return if (ahead) seek.ahead(0, min(all.length, start + what.size - 1)) else seek.back(start, all.length)
    }

    private inner class Seek(val all: Pieces, val what: ByteArray, val exactly: Boolean, val progress: (Long) -> Unit) {
        private var help = helper
        private val small = ByteArray(what.size) { low(what[it]) }

        private fun low(one: Byte) = if (!exactly && one in 65..90) (one + 32).toByte() else one

        /** All of it between these two */
        suspend fun ahead(from: Long, to: Long): Long {
            var at = max(0, from)
            while (at + what.size <= to) {
                progress(at)
                val (place, size) = all.run(at)?.let { (place, size) -> place to min(size, to - at) } ?: (0L to 0L)
                if (help != null && size >= sizes.worth) {
                    val hit = help?.findBytes(what, exactly, place, place + size, false)
                    if (hit == null) {
                        help = null
                    } else {
                        if (hit >= 0) return at + hit - place
                        at += size - what.size + 1
                    }
                    continue
                }
                val data = all.read(at, min((AT_ONCE + what.size - 1).toLong(), to - at).toInt(), file)
                val i = (0..data.size - what.size).firstOrNull { here(data, it) }
                if (i != null) return at + i
                at += AT_ONCE
            }
            return -1
        }

        suspend fun back(from: Long, to: Long): Long {
            var end = to
            while (end - what.size >= from) {
                progress(end)
                val (place, size) = all.run(end, before = true)?.let { (place, size) -> place to min(size, end - from) } ?: (0L to 0L)
                if (help != null && size >= sizes.worth) {
                    val hit = help?.findBytes(what, exactly, place - size, place, true)
                    if (hit == null) {
                        help = null
                    } else {
                        if (hit >= 0) return end - (place - hit)
                        end -= size - what.size + 1
                    }
                    continue
                }
                val begin = max(from, end - AT_ONCE - what.size + 1)
                val data = all.read(begin, (end - begin).toInt(), file)
                val i = (data.size - what.size downTo 0).firstOrNull { here(data, it) }
                if (i != null) return begin + i
                if (begin == from) return -1
                end = begin + what.size - 1
            }
            return -1
        }

        private fun here(data: ByteArray, at: Int): Boolean {
            for (i in small.indices) if (low(data[at + i]) != small[i]) return false
            return true
        }
    }

    companion object {
        const val UNKNOWN = -1

        /** Somebody has changed it */
        const val NEW = 0x100
        private const val AT_ONCE = 256 * 1024
        private const val MOST = 5_000
        private const val HEAVIEST = 8_000_000

        /** "7f 45 4c 46", "0x7F454C46" and so on. null if it's something else */
        fun bytes(text: String): ByteArray? {
            val digits = text.replace("0x", " ", ignoreCase = true).replace("\\x", " ", ignoreCase = true).split(' ', ',', ':', '\n', '\t').filter { it.isNotEmpty() }
            if (digits.isEmpty() || digits.any { part -> part.any { it.digitToIntOrNull(16) == null } }) return null
            // "a" alone is 0a, but in "abc" nobody knows what's meant
            val whole = digits.map { if (it.length == 1) "0$it" else it }
            if (whole.any { it.length % 2 != 0 }) return null
            return whole.joinToString("").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }

        fun text(data: ByteArray) = data.joinToString(" ") { "%02x".format(it) }

        /** For encodings with one byte for each letter. null for the others */
        fun table(letters: String): CharArray? {
            if (letters == Letters.UTF) return null
            val charset = Charset.forName(letters)
            val all = String(ByteArray(256) { it.toByte() }, charset)
            return if (all.length == 256) CharArray(256) { all[it] } else null
        }

        /**
         * What could be read there. In UTF-8, a letter is where its first byte is, and there's nothing where the others are.
         *
         * @param data also some bytes before and behind it, for letters that begin or end there
         * @param table see [table]
         * @return what to show for each byte between [from] and [to]: a letter, a space, or [NONE]
         */
        fun letters(data: IntArray, from: Int, to: Int, table: CharArray? = null): String {
            val out = CharArray(to - from) { NONE }
            var i = 0
            while (i < to) {
                val one = data[i].let { if (it == UNKNOWN) it else it and 0xff }
                if (one in 32..126) {
                    if (i >= from) out[i - from] = one.toChar()
                } else if (one >= 0x80 && table != null) {
                    if (i >= from && plain(table[one])) out[i - from] = table[one]
                } else if (one in 0xc2..0xef) {
                    val size = if (one < 0xe0) 2 else 3
                    val rest = (1 until size).map { data.getOrElse(i + it) { UNKNOWN } }
                    val letter = if (rest.any { it == UNKNOWN || it and 0xc0 != 0x80 }) null else rest.fold(one and if (size == 2) 0x1f else 0x0f) { all, next -> all shl 6 or (next and 0x3f) }
                    if (letter != null && letter.toChar() >= if (size == 2) '\u0080' else '\u0800') {
                        for (j in 0 until size) if (i + j in from until to) out[i + j - from] = if (j > 0) ' ' else letter.toChar().takeIf(::plain) ?: NONE
                        i += size
                        continue
                    }
                }
                i++
            }
            return String(out)
        }

        const val NONE = '·'

        /** One that needs as much room as all the others */
        private fun plain(one: Char) = one < '\u2e80' && (one.isLetterOrDigit() || one in "«»„“”‘’€£§°±×÷–—…•™©®¿¡") && one !in '\u0590'..'\u10ff'
    }
}
