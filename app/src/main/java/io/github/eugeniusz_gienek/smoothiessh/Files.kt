package io.github.eugeniusz_gienek.smoothiessh

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SftpAttributes
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpException
import org.connectbot.sshlib.SftpFileHandle
import org.connectbot.sshlib.SftpOpenFlag
import org.connectbot.sshlib.SftpStatusCode
import org.connectbot.sshlib.getOrNull
import org.connectbot.sshlib.getOrThrow

/**
 * A file or folder on the server.
 *
 * @property link if it's only a link to the real one
 * @property time in seconds since 1970
 */
data class RemoteFile(val path: String, val folder: Boolean, val link: Boolean, val size: Long, val time: Long, val mode: Int) {
    val name = Paths.name(path)
    val hidden get() = name.startsWith('.')
}

/** Files somewhere: on a server, or on the phone itself */
interface Files {
    /** Where one is right after logging in */
    suspend fun home(): String

    /** Only the path: without links and dots in it */
    suspend fun real(path: String): String

    suspend fun list(folder: String): List<RemoteFile>

    /** null if there's nothing with this path */
    suspend fun look(path: String): RemoteFile?

    suspend fun newFolder(path: String)

    suspend fun rename(from: String, to: String)

    /** A folder with everything in it, but never what a link leads to */
    suspend fun delete(file: RemoteFile)

    /** Reads a whole file */
    suspend fun read(path: String, out: OutputStream, progress: (Long) -> Unit)

    /** For reading parts of a file */
    suspend fun reader(path: String): Reader

    /**
     * Writes a file.
     *
     * One that exists already isn't touched before the new one is there completely.
     *
     * @param replace if there has to be one already. Otherwise there mustn't
     */
    suspend fun write(path: String, replace: Boolean, input: InputStream, progress: (Long) -> Unit)

    /** Another content for a file that's there already. Everything else about it stays as it is */
    suspend fun rewrite(path: String, data: ByteArray, begin: suspend () -> Unit) = write(path, true, data.inputStream()) { }

    /** Runs a script where the files are. Returns how it ended and what it said, or null if there's no shell */
    suspend fun sh(script: String): Pair<Int, String>? = null

    interface Reader {
        val size: Long

        /** Less than what was asked for only at the end of the file */
        suspend fun read(at: Long, size: Int): ByteArray

        suspend fun close()
    }
}

/** The files on the server, over the connection the terminals use, too */
class ServerFiles(private val connection: Connection) : Files {
    private val opening = Mutex()
    private var open: SftpClient? = null
    private var owner: Any? = null
    private var asRoot = false

    /** If root does it, and not the one who's logged in. See [become] */
    @Volatile
    var root = false
        private set

    private suspend fun sftp(): SftpClient = opening.withLock {
        val client = connection.client ?: throw Problem(R.string.problem_lost)
        val before = open?.takeIf { it.isOpen && owner === client && asRoot == root }
        before ?: try {
            open?.close()
            val new = if (root) connection.sudo.open(client) else client.openSftp().getOrThrow()
            owner = client
            asRoot = root
            open = new
            new
        } catch (e: CancellationException) {
            throw e
        } catch (e: Problem) {
            throw e
        } catch (e: Exception) {
            throw Problem(Said(R.string.problem_no_sftp), e)
        }
    }

    /** The connection where it turned out that there's only SFTP */
    private var deaf: Any? = null

    override suspend fun sh(script: String): Pair<Int, String>? {
        val client = connection.client ?: throw Problem(R.string.problem_lost)
        if (deaf === client) return null
        return try {
            connection.sudo.run(client, script, root)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Without a connection, that says nothing about the server
            if (connection.client !== client) throw e
            Log.w(Connection.TAG, "No shell", e)
            deaf = client
            null
        }
    }

    /** With sudo, or without it again. If that's not possible, it stays as it is */
    suspend fun become(root: Boolean) {
        val before = this.root
        this.root = root
        try {
            work { }
        } catch (e: Throwable) {
            this.root = before
            throw e
        }
    }

    override suspend fun home(): String = work { it.realpath(".").getOrThrow() }

    override suspend fun real(path: String): String = work { it.realpath(path).getOrThrow() }

    override suspend fun list(folder: String): List<RemoteFile> = work { sftp ->
        val all = sftp.listdir(folder).getOrThrow().filter { it.filename != "." && it.filename != ".." }
        coroutineScope {
            all.map { entry ->
                val path = Paths.join(folder, entry.filename)
                if (isLink(entry.attrs)) {
                    // What it leads to counts, if that exists
                    async { file(path, sftp.stat(path).getOrNull() ?: entry.attrs, true) }
                } else {
                    async { file(path, entry.attrs, false) }
                }
            }.awaitAll()
        }
    }

