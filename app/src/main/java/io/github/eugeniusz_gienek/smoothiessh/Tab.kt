package io.github.eugeniusz_gienek.smoothiessh

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.Color
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshSession
import org.connectbot.terminal.TerminalDimensions
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

/**
 * A terminal.
 *
 * @param first if it came with the connection
 * @param then what's run there after everything else, but only the first time
 */
class Tab(
    private val connection: Connection,
    private val scope: CoroutineScope,
    val number: Int,
    private val folder: String?,
    private val first: Boolean,
    private var then: Snippet? = null,
) {
    private val paste = Paste()
    private val outgoing = Channel<ByteArray>(Channel.UNLIMITED)
    private val sizes = Channel<TerminalDimensions>(Channel.CONFLATED)
    private var job: Job? = null

    @Volatile
    private var running = false

    /** When something was written here for the last time, 0 for never */
    @Volatile
    private var written = 0L

    /** The shell on the server */
    @Volatile
    private var process: Int? = null

    /** Or on the phone */
    @Volatile
    private var program: Program? = null

    /** Since it's on the screen for the first time. Before that, it only has a size that's usual somewhere else */
    @Volatile
    private var sized = false

    /** When somebody has typed something for the last time */
    @Volatile
    private var typed = 0L

    /** If it only shows why there's nothing in it any more */
    @Volatile
    private var over = false

    /** While somebody selects something in it, nothing moves. What comes in the meantime waits */
    val still = MutableStateFlow(false)
    private val held = ByteArrayOutputStream()

    val colors = connection.app.settings.colors
    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        defaultForeground = Color(colors.text),
        defaultBackground = Color(colors.background),
        onKeyboardInput = {
            // Whoever types wants to see that
            if (still.value) hold(false)
            if (running) {
                outgoing.trySend(paste.outgoing(it))
            } else if (over && it.contentEquals(byteArrayOf('\r'.code.toByte()))) {
                scope.launch { connection.close(this@Tab) }
            }
        },
        onResize = {
            sized = true
            sizes.trySend(it)
        },
        autoDetectUrls = true,
        onBell = { connection.app.ringer.ring(connection, this) },
    ).also {
        it.applyColorScheme(colors.palette, colors.text, colors.background)
        // The terminal still writes with the black it was made with, and would come back to it after every full screen
        // program. This makes it take the new colours
        it.writeInput("\u001b[0m".toByteArray())
    }

    fun hold(now: Boolean) = synchronized(held) {
        still.value = now
        if (!now) letGo()
    }

    private fun letGo() {
        if (held.size() == 0) return
        val all = held.toByteArray()
        held.reset()
        emulator.writeInput(all)
    }

    /** Everything the terminal shows comes through here */
    private fun show(data: ByteArray) = synchronized(held) {
        if (still.value && held.size() < MUCH) {
            held.write(data, 0, data.size)
        } else {
            letGo()
            emulator.writeInput(data)
        }
    }

    fun paste(text: String) = emulator.pasteText(Paste.tidy(text))

    /** As if somebody had typed it, only faster */
    fun enter(snippet: Snippet) {
        paste(snippet.text)
        if (snippet.enter) emulator.dispatchCharacter(0, '\r')
    }

    /** While something is running in it */
    val alive get() = running

    /** While it's running without the connection it began with, as with Mosh */
    val apart = MutableStateFlow(false)

    /** @param line what to talk to, if it's there already */
    fun start(client: SshClient?, line: Line? = null) {
        val before = job
        over = false
        job = scope.launch(Dispatchers.Default) {
            if (before != null) {
                before.cancel()
                withTimeoutOrNull(3_000) { before.join() }
                // It goes on in the same window, but whatever was running there is gone
                val full = paste.full
                paste.forget()
                show(((if (full) LEAVE else "") + RESET).toByteArray())
            }
            try {
                when (connection.host.kind) {
                    Kind.SSH -> shell(client ?: throw Problem(R.string.problem_lost))
                    Kind.MOSH -> mosh(client ?: throw Problem(R.string.problem_lost))
                    Kind.TELNET -> telnet(line as TelnetLine? ?: connection.telnet())
                    Kind.PHONE -> phone()
                }
            } catch (e: CancellationException) {
                line?.close()
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "Terminal $number", e)
                fail(e.said())
            }
        }
    }

    /** It can't go on, but what it says can still be read */
    private suspend fun fail(why: Said) {
        write(why)
        write(Said(R.string.enter_closes))
        over = true
    }

    /** Something SmoothieSSH says itself, in between */
    private suspend fun write(what: Said) {
        // A line that's too long for the screen would lose its end
        withTimeoutOrNull(2_000) { while (!sized) delay(50) }
        val text = Lines.wrap(what.text(connection.app), if (sized) emulator.dimensions.columns else NARROW)
        show("\r\n${text.joinToString("\r\n")}\r\n".toByteArray())
    }

    private suspend fun shell(client: SshClient) {
        connection.opening.lock()
        var locked = true
        val free = {
            if (locked) {
                locked = false
                connection.opening.unlock()
            }
        }
        try {
            val before = connection.terminals()
            val session = client.openSession() ?: throw Problem(R.string.problem_no_terminal)
            try {
                val size = emulator.dimensions
                if (!session.requestPty(terminal, size.columns, size.rows, size.widthPixels, size.heightPixels)) throw Problem(R.string.problem_no_terminal)
                val fine = if (folder == null) session.requestShell() else session.requestExec(Where.shellIn(folder))
                if (!fine) throw Problem(R.string.problem_no_terminal)
                talk(Shell(session), shared = true, Letters(letters)) {
                    launch { for (data in session.stderr) show(data) }
                    launch {
                        try {
                            if (before != null) process = find(before)
                        } finally {
                            free()
                        }
                    }
                }
                ended(client, session)
            } finally {
                process = null
                session.close()
            }
        } finally {
            free()
        }
    }

    /** It logs in with SSH and starts Mosh there. From then on, only Mosh is needed */
    private suspend fun mosh(client: SshClient) {
        val said = connection.mosh(client, folder)
        val answer = Mosh.read(said)
        // The same address the other connection has. A name could lead to another server
        val address = client.remoteAddress?.address?.hostAddress
        if (answer == null || address == null) {
            Log.i(Connection.TAG, "No Mosh: $said")
            val why = said.lines().lastOrNull { it.isNotBlank() }?.trim()
            write(if (why == null) Said(R.string.no_mosh) else Said(R.string.no_mosh_why, why))
            shell(client)
            return
        }
        connection.app.phone.prepare()
        val begun = SystemClock.elapsedRealtime()
        val program = connection.app.phone.mosh(address, answer, Settings.TERMINALS.first(), emulator.dimensions)
        try {
            apart(true)
            talk(program, shared = false, Letters(null)) {
                launch { process = answer.process?.let { connection.child(it) } }
            }
            finished(program, begun)
        } finally {
            apart(false)
            process = null
            program.close()
        }
    }

    private suspend fun telnet(line: TelnetLine) {
        line.echo = { show(it) }
        val begun = SystemClock.elapsedRealtime()
        try {
            talk(line, shared = false, Letters(letters))
        } finally {
            line.close()
        }
        val broken = line.broken
        val now = SystemClock.elapsedRealtime()
        withContext(Dispatchers.Main) {
            when {
                broken != null -> connection.broke(Said(R.string.problem_lost))
                // Nobody has typed "exit" or something like that, so it was the server's idea. Many old ones do that when
                // it's quiet for a while, and some only say why they don't want anybody. That should stay on the screen
                now - begun < BRIEF || now - typed > BRIEF -> connection.broke(Said(R.string.problem_hung_up))
                else -> scope.launch { connection.close(this@Tab) }
            }
        }
    }

    /** On the phone itself */
    private suspend fun phone() {
        connection.app.phone.prepare()
        val begun = SystemClock.elapsedRealtime()
        val program = connection.app.phone.shell(folder, Settings.TERMINALS.first(), emulator.dimensions)
        this.program = program
        try {
            talk(program, shared = false, Letters(null))
            finished(program, begun)
        } finally {
            this.program = null
            program.close()
        }
    }

    /** A program on the phone has ended. Usually because somebody wanted that */
    private suspend fun finished(program: Program, begun: Long) {
        val exit = withTimeoutOrNull(3_000) { program.exit.await() }
        if (exit != 0 && SystemClock.elapsedRealtime() - begun < BRIEF) {
            fail(Said(R.string.problem_ended, exit ?: 0))
        } else {
            withContext(Dispatchers.Main) { scope.launch { connection.close(this@Tab) } }
        }
    }

    private fun apart(now: Boolean) {
        apart.value = now
        connection.apart.value = connection.tabs.value.any { it.apart.value }
    }

    /** What the server is told about it */
    private val terminal get() = connection.host.terminal ?: connection.app.settings.terminal
    private val letters get() = connection.host.letters ?: connection.app.settings.letters

    /**
     * Connects the terminal with whatever is at the other end, until that has nothing more to say.
     *
     * @param shared if it's part of the connection, so it shows that this one is fine
     * @param more what else goes on in the meantime
     */
    private suspend fun talk(line: Line, shared: Boolean, letters: Letters, more: CoroutineScope.() -> Unit = { }) {
        written = 0
        running = true
        try {
            coroutineScope {
                launch {
                    for (data in outgoing) {
                        typed = SystemClock.elapsedRealtime()
                        if (shared) connection.typed()
                        line.write(letters.outgoing(data))
                    }
                }
                launch { for (new in sizes) line.resize(new) }
                more()
                // In the others it would only be there once more. With tmux, they'd all show the same
                val start = connection.host.start?.takeIf { first && it.isNotBlank() }
                if (start != null || then != null) {
                    launch {
                        quiet()
                        if (start != null) {
                            typed = SystemClock.elapsedRealtime()
                            line.write(letters.outgoing((start.trim() + "\r").toByteArray()))
                        }
                        then?.let {
                            then = null
                            if (start != null) quiet()
                            enter(it)
                        }
                    }
                }
                // It could have changed while all that was going on
                sizes.trySend(emulator.dimensions)
                for (data in line.says) {
                    written = SystemClock.uptimeMillis()
                    if (shared) connection.heard()
                    val text = letters.incoming(data)
                    paste.watch(text)
                    show(text)
                }
                running = false
                coroutineContext.cancelChildren()
            }
        } finally {
            running = false
        }
    }

    /** The prompt comes first. What's entered before that would be on the screen twice */
    private suspend fun quiet() {
        val since = SystemClock.uptimeMillis()
        withTimeoutOrNull(5_000) {
            while (written < since - 400 || SystemClock.uptimeMillis() - written < 400) delay(100)
        }
    }

    /** It takes the server a moment to get the shell going */
    private suspend fun find(before: Set<Int>): Int? {
        for (pause in listOf(300L, 700L, 1500L, 3000L)) {
            delay(pause)
            val new = connection.terminals().orEmpty() - before
            if (new.size == 1) return new.first()
        }
        return null
    }

    /** Either the shell has ended, then there's nothing more to do here, or the connection is gone and may come back */
    private suspend fun ended(client: SshClient, session: SshSession) {
        // It's known already, and this terminal comes back
        if (connection.client !== client) return
        val exit = withTimeoutOrNull(1_500) { session.exitInfo.await() }
        // Somebody has killed the shell. If that's because the server restarts, the connection goes away right after it
        if (exit is SessionExit.Signal) delay(1_000)
        val over = exit is SessionExit.Status || works(client)
        withContext(Dispatchers.Main) {
            if (over) scope.launch { connection.close(this@Tab) } else connection.lost(client, null)
        }
    }

    /** Not every server says that the shell has ended. If it still opens something new, it's only that */
    private suspend fun works(client: SshClient) = withTimeoutOrNull(5_000) { client.openSession()?.close() } != null

    /** Which folder it's in, or null if there's no way to know */
    suspend fun place(): Where.Place? {
        program?.let { return it.folder()?.let { folder -> Where.Place(folder, true) } }
        val process = process ?: return null
        return connection.run(Where.place(process))?.let(Where::readPlace)
    }

    /**
     * What's going on in it.
     *
     * @param all the programs on the server or on the phone, null if there's no way to know
     */
    fun busy(all: List<Busy.Process>?): Busy.Answer {
        if (!running) return Busy.Answer.Nothing
        val shell = program?.process ?: process
        val answer = if (shell == null || all == null) Busy.Answer.Unknown else Busy.look(shell, all)
        // Where nobody has typed anything yet, there's nothing to lose
        return if (answer == Busy.Answer.Unknown && typed == 0L && !paste.full) Busy.Answer.Nothing else answer
    }

    fun end() {
        running = false
        // Nobody is going to see it any more
        synchronized(held) {
            still.value = false
            held.reset()
        }
        job?.cancel()
        connection.app.scope.launch {
            job?.join()
            // Whatever shows it needs a moment to let go of it
            delay(1_000)
            emulator.close()
        }
    }

    private companion object {
        /** What ends sooner than that didn't really begin */
        const val BRIEF = 5_000L

        /** So much can wait while the terminal stands still. After that, it goes on */
        const val MUCH = 1_000_000

        /** This fits everywhere */
        const val NARROW = 40

        // Out of the full screen. If it isn't there, this only brings the cursor to a place it has left long ago
        const val LEAVE = "\u001b[?1049l"

        // No marks for pasting, no mouse, usual arrow keys, cursor on, usual colours
        const val RESET = "\u001b[?2004l\u001b[?1000l\u001b[?1002l\u001b[?1003l\u001b[?1006l\u001b[?1l\u001b>\u001b[?25h\u001b[0m\r\n"
    }
}
