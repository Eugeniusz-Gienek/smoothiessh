package io.github.eugeniusz_gienek.smoothiessh

/** A place in the terminal. Row 0 is the oldest line that's still there */
data class Spot(val row: Int, val column: Int) : Comparable<Spot> {
    override fun compareTo(other: Spot) = compareValuesBy(this, other, Spot::row, Spot::column)
}

/** From the first to the last letter, both of them included */
data class Span(val from: Spot, val to: Spot) {
    operator fun contains(spot: Spot) = spot in from..to
}

/** What's written in a terminal, as far as it matters for selecting something there */
interface Written {
    val rows: Int

    /** One letter for each column. Wide ones are there twice */
    fun text(row: Int): String

    /** If the line goes on in the next row, only because the screen ended */
    fun wrapped(row: Int): Boolean

    /** If it's only the second half of a wide letter */
    fun half(row: Int, column: Int): Boolean = false
}

/**
 * What somebody means who taps on something in the terminal: the whole path, address or name there, then the line, then
 * everything around it.
 */
class Grab(private val page: Written) {
    /** A line as it was written, no matter how many rows it needs on this screen */
    private inner class Line(row: Int) {
        val first: Int
        val last: Int
        private val starts: IntArray
        val text: String

        init {
            var one = row
            while (one > 0 && row - one < LONGEST && page.wrapped(one - 1)) one--
            var other = row
            while (other < page.rows - 1 && other - row < LONGEST && page.wrapped(other)) other++
            first = one
            last = other
            starts = IntArray(other - one + 1)
            text = buildString {
                for (i in one..other) {
                    starts[i - one] = length
                    append(page.text(i))
                }
            }.replace('\u0000', ' ')
        }

        val blank get() = text.isBlank()

        fun place(spot: Spot) = (starts[spot.row - first] + spot.column).coerceIn(0, maxOf(0, text.length - 1))

        fun spot(place: Int): Spot {
            val i = starts.indexOfLast { it <= place }
            return Spot(first + i, place - starts[i])
        }

        fun span(range: IntRange) = Span(spot(range.first), spot(range.last))

        /** Without what's empty at its ends */
        fun all() = text.indexOfFirst { !it.isWhitespace() }..text.indexOfLast { !it.isWhitespace() }

        /** Where the command begins if there's a prompt before it */
        val command = PROMPT.find(text)?.takeIf { it.range.first == 0 }?.let { it.range.last + 1 }
    }

    /** The next bigger thing there. After the biggest one, it begins again */
    fun next(at: Spot, now: Span?): Span? {
        val all = listOfNotNull(thing(at), line(at), block(at)).distinct()
        if (all.isEmpty()) return null
        return all[(all.indexOf(now) + 1) % all.size]
    }

    fun thing(at: Spot): Span? {
        val line = Line(at.row)
        val place = line.place(at)
        // A finger is wider than a letter
        val near = listOf(0, 1, -1, 2, -2).map { place + it }.firstOrNull { it in line.text.indices && line.text[it] !in APART && !line.text[it].isWhitespace() }
            ?: listOf(0, 1, -1).map { place + it }.firstOrNull { it in line.text.indices && !line.text[it].isWhitespace() }
            ?: return null
        return line.span(thing(line.text, near))
    }

    /** All of it, or only the command if there's a prompt before it and somebody has tapped behind that */
    fun line(at: Spot): Span? {
        val line = Line(at.row)
        if (line.blank) return null
        val all = line.all()
        val command = line.command
        return line.span(if (command != null && command <= all.last && line.place(at) >= command) command..all.last else all)
    }

    /** What a command has said, or everything up to the next empty line */
    fun block(at: Spot): Span? {
        val line = Line(at.row)
        if (line.blank) return null
        var top = line
        while (top.command == null && top.first > 0) top = Line(top.first - 1).takeIf { !it.blank && it.command == null } ?: break
        var end = line
        while (end.last < page.rows - 1) end = Line(end.last + 1).takeIf { !it.blank && it.command == null } ?: break
        return Span(Spot(top.first, 0), end.span(end.all()).to)
    }

