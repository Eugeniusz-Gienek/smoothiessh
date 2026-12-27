package io.github.eugeniusz_gienek.smoothiessh

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A file on the server that stays there, because it's too big for the phone. [Glass] shows a part of it, and this reads what
 * it needs, and lets the server put the new file together.
 *
 * @param place the folder of its [Paper] on the phone
 * @param near if the file is on the phone anyway
 */
class Huge(private val app: App, private val place: File, private val near: Boolean, private val files: suspend (root: Boolean) -> Files) : Helper {
    /** What it's read from: the file itself, or a new one that's complete but couldn't get to its place yet */
    private data class Source(val path: String, val root: Boolean, val phone: Boolean = false)

    private var source = Source("", false)

    /** How big it was when it was opened. Logs grow, and what's new only counts if somebody asks for it */
    var size = 0L
        private set

    /** To notice if there's another file with the same name now, as with logs */
    private var print = ""
    private var reader: Files.Reader? = null
    private val opening = Mutex()

    /** One more whenever everything that was new is in the file it's read from */
    var absorbed = 0
        private set

    /** Where the server is putting a new file together, or was when the connection broke */
    var workshop by mutableStateOf<String?>(null)
        private set

    private suspend fun files() = if (source.phone) app.phoneFiles else files(source.root)

    private suspend fun print(reader: Files.Reader, size: Long): String {
        val all = MessageDigest.getInstance("SHA-256")
        all.update(reader.read(0, min(1024, size).toInt()))
        val last = maxOf(0, size - 1024)
        all.update(reader.read(last, (size - last).toInt()))
        return all.digest().joinToString("") { "%02x".format(it) }
    }

    /** Another one than somebody has begun to read */
    class Other(name: String) : Exception(Problem(R.string.way_replaced, name))

    suspend fun open(path: String, root: Boolean): Files.Reader {
        close()
        source = Source(path, root)
        val new = files().reader(path)
        reader = new
        size = new.size
        print = print(new, size)
        return new
    }

    private suspend fun reader(): Files.Reader = opening.withLock {
        reader ?: files().reader(source.path).also {
            if (it.size < size || print(it, size) != print) {
                it.close()
                throw Other(Paths.name(source.path))
            }
            reader = it
        }
    }

