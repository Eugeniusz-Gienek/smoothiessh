package io.github.eugeniusz_gienek.smoothiessh

/**
 * A file that's too big for the phone, and what's different in it now: parts of the file that stay as they are, and new
 * bytes between them. So a change in a log of 2 GB only needs as much room as what was typed.
 *
 * It never changes. Every change makes another one.
 *
 * @property whole how big the file on the server is
 */
class Pieces private constructor(val whole: Long, val all: List<Piece>) {
    /**
     * @property at where it begins in the file, if it comes from there
     * @property new what's there instead of a part of the file
     * @property gone how many lines ended in that part
     */
    class Piece(val at: Long, val size: Long, val new: ByteArray? = null, val gone: Long = 0)

    constructor(whole: Long) : this(whole, if (whole > 0) listOf(Piece(0, whole)) else emptyList())

    val length = all.sumOf { it.size }

    /** If it's only the file */
    val untouched get() = length == whole && all.all { it.new == null }

    private class Builder(val whole: Long) {
        private val all = ArrayList<Piece>()

        fun file(at: Long, size: Long) {
            if (size <= 0) return
            val last = all.lastOrNull()
            if (last != null && last.new == null && last.at + last.size == at) all[all.lastIndex] = Piece(last.at, last.size + size) else all += Piece(at, size)
        }

        fun new(data: ByteArray, gone: Long) {
            if (data.isEmpty() && gone == 0L) return
            val last = all.lastOrNull()
            if (last?.new != null) all[all.lastIndex] = (last.new + data).let { Piece(-1, it.size.toLong(), it, last.gone + gone) } else all += Piece(-1, data.size.toLong(), data, gone)
        }

        fun add(piece: Piece) = if (piece.new == null) file(piece.at, piece.size) else new(piece.new, piece.gone)

        fun build() = Pieces(whole, all)
    }

    /**
     * Something else between these two places.
     *
     * @param old what was there, beginning with its byte [skip]
     */
    fun replace(from: Long, to: Long, with: ByteArray, old: ByteArray, skip: Int = 0): Pieces {
        val out = Builder(whole)
        val behind = ArrayList<Piece>()
        var gone = 0L
        var start = 0L
        for (piece in all) {
            val end = start + piece.size
            when {
                end <= from -> out.add(piece)
                start >= to -> behind += piece
                else -> {
                    val cut = maxOf(start, from)
                    val rest = minOf(end, to)
                    if (piece.new == null) {
                        out.file(piece.at, cut - start)
                        gone += lines(old, (cut - from).toInt() + skip, (rest - from).toInt() + skip)
                        if (rest < end) behind += Piece(piece.at + rest - start, end - rest)
                    } else {
                        out.new(piece.new.copyOf((cut - start).toInt()), 0)
                        gone += piece.gone
                        if (rest < end) behind += piece.new.copyOfRange((rest - start).toInt(), piece.new.size).let { Piece(-1, it.size.toLong(), it) }
                    }
                }
            }
            start = end
        }
        out.new(with, gone)
        behind.forEach(out::add)
        return out.build()
    }

    /** The file has got longer in the meantime, as logs do */
    fun grown(whole: Long): Pieces = Builder(whole).also { out ->
        all.forEach(out::add)
        out.file(this.whole, whole - this.whole)
    }.build()

    /** @param file reads from the file on the server */
    suspend fun read(at: Long, size: Int, file: suspend (Long, Int) -> ByteArray): ByteArray {
        val end = minOf(at + size, length)
        if (at >= end) return ByteArray(0)
        val out = ByteArray((end - at).toInt())
        var start = 0L
        for (piece in all) {
            val from = maxOf(start, at)
            val to = minOf(start + piece.size, end)
            if (from < to) {
                val part = if (piece.new != null) piece.new.copyOfRange((from - start).toInt(), (to - start).toInt()) else file(piece.at + from - start, (to - from).toInt())
                if (part.size < to - from) throw Shorter()
                part.copyInto(out, (from - at).toInt())
            }
            start += piece.size
            if (start >= end) break
        }
        return out
    }

    /** There's less in the file than there was */
    class Shorter : java.io.IOException("The file has become shorter")

    /**
     * Which place in the file it is, and how many more lines there are before it than in the file. If it's in something new,
     * it's the place in the file where that begins.
     */
    fun origin(at: Long): Pair<Long, Long> {
        var start = 0L
        var more = 0L
        var file = 0L
        for (piece in all) {
            val inside = at < start + piece.size
            if (piece.new == null) {
                if (inside) return piece.at + at - start to more
                file = piece.at + piece.size
            } else {
                if (inside) return file to more + lines(piece.new, 0, (at - start).toInt())
                more += lines(piece.new, 0, piece.new.size) - piece.gone
            }
            start += piece.size
        }
        return whole to more
    }

    /** Where this place of the file is now, or what comes behind it if it's gone */
    fun place(origin: Long): Long {
        var start = 0L
        for (piece in all) {
            if (piece.new == null) {
                if (origin < piece.at) return start
                if (origin < piece.at + piece.size) return start + origin - piece.at
            }
            start += piece.size
        }
        return length
    }

    /** If this place comes from the file: where from, and how many bytes from there on (or before it) are as they were */
    fun run(at: Long, before: Boolean = false): Pair<Long, Long>? {
        var start = 0L
        for (piece in all) {
            val end = start + piece.size
            if (if (before) at in start + 1..end else at in start until end) {
                if (piece.new != null) return null
                return piece.at + at - start to if (before) at - start else end - at
            }
            start = end
        }
        return null
    }

    /** All that's new, one behind the other */
    fun news(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (piece in all) piece.new?.let(out::write)
        return out.toByteArray()
    }

    /** What's needed to have the same again, together with [news] */
    fun plan() = (listOf("$whole") + all.map { if (it.new == null) "${it.at}+${it.size}" else "${it.size}-${it.gone}" }).joinToString(" ")

    companion object {
        fun from(plan: String, news: ByteArray): Pieces {
            val parts = plan.split(' ')
            val out = Builder(parts[0].toLong())
            var at = 0
            for (part in parts.drop(1)) {
                val (one, two) = part.split('+', '-').map { it.toLong() }
                if ('+' in part) {
                    out.file(one, two)
                } else {
                    require(at + one <= news.size)
                    out.new(news.copyOfRange(at, at + one.toInt()), two)
                    at += one.toInt()
                }
            }
            return out.build()
        }

        fun lines(data: ByteArray, from: Int = 0, to: Int = data.size): Long {
            var count = 0L
            for (i in from until to) if (data[i] == LINE) count++
            return count
        }

        const val LINE: Byte = 10
    }
}
