package io.github.eugeniusz_gienek.smoothiessh

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.channels.ReceiveChannel
import org.connectbot.sshlib.SshSession
import org.connectbot.terminal.TerminalDimensions

/** What a terminal is connected to: a shell on a server, or a program on the phone itself */
interface Line {
    /** Everything it says. It's closed when there's nothing more to come */
    val says: ReceiveChannel<ByteArray>

    suspend fun write(data: ByteArray)

    suspend fun resize(size: TerminalDimensions)

    fun close()
}

/** A shell over SSH */
class Shell(private val session: SshSession) : Line {
    override val says get() = session.stdout

    override suspend fun write(data: ByteArray) = session.write(data)

    override suspend fun resize(size: TerminalDimensions) {
        session.resizeTerminal(size.columns, size.rows, size.widthPixels, size.heightPixels)
    }

    override fun close() = session.close()
}

/**
 * Between a server with another encoding and the terminal, which only knows UTF-8. One for each terminal, as a letter can
 * arrive in two pieces.
 *
 * @param name null or UTF-8 if there's nothing to do
 */
class Letters(name: String?) {
    private val other: Charset? = name?.takeIf { it != UTF }?.let { runCatching { Charset.forName(it) }.getOrNull() }
    private val reading = other?.newDecoder()?.onMalformedInput(CodingErrorAction.REPLACE)?.onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var rest = ByteArray(0)
    private var typed = ByteArray(0)

    /** From the server to the terminal */
    fun incoming(data: ByteArray): ByteArray {
        val decoder = reading ?: return data
        val from = ByteBuffer.wrap(if (rest.isEmpty()) data else rest + data)
        val to = CharBuffer.allocate((from.remaining() * decoder.maxCharsPerByte()).toInt() + 1)
        decoder.decode(from, to, false)
        rest = ByteArray(from.remaining()).also(from::get)
        to.flip()
        return to.toString().toByteArray()
    }

    /** From the keyboard to the server. What it doesn't have in its alphabet becomes a question mark */
    fun outgoing(data: ByteArray): ByteArray {
        val to = other ?: return data
        val all = if (typed.isEmpty()) data else typed + data
        val whole = all.size - unfinished(all)
        typed = all.copyOfRange(whole, all.size)
        return String(all, 0, whole).toByteArray(to)
    }

    /** How many bytes at the end belong to a letter that isn't complete yet */
    private fun unfinished(data: ByteArray): Int {
        for (back in 1..minOf(3, data.size)) {
            val byte = data[data.size - back].toInt() and 0xff
            if (byte and 0xc0 == 0x80) continue
            val length = when {
                byte >= 0xf0 -> 4
                byte >= 0xe0 -> 3
                byte >= 0xc0 -> 2
                else -> 1
            }
            return if (length > back) back else 0
        }
        return 0
    }

    companion object {
        const val UTF = "UTF-8"

        /** For old servers, and for boxes that never heard of Unicode */
        val ALL = listOf(UTF, "ISO-8859-1", "ISO-8859-2", "ISO-8859-15", "windows-1250", "windows-1252", "KOI8-U", "IBM437", "IBM852")
    }
}