    override suspend fun look(path: String): RemoteFile? = work { sftp ->
        val own = sftp.lstat(path).getOrNull() ?: return@work null
        if (isLink(own)) file(path, sftp.stat(path).getOrNull() ?: own, true) else file(path, own, false)
    }

    override suspend fun newFolder(path: String) = work { it.mkdir(path).getOrThrow() }

    override suspend fun rename(from: String, to: String) = work {
        // Some servers would simply replace it
        if (it.lstat(to).getOrNull() != null) throw Problem(R.string.problem_exists, Paths.name(to))
        it.rename(from, to).getOrThrow()
    }

    override suspend fun delete(file: RemoteFile): Unit = work { sftp ->
        if (file.folder && !file.link) {
            for (inside in list(file.path)) delete(inside)
            sftp.rmdir(file.path).getOrThrow()
        } else {
            sftp.remove(file.path).getOrThrow()
        }
    }

    /**
     * Asks for many parts at once: with one after the other, most of the time would be spent waiting for
     * the server's answers.
     */
    override suspend fun read(path: String, out: OutputStream, progress: (Long) -> Unit) = work { sftp ->
        val handle = sftp.open(path, setOf(SftpOpenFlag.READ)).getOrThrow()
        try {
            coroutineScope {
                val waiting = ArrayDeque<Deferred<ByteArray>>()
                var next = 0L
                var done = 0L
                while (true) {
                    while (waiting.size < AT_ONCE) {
                        val at = next
                        waiting += async { part(sftp, handle, at) }
                        next += PART
                    }
                    val data = waiting.removeFirst().await()
                    withContext(Dispatchers.IO) { out.write(data) }
                    done += data.size
                    progress(done)
                    if (data.size < PART) {
                        waiting.forEach { it.cancel() }
                        break
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { sftp.close(handle) }
        }
    }

    override suspend fun reader(path: String): Files.Reader = work { sftp ->
        val handle = sftp.open(path, setOf(SftpOpenFlag.READ)).getOrThrow()
        val length = sftp.fstat(handle).getOrNull()?.size ?: 0
        object : Files.Reader {
            override val size = length

            override suspend fun read(at: Long, size: Int): ByteArray = withContext(Dispatchers.Default) {
                coroutineScope {
                    val parts = (0 until size step PART).map { async { part(sftp, handle, at + it, minOf(PART, size - it)) } }.awaitAll()
                    ByteArrayOutputStream(size).also { all -> parts.takeWhileInclusive { it.size == PART }.forEach(all::write) }.toByteArray()
                }
            }

            override suspend fun close() {
                withContext(NonCancellable + Dispatchers.Default) { sftp.close(handle) }
            }
        }
    }

    /** What's behind a part that isn't complete doesn't belong to it any more */
    private inline fun <T> List<T>.takeWhileInclusive(good: (T) -> Boolean): List<T> = indexOfFirst { !good(it) }.let { if (it < 0) this else take(it + 1) }

    /** Servers may give less than what they were asked for. Less than a whole part is only returned at the end of the file */
    private suspend fun part(sftp: SftpClient, handle: SftpFileHandle, at: Long, size: Int = PART): ByteArray {
        var all = ByteArray(0)
        while (all.size < size) {
            val data = sftp.read(handle, at + all.size, size - all.size).getOrThrow()
            connection.heard()
            if (data == null || data.isEmpty()) break
            all = if (all.isEmpty()) data else all + data
        }
        return all
    }

    /**
     * One that exists already isn't touched before the new one is there completely, so nothing is lost if the connection
     * breaks in the middle. Only if it would belong to somebody else afterwards, or if nothing may be created next to it,
     * it's written to directly.
     */
    override suspend fun write(path: String, replace: Boolean, input: InputStream, progress: (Long) -> Unit) = work { sftp ->
        if (!replace) {
            val handle = sftp.open(path, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.CREATE, SftpOpenFlag.EXCLUDE)).getOrThrow()
            fill(sftp, handle, path, input, progress)
            return@work
        }
        val real = sftp.realpath(path).getOrThrow()
        val old = sftp.stat(real).getOrThrow()
        val part = Paths.join(Paths.parent(real) ?: "/", ".${Paths.name(real)}.smoothiessh")
        val handle = try {
            sftp.open(part, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.CREATE, SftpOpenFlag.TRUNCATE)).getOrThrow()
        } catch (e: SftpException) {
            if (e.statusCode != SftpStatusCode.PERMISSION_DENIED) throw e
            null
        }
        val new = handle?.let { sftp.fstat(it).getOrNull() }
        if (handle != null && new != null && new.uid == old.uid && new.gid == old.gid) {
            fill(sftp, handle, part, input, progress)
            old.permissions?.let { sftp.setstat(part, SftpAttributes(permissions = it and 0xfff)) }
            // Without the network in between it's only a moment that the name is missing
            withContext(NonCancellable) {
                sftp.remove(real).getOrThrow()
                sftp.rename(part, real).getOrThrow()
            }
        } else {
            if (handle != null) {
                sftp.close(handle)
                sftp.remove(part)
            }
            val direct = sftp.open(real, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.TRUNCATE)).getOrThrow()
            fill(sftp, direct, null, input, progress)
        }
    }