    /** One letter further, or back. Where nothing is written there's nothing to select either */
    fun move(from: Spot, by: Int): Spot {
        var (row, column) = from
        while (true) {
            column += by
            if (column < 0) {
                if (row == 0) return from
                row--
                column = end(row)
            } else if (column > end(row)) {
                if (by < 0) {
                    column = end(row)
                } else {
                    if (row == page.rows - 1) return from
                    row++
                    column = 0
                }
            }
            if (!page.half(row, column)) return Spot(row, column)
        }
    }

    /** The last column where something is written */
    private fun end(row: Int): Int = page.text(row).indexOfLast { !it.isWhitespace() && it != '\u0000' }.let { if (it > 0 && page.half(row, it)) it - 1 else maxOf(0, it) }

    companion object {
        /** More rows than that aren't one line to anybody */
        private const val LONGEST = 200

        private val ADDRESS = Regex("""\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\s<>"'`{}|\\^]+""")

        /** "me@server:~$ ", "server /etc # ", "[me@server ~]$ ", "❯ " and what's similar to that */
        private val PROMPT = Regex("""^(\([^)]*\) )?(\[?[\w.-]+@[\w.-]+[: ]?[^\s]*\]? ?[$#%>] |[\w.-]+ [~/][^\s]* [$#%>] |[^\s\w]{0,2}[❯➜λ»$] )""")

        /** What usually isn't part of a name or a path. Everything that draws lines and boxes isn't either */
        private val APART = "\"'`|<>;,(){}[]=".toSet() + ('\u2500'..'\u259f')

        /** The path, the address, the name around this letter */
        fun thing(text: String, at: Int): IntRange {
            for (found in ADDRESS.findAll(text)) {
                var end = found.range.last
                while (end > found.range.first && (text[end] in ".,;:!?" || text[end] == ')' && '(' !in found.value || text[end] == ']' && '[' !in found.value)) end--
                if (at in found.range.first..end) return found.range.first..end
            }
            quoted(text, at)?.let { return it }
            if (text[at] in APART) {
                // Nothing else is near: this one, and the same next to it
                var from = at
                while (from > 0 && text[from - 1] == text[at]) from--
                var to = at
                while (to < text.lastIndex && text[to + 1] == text[at]) to++
                return from..to
            }
            fun belongs(i: Int): Boolean = when {
                i !in text.indices -> false
                // A space in a name, the way a shell writes it
                text[i] == ' ' -> i > 0 && text[i - 1] == '\\'
                text[i].isWhitespace() -> false
                // 1,234,567
                text[i] == ',' -> i > 0 && i < text.lastIndex && text[i - 1].isDigit() && text[i + 1].isDigit()
                else -> text[i] !in APART
            }
            var from = at
            while (belongs(from - 1)) from--
            var to = at
            while (belongs(to + 1)) to++
            // The end of a sentence, or of a name before what's said about it
            val name = text.substring(from, to + 1)
            if (name.any { it.isLetterOrDigit() }) {
                while (to > from && (text[to] in ".:!?" && !name.endsWith("..") || text[to] in "$#%" && name.any { it in "/~@" })) to--
            }
            // Keys and the like can end with these
            if (to - from >= 7) {
                val behind = text.drop(to + 1).takeWhile { it == '=' }.length
                if (behind in 1..2 && !belongs(to + 1 + behind)) to += behind
            }
            return from..to
        }

        /** What's in quotes because it has spaces in it, as ls does that */
        private fun quoted(text: String, at: Int): IntRange? {
            for (mark in "'\"") {
                var i = 0
                while (true) {
                    val from = text.indexOf(mark, i)
                    if (from < 0 || from >= at) break
                    val to = text.indexOf(mark, from + 1)
                    if (to < 0) break
                    val alone = (from == 0 || text[from - 1].isWhitespace() || text[from - 1] in "=(:[,") && (to == text.lastIndex || !text[to + 1].isLetterOrDigit())
                    if (alone && at in from + 1 until to && ' ' in text.substring(from, to) && !text[from + 1].isWhitespace()) return from + 1 until to
                    i = if (alone) to + 1 else from + 1
                }
            }
            return null
        }
    }
}
