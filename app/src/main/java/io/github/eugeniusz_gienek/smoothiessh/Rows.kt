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
        val part = CharArray(8192)
        var from = 0
        while (from < text.length) {
            val to = minOf(text.length, from + part.size)
            if (text is android.text.GetChars) text.getChars(from, to, part, 0) else for (i in from until to) part[i - from] = text[i]
            for (i in 0 until to - from) if (part[i] == '\n') add(from + i + 1)
            from = to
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
}
