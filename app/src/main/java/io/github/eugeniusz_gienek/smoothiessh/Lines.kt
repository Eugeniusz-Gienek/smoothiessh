package io.github.eugeniusz_gienek.smoothiessh

import java.io.ByteArrayOutputStream

/** Makes lines out of what comes in, which can be cut at any place, also in the middle of a letter */
class Lines(private val line: (String) -> Unit) {
    private val open = ByteArrayOutputStream()

    fun add(data: ByteArray) {
        for (byte in data) {
            if (byte == LF) {
                next()
            } else {
                open.write(byte.toInt())
                // Android doesn't let more than a megabyte through to another app
                if (open.size() >= LONGEST) next()
            }
        }
    }

    /** The last one may have no line break */
    fun end() {
        if (open.size() > 0) next()
    }

    private fun next() {
        line(open.toString("UTF-8").removeSuffix("\r"))
        open.reset()
    }

    companion object {
        private const val LF: Byte = 10
        private const val LONGEST = 64 * 1024

        /** Lines that are no longer than that, unless a single word is */
        fun wrap(text: String, width: Int): List<String> = text.lines().flatMap { line ->
            line.split(' ').fold(listOf("")) { all, word ->
                val last = all.last()
                when {
                    last.isEmpty() -> all.dropLast(1) + word
                    last.length + 1 + word.length <= width -> all.dropLast(1) + "$last $word"
                    else -> all + word
                }
            }
        }
    }
}
