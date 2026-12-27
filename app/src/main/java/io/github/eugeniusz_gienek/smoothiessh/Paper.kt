package io.github.eugeniusz_gienek.smoothiessh

import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SftpException
import org.connectbot.sshlib.SftpStatusCode
import org.json.JSONObject

/**
 * A text file from a server (or from the phone itself), while somebody reads or changes it.
 *
 * @property server the id of its server
 */
class Paper(private val app: App, private val place: File, val server: String, path: String, root: Boolean, fresh: Boolean) {
    val id: String = place.name

    sealed interface State {
        /** There's something of it on the phone, but nobody has looked at it yet */
        data object Resting : State

        data class Loading(val done: Long, val total: Long?) : State

        data object Ready : State

        /** @property forbidden if root could read it */
        data class Failed(val why: Said, val forbidden: Boolean) : State

        /** Too much to change something in it, but one can look at a part */
        data class Big(val size: Long) : State

        /** It isn't a text at all */
        data object Strange : State
    }

    /** What's shown of a file that's too big. Nobody can change it */
    data class Part(val end: Boolean, val size: Long)

    /** Why it isn't saved. Most of the time, there's another way */
    enum class Why {
        /** Somebody else has changed it on the server since it was opened */
        CHANGED,

        /** It isn't on the server any more */
        GONE,

        /** There's one with this name already */
        EXISTS,

        /** There are letters in it that this encoding doesn't have */
        LETTERS,
        FORBIDDEN,
        OFFLINE,
        OTHER,
    }

    /** How it should be saved. [anyway] and [unicode] are answers to what was in the way before */
    data class Wish(val path: String, val root: Boolean, val anyway: Boolean = false, val unicode: Boolean = false)

    data class Obstacle(val why: Why, val wish: Wish, val said: Said? = null)

    var path by mutableStateOf(path)
        private set
    val name get() = Paths.name(path)

    /** If root reads and writes it, with sudo */
    var root by mutableStateOf(root)
        private set

    /** If it's not on the server yet */
    var fresh by mutableStateOf(fresh)
        private set
    var state by mutableStateOf<State>(State.Resting)
        private set

    /** Changes only on the main thread. What's done to it is remembered, whoever does it */
    val text = SpannableStringBuilder()

    /** Another one after each change of [text] */
    var version by mutableIntStateOf(0)
        private set
    private val history = History()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** If there's something that isn't in the file */
    var changed by mutableStateOf(false)
        private set
    var writing by mutableStateOf(Writing())
        private set
    var part by mutableStateOf<Part?>(null)
        private set

    /** Nobody can change it by accident */
    var locked by mutableStateOf(false)

    /** Since when changes from an earlier time are waiting in it, or null */
    var since by mutableStateOf<Long?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** If it's going to be saved as soon as the connection is there again */
    var later by mutableStateOf(false)
        private set
    var obstacle by mutableStateOf<Obstacle?>(null)

    /** Where saving broke off in the middle. That file may have a bit of both in it, until it's saved again */
    private var broken by mutableStateOf<String?>(null)
    val half get() = broken == path

    /** What's moved to the right begins with that */
    var indent = "\t"
        private set

    /** What was at the top when somebody looked at it the last time */
    var top = 0

    // The file on the server, when it was read or written the last time
    private var time = 0L
    private var size = 0L

    /** While it's not somebody who types */
    var ours = false
        private set
    private val keeping = Mutex()
    private var loading: Job? = null
    private var kept: Job? = null
    private var waiting: Job? = null

