package io.github.eugeniusz_gienek.smoothiessh

import android.net.Uri
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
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
import org.json.JSONObject

/**
 * A text file from a server (or from the phone itself), while somebody reads or changes it. If it isn't a text, there's [hex].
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

        /** Too big, and written in a way that nobody can begin to read it somewhere in the middle. But one can look at a part */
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

        /** A big one, and only something new at its end. Logs do that all the time */
        GROWN,

        /** Another file altogether. What was changed in a big one doesn't fit any more */
        REPLACED,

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

    /** If it's too big for the phone. Then only the lines around the ones on the screen are in [text] */
    var glass by mutableStateOf<Glass?>(null)
        private set

    /** If it's shown byte by byte */
    var hex by mutableStateOf<Hex?>(null)
        private set

    /** If that's how somebody wants to have it */
    private var bytewise = false

    /** Where [hex] should be shown now, and what was at the top there the last time */
    var wanted by mutableStateOf<Long?>(null)
    var spot = 0L

    /** Something that only seems to be a file, as in /proc. Nobody can write to that */
    var fixed by mutableStateOf(false)
        private set
    private val changes: Changes? get() = hex ?: glass
    private val past: Past get() = hex ?: history
    private var huge: Huge? = null

    /** How many lines there are before [text], or null if nobody knows (yet) */
    var above by mutableStateOf<Long?>(0)
        private set
    var counting by mutableStateOf(false)
        private set

    /** It's on its way to somewhere else in a big file, or saving it. Nobody can type until then */
    var busy by mutableStateOf(false)
        private set

    /** Nobody knows if it's saved or not, because the connection broke. Only saving it again helps */
    val unsure get() = !busy && huge?.workshop != null

    /** There's another big file with this name now */
    var replaced by mutableStateOf(false)
        private set

    /** Something that didn't work, to tell it once */
    var trouble by mutableStateOf<Said?>(null)

    /** Where [text] is shown. If a part of it comes or goes, what's on the screen has to stay where it is */
    interface Screen {
        val rowCount: Int

        /** The first letter on the screen */
        fun top(): Int

        /** @param change returns how many letters came in at the top. Less than 0 if they've gone */
        fun slide(change: () -> Int)

        /** Where the lines begin (or end) that are so far away that nobody needs them soon */
        fun far(below: Boolean): Int

        fun show(from: Int, to: Int)

        fun edge(bottom: Boolean)

        /** Asks for more lines if the end of what's here is near */
        fun near()

        /** The cursor goes away with its line */
        fun leave()
    }

    var screen: Screen? = null
    private var feeding: Job? = null
    private var counter: Job? = null
    private var dry = 0L
    private var told = false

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

    /** There's something of it on the phone that isn't in here yet */
    private var unread = false
    private var note: JSONObject? = null

    private val sheet = object : Sheet {
        override val length get() = text.length

        override fun part(from: Int, to: Int): String = TextUtils.substring(text, from, to)

        override fun put(from: Int, to: Int, what: String) {
            val before = text.length
            val (one, other) = Selection.getSelectionStart(text) to Selection.getSelectionEnd(text)
            play { text.replace(from, to, what) }
            // A cursor at the end would go along with every line that's added there
            if (from == 0 && to == before) Selection.setSelection(text, 0) else if (from == before && one >= 0) Selection.setSelection(text, one, other)
        }
    }

    init {
        text.setSpan(
            object : TextWatcher {
                private var before = ""

                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                    if (!ours) before = s.subSequence(start, start + count).toString()
                }

                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                    if (ours) return
                    val glass = glass
                    glass?.changed(s, start, start + count)
                    history.add(start, this.before, s.subSequence(start, start + count).toString(), if (glass == null) History.Base() else History.Base(glass.from, glass.before))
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

    /** The encoding of this server */
    val usual get() = connection?.host?.letters ?: app.settings.letters

    /** A text as it would be written there */
    fun encode(text: String): ByteArray = text.toByteArray(charset(usual))

    private suspend fun files(root: Boolean): Files = when {
        server == Phone.ID -> app.phoneFiles
        else -> (connection ?: throw Problem(R.string.problem_lost)).files(root)
    }

    /** For the names of what's there already, and to go somewhere else */
    suspend fun look(folder: String): List<RemoteFile> = files(root).list(folder)

    /** Gets it from the phone, or from the server */
    fun wake() {
        if (state != State.Resting && state !is State.Failed) return
        if (unread) {
            loading = app.scope.launch {
                if (note?.has("pieces") == true) {
                    wakeHuge()
                    return@launch
                }
                val content = withContext(Dispatchers.IO) { runCatching { Desk.text(place) }.getOrNull() }
                if (content == null) {
                    state = State.Failed(Said(R.string.problem_phone_file), false)
                    return@launch
                }
                unread = false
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

    /**
     * @param end null for the whole file, or which part of a big one
     * @param bytes if it's [hex], whatever is in it
     */
    fun load(end: Boolean? = null, asRoot: Boolean = root, bytes: Boolean = bytewise) {
        loading?.cancel()
        bytewise = bytes
        loading = app.scope.launch {
            state = State.Loading(0, null)
            try {
                val files = files(asRoot)
                val about = files.look(path)
                if (bytes) {
                    loadHex(files, about, asRoot)
                    return@launch
                }
                if (end == null && about != null && about.size > BIGGEST) {
                    if (loadHuge(about, asRoot, usual)) return@launch
                    root = asRoot
                    state = State.Big(about.size)
                    return@launch
                }
                val (data, whole) = if (end == null) all(files, about) to 0L else part(files, end)
                val read = withContext(Dispatchers.Default) { Writing.read(data, usual) }
                root = asRoot
                if (read == null) {
                    state = State.Strange
                    return@launch
                }
                if (end == null && read.first.count { it == '\n' } > MOST) {
                    if (about != null && about.size == data.size.toLong() && loadHuge(about, asRoot, usual)) return@launch
                    throw TooMuch(data.size.toLong())
                }
                noGlass()
                put(read.first)
                writing = read.second
                part = end?.let { Part(it, whole) }
                loaded(about)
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

    private suspend fun loaded(about: RemoteFile?) {
        time = about?.time ?: 0
        size = about?.size ?: 0
        since = null
        broken = null
        unread = false
        replaced = false
        noted()
        state = State.Ready
        // What was changed before is gone then
        kept?.cancel()
        keep()
    }

    /** Nothing has to be read for that, only what's on the screen */
    private suspend fun loadHex(files: Files, about: RemoteFile?, asRoot: Boolean) {
        val new = Huge(app, place, server == Phone.ID, ::files)
        new.open(path, asRoot)
        // Those in /proc say that they're empty, and they aren't
        val given = if (new.size == 0L) all(files, about).takeIf { it.isNotEmpty() } else null
        val made = if (given == null) Hex(new.size, new, file = new::read) else Hex(given.size.toLong(), null) { at, size -> given.copyOfRange(at.toInt(), at.toInt() + size) }
        made.load(0, SCREEN)
        noGlass()
        put("")
        root = asRoot
        part = null
        fixed = given != null
        // Nobody should change a program because a finger was somewhere
        locked = true
        huge = new
        hex = made
        loaded(about?.copy(size = new.size))
    }

    /** What's done to [hex]. Returns what [what] does */
    fun <T> bytes(what: (Hex) -> T): T? {
        val hex = hex ?: return null
        if (busy || unsure) return null
        val before = hex.pieces
        val result = what(hex)
        if (hex.pieces !== before) touched()
        return result
    }

    /** The same with something that has to be read before */
    fun bytesLater(what: suspend (Hex) -> Unit) {
        val hex = hex ?: return
        if (busy || unsure) return
        app.scope.launch {
            busy = true
            try {
                what(hex)
                touched()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            } finally {
                busy = false
            }
        }
    }

    /** Gets what's on the screen. Returns false if that didn't work, and it's told why only once */
    suspend fun need(at: Long, count: Int): Boolean {
        val hex = hex ?: return true
        try {
            if (hex.load(at, count)) version++
            told = false
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e, told)
            told = true
            return false
        }
    }

    /** For the clipboard */
    suspend fun part(at: Long, count: Int): ByteArray? = try {
        hex?.read(at, count)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failed(e)
        null
    }

    /** Returns where it is, or -1. null if it couldn't be looked for */
    suspend fun findBytes(what: ByteArray, exactly: Boolean, start: Long, ahead: Boolean): Long? = try {
        hex?.find(what, exactly, start, ahead)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failed(e)
        null
    }

    /** Somebody wants to see the end, and that may be somewhere else by now */
    suspend fun findEnd() {
        try {
            if (!busy && !fixed) lookAgain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        }
    }

    private fun noGlass() {
        feeding?.cancel()
        counter?.cancel()
        huge?.end()
        huge = null
        glass = null
        if (hex != null) locked = false
        hex = null
        fixed = false
        above = 0
    }

    /** Only the first lines, the others come when somebody gets there. Returns false if that isn't possible with this file */
    private suspend fun loadHuge(about: RemoteFile, asRoot: Boolean, usual: String): Boolean {
        val new = Huge(app, place, server == Phone.ID, ::files)
        val begin = new.open(path, asRoot).read(0, 128 * 1024)
        val code = Exact.of(begin.copyOf(Glass.boundary(begin)), usual)
        if (code == null) {
            new.end()
            return false
        }
        if (!Writing.looksLikeText(begin)) {
            new.end()
            state = State.Strange
            return true
        }
        noGlass()
        put("")
        val made = Glass(sheet, code, new.size, new, file = new::read)
        made.go(0)
        root = asRoot
        indent = text.toString().indent() ?: usualIndent()
        writing = Writing(code.letters, false, code.windows)
        part = null
        huge = new
        glass = made
        loaded(about.copy(size = new.size))
        return true
    }

    /** From an earlier time. What was changed is on the phone, and all the rest is still on the server */
    private suspend fun wakeHuge() {
        state = State.Loading(0, null)
        try {
            val about = note!!
            var pieces = withContext(Dispatchers.IO) { Pieces.from(about.getString("pieces"), Desk.bytes(place)) }
            val new = Huge(app, place, server == Phone.ID, ::files).apply { restore(about.getJSONObject("huge")) }
            if (new.workshop != null) {
                // The connection broke while it was being saved
                val end = new.settle(pieces, broken ?: path, root)
                if (end == Huge.End.SAVED) {
                    path = broken ?: path
                    new.end()
                    unread = false
                    load()
                    return
                }
                if (end == Huge.End.ELSEWHERE) pieces = Pieces(new.size)
            }
            noGlass()
            put("")
            if (about.optBoolean("hex")) {
                val made = Hex(pieces.whole, new, file = new::read)
                made.restore(pieces)
                huge = new
                hex = made
                bytewise = true
                wanted = about.getLong("from")
                unread = false
                noted()
                state = State.Ready
                return
            }
            val made = Glass(sheet, Exact(writing.letters, writing.windows), pieces.whole, new, file = new::read)
            made.restore(pieces)
            made.go(about.getLong("from"))
            indent = text.toString().indent() ?: usualIndent()
            history.different()
            huge = new
            glass = made
            unread = false
            noted()
            state = State.Ready
            arrived()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(Connection.TAG, "Can't go on with it", e)
            replaced = e.other
            state = State.Failed(if (e.other) Said(R.string.way_replaced, name) else e.said(), false)
        }
    }

    private val Throwable.other get() = this is Huge.Other || this is Pieces.Shorter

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
        canUndo = past.canUndo
        canRedo = past.canRedo
        changed = past.changed || half
        if (!changed) changes?.untouched()
    }

    private fun soon() {
        kept?.cancel()
        kept = app.scope.launch {
            delay(700)
            keep()
        }
    }

    /** Takes back what was done last. Returns if there was something */
    fun undo() = step(true)

    fun redo() = step(false)

    private fun step(back: Boolean): Boolean {
        if (hex != null) {
            val at = if (busy || unsure) null else bytes { if (back) it.undo() else it.redo() }
            if (at != null) wanted = at
            return at != null
        }
        val glass = glass ?: return go(if (back) history.undo() else history.redo())
        val next = history.next(back) ?: return false
        if (busy || unsure) return true
        if (next.base.at == glass.from && next.at + next.before.length <= text.length) return go(if (back) history.undo() else history.redo())
        // It was somewhere else in the file
        elsewhere {
            if (it.go(next.base.at, next.at + next.before.length, next.base.line) && history.next(back) == next && go(if (back) history.undo() else history.redo())) {
                Selection.getSelectionEnd(text).let { at -> screen?.show(at, at) }
            }
        }
        return true
    }

    private fun go(step: History.Step?): Boolean {
        step ?: return false
        if (glass != null && TextUtils.substring(text, step.at, step.at + step.before.length) != step.before) {
            // Better none than one in the wrong place
            history.forget()
            noted()
            return false
        }
        play { text.replace(step.at, step.at + step.before.length, step.after) }
        Selection.setSelection(text, step.at + step.after.length)
        noted()
        soon()
        return true
    }

    // In a big file

    /** Everything that goes somewhere else in it, one after the other */
    private fun elsewhere(what: suspend (Glass) -> Unit) {
        if (busy || unsure || state != State.Ready) return
        app.scope.launch { away(what) }
    }

    private suspend fun away(what: suspend (Glass) -> Unit) {
        val glass = glass ?: return
        busy = true
        feeding?.cancel()
        try {
            if (glass.leave()) {
                history.forget()
                noted()
            }
            what(glass)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
        } finally {
            busy = false
            arrived()
        }
    }

    private fun failed(e: Exception, quiet: Boolean = false) {
        Log.w(Connection.TAG, "Can't get there", e)
        if (e.other) replaced = true else if (reachable && !quiet) trouble = e.said()
    }

    /** What comes now has nothing to do with what was there before */
    private fun arrived() {
        val glass = glass ?: return
        history.cut()
        above = glass.before
        if (above != null) return
        counter?.cancel()
        counter = app.scope.launch {
            counting = true
            try {
                if (glass.number()) above = glass.before
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "Can't be counted", e)
            } finally {
                if (counter === coroutineContext[Job]) counting = false
            }
        }
    }

    /** Somebody comes near the end of what's here, or near its beginning. The next lines are needed */
    fun feed(below: Boolean) {
        val glass = glass ?: return
        if (busy || state != State.Ready || feeding?.isActive == true || (if (below) glass.atEnd else glass.atBegin)) return
        // It would only fail again
        if (replaced || SystemClock.elapsedRealtime() < dry) return
        if (text.length > MANY_LETTERS / 2) {
            // One endless line has no end that somebody could come near to. It would go on and on
            if ((screen?.rowCount ?: 0) < 20) return
            if (text.length > MANY_LETTERS * 2) thin(glass, below)
            if (text.length > MANY_LETTERS * 2) return
        }
        feeding = app.scope.launch {
            try {
                val more = glass.fetch(below) ?: return@launch
                history.cut()
                slide { glass.add(more) }
                thin(glass, below)
                above = glass.before
                told = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Somebody may wait at the edge until the connection is back
                dry = SystemClock.elapsedRealtime() + PAUSE
                app.scope.launch {
                    delay(PAUSE + 50)
                    if (this@Paper.glass === glass) screen?.near()
                }
                // Not again with every attempt
                failed(e, told)
                told = true
            }
        }
    }

    private fun slide(change: () -> Int) {
        val screen = screen
        if (screen != null) screen.slide(change) else top = maxOf(0, top + change())
    }

    /** What's far away goes. It's still in the file, and what was changed there is in [Glass.pieces] */
    private fun thin(glass: Glass, below: Boolean) {
        val screen = screen ?: return
        if (text.length < MANY_LETTERS && screen.rowCount < MANY_LINES) return
        val cut = screen.far(!below)
        if (cut <= 0 || cut >= text.length) return
        val (from, to) = if (below) 0 to cut else cut to text.length
        val (one, other) = Selection.getSelectionStart(text) to Selection.getSelectionEnd(text)
        if (minOf(one, other) < to && maxOf(one, other) >= from && one >= 0) {
            // Somebody is selecting something. That's fine for a while
            if (one != other && text.length < BIGGEST) return
            screen.leave()
        }
        if (glass.leave()) {
            history.forget()
            noted()
        }
        slide {
            if (below) glass.dropTop(cut) else glass.dropBottom(cut)
            if (below) -cut else 0
        }
    }

    /** @param part 0 is the beginning, and 1 the end */
    fun goTo(part: Float) = elsewhere { glass ->
        if (part < 1) {
            glass.go(glass.begin((glass.pieces.length * part.toDouble()).toLong()))
        } else {
            lookAgain()
            glass.goToEnd()
        }
        screen?.edge(part >= 1)
    }

    /** There may be more at the end now */
    private suspend fun lookAgain() {
        val huge = huge ?: return
        if (!huge.reads(path) || !reachable) return
        val about = files(root).look(path)
        if (!huge.grown()) return
        changes?.grown(huge.size)
        if (hex != null) version++
        size = huge.size
        if (about != null) time = about.time
    }

    /** @param line the first one is 0 */
    fun goToLine(line: Long) = elsewhere { glass ->
        val (at, really) = glass.line(line)
        if (glass.go(at, line = really)) show(glass, 0, 0)
    }

    /** Something at the very top would have nothing above it */
    private suspend fun show(glass: Glass, from: Int, to: Int) {
        val more = glass.fetch(false)?.let(glass::add) ?: 0
        val screen = screen
        if (screen != null) screen.show(from + more, to + more) else Selection.setSelection(text, from + more, to + more)
    }

    /** Looks for it in the whole file, from the cursor on. Returns if it's there */
    suspend fun find(what: String, exactly: Boolean, ahead: Boolean): Boolean {
        val glass = glass ?: return false
        val (one, other) = Selection.getSelectionStart(text) to Selection.getSelectionEnd(text)
        val start = glass.place(maxOf(0, if (ahead) maxOf(one, other) else minOf(one, other)))
        val found = try {
            glass.find(what, exactly, start, ahead) ?: return false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
            return true
        }
        val (from, to) = glass.letter(found.at) to glass.letter(found.at + found.size)
        if (from != null && to != null) {
            screen?.show(from, to)
        } else if (!busy) {
            // Whoever asked may be gone as soon as there's another text
            app.scope.launch {
                away {
                    if (it.go(it.begin(found.at))) {
                        while (it.letter(found.at + found.size) == null) it.add(it.fetch(true) ?: break)
                        it.letter(found.at)?.let { at -> show(it, at, it.letter(found.at + found.size) ?: at) }
                    }
                }
            }.join()
        }
        return true
    }

    /** Only what's new, for somebody who can't save it any more */
    fun changes(): String {
        val pieces = changes?.also { it.fold() }?.pieces ?: Pieces.from(note!!.getString("pieces"), Desk.bytes(place))
        if (hex != null || note?.optBoolean("hex") == true) return pieces.all.mapNotNull { it.new }.filter { it.isNotEmpty() }.joinToString("\n") { Hex.text(it) }
        val code = glass?.code ?: Exact(writing.letters, writing.windows)
        return pieces.all.mapNotNull { it.new }.filter { it.isNotEmpty() }.joinToString("\n") { code.read(it) }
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
        if (state == State.Resting || unread) return
        val changes = changes
        changes?.fold()
        val pieces = changes?.pieces
        val content = if (changes == null) text.toString() else null
        val there = changed
        val about = about()
        keeping.withLock {
            withContext(Dispatchers.IO) {
                try {
                    if (there) Desk.write(place, about, content?.toByteArray() ?: pieces!!.news()) else place.deleteRecursively()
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
        .also { all ->
            glass?.let { all.put("pieces", it.pieces.plan()).put("from", it.place(lineAtTop())).put("huge", huge!!.about()) }
            hex?.let { all.put("pieces", it.pieces.plan()).put("from", spot).put("huge", huge!!.about()).put("hex", true) }
        }

    /** Where the line begins that somebody was reading */
    private fun lineAtTop(): Int {
        val at = (screen?.top() ?: top).coerceIn(0, text.length)
        return if (at == 0) 0 else TextUtils.lastIndexOf(text, '\n', at - 1) + 1
    }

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
        noGlass()
        app.scope.launch { keeping.withLock { withContext(Dispatchers.IO) { place.deleteRecursively() } } }
    }

    /**
     * Saves it on the server. It goes on even if nobody looks at it any more.
     *
     * @return if it's there now. Otherwise [obstacle] says what's in the way
     */
    suspend fun save(wish: Wish = Wish(path, root)): Boolean = app.scope.async {
        if (saving || part != null || fixed || state != State.Ready) return@async false
        obstacle = null
        stopWaiting()
        if (!reachable) {
            obstacle = Obstacle(Why.OFFLINE, wish)
            return@async false
        }
        val changes = changes
        if (changes != null) return@async saveHuge(changes, huge!!, wish)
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
            notSaved(e, wish)
            false
        } finally {
            saving = false
        }
    }.await()

    private fun notSaved(e: Exception, wish: Wish) {
        Log.w(Connection.TAG, "Not saved", e)
        obstacle = when {
            e.other -> Obstacle(Why.REPLACED, wish)
            e.forbidden -> Obstacle(Why.FORBIDDEN, wish, Said(if (server == Phone.ID) R.string.problem_phone_not_allowed else R.string.problem_not_allowed))
            !reachable -> Obstacle(Why.OFFLINE, wish)
            // OpenSSH has no other word for these two
            else -> Obstacle(Why.OTHER, wish, e.said().let { if (it.id == R.string.problem_server_refused) Said(R.string.problem_disk) else it })
        }
    }

    /** The server puts the new file together. Nobody can type until that's done */
    private suspend fun saveHuge(changes: Changes, huge: Huge, wish: Wish): Boolean {
        if (busy) return false
        saving = true
        busy = true
        feeding?.cancel()
        counter?.cancel()
        var absorbed = huge.absorbed

        // What was new is in the file it's read from. It isn't new any more
        fun absorb() {
            if (huge.absorbed != absorbed) changes.saved(huge.size)
            absorbed = huge.absorbed
        }
        val before = absorbed
        var fine = false
        try {
            changes.fold()
            past.saving()
            connection?.typed()
            val files = files(wish.root)
            var to = wish.path
            // The last time, the connection broke in the middle
            val end = if (huge.workshop != null) huge.settle(changes.pieces, broken ?: path, wish.root) else null
            absorb()
            if (end == Huge.End.SAVED) {
                to = broken ?: path
            } else {
                val now = files.look(to)
                val same = to == path
                if (same && now == null && huge.reads(path)) throw Huge.Other(name)
                val why = when {
                    huge.reads(path) && grown(changes, huge, same) -> Why.GROWN
                    // Whatever is there now, it's half of what was saved the last time
                    broken == to -> null
                    !same -> if (now != null) Why.EXISTS else null
                    now == null -> Why.GONE
                    now.time != time -> Why.CHANGED
                    else -> null
                }
                if (why != null && !wish.anyway) {
                    obstacle = Obstacle(why, wish)
                    return false
                }
                huge.save(
                    changes.pieces, to, wish.root, now == null,
                    {
                        withContext(Dispatchers.Main) {
                            absorb()
                            begun(to)
                        }
                    },
                ) { }
                absorb()
            }
            val then = files.look(to)
            time = then?.time ?: 0
            size = huge.size
            path = to
            root = wish.root
            since = null
            broken = null
            past.saved()
            fine = true
            noted()
            kept?.cancel()
            keep()
            Paths.parent(path)?.let { connection?.transfers?.changed?.tryEmit(it) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.other) replaced = true
            notSaved(e, wish)
            return false
        } finally {
            if (!fine && huge.absorbed != before) {
                absorb()
                past.different()
                noted()
                soon()
            }
            saving = false
            busy = false
            // What's on the screen has to come again
            if (hex != null) version++
            arrived()
        }
    }

    /** Returns if there's more at its end than before, and if somebody should know that */
    private suspend fun grown(changes: Changes, huge: Huge, same: Boolean): Boolean {
        if (!huge.grown()) return false
        changes.grown(huge.size)
        return same
    }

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
        val changes = changes
        if (changes != null) {
            changes.fold()
            saving = true
            try {
                val all = hex?.takeIf { fixed }?.let { it.read(0, it.length.toInt()).inputStream() } ?: huge!!.stream(changes.pieces)
                write(uri) { out -> all.copyTo(out, 64 * 1024) }
            } finally {
                saving = false
            }
            return
        }
        val content = text.toString()
        val data = withContext(Dispatchers.Default) { writing.write(content) ?: writing.copy(letters = Letters.UTF).write(content)!! }
        write(uri) { it.write(data) }
    }

    private suspend fun write(uri: Uri, what: (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        val made = OneFile(app, uri)
        var fine = false
        try {
            what(made.out)
            made.finish()
            fine = true
        } finally {
            if (!fine) made.discard()
        }
    }

    companion object {
        /** More than that at once would make a phone slow. From here on, there's the [glass] */
        const val BIGGEST = 1_000_000

        /** And that many lines */
        const val MOST = 60_000

        /** With so many letters or lines in the [glass], those that are far away go */
        const val MANY_LETTERS = 200_000
        const val MANY_LINES = 2_500
        private const val PAUSE = 2_000L

        /** More bytes than a screen has room for */
        private const val SCREEN = 4_096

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
                unread = true
                note = about
            }
        }
    }
}
