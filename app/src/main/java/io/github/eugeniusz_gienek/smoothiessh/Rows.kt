package io.github.eugeniusz_gienek.smoothiessh

/** Where the lines of a text begin, to know their numbers. It's kept up to date with every change, instead of looking at everything again */
class Rows {
    private var starts = IntArray(256)

    /** How many there are. Even an empty text has one */
    var size = 1
        private set

    fun reset(text: CharSequence) {
        size = 1
        starts[0] = 0
        var from = 0
        while (from < text.length) {
            // Going through a text that can be changed takes longer, letter by letter
            val part = text.substring(from, minOf(text.length, from + 8192))
            for (i in part.indices) if (part[i] == '\n') add(from + i + 1)
            from += part.length
        }
    }

    private fun add(start: Int) {
        if (size == starts.size) starts = starts.copyOf(size * 2)
        starts[size++] = start
    }

    /** At [at], [before] letters have become [after] others, which are in the text already */
    fun change(text: CharSequence, at: Int, before: Int, after: Int) {
        // Those that began behind a new line that's gone
        val first = rowAt(at) + 1
        val end = rowAt(at + before) + 1
        val new = (at until at + after).count { text[it] == '\n' }
        val rest = size - end
        val sum = first + new + rest
        val old = starts
        if (sum > starts.size) starts = old.copyOf(maxOf(sum, starts.size * 2))
        System.arraycopy(old, end, starts, first + new, rest)
        for (i in first + new until sum) starts[i] += after - before
        var next = first
        for (i in at until at + after) if (text[i] == '\n') starts[next++] = i + 1
        size = sum
    }

    /** The line this place is in, from 0 on */
    fun rowAt(place: Int): Int = starts.binarySearch(place, 0, size).let { if (it >= 0) it else -it - 2 }

    fun start(row: Int) = starts[row]

    /** How long the longest one is, in a text with this length */
    fun longest(length: Int): Int = (1..size).maxOf { (if (it < size) starts[it] else length) - starts[it - 1] }
}
