package io.github.eugeniusz_gienek.smoothiessh

/** All places where [what] is in this text, one behind the other */
fun String.spots(what: String, exactly: Boolean = false): IntArray {
    if (what.isEmpty()) return IntArray(0)
    var found = IntArray(64)
    var size = 0
    var at = indexOf(what, 0, !exactly)
    while (at >= 0) {
        if (size == found.size) found = found.copyOf(size * 2)
        found[size++] = at
        at = indexOf(what, at + what.length, !exactly)
    }
    return found.copyOf(size)
}

/** The first of them that begins at this place or behind it, or the very first one. -1 if there are none */
fun IntArray.nextSpot(from: Int): Int = if (isEmpty()) -1 else binarySearch(from).let { if (it >= 0) it else -it - 1 }.let { if (it == size) 0 else it }

/** The last one before this place, or the very last one */
fun IntArray.spotBefore(from: Int): Int = if (isEmpty()) -1 else binarySearch(from).let { if (it >= 0) it else -it - 1 }.let { if (it == 0) size - 1 else it - 1 }

/** What lines in this text are moved to the right with: a tab, or some spaces. null if none of them is */
fun String.indent(): String? {
    val counts = IntArray(9)
    var from = 0
    var before = 0
    while (from < length && from < 200_000) {
        if (this[from] == '\t') return "\t"
        var i = from
        while (i < length && this[i] == ' ') i++
        val spaces = i - from
        if (i < length && this[i] != '\n') {
            val step = spaces - before
            if (step in 2..8) counts[step]++
            before = spaces
        }
        from = indexOf('\n', i).let { if (it < 0) length else it + 1 }
    }
    val most = counts.indices.maxBy { counts[it] }
    return if (counts[most] == 0) null else " ".repeat(most)
}
