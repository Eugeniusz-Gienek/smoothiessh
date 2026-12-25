package io.github.eugeniusz_gienek.smoothiessh

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import java.io.InputStream
import java.io.OutputStream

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

/** The files on the server, over the connection the terminals use, too */
class Files(private val connection: Connection) {
    private val opening = Mutex()
    private var open: SftpClient? = null
    private var owner: Any? = null

    private suspend fun sftp(): SftpClient = opening.withLock {
        val client = connection.client ?: throw Problem(R.string.problem_lost)
        val before = open?.takeIf { it.isOpen && owner === client }
        before ?: try {
            open?.close()
            client.openSftp().getOrThrow().also {
                owner = client
                open = it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Problem(Said(R.string.problem_no_sftp), e)
        }
    }

    /** Where one is right after logging in */
    suspend fun home(): String = work { it.realpath(".").getOrThrow() }

    /** Only the path: without links and dots in it */
    suspend fun real(path: String): String = work { it.realpath(path).getOrThrow() }

    suspend fun list(folder: String): List<RemoteFile> = work { sftp ->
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

    suspend fun look(path: String): RemoteFile? = work { sftp ->
        val own = sftp.lstat(path).getOrNull() ?: return@work null
        if (isLink(own)) file(path, sftp.stat(path).getOrNull() ?: own, true) else file(path, own, false)
    }

    suspend fun newFolder(path: String) = work { it.mkdir(path).getOrThrow() }

    suspend fun rename(from: String, to: String) = work {
        // Some servers would simply replace it
        if (it.lstat(to).getOrNull() != null) throw Problem(R.string.problem_exists, Paths.name(to))
        it.rename(from, to).getOrThrow()
    }

    /** A folder with everything in it, but never what a link leads to */
    suspend fun delete(file: RemoteFile): Unit = work { sftp ->
        if (file.folder && !file.link) {
            for (inside in list(file.path)) delete(inside)
            sftp.rmdir(file.path).getOrThrow()
        } else {
            sftp.remove(file.path).getOrThrow()
        }
    }

    /**
     * Reads a file. Asks for many parts at once: with one after the other, most of the time would be spent waiting for
     * the server's answers.
     */
    suspend fun read(path: String, out: OutputStream, progress: (Long) -> Unit) = work { sftp ->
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

    /** Servers may give less than what they were asked for. Less than a whole part is only returned at the end of the file */
    private suspend fun part(sftp: SftpClient, handle: SftpFileHandle, at: Long): ByteArray {
        var all = ByteArray(0)
        while (all.size < PART) {
            val data = sftp.read(handle, at + all.size, PART - all.size).getOrThrow()
            connection.heard()
            if (data == null || data.isEmpty()) break
            all = if (all.isEmpty()) data else all + data
        }
        return all
    }

    /**
     * Writes a file.
     *
     * One that exists already isn't touched before the new one is there completely, so nothing is lost if the connection
     * breaks in the middle. Only if it would belong to somebody else afterwards, or if nothing may be created next to it,
     * it's written to directly.
     */
    suspend fun write(path: String, replace: Boolean, input: InputStream, progress: (Long) -> Unit) = work { sftp ->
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
