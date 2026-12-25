package io.github.eugeniusz_gienek.smoothiessh

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.withContext
import org.connectbot.terminal.TerminalDimensions

/**
 * The part of Telnet that isn't text (RFC 854 and some more). Both sides tell each other what they can do, in between
 * everything else.
 *
 * @param terminal what the server is told when it asks
 * @param answer gets what has to be sent back
 */
class Telnet(private val terminal: String, private val answer: (ByteArray) -> Unit) {
    private enum class At { TEXT, COMMAND, OPTION, INSIDE, INSIDE_COMMAND }

    private var at = At.TEXT
    private var command = 0
    private val inside = ByteArrayOutputStream()

    /** What the other side does, and what we do. Every change is only answered once, or both would go on forever */
    private val theirs = mutableSetOf<Int>()
    private val ours = mutableSetOf<Int>()
    private val refused = mutableSetOf<Pair<Int, Int>>()
    private var size = 80 to 24
    private var afterReturn = false

    /** Whether the server shows what's typed. If it doesn't, somebody else has to */
    val echoes get() = ECHO in theirs

    /** @return what's left for the terminal */
    fun read(data: ByteArray): ByteArray {
        val text = ByteArrayOutputStream(data.size)
        for (one in data) {
            val byte = one.toInt() and 0xff
            when (at) {
                At.TEXT -> when {
                    byte == IAC -> at = At.COMMAND
                    // After a return there's either a new line or this, which means nothing
                    byte == 0 && afterReturn -> afterReturn = false
                    else -> {
                        afterReturn = byte == '\r'.code
                        text.write(byte)
                    }
                }
                At.COMMAND -> {
                    at = At.TEXT
                    when (byte) {
                        IAC -> text.write(byte)
                        WILL, WONT, DO, DONT -> {
                            command = byte
                            at = At.OPTION
                        }
                        SB -> {
                            inside.reset()
                            at = At.INSIDE
                        }
                        // "Are you there?"
                        AYT -> answer(byteArrayOf(IAC.toByte(), NOP.toByte()))
                    }
                }
                At.OPTION -> {
                    at = At.TEXT
                    option(command, byte)
                }
                At.INSIDE -> if (byte == IAC) at = At.INSIDE_COMMAND else if (inside.size() < MOST) inside.write(byte)
                At.INSIDE_COMMAND -> when (byte) {
                    SE -> {
                        at = At.TEXT
                        question(inside.toByteArray())
                    }
                    else -> {
                        at = At.INSIDE
                        if (byte == IAC && inside.size() < MOST) inside.write(byte)
                    }
                }
            }
        }
        return text.toByteArray()
    }

    /** What's typed, the way it has to be sent */
    fun write(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + 8)
        for (byte in data) {
            out.write(byte.toInt())
            if (byte == IAC.toByte()) out.write(byte.toInt())
            if (byte == '\r'.code.toByte() && BINARY !in ours) out.write(0)
        }
        return out.toByteArray()
    }

    fun resize(columns: Int, rows: Int) {
        size = columns to rows
        if (SIZE in ours) tellSize()
    }

    private fun option(command: Int, option: Int) {
        when (command) {
            WILL -> if (option in GOOD_FOR_THEM) {
                if (theirs.add(option)) say(DO, option)
            } else if (refused.add(WILL to option)) {
                say(DONT, option)
            }
            WONT -> if (theirs.remove(option)) say(DONT, option)
            DO -> if (option in GOOD_FOR_US) {
                if (ours.add(option)) {
                    say(WILL, option)
                    if (option == SIZE) tellSize()
                }
            } else if (refused.add(DO to option)) {
                say(WONT, option)
            }
            DONT -> if (ours.remove(option)) say(WONT, option)
        }
    }

    /** There's only one it may ask */
    private fun question(what: ByteArray) {
        if (what.size >= 2 && what[0].toInt() == TYPE && what[1].toInt() == SEND) {
            answer(bytes(IAC, SB, TYPE, IS) + terminal.uppercase().toByteArray(Charsets.US_ASCII) + bytes(IAC, SE))
        }
    }

    private fun tellSize() {
        val (columns, rows) = size
        val numbers = bytes(columns shr 8, columns, rows shr 8, rows).flatMap { if (it == IAC.toByte()) listOf(it, it) else listOf(it) }
        answer(bytes(IAC, SB, SIZE) + numbers.toByteArray() + bytes(IAC, SE))
    }

    private fun say(command: Int, option: Int) = answer(bytes(IAC, command, option))

    private fun bytes(vararg all: Int) = ByteArray(all.size) { all[it].toByte() }

    private companion object {
        const val IAC = 255
        const val DONT = 254
        const val DO = 253
        const val WONT = 252
        const val WILL = 251
        const val SB = 250
        const val AYT = 246
        const val NOP = 241
        const val SE = 240

        const val BINARY = 0
        const val ECHO = 1
        const val AHEAD = 3
        const val TYPE = 24
        const val SIZE = 31
        const val IS = 0
        const val SEND = 1

        val GOOD_FOR_THEM = setOf(BINARY, ECHO, AHEAD)
        val GOOD_FOR_US = setOf(BINARY, AHEAD, TYPE, SIZE)

        /** Nobody has that much to say about an option */
        const val MOST = 1024
    }
}

