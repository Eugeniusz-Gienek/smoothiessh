package io.github.eugeniusz_gienek.smoothiessh

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * How a text is written in its file. It's written back in the same way, so whoever changes one line has changed one line.
 *
 * @property mark if it begins with a mark that tells how it's written (BOM)
 * @property windows if its lines end as on Windows
 */
data class Writing(val letters: String = Letters.UTF, val mark: Boolean = false, val windows: Boolean = false) {
    private val charset get() = Charset.forName(letters)

    /** null if there are letters in it that can't be written like this */
    fun write(text: String): ByteArray? {
        val whole = (if (mark) MARK else "") + if (windows) text.replace("\n", "\r\n") else text
        val out = try {
            charset.newEncoder().encode(CharBuffer.wrap(whole))
        } catch (_: CharacterCodingException) {
            return null
        }
        return ByteArray(out.remaining()).also(out::get)
    }

    companion object {
        private const val MARK = "\ufeff"

        /** The one everything can be read with, and written back as it was */
        private const val ANY = "ISO-8859-1"

        /**
         * @param usual the encoding of this server, for what isn't UTF-8
         * @return the text, with only a \n at the end of each line, or null if it's no text
         */
        fun read(data: ByteArray, usual: String = Letters.UTF): Pair<String, Writing>? {
            val marked = MARKS.firstOrNull { (letters, _) -> data.startsWith(MARK.toByteArray(Charset.forName(letters))) }?.first
            if (marked == null && !looksLikeText(data)) return null
            for (letters in if (marked != null) listOf(marked) else listOf(Letters.UTF, usual, ANY).distinct()) {
                val text = decode(data, letters) ?: continue
                val plain = if (marked != null) text.drop(1) else text
                val windows = endsLikeWindows(plain)
                val writing = Writing(letters, marked != null, windows)
                val result = if (windows) plain.replace("\r\n", "\n") else plain
                // Only if it could be written back exactly as it is
                if (writing.write(result)?.contentEquals(data) == true) return result to writing
            }
            return null
        }

        private val MARKS = listOf(Letters.UTF to 3, "UTF-16LE" to 2, "UTF-16BE" to 2)

        private fun ByteArray.startsWith(begin: ByteArray) = size >= begin.size && begin.indices.all { this[it] == begin[it] }

        private fun decode(data: ByteArray, letters: String): String? = try {
            Charset.forName(letters).newDecoder().decode(ByteBuffer.wrap(data)).toString()
        } catch (_: CharacterCodingException) {
            null
        }

        /** Only if all of them do. A mixture stays as it is */
        private fun endsLikeWindows(text: String): Boolean {
            var any = false
            for (i in text.indices) {
                if (text[i] == '\n') {
                    if (i == 0 || text[i - 1] != '\r') return false
                    any = true
                } else if (text[i] == '\r' && text.getOrNull(i + 1) != '\n') {
                    return false
                }
            }
            return any
        }

        /** A picture or a program has things in it that nobody can write. Colours in a log are fine */
        fun looksLikeText(data: ByteArray): Boolean {
            var strange = 0
            for (one in data) {
                if (one.toInt() == 0) return false
                if (one in 1..31 && one.toInt() !in FINE) strange++
            }
            return strange <= data.size / 50
        }

        private val FINE = setOf(7, 8, 9, 10, 12, 13, 27)
    }
}