    init {
        text.setSpan(
            object : TextWatcher {
                private var before = ""

                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                    if (!ours) before = s.subSequence(start, start + count).toString()
                }

                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    if (!ours) history.add(start, this.before, s.subSequence(start, start + count).toString())
                }

                override fun afterTextChanged(s: Editable) = touched()
            },
            0, 0, Spanned.SPAN_INCLUSIVE_INCLUSIVE,
        )
    }

    val connection get() = app.connections.find(server)

    /** The name of the server, or null if it's not in the list any more */
    val where get() = if (server == Phone.ID) app.getString(R.string.phone) else app.store.host(server)?.title

    /** If something can be read and written there right now */
    val reachable get() = server == Phone.ID || connection?.works == true

    /** If root could do it, and it isn't root already */
    private val couldBeRoot get() = !root && connection?.host?.let { it.kind.ssh && it.user != "root" } == true

    private suspend fun files(root: Boolean): Files = when {
        server == Phone.ID -> app.phoneFiles
        else -> (connection ?: throw Problem(R.string.problem_lost)).files(root)
    }

    /** For the names of what's there already, and to go somewhere else */
    suspend fun look(folder: String): List<RemoteFile> = files(root).list(folder)

    /** Gets it from the phone, or from the server */
    fun wake() {
        if (state != State.Resting && state !is State.Failed) return
        if (state == State.Resting && changed) {
            loading = app.scope.launch {
                val content = withContext(Dispatchers.IO) { runCatching { Desk.text(place) }.getOrNull() }
                if (content == null) {
                    state = State.Failed(Said(R.string.problem_phone_file), false)
                    return@launch
                }
                put(content)
                history.different()
                noted()
                state = State.Ready
            }
        } else if (fresh) {
            indent = usualIndent()
            state = State.Ready
        } else {
            load()
        }
    }

    /** @param end null for the whole file, or which part of a big one */
    fun load(end: Boolean? = null, asRoot: Boolean = root) {
        loading?.cancel()
        loading = app.scope.launch {
            state = State.Loading(0, null)
            try {
                val files = files(asRoot)
                val about = files.look(path)
                if (end == null && about != null && about.size > BIGGEST) {
                    root = asRoot
                    state = State.Big(about.size)
                    return@launch
                }
                val (data, whole) = if (end == null) all(files, about) to 0L else part(files, end)
                val usual = connection?.host?.letters ?: app.settings.letters
                val read = withContext(Dispatchers.Default) { Writing.read(data, usual) }
                root = asRoot
                if (read == null) {
                    state = State.Strange
                    return@launch
                }
                if (end == null && read.first.count { it == '\n' } > MOST) throw TooMuch(data.size.toLong())
                put(read.first)
                writing = read.second
                part = end?.let { Part(it, whole) }
                time = about?.time ?: 0
                size = about?.size ?: 0
                since = null
                broken = null
                noted()
                state = State.Ready
                // What was changed before is gone then
                kept?.cancel()
                keep()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TooMuch) {
                state = State.Big(e.size)
            } catch (e: Exception) {
                Log.w(Connection.TAG, "Can't be opened", e)
                state = State.Failed(e.said(), !asRoot && couldBeRoot && e.forbidden)
            }
        }
    }

    private suspend fun all(files: Files, about: RemoteFile?): ByteArray {
        val out = object : ByteArrayOutputStream() {
            override fun write(data: ByteArray, from: Int, length: Int) {
                // Some have no size, like those in /proc
                if (count + length > BIGGEST) throw TooMuch((count + length).toLong())
                super.write(data, from, length)
            }
        }
        files.read(path, out) { state = State.Loading(it, about?.size) }
        return out.toByteArray()
    }

    /** The first or the last lines, and how big the whole file is */
    private suspend fun part(files: Files, end: Boolean): Pair<ByteArray, Long> {
        val reader = files.reader(path)
        try {
            val at = if (end) maxOf(0, reader.size - PART) else 0
            val data = reader.read(at, PART)
            val line = '\n'.code.toByte()
            val cut = when {
                end && at > 0 -> data.copyOfRange(data.indexOf(line) + 1, data.size)
                !end && data.size == PART -> data.copyOf((data.lastIndexOf(line) + 1).takeIf { it > 0 } ?: data.size)
                else -> data
            }
            return cut to reader.size
        } finally {
            reader.close()
        }
    }

    private class TooMuch(val size: Long) : IOException()

    private fun put(new: String) {
        play { text.replace(0, text.length, new) }
        Selection.setSelection(text, 0)
        top = 0
        history.clear()
        indent = new.indent() ?: usualIndent()
        noted()
    }

    private fun usualIndent() = when (name.substringAfterLast('.').lowercase()) {
        "yml", "yaml", "json", "xml", "html" -> "  "
        "makefile", "conf" -> "\t"
        else -> "    "
    }

    /** Without anybody noticing that something was typed */
    private fun play(what: () -> Unit) {
        val filters = text.filters
        text.filters = arrayOf<InputFilter>()
        ours = true
        try {
            what()
        } finally {
            ours = false
            text.filters = filters
        }
    }

    private fun touched() {
        version++
        if (ours) return
        since = null
        noted()
        soon()
    }

    private fun noted() {
        canUndo = history.canUndo
        canRedo = history.canRedo
        changed = history.changed || half
    }

    private fun soon() {
        kept?.cancel()
        kept = app.scope.launch {
            delay(700)
            keep()
        }
    }

    /** Takes back what was done last. Returns if there was something */
    fun undo() = go(history.undo())

    fun redo() = go(history.redo())

    private fun go(step: History.Step?): Boolean {
        step ?: return false
        play { text.replace(step.at, step.at + step.before.length, step.after) }
        Selection.setSelection(text, step.at + step.after.length)
        noted()
        soon()
        return true
    }

    /** All of these places at once, which can be undone at once, too */
    fun replaceAll(spots: IntArray, length: Int, with: String) {
        if (spots.isEmpty()) return
        val first = spots.first()
        val end = spots.last() + length
        val new = buildString {
            var from = first
            for (spot in spots) {
                append(text, from, spot).append(with)
                from = spot + length
            }
        }
        val filters = text.filters
        text.filters = arrayOf<InputFilter>()
        text.replace(first, end, new)
        text.filters = filters
        Selection.setSelection(text, first)
    }

    /** So the changes are still there tomorrow, whatever happens. If there are none, nothing has to be there */
    suspend fun keep() {
        // What's on the phone may be newer than what's in here
        if (state == State.Resting) return
        val content = text.toString()
        val there = changed
        val about = about()
        keeping.withLock {
            withContext(Dispatchers.IO) {
                try {
                    if (there) Desk.write(place, about, content) else place.deleteRecursively()
                } catch (e: Exception) {
                    // It's still in here. The next change tries it again
                    Log.w(Connection.TAG, "Can't be kept", e)
                }
            }
        }
    }

    private fun about() = JSONObject()
        .put("server", server).put("path", path).put("root", root).put("fresh", fresh)
        .put("letters", writing.letters).put("mark", writing.mark).put("windows", writing.windows)
        .put("time", time).put("size", size).put("since", since ?: System.currentTimeMillis())
        .put("broken", broken)

    /** Somebody has closed it, but wants to go on some other time */
    fun rest() {
        since = System.currentTimeMillis()
        kept?.cancel()
        app.scope.launch { keep() }
    }

    fun end() {
        loading?.cancel()
        kept?.cancel()
        waiting?.cancel()
        app.scope.launch { keeping.withLock { withContext(Dispatchers.IO) { place.deleteRecursively() } } }
    }

    /**
     * Saves it on the server. It goes on even if nobody looks at it any more.
     *
     * @return if it's there now. Otherwise [obstacle] says what's in the way
     */
    suspend fun save(wish: Wish = Wish(path, root)): Boolean = app.scope.async {
        if (saving || part != null || state != State.Ready) return@async false
        obstacle = null
        stopWaiting()
        if (!reachable) {
            obstacle = Obstacle(Why.OFFLINE, wish)
            return@async false
        }
        saving = true
        try {
            val new = if (wish.unicode) writing.copy(letters = Letters.UTF) else writing
            val content = text.toString()
            history.saving()
            val data = withContext(Dispatchers.Default) { new.write(content) }
            if (data == null) {
                obstacle = Obstacle(Why.LETTERS, wish)
                return@async false
            }
            // If the network is gone without having told anybody, this finds out soon
            connection?.typed()
            val files = files(wish.root)
            val now = files.look(wish.path)
            val same = wish.path == path && !fresh
            val why = when {
                // Whatever is there now, it's half of what was saved the last time
                wish.anyway || broken == wish.path && now != null -> null
                !same -> if (now != null) Why.EXISTS else null
                now == null -> Why.GONE
                now.time != time || now.size != size -> Why.CHANGED
                else -> null
            }
            if (why != null) {
                obstacle = Obstacle(why, wish)
                return@async false
            }
            if (now != null) {
                files.rewrite(wish.path, data) { withContext(Dispatchers.Main) { begun(wish.path) } }
            } else {
                files.write(wish.path, false, data.inputStream()) { if (broken != wish.path) app.scope.launch { if (saving) begun(wish.path) } }
            }
            val then = files.look(wish.path)
            time = then?.time ?: 0
            size = then?.size ?: 0
            path = wish.path
            root = wish.root
            fresh = false
            writing = new
            since = null
            broken = null
            history.saved()
            noted()
            kept?.cancel()
            keep()
            Paths.parent(path)?.let { connection?.transfers?.changed?.tryEmit(it) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(Connection.TAG, "Not saved", e)
            obstacle = when {
                e.forbidden -> Obstacle(Why.FORBIDDEN, wish, Said(if (server == Phone.ID) R.string.problem_phone_not_allowed else R.string.problem_not_allowed))
                !reachable -> Obstacle(Why.OFFLINE, wish)
                // OpenSSH has no other word for these two
                else -> Obstacle(Why.OTHER, wish, e.said().let { if (it.id == R.string.problem_server_refused) Said(R.string.problem_disk) else it })
            }
            false
        } finally {
            saving = false
        }
    }.await()

    /** From now on, the old one isn't there any more, and the new one not yet. If it ends here, that has to be known tomorrow, too */
    private suspend fun begun(path: String) {
        broken = path
        noted()
        kept?.cancel()
        keep()
    }

    /** If root could save it */
    fun rootCould(wish: Wish) = !wish.root && couldBeRoot

    /** As soon as there's a connection again. Somebody can go on writing until then */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun saveLater(wish: Wish) {
        later = true
        waiting?.cancel()
        waiting = app.scope.launch {
            app.connections.list.flatMapLatest { all -> all.find { it.host.id == server }?.state ?: flowOf(null) }.first { it is Connection.State.Connected }
            later = false
            waiting = null
            save(wish)
        }
    }

    fun stopWaiting() {
        later = false
        waiting?.cancel()
        waiting = null
    }

    /** On the phone, wherever somebody wants to have it. It stays what it is: a text that belongs on a server */
    suspend fun copyTo(uri: Uri) {
        val content = text.toString()
        val data = withContext(Dispatchers.Default) { writing.write(content) ?: writing.copy(letters = Letters.UTF).write(content)!! }
        withContext(Dispatchers.IO) {
            val made = OneFile(app, uri)
            var fine = false
            try {
                made.out.write(data)
                made.finish()
                fine = true
            } finally {
                if (!fine) made.discard()
            }
        }
    }

    private val Throwable.forbidden: Boolean
        get() = generateSequence(this) { it.cause }.take(10).any {
            it is SftpException && it.statusCode == SftpStatusCode.PERMISSION_DENIED || it is Problem && it.said.id == R.string.problem_phone_not_allowed
        }

    companion object {
        /** More than that would make a phone slow */
        const val BIGGEST = 1_000_000

        /** And that many lines */
        const val MOST = 60_000

        /** How much of a bigger one is shown at once */
        const val PART = 256 * 1024

        /** One from an earlier time, with its changes */
        fun kept(app: App, place: File): Paper {
            val about = Desk.about(place)
            return Paper(app, place, about.getString("server"), about.getString("path"), about.getBoolean("root"), about.getBoolean("fresh")).apply {
                writing = Writing(about.getString("letters"), about.getBoolean("mark"), about.getBoolean("windows"))
                time = about.getLong("time")
                size = about.getLong("size")
                since = about.getLong("since")
                broken = if (about.has("broken")) about.getString("broken") else null
                changed = true
            }
        }
    }
}