    suspend fun read(at: Long, size: Int): ByteArray {
        val open = reader()
        return try {
            open.read(at, size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The connection may be another one now. Then this one can't be used any more
            Log.i(Connection.TAG, "Opened again: ${e.message}")
            opening.withLock { if (reader === open) close() }
            reader().read(at, size)
        }
    }

    private suspend fun close() {
        val old = reader ?: return
        reader = null
        try {
            old.close()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // It was gone already
        }
    }

    fun end() {
        app.scope.launch { runCatching { close() } }
    }

    /** Looks at the file again. Returns if it has grown. What was there before is still the same then */
    suspend fun grown(): Boolean {
        close()
        val open = reader()
        if (open.size == size) return false
        print = print(open, open.size)
        size = open.size
        return true
    }

    /** If it's the file itself that's read */
    fun reads(path: String) = !source.phone && source.path == path

    // What the server can find out

    private suspend fun ask(script: String): String? {
        if (near || source.phone) return null
        val (end, said) = files().sh(script) ?: return null
        return said.takeIf { end == 0 }
    }

    override suspend fun linesBefore(at: Long): Long? {
        if (!near && !source.phone) return ask(Splice.linesBefore(source.path, at))?.let(Splice::numbers)?.singleOrNull()
        var count = 0L
        var from = 0L
        while (from < at) {
            val data = read(from, min(1024 * 1024L, at - from).toInt())
            if (data.isEmpty()) return null
            count += withContext(Dispatchers.Default) { Pieces.lines(data) }
            from += data.size
        }
        return count
    }

    override suspend fun firstLines(count: Long): Pair<Long, Long>? = ask(Splice.firstLines(source.path, count))?.let(Splice::numbers)?.takeIf { it.size == 2 }?.let { (lines, bytes) ->
        // It may have grown since then
        if (bytes <= size) bytes to lines else null
    }

    override suspend fun find(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? =
        ask(Splice.find(source.path, String(what), exactly, from, to, last))?.let { Splice.found(it, from) }

    override suspend fun findBytes(what: ByteArray, exactly: Boolean, from: Long, to: Long, last: Boolean): Long? {
        // These two are the ends of what's searched at once
        if (what.any { it.toInt() == 0 || it.toInt() == 10 }) return null
        return ask(Splice.findBytes(source.path, what, exactly, from, to, last))?.let { Splice.found(it, from) }
    }

    // Saving

    /**
     * Puts the new file together and to its place.
     *
     * @param fresh if there's none with this name yet
     * @param begun it's called before the old one isn't there any more
     */
    suspend fun save(pieces: Pieces, to: String, root: Boolean, fresh: Boolean, begun: suspend () -> Unit, progress: (Long) -> Unit) {
        // It has to be the same file as when it was opened, or everything would be somewhere else
        close()
        reader()
        val files = files(root)
        val before = source.path
        if (source.phone || near || !far(files, pieces, to, root, fresh, begun)) through(files, pieces, to, fresh, begun, progress)
        absorbed++
        open(to, root)
        if (to != before) Splice.workshop(before)?.let { files.sh(Splice.forget(it)) }
    }

    /** The server does it, and only what's new has to go there. Returns false if it can't do that */
    private suspend fun far(files: Files, pieces: Pieces, to: String, root: Boolean, fresh: Boolean, begun: suspend () -> Unit): Boolean {
        val target = if (fresh) to else files.real(to)
        val (end, said) = files.sh(Splice.begin(target)) ?: return false
        if (end != 0) throw Problem(R.string.problem_disk)
        val folder = said.trim()
        var going = false
        try {
            files.rewrite(Paths.join(folder, "new"), pieces.news()) { }
            files.rewrite(Paths.join(folder, "do"), Splice.build(folder, files.real(source.path), target, fresh, pieces).toByteArray()) { }
            workshop = folder
            going = true
            begun()
            val (result, _) = files.sh(Splice.run(folder)) ?: throw Problem(R.string.problem_lost)
            if (result == Splice.HALF) return half(folder, root)
            // Not every server says how it ended, and none does if the connection is gone. Then nobody knows it before somebody looks
            val there = if (result > 0) -1 else files.look(to)?.size ?: -1
            workshop = null
            if (there < pieces.length) throw Problem(R.string.problem_disk)
            return true
        } finally {
            if (!going) withContext(NonCancellable) { runCatching { files.sh(Splice.forget(folder)) } }
        }
    }

    /** All of it is there, but not where it should be. So it's read from there now, and can be saved again */
    private suspend fun half(folder: String, root: Boolean): Nothing {
        workshop = null
        open(Splice.all(folder), root)
        absorbed++
        throw Halfway(Splice.all(folder))
    }

    class Halfway(path: String) : Exception(Problem(R.string.problem_halfway, path))

    /** Through the phone, if there's no other way. A copy of the whole new file stays here until it has arrived */
    private suspend fun through(files: Files, pieces: Pieces, to: String, fresh: Boolean, begun: suspend () -> Unit, progress: (Long) -> Unit) {
        if (near && !source.phone) {
            // The old one stays until the new one is complete
            files.write(to, !fresh, stream(pieces), progress)
            return
        }
        val whole = File(place, WHOLE)
        val new = File(place, "$WHOLE.new")
        withContext(Dispatchers.IO) {
            place.mkdirs()
            if (place.usableSpace < pieces.length + ROOM) throw Problem(R.string.problem_phone_full)
            try {
                new.outputStream().use { stream(pieces).copyTo(it, 64 * 1024) }
            } catch (e: Throwable) {
                new.delete()
                throw e
            }
            close()
            new.renameTo(whole)
        }
        source = Source(whole.path, false, phone = true)
        reader = app.phoneFiles.reader(whole.path).also {
            size = it.size
            print = print(it, size)
        }
        absorbed++
        begun()
        withContext(Dispatchers.IO) { whole.inputStream() }.use { files.write(to, !fresh, it, progress) }
        close()
        withContext(Dispatchers.IO) { whole.delete() }
    }

    /** All of it, for whoever wants one byte after the other */
    fun stream(pieces: Pieces): InputStream = object : InputStream() {
        private var part = ByteArray(0)
        private var at = 0
        private var next = 0L

        private fun more(): Boolean {
            if (at < part.size) return true
            part = runBlocking { pieces.read(next, 256 * 1024, ::read) }
            at = 0
            next += part.size
            return part.isNotEmpty()
        }

        override fun read(): Int = if (more()) part[at++].toInt() and 0xff else -1

        override fun read(to: ByteArray, from: Int, length: Int): Int {
            if (length == 0) return 0
            if (!more()) return -1
            val size = min(length, part.size - at)
            part.copyInto(to, from, at, at + size)
            at += size
            return size
        }
    }

    enum class End { SAVED, NOT, ELSEWHERE }

    /** The connection broke while it was being saved. What has become of it? */
    suspend fun settle(pieces: Pieces, path: String, root: Boolean): End {
        val files = files(root)
        val folder = workshop
        val left = if (folder == null) null else files.sh(Splice.wait(folder))?.second?.trim()
        if (files.look(path)?.size == pieces.length && holds(files, path, pieces)) {
            workshop = null
            absorbed++
            open(path, root)
            return End.SAVED
        }
        if (source.phone) return End.NOT
        close()
        try {
            reader()
        } catch (e: Other) {
            if (left.isNullOrEmpty() || files.look(left)?.size != pieces.length) throw e
            workshop = null
            open(left, root)
            absorbed++
            return End.ELSEWHERE
        }
        if (!left.isNullOrEmpty()) files.sh(Splice.forget(folder!!))
        workshop = null
        return End.NOT
    }

    /** If everything that's new is in this file, where it should be */
    private suspend fun holds(files: Files, path: String, pieces: Pieces): Boolean {
        val other = files.reader(path)
        try {
            var at = 0L
            for (piece in pieces.all) {
                if (piece.new != null) {
                    for (from in piece.new.indices step 64 * 1024) {
                        val part = piece.new.copyOfRange(from, min(from + 64 * 1024, piece.new.size))
                        if (!other.read(at + from, part.size).contentEquals(part)) return false
                    }
                }
                at += piece.size
            }
            return true
        } finally {
            other.close()
        }
    }

    // Tomorrow

    fun about() = JSONObject().put("path", source.path).put("root", source.root).put("phone", source.phone).put("size", size).put("print", print).put("workshop", workshop)

    fun restore(about: JSONObject) {
        source = Source(about.getString("path"), about.getBoolean("root"), about.getBoolean("phone"))
        size = about.getLong("size")
        print = about.getString("print")
        workshop = if (about.has("workshop")) about.getString("workshop") else null
    }

    private companion object {
        const val WHOLE = "whole"
        const val ROOM = 20_000_000L
    }
}
