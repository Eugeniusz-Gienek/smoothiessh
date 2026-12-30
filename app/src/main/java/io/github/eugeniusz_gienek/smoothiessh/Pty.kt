package io.github.eugeniusz_gienek.smoothiessh

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.terminal.TerminalDimensions

/** What native/pty.c can do */
object Pty {
    init {
        System.loadLibrary("pty")
    }

    /**
     * Starts a program in a new terminal.
     *
     * @param arguments the file, then the name it should believe it has, then what it's told
     * @param process gets the number of the process
     * @return our end of the terminal
     */
    @JvmStatic
    external fun start(
        arguments: Array<String>, environment: Array<String>, folder: String, rows: Int, columns: Int, width: Int, height: Int, process: IntArray,
    ): Int

    @JvmStatic
    external fun resize(fd: Int, rows: Int, columns: Int, width: Int, height: Int)

    /** The program that has the terminal at the moment, -1 if there's none */
    @JvmStatic
    external fun foreground(fd: Int): Int

    /** How it ended, or minus the signal that ended it */
    @JvmStatic
    external fun await(process: Int): Int
}

/**
 * A program on the phone itself, in a terminal.
 *
 * @param patience how long it may take to end when the terminal is closed
 */
class Program(
    arguments: List<String>,
    environment: Map<String, String>,
    folder: File,
    size: TerminalDimensions,
    private val patience: Long = 2_000,
) : Line {
    /** Its number */
    val process: Int
    private val terminal: ParcelFileDescriptor
    private val said = Channel<ByteArray>(64)
    private val scope = CoroutineScope(Dispatchers.IO)
    override val says: ReceiveChannel<ByteArray> get() = said

    /** How it ended */
    val exit = CompletableDeferred<Int>()

    init {
        val number = IntArray(1)
        val fd = Pty.start(
            arguments.toTypedArray(), environment.map { (name, value) -> "$name=$value" }.toTypedArray(), folder.path,
            size.rows, size.columns, size.widthPixels, size.heightPixels, number,
        )
        terminal = ParcelFileDescriptor.adoptFd(fd)
        process = number[0]
        val reader = thread(name = "terminal $process") {
            try {
                val input = FileInputStream(terminal.fileDescriptor)
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val got = input.read(buffer)
                    if (got < 0 || said.trySendBlocking(buffer.copyOf(got)).isFailure) break
                }
            } catch (_: IOException) {
                // That's how Linux says that nobody is at the other end any more
            }
            said.close()
        }
        thread(name = "waits for $process") {
            exit.complete(Pty.await(process))
            // Usually that's all. But something it left behind may still have the terminal
            reader.join(1_000)
            said.close()
            runCatching { terminal.close() }
        }
    }

    /** The folder of whatever is in the foreground: the shell, or a program that was started there */
    fun folder(): String? {
        if (exit.isCompleted) return null
        val front = runCatching { Pty.foreground(terminal.fd) }.getOrDefault(-1)
        return listOf(front, process).filter { it > 0 }.firstNotNullOfOrNull { runCatching { Os.readlink("/proc/$it/cwd") }.getOrNull() }
    }

    override suspend fun write(data: ByteArray): Unit = withContext(Dispatchers.IO) {
        try {
            if (!exit.isCompleted) FileOutputStream(terminal.fileDescriptor).write(data)
        } catch (e: IOException) {
            // It ended just now, and that's told elsewhere
            Log.i(Connection.TAG, "Nobody listens", e)
        }
    }

    override suspend fun resize(size: TerminalDimensions) {
        if (!exit.isCompleted) Pty.resize(terminal.fd, size.rows, size.columns, size.widthPixels, size.heightPixels)
    }

    /** As if somebody closed the window. Who doesn't care about that gets no second chance */
    override fun close() {
        if (exit.isCompleted) return
        scope.launch {
            signal(OsConstants.SIGHUP)
            signal(OsConstants.SIGCONT)
            if (withTimeoutOrNull(patience) { exit.await() } == null) signal(OsConstants.SIGKILL)
        }
    }

    private fun signal(which: Int) {
        // It and what it has started
        for (whom in listOf(-process, process)) {
            try {
                Os.kill(whom, which)
            } catch (_: ErrnoException) {
                // It's gone already
            }
        }
    }
}
