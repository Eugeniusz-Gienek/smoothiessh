package io.github.eugeniusz_gienek.smoothiessh

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshSession
import org.connectbot.terminal.TerminalDimensions
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

/** A terminal */
class Tab(private val connection: Connection, private val scope: CoroutineScope, val number: Int, private val folder: String?, private val first: Boolean) {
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

    val colors = connection.app.settings.colors
    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        defaultForeground = Color(colors.text),
        defaultBackground = Color(colors.background),
        onKeyboardInput = { if (running) outgoing.trySend(paste.outgoing(it)) },
        onResize = { sizes.trySend(it) },
        autoDetectUrls = true,
        onBell = { connection.app.ringer.ring(connection, this) },
    ).also {
        it.applyColorScheme(colors.palette, colors.text, colors.background)
        // The terminal still writes with the black it was made with, and would come back to it after every full screen
        // program. This makes it take the new colours
        it.writeInput("\u001b[0m".toByteArray())
    }

    fun paste(text: String) = emulator.pasteText(Paste.tidy(text))

    fun start(client: SshClient) {
        val before = job
        job = scope.launch(Dispatchers.Default) {
            if (before != null) {
                before.cancel()
                withTimeoutOrNull(3_000) { before.join() }
                // It goes on in the same window, but whatever was running there is gone
                paste.forget()
                emulator.writeInput(RESET.toByteArray())
            }
            try {
                run(client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "Terminal $number", e)
                val said = e.said().text(connection.app)
                emulator.writeInput("\r\n$said\r\n".toByteArray())
            }
        }
    }

    private suspend fun run(client: SshClient) {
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
                if (!session.requestPty(connection.host.terminal ?: connection.app.settings.terminal, size.columns, size.rows, size.widthPixels, size.heightPixels)) throw Problem(R.string.problem_no_terminal)
                val fine = if (folder == null) session.requestShell() else session.requestExec(Where.shellIn(folder))
                if (!fine) throw Problem(R.string.problem_no_terminal)
                written = 0
                running = true
                coroutineScope {
                    launch {
                        for (data in outgoing) {
                            connection.typed()
                            session.write(data)
                        }
                    }
                    launch { for (new in sizes) session.resizeTerminal(new.columns, new.rows, new.widthPixels, new.heightPixels) }
                    launch { for (data in session.stderr) emulator.writeInput(data) }
                    launch {
                        try {
                            if (before != null) process = find(before)
                        } finally {
                            free()
                        }
                    }
                    // In the others it would only be there once more. With tmux, they'd all show the same
                    connection.host.start?.takeIf { first && it.isNotBlank() }?.let { launch { begin(session, it) } }
                    // It could have changed while all that was going on
                    sizes.trySend(emulator.dimensions)
                    for (data in session.stdout) {
                        written = SystemClock.uptimeMillis()
                        connection.heard()
                        paste.watch(data)
                        emulator.writeInput(data)
                    }
                    running = false
                    ended(client, session)
                    coroutineContext.cancelChildren()
                }
            } finally {
                running = false
                process = null
                session.close()
            }
        } finally {
            free()
        }
    }

    /** The prompt comes first. What's entered before that would be on the screen twice */
    private suspend fun begin(session: SshSession, command: String) {
        withTimeoutOrNull(5_000) {
            while (written == 0L || SystemClock.uptimeMillis() - written < 400) delay(100)
        }
        session.write((command.trim() + "\r").toByteArray())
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
        val process = process ?: return null
        return connection.run(Where.place(process))?.let(Where::readPlace)
    }

    fun end() {
        running = false
        job?.cancel()
        connection.app.scope.launch {
            job?.join()
            // Whatever shows it needs a moment to let go of it
            delay(1_000)
            emulator.close()
        }
    }

    private companion object {
        // Out of the full screen, no marks for pasting, no mouse, usual arrow keys, cursor on, usual colours
        const val RESET = "\u001b[?1049l\u001b[?2004l\u001b[?1000l\u001b[?1002l\u001b[?1003l\u001b[?1006l\u001b[?1l\u001b>\u001b[?25h\u001b[0m\r\n"
    }
}