/** A terminal over Telnet. Everybody on the way can read along, but some old boxes know nothing else */
class TelnetLine private constructor(private val socket: Socket, terminal: String) : Line {
    /** Shows what was typed, for servers that don't do that */
    @Volatile
    var echo: (ByteArray) -> Unit = { }
    private val said = Channel<ByteArray>(64)
    override val says: ReceiveChannel<ByteArray> get() = said
    private val out = socket.getOutputStream()
    private val protocol = Telnet(terminal, ::send)

    /** Why it ended, null if the server said goodbye */
    @Volatile
    var broken: IOException? = null
        private set
    private var closed = false

    init {
        thread(name = "telnet") {
            try {
                val input = socket.getInputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val got = input.read(buffer)
                    if (got < 0) break
                    val text = synchronized(protocol) { protocol.read(buffer.copyOf(got)) }
                    if (text.isNotEmpty() && said.trySendBlocking(text).isFailure) break
                }
            } catch (e: IOException) {
                if (!closed) broken = e
            }
            said.close()
            runCatching { socket.close() }
        }
    }

    private fun send(data: ByteArray) = synchronized(out) {
        out.write(data)
        out.flush()
    }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        val (text, own) = synchronized(protocol) { protocol.write(data) to !protocol.echoes }
        try {
            send(text)
        } catch (e: IOException) {
            // The one who's reading notices that, too
            broken = broken ?: e
            socket.close()
        }
        if (own) echo(shown(data))
    }

    override suspend fun resize(size: TerminalDimensions) = withContext(Dispatchers.IO) {
        try {
            synchronized(protocol) { protocol.resize(size.columns, size.rows) }
        } catch (_: IOException) {
            // It's gone, and that's told elsewhere
        }
    }

    override fun close() {
        closed = true
        thread { runCatching { socket.close() } }
    }

    companion object {
        /** Blocks */
        fun open(address: String, port: Int, terminal: String): TelnetLine {
            var problem: IOException? = null
            // Some have several addresses, and not each of them can be reached from everywhere
            for (one in InetAddress.getAllByName(address)) {
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(one, port), 15_000)
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    return TelnetLine(socket, terminal)
                } catch (e: IOException) {
                    problem = problem ?: e
                    runCatching { socket.close() }
                }
            }
            throw problem ?: UnknownHostException(address)
        }

        /** What was typed, as it looks on the screen */
        fun shown(data: ByteArray): ByteArray {
            // Arrow keys and so on do something, but there's nothing to see
            if (data.isEmpty() || data[0].toInt() == 0x1b) return ByteArray(0)
            val out = ByteArrayOutputStream()
            for (byte in data) {
                when (byte.toInt()) {
                    '\r'.code -> out.write("\r\n".toByteArray())
                    0x7f, 8 -> out.write("\b \b".toByteArray())
                    in 0..31 -> Unit
                    else -> out.write(byte.toInt())
                }
            }
            return out.toByteArray()
        }
    }
}
