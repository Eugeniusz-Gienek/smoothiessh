package io.github.eugeniusz_gienek.smoothiessh

/**
 * What a server does with a huge file by itself, so it doesn't have to go to the phone and back: scripts for its shell. They
 * only need what every Linux has.
 */
object Splice {
    private const val CANT = 9
    const val NO_PLACE = 3

    /** The new file is complete, but something went wrong while it was copied over the old one */
    const val HALF = 4

    /** A whole script, for a file that can be read */
    private fun look(path: String, what: String) = "f=${Where.quote(path)}; [ -r \"\$f\" ] || exit $CANT; $what"

    /** How many lines end before this byte */
    fun linesBefore(path: String, at: Long) = look(path, "head -c $at \"\$f\" | wc -l")

    /** How many lines the first ones really are, and how many bytes */
    fun firstLines(path: String, count: Long) = look(path, "head -n $count \"\$f\" | wc -lc")

    fun numbers(said: String): List<Long> = Regex("\\d+").findAll(said).map { it.value.toLong() }.toList()

    /** Not every grep can tell where something is */
    fun find(path: String, what: String, exactly: Boolean, from: Long, to: Long, last: Boolean): String {
        val grep = "LC_ALL=C grep -a -b -o -F"
        return look(
            path,
            "[ \"\$(printf ab | $grep -e b 2>/dev/null)\" = 1:b ] || exit $CANT; " +
                "tail -c +${from + 1} \"\$f\" | head -c ${to - from} | $grep ${if (exactly) "" else "-i "}-e ${Where.quote(what)} | ${if (last) "tail" else "head"} -n 1",
        )
    }

    /**
     * In a file that isn't a text. It may have no lines at all, and grep would want to have all of it in its memory then.
     * So a zero is the end of a line, too. Its own way to do that, -z, counts wrong if there are many of them
     */
    fun findBytes(path: String, what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): String {
        val grep = "LC_ALL=C grep -a -b -o -F"
        val pattern = what.joinToString("") { "\\%03o".format(it.toInt() and 0xff) }
        return look(
            path,
            "[ \"\$(printf ab | $grep -e b 2>/dev/null)\" = 1:b ] || exit $CANT; " +
                "tail -c +${from + 1} \"\$f\" | head -c ${to - from} | tr '\\000' '\\012' | $grep ${if (exactly) "" else "-i "}-e \"\$(printf '$pattern')\" | ${if (last) "tail" else "head"} -n 1",
        )
    }

    /** Where it was found, or -1 */
    fun found(said: String, from: Long): Long = said.takeWhile { it.isDigit() }.toLongOrNull()?.let { from + it } ?: -1

    /** Makes a folder for the new file and says where it is: next to the old one, or wherever that's possible */
    fun begin(path: String): String {
        val next = Where.quote(Paths.join(Paths.parent(path) ?: "/", ".smoothiessh.XXXXXX"))
        return "umask 077; d=\$(mktemp -d $next 2>/dev/null) || d=\$(mktemp -d /var/tmp/smoothiessh.XXXXXX 2>/dev/null) || d=\$(mktemp -d) || exit $NO_PLACE; " +
            ": > \"\$d/new\" && : > \"\$d/do\" && echo \"\$d\""
    }

    /**
     * Puts the new file together out of parts of the old one and what's new, which is in [folder]. Only when it's complete, it's
     * copied over the old one. So that keeps its owner, its rights and so on. Goes on even if the connection breaks.
     *
     * @param to the same file, or another one
     * @param fresh if that one isn't there yet
     */
    fun build(folder: String, from: String, to: String, fresh: Boolean, pieces: Pieces): String = buildString {
        append("trap '' HUP PIPE\nu=\$(umask)\numask 077\nd=${Where.quote(folder)}\nf=${Where.quote(from)}\nt=${Where.quote(to)}\ncd \"\$d\" || exit $NO_PLACE\necho \$\$ > process\n{\n")
        var new = 0L
        for (piece in pieces.all) {
            if (piece.size == 0L) continue
            val (file, at) = if (piece.new == null) "\"\$f\"" to piece.at else "new" to new
            append(if (at == 0L) "head -c ${piece.size} $file\n" else "tail -c +${at + 1} $file | head -c ${piece.size}\n")
            if (piece.new != null) new += piece.size
        }
        append("} > all 2>/dev/null\n")
        append("if [ \"\$(wc -c < all | tr -d ' ')\" != ${pieces.length} ]; then cd /; rm -rf \"\$d\"; exit 5; fi\n")
        append("if (umask \"\$u\"; cat all > \"\$t\") 2>/dev/null; then cd /; rm -rf \"\$d\"; exit 0; fi\n")
        append(if (fresh) "rm -f \"\$t\"; cd /; rm -rf \"\$d\"; exit 5\n" else "exit $HALF\n")
    }

    fun run(folder: String) = "sh ${Where.quote(Paths.join(folder, "do"))}"

    /** If the connection has broken, it may still be at it. Waits for that and says where the new file is, if something of it is left */
    fun wait(folder: String) = "d=${Where.quote(folder)}; while [ -f \"\$d/process\" ] && kill -0 \"\$(cat \"\$d/process\")\" 2>/dev/null; do sleep 1; done; [ -f \"\$d/all\" ] && echo \"\$d/all\"; exit 0"

    /** The complete file, if [HALF] of it is where it should be */
    fun all(folder: String) = Paths.join(folder, "all")

    /** The folder this is in, if it's a file like [all] */
    fun workshop(path: String): String? = Paths.parent(path)?.takeIf { Paths.name(path) == "all" && Paths.name(it).removePrefix(".").startsWith("smoothiessh.") }

    fun forget(folder: String) = "rm -rf ${Where.quote(folder)}"
}
