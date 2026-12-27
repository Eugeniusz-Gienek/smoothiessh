package io.github.eugeniusz_gienek.smoothiessh

import kotlin.math.min

/** Where [Glass] shows its part of the file. It isn't somebody who types when it changes something */
interface Sheet {
    val length: Int

    fun part(from: Int, to: Int): String

    fun put(from: Int, to: Int, what: String)
}

/** What a server can find out about a file of its own, so the file doesn't have to come to the phone for that. null if it can't */
interface Helper {
    /** How many lines end before this place */
    suspend fun linesBefore(at: Long): Long?

    /** How long the first lines are, and how many there really are */
    suspend fun firstLines(count: Long): Pair<Long, Long>?

    /** The first or the last place between these two where it says that, or -1 */
    suspend fun find(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long?

    /** The same for a file that isn't a text */
    suspend fun findBytes(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? = null
}

/** Whatever shows a file that stays on its server, it knows what's different from that */
interface Changes {
    /** Up to date after [fold] */
    val pieces: Pieces

    fun fold()

    /** Everything was undone. It's only the file again */
    fun untouched()

    /** What's in here is what's in the file now, and maybe even more */
    fun saved(size: Long)

    fun grown(size: Long)
}

/** Somebody can undo something */
interface Past {
    val canUndo: Boolean
    val canRedo: Boolean

    /** If it's not the same as in the file */
    val changed: Boolean

    /** This is what's going to be saved. Somebody may go on in the meantime */
    fun saving()

    /** That's in the file now */
    fun saved()

    /** It isn't what's in the file, and there's no way to get there by undoing something */
    fun different()
}

/**
 * A magnifying glass over a file that's too big for the phone. Only the lines around the ones on the screen are in the
 * [sheet]. When somebody comes near its end, the next ones are added there, and those far away go. What was changed stays in
 * [pieces].
 *
 * Everything here has to be called on the same thread. While it waits for the server, somebody may type on.
 *
 * @param file reads from the file on the server: a place, and how many bytes
 */
class Glass(
    private val sheet: Sheet, val code: Exact, size: Long, private val helper: Helper?, private val sizes: Sizes = Sizes(), private val file: suspend (Long, Int) -> ByteArray,
) : Changes {
    /**
     * @property step how much is added at once: so many bytes,
     * @property lines or so many lines
     * @property block how much is read at once to look for something
     * @property worth from here on, it's faster if the server looks
     */
    class Sizes(val step: Int = 48 * 1024, val lines: Int = 500, val block: Int = 256 * 1024, val worth: Long = 1024 * 1024)

    override var pieces = Pieces(size)
        private set

    /** Where in the text the sheet begins, in bytes */
    var from = 0L
        private set

    /** What was in the sheet when somebody looked the last time, and what's in [pieces] */
    private var bytes = ByteArray(0)

    /** Another one whenever it's somewhere else, and not only a bit further */
    private var turn = 0

    /**
     * If something was changed right next to a broken letter. The sheet may look different then when it comes here again,
     * and what somebody has done before would be undone in the wrong place
     */
    private var odd = false

    /** Somebody has changed this part of the sheet */
    fun changed(text: CharSequence, from: Int, to: Int) {
        if (!odd) odd = code.odd(text, from - 4, to + 4)
    }

    /** Before something leaves the sheet. Returns if nothing can be undone any more after that */
    fun leave() = odd.also { odd = false }

    private var lines = 0L
    private var known = true

    /** How many lines there are before the sheet, or null if that isn't known yet */
    val before get() = if (known) lines else null

    /** What comes behind the sheet. Whatever somebody types doesn't change that */
    val behind get() = pieces.length - from - bytes.size
    val atBegin get() = from == 0L
    val atEnd get() = behind == 0L

    /** Whatever was typed, it's in [pieces] after that */
    override fun fold() {
        val now = code.write(sheet.part(0, sheet.length))
        if (now.contentEquals(bytes)) return
        val most = min(now.size, bytes.size)
        var same = 0
        while (same < most && now[same] == bytes[same]) same++
        var tail = 0
        while (tail < most - same && now[now.size - 1 - tail] == bytes[bytes.size - 1 - tail]) tail++
        pieces = pieces.replace(from + same, from + bytes.size - tail, now.copyOfRange(same, now.size - tail), bytes, same)
        bytes = now
    }

    /** More lines for the sheet, as they came from the server */
    class More(val below: Boolean, val data: ByteArray, val turn: Int)

    /** Gets the next ones. null if there are none, or if nobody needs them any more */
    suspend fun fetch(below: Boolean): More? {
        fold()
        val now = turn
        val data = if (below) next(pieces, from + bytes.size) else previous(pieces, from)
        return if (data.isEmpty() || turn != now) null else More(below, data, now)
    }

    /** Puts them there. Returns how many letters came in at the top */
    fun add(more: More): Int {
        if (more.turn != turn) return 0
        fold()
        val text = code.read(more.data)
        if (more.below) {
            sheet.put(sheet.length, sheet.length, text)
            bytes += more.data
            return 0
        }
        sheet.put(0, 0, text)
        bytes = more.data + bytes
        from -= more.data.size
        lines -= Pieces.lines(more.data)
        return text.length
    }

    /** These letters aren't needed any more. They have to end with a line */
    fun dropTop(letters: Int) {
        fold()
        val size = code.write(sheet.part(0, letters)).size
        sheet.put(0, letters, "")
        lines += Pieces.lines(bytes, 0, size)
        from += size
        bytes = bytes.copyOfRange(size, bytes.size)
    }

    fun dropBottom(from: Int) {
        fold()
        val size = code.write(sheet.part(0, from)).size
        sheet.put(from, sheet.length, "")
        bytes = bytes.copyOf(size)
    }

    /**
     * Goes somewhere else. The sheet begins there then.
     *
     * @param to where a line begins
     * @param least how many letters are needed
     * @param line how many lines are before it, if somebody knows
     * @return if it worked. It doesn't if somebody has typed something in the meantime
     */
    suspend fun go(to: Long, least: Int = 0, line: Long? = null): Boolean {
        fold()
        val now = ++turn
        val all = pieces
        var data = next(all, to)
        var text = code.read(data)
        while (text.length < least) {
            val more = next(all, to + data.size)
            if (more.isEmpty()) break
            data += more
            text = code.read(data)
        }
        if (now != turn) return false
        fold()
        if (all !== pieces) return false
        sheet.put(0, sheet.length, text)
        from = to
        bytes = data
        lines = if (to == 0L) 0 else line ?: 0
        known = to == 0L || line != null
        return true
    }

    /** To the last lines */
    suspend fun goToEnd(): Boolean {
        fold()
        val all = pieces
        return go(all.length - previous(all, all.length).size)
    }

    /** Where the line begins that this place is in, if it isn't endless */
    suspend fun begin(at: Long): Long {
        fold()
        if (at <= 0) return 0
        val from = maxOf(0, at - sizes.step)
        val data = pieces.read(from, (at - from).toInt(), ::cached)
        val line = data.lastIndexOf(Pieces.LINE)
        return if (line < 0 && from == 0L) 0 else if (line >= 0) from + line + 1 else at - (data.size - boundary(data))
    }

    /** Finds out how many lines are before the sheet. Returns if that's known now */
    suspend fun number(): Boolean {
        if (known) return true
        fold()
        val now = turn
        val then = lines
        val (place, more) = pieces.origin(from)
        // That's still faster than nothing
        val count = if (place == 0L) 0 else helper?.linesBefore(place) ?: if (place <= sizes.worth * 8) count(place) else return false
        if (now != turn) return known
        lines += count + more - then
        known = true
        return true
    }

    private suspend fun count(to: Long): Long {
        var at = 0L
        var count = 0L
        while (at < to) {
            val data = file(at, min(sizes.block.toLong(), to - at).toInt())
            if (data.isEmpty()) throw Pieces.Shorter()
            count += Pieces.lines(data)
            at += data.size
        }
        return count
    }

    /** Where this line begins (0 is the first one), and which one it really is if there aren't so many */
    suspend fun line(number: Long, progress: (Long) -> Unit = {}): Pair<Long, Long> {
        fold()
        val all = pieces
        // From the nearest place somebody knows about
        val near = if (known && (number >= lines || lines - number < number)) from to lines else 0L to 0L
        if (kotlin.math.abs(number - near.second) > sizes.lines * 20) {
            helper?.firstLines(number)?.let { (size, count) ->
                val at = all.place(size)
                val (place, more) = all.origin(at)
                val before = if (place == size) count else helper.linesBefore(place)
                // What was changed before it isn't in there yet
                if (before != null) return walk(all, at, before + more, number, progress)
            }
        }
        return walk(all, near.first, near.second, number, progress)
    }

    /** From a place with [line] lines before it to the one where [to] begins */
    private suspend fun walk(all: Pieces, begin: Long, line: Long, to: Long, progress: (Long) -> Unit): Pair<Long, Long> {
        var at = begin
        var now = line
        if (now < to) {
            var last = at
            while (at < all.length) {
                val data = all.read(at, sizes.block, file)
                for (i in data.indices) {
                    if (data[i] != Pieces.LINE) continue
                    last = at + i + 1
                    if (++now == to) return last to now
                }
                at += data.size
                progress(at)
            }
            // There aren't so many. It's the last one then, from its beginning
            at = last
        }
        val end = min(now, to)
        while (at > 0) {
            val from = maxOf(0, at - sizes.block)
            val data = all.read(from, (at - from).toInt(), file)
            for (i in data.indices.reversed()) {
                if (data[i] != Pieces.LINE) continue
                if (now == end) return from + i + 1 to now
                now--
            }
            at = from
            progress(at)
        }
        return 0L to 0L
    }

    /** @property size in bytes, as [at] */
    class Found(val at: Long, val size: Int)

    /** The next place where it says that, or the one before. After the last one comes the first one again */
    suspend fun find(what: String, exactly: Boolean, start: Long, ahead: Boolean, progress: (Long) -> Unit = {}): Found? {
        if (what.isEmpty()) return null
        fold()
        val seek = Seek(pieces, what, exactly, progress)
        return if (ahead) seek.ahead(start, seek.all.length) ?: seek.ahead(0, start) else seek.back(0, start) ?: seek.back(start, seek.all.length)
    }

    private inner class Seek(val all: Pieces, val what: String, val exactly: Boolean, val progress: (Long) -> Unit) {
        private val plain = what.all { it < '\u0080' }
        private val data = code.write(what)

        /** Another way to write it may need more bytes */
        private val margin = what.length * 4
        private var help = if (plain || exactly && code.letters == Letters.UTF) helper else null

        /** Begins between these two, and may end behind them */
        suspend fun ahead(from: Long, to: Long): Found? {
            var at = from
            while (at < to) {
                progress(at)
                val end = asked(at, before = false, to)
                if (end != null) {
                    val (place, _) = all.run(at)!!
                    val hit = help?.find(data, exactly, place, place + end - at, false)
                    if (hit == null) {
                        help = null
                    } else {
                        if (hit >= 0) return Found(at + hit - place, data.size)
                        // One could begin in there and end behind it
                        at = end - margin
                    }
                    continue
                }
                here(at, min(at + sizes.block, to), false)?.let { return it }
                at += sizes.block
            }
            return null
        }

        suspend fun back(from: Long, to: Long): Found? {
            var end = to
            // The first part is always read here, so what the server is asked for doesn't end in the middle of one
            var first = true
            while (end > from) {
                progress(end)
                val at = if (first) null else asked(end, before = true, from)
                if (at != null) {
                    val (place, _) = all.run(end, before = true)!!
                    val hit = help?.find(data, exactly, place - (end - at), place, true)
                    if (hit == null) {
                        help = null
                    } else {
                        if (hit >= 0) return Found(end - (place - hit), data.size)
                        if (at == from) return null
                        end = at + margin
                    }
                    continue
                }
                first = false
                val begin = maxOf(from, end - sizes.block)
                here(begin, end, true)?.let { return it }
                if (begin == from) return null
                end = begin + margin
            }
            return null
        }

        /** How far the server can look by itself, if that's worth asking */
        private fun asked(at: Long, before: Boolean, most: Long): Long? {
            if (help == null) return null
            val (_, size) = all.run(at, before) ?: return null
            val end = if (before) maxOf(at - size, most) else min(at + size, most)
            return end.takeIf { kotlin.math.abs(end - at) >= sizes.worth }
        }

        private suspend fun here(from: Long, to: Long, last: Boolean): Found? {
            val text = code.read(all.read(from, (to - from).toInt() + margin, file))
            var i = if (last) text.lastIndexOf(what, ignoreCase = !exactly) else text.indexOf(what, ignoreCase = !exactly)
            while (i >= 0) {
                val at = from + code.write(text.substring(0, i)).size
                if (at < to) return Found(at, code.write(text.substring(i, i + what.length)).size)
                if (!last) return null
                i = if (i == 0) -1 else text.lastIndexOf(what, i - 1, !exactly)
            }
            return null
        }
    }

    /** Where a letter of the sheet is in the text */
    fun place(letter: Int): Long = from + code.write(sheet.part(0, letter)).size

    /** Which letter of the sheet this is, or null if it isn't in there */
    fun letter(place: Long): Int? {
        fold()
        if (place < from || place > from + bytes.size) return null
        return code.read(bytes.copyOf((place - from).toInt())).length
    }

    /** From an earlier time */
    fun restore(before: Pieces) {
        check(sheet.length == 0)
        pieces = before
    }

    override fun untouched() {
        fold()
        if (pieces.length == pieces.whole) pieces = Pieces(pieces.whole)
    }

    override fun saved(size: Long) {
        fold()
        pieces = Pieces(size)
        blocks.clear()
    }

    override fun grown(size: Long) {
        fold()
        pieces = pieces.grown(size)
        blocks.clear()
    }

    /** All of it, one part after the other */
    suspend fun read(all: Pieces, at: Long, size: Int) = all.read(at, size, file)

    // Lines

    /** Whole lines from this place on. If one is endless, a part of it */
    private suspend fun next(all: Pieces, at: Long): ByteArray {
        val data = all.read(at, sizes.step, ::cached)
        var count = 0
        var end = 0
        for (i in data.indices) {
            if (data[i] != Pieces.LINE) continue
            end = i + 1
            if (++count == sizes.lines) return data.copyOf(end)
        }
        return if (at + data.size == all.length) data else data.copyOf(if (end > 0) end else boundary(data))
    }

    private suspend fun previous(all: Pieces, to: Long): ByteArray {
        val from = maxOf(0, to - sizes.step)
        val data = all.read(from, (to - from).toInt(), ::cached)
        var count = 0
        var begin = -1
        // The last byte only ends the line before
        for (i in data.size - 2 downTo 0) {
            if (data[i] != Pieces.LINE) continue
            begin = i + 1
            if (++count == sizes.lines) return data.copyOfRange(begin, data.size)
        }
        if (from == 0L) return data
        if (begin < 0) {
            begin = 0
            while (begin < 3 && begin < data.size - 1 && data[begin].toInt() and 0xc0 == 0x80) begin++
        }
        return data.copyOfRange(begin, data.size)
    }

    private val blocks = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = this.size > 48
    }

    /** Somebody who scrolls up and down again doesn't need the server for that */
    private suspend fun cached(at: Long, size: Int): ByteArray {
        val out = ByteArray(size)
        var done = 0
        while (done < size) {
            val number = (at + done) / sizes.step
            val begin = number * sizes.step
            val block = blocks[number] ?: file(begin, min(sizes.step.toLong(), pieces.whole - begin).toInt()).also { blocks[number] = it }
            val skip = (at + done - begin).toInt()
            val part = min(block.size - skip, size - done)
            if (part <= 0) throw Pieces.Shorter()
            block.copyInto(out, done, skip, skip + part)
            done += part
        }
        return out
    }

    companion object {
        /** How much of this can be read, if it doesn't end with a line: not half a letter */
        fun boundary(data: ByteArray): Int {
            var i = data.size
            // Back to the first byte of the last letter
            while (i > 0 && data.size - i < 3 && data[i - 1].toInt() and 0xc0 == 0x80) i--
            if (i > 0 && data[i - 1].toInt() and 0xc0 == 0xc0) {
                val first = data[i - 1].toInt() and 0xff
                val needed = if (first >= 0xf0) 4 else if (first >= 0xe0) 3 else 2
                if (data.size - (i - 1) < needed) i-- else i = data.size
            } else {
                i = data.size
            }
            if (i > 1 && data[i - 1].toInt() == 13) i--
            return if (i > 0) i else data.size
        }
    }
}
