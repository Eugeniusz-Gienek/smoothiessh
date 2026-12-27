package io.github.eugeniusz_gienek.smoothiessh

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset

/**
 * Turns bytes into letters and back in a way that never loses anything. Nobody can look at all of a huge file before
 * showing a part of it, and a log can have broken letters somewhere.
 *
 * A byte that can't be read becomes a letter that doesn't exist otherwise: half of a pair, with the byte in it.
 *
 * @property windows if most lines end as on Windows. The others get a mark
 */
class Exact(val letters: String, val windows: Boolean = false) {
    private val charset = Charset.forName(letters)

    fun read(data: ByteArray): String {
        val decoder = charset.newDecoder()
        val from = ByteBuffer.wrap(data)
        val to = CharBuffer.allocate(data.size + 16)
        while (true) {
            val result = decoder.decode(from, to, true)
            if (!result.isError) break
            repeat(result.length()) { to.put(BROKEN + (from.get().toInt() and 0xff)) }
            decoder.reset()
        }
        to.flip()
        val text = to.toString()
        if (!windows) return text
        val out = StringBuilder(text.length)
        for (i in text.indices) {
            val one = text[i]
            when {
                one == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> {}
                one == '\n' && (i == 0 || text[i - 1] != '\r') -> out.append(ALONE).append(one)
                else -> out.append(one)
            }
        }
        return out.toString()
    }

    fun write(text: String): ByteArray {
        val out = ByteArrayOutputStream(text.length + text.length / 8 + 16)
        var from = 0
        var i = 0
        fun until(end: Int) {
            if (end > from) out.write(text.substring(from, end).toByteArray(charset))
        }
        while (i < text.length) {
            val one = text[i]
            when {
                one.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> i += 2
                one in BROKEN..BROKEN + 0xff -> {
                    until(i++)
                    out.write(one - BROKEN)
                    if (windows && one == ALONE && i < text.length && text[i] == '\n') i++
                    from = i
                }
                windows && one == '\n' -> {
                    until(i++)
                    out.write(13)
                    out.write(10)
                    from = i
                }
                else -> i++
            }
        }
        until(i)
        return out.toByteArray()
    }

    /**
     * If there's something broken in this part of a text. Two halves that come together there can be a whole letter the next
     * time somebody reads it
     */
    fun odd(text: CharSequence, from: Int, to: Int): Boolean {
        for (i in maxOf(0, from) until minOf(text.length, to)) if (text[i] in BROKEN..BROKEN + 0xff && !(i > 0 && text[i - 1].isHighSurrogate())) return true
        return false
    }

    /** The first letter that this encoding doesn't have, or null */
    fun missing(text: CharSequence): String? {
        if (letters == Letters.UTF) return null
        val encoder = charset.newEncoder()
        var i = 0
        while (i < text.length) {
            val one = text.subSequence(i, if (text[i].isHighSurrogate() && i + 1 < text.length) i + 2 else i + 1)
            if (one[0] !in BROKEN..BROKEN + 0xff && !encoder.canEncode(one)) return one.toString()
            i += one.length
        }
        return null
    }

    /** One byte for each letter, whatever comes before it. Only then one can begin anywhere */
    private val simple: Boolean
        get() = ByteArray(256) { it.toByte() }.let { all -> read(all).let { it.length == 256 && it[10] == '\n' && it[65] == 'A' && write(it).contentEquals(all) } }

    companion object {
        private const val BROKEN = '\udc00'
        private const val ALONE = '\udc0a'

        /**
         * What suits a file that begins like this. A few broken letters don't matter.
         *
         * @param usual the encoding of this server, for what isn't UTF-8
         * @return null if every letter has two bytes or more
         */
        fun of(begin: ByteArray, usual: String = Letters.UTF): Exact? {
            if (begin.size >= 2 && (begin[0].toInt() and 0xff to (begin[1].toInt() and 0xff)).let { it == 0xff to 0xfe || it == 0xfe to 0xff }) return null
            var pairs = 0
            var alone = 0
            for (i in begin.indices) if (begin[i].toInt() == 10) if (i > 0 && begin[i - 1].toInt() == 13) pairs++ else alone++
            val windows = pairs > alone
            val text = Exact(Letters.UTF).read(begin)
            var broken = 0
            var fine = 0
            for (i in text.indices) {
                when {
                    text[i] < '\u0080' -> {}
                    text[i] in BROKEN..BROKEN + 0xff && !(i > 0 && text[i - 1].isHighSurrogate()) -> broken++
                    else -> fine++
                }
            }
            if (broken * 4 <= fine) return Exact(Letters.UTF, windows)
            return Exact(if (usual != Letters.UTF && Exact(usual).simple) usual else "ISO-8859-1", windows)
        }
    }
}