    /**
     * It's still the same file then, with its owner, its rights, its other names and what SELinux knows about it. That
     * matters in /etc. The old content isn't deleted before the new one is written, and usually all of it is on its way at
     * once. So a connection that breaks doesn't leave an empty file.
     */
    override suspend fun rewrite(path: String, data: ByteArray, begin: suspend () -> Unit) = work { sftp ->
        val handle = sftp.open(path, setOf(SftpOpenFlag.WRITE)).getOrThrow()
        var fine = false
        val short = try {
            val before = sftp.fstat(handle).getOrThrow().size ?: 0
            begin()
            coroutineScope {
                for (at in data.indices step PART) {
                    launch {
                        sftp.write(handle, at.toLong(), data.copyOfRange(at, minOf(at + PART, data.size))).getOrThrow()
                        connection.heard()
                    }
                }
                // It doesn't matter which one of them comes first
                if (data.size < before) async { sftp.fsetstat(handle, SftpAttributes(size = data.size.toLong())).getOrNull() != null }.await() else true
            }.also {
                sftp.close(handle).getOrThrow()
                fine = true
            }
        } finally {
            if (!fine) withContext(NonCancellable) { sftp.close(handle) }
        }
        // Not every server can make a file shorter
        if (!short) fill(sftp, sftp.open(path, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.TRUNCATE)).getOrThrow(), null, data.inputStream()) { }
    }

    /** @param remove what to remove from the server if it doesn't work out */
    private suspend fun fill(sftp: SftpClient, handle: SftpFileHandle, remove: String?, input: InputStream, progress: (Long) -> Unit) {
        var fine = false
        try {
            coroutineScope {
                val waiting = ArrayDeque<Deferred<Int>>()
                var next = 0L
                var done = 0L
                var end = false
                while (!end || waiting.isNotEmpty()) {
                    while (!end && waiting.size < AT_ONCE) {
                        val data = withContext(Dispatchers.IO) { input.upTo(PART) }
                        if (data.isEmpty()) {
                            end = true
                        } else {
                            val at = next
                            waiting += async {
                                sftp.write(handle, at, data).getOrThrow()
                                connection.heard()
                                data.size
                            }
                            next += data.size
                        }
                    }
                    if (waiting.isNotEmpty()) {
                        done += waiting.removeFirst().await()
                        progress(done)
                    }
                }
            }
            sftp.close(handle).getOrThrow()
            fine = true
        } finally {
            if (!fine) {
                withContext(NonCancellable) {
                    sftp.close(handle)
                    if (remove != null) sftp.remove(remove)
                }
            }
        }
    }

    private fun InputStream.upTo(size: Int): ByteArray {
        val data = ByteArray(size)
        var got = 0
        while (got < size) {
            val n = read(data, got, size - got)
            if (n < 0) break
            got += n
        }
        return if (got == size) data else data.copyOf(got)
    }

    private suspend fun <T> work(what: suspend (SftpClient) -> T): T = withContext(Dispatchers.Default) { what(sftp()) }

    private fun isLink(attrs: SftpAttributes) = (attrs.permissions ?: 0) and KIND == LINK

    private fun file(path: String, attrs: SftpAttributes, link: Boolean) = RemoteFile(
        path,
        folder = (attrs.permissions ?: 0) and KIND == FOLDER,
        link = link,
        size = attrs.size ?: 0,
        // The protocol has only 32 bits for it, without a sign
        time = (attrs.mtime ?: 0).toLong() and 0xffffffffL,
        mode = attrs.permissions ?: 0,
    )

    private companion object {
        const val PART = 32 * 1024
        const val AT_ONCE = 32
        const val KIND = 0xf000
        const val FOLDER = 0x4000
        const val LINK = 0xa000
    }
}
