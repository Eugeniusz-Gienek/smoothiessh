package io.github.eugeniusz_gienek.smoothiessh

/**
 * Pasting so that programs in the terminal know it's a paste.
 *
 * To an editor like nano, a line break that comes in as text is Ctrl+J, a command of its own. It would start to justify
 * the paragraph instead of beginning a new line. That's why programs can ask the terminal to put marks around everything
 * that is pasted ("bracketed paste", ESC [ ? 2004 h). They take what's between them as it is: no commands, no
 * indentation added.
 *
 * One of these belongs to every terminal. It listens to what the server sends, to know if the program that's running now
 * asked for the marks, and looks through everything that's on its way to the server. So it doesn't matter if the text
 * comes from the paste button or from the clipboard of the keyboard.
 */
class Paste {
    /** If the program that's running now wants the marks */
    @Volatile
    var marked = false
        private set

    /** If a program has the whole screen for itself, like an editor. What was there before comes back after that */
    @Volatile
    var full = false
        private set

    private var step = Step.TEXT
    private val numbers = StringBuilder()

    private enum class Step { TEXT, ESCAPE, BRACKET, MODES }

    /** Everything the server sends has to come by here. It can be cut at any place */
    fun watch(data: ByteArray) {
        for (byte in data) {
            val c = byte.toInt().toChar()
            step = when {
                byte == ESCAPE -> Step.ESCAPE
                step == Step.ESCAPE && c == '[' -> Step.BRACKET
                step == Step.ESCAPE && c == 'c' -> {
                    // Everything back to how it was in the beginning
                    marked = false
                    full = false
                    Step.TEXT
                }
                step == Step.BRACKET && c == '?' -> {
                    numbers.clear()
                    Step.MODES
                }
                step == Step.MODES && (c in '0'..'9' || c == ';') && numbers.length < 100 -> {
                    numbers.append(c)
                    Step.MODES
                }
                step == Step.MODES && (c == 'h' || c == 'l') -> {
                    val modes = numbers.split(';')
                    if (MODE in modes) marked = c == 'h'
                    if (modes.any { it in FULL }) full = c == 'h'
                    Step.TEXT
                }
                else -> Step.TEXT
            }
        }
    }

    /** The program that asked for the marks is gone together with the connection */
    fun forget() {
        marked = false
        full = false
        step = Step.TEXT
    }

    /**
     * What's really sent for something that comes from the terminal. Single keys and what the terminal answers by itself
     * stay as they are, only text with several lines is taken as pasted.
     */
    fun outgoing(data: ByteArray): ByteArray {
        if (data.size < 2 || data[0] == ESCAPE) return data
        val last = data.size - 1
        val several = data.indices.any { it < last && (data[it] == CR || data[it] == LF) && !(it == last - 1 && data[it] == CR && data[last] == LF) }
        if (!several) {
            // One line with Enter at the end
            return if (data[last] == LF) tidy(String(data, Charsets.UTF_8)).toByteArray() else data
        }
        val text = tidy(String(data, Charsets.UTF_8))
        return (if (marked) START + text + END else text).toByteArray()
    }

    companion object {
        private const val ESCAPE: Byte = 0x1b
        private const val CR: Byte = 13
        private const val LF: Byte = 10
        private const val MODE = "2004"
        private val FULL = setOf("47", "1047", "1049")
        private const val START = "\u001b[200~"
        private const val END = "\u001b[201~"

        /**
         * Line breaks as the Enter key makes them, and none of the other control characters. Nobody sees them in the
         * clipboard, and one could use them to end the paste too early and let the rest run as commands.
         */
        fun tidy(text: String): String = buildString(text.length) {
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '\r' -> {
                        append('\r')
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                    }
                    c == '\n' || c == '\u2028' || c == '\u2029' -> append('\r')
                    c == '\t' -> append(c)
                    c < ' ' || c in '\u007f'..'\u009f' -> Unit
                    else -> append(c)
                }
                i++
            }
        }
    }
}
