package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.sonelli.juicessh.pluginlibrary.listeners.ISessionExecuteListener
import com.sonelli.juicessh.pluginlibrary.listeners.ISessionFinishedListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What JuiceSSH does for its plugins, SmoothieSSH does for other apps: it logs in for them and runs their commands. They
 * never get to know how it logs in. See docs/OTHER-APPS.md
 */
class Door(private val app: App) {
    /** Another app that's logged in to a server */
    class Guest(val id: Int, val key: String, val uid: Int, val who: String, val connection: Connection) {
        val listeners = CopyOnWriteArrayList<ISessionFinishedListener>()
    }

    val guests = MutableStateFlow<List<Guest>>(emptyList())
    val diary = Diary(app, app.scope)

    /** Apps that aren't asked about any more, until SmoothieSSH ends */
    private val trusted = mutableSetOf<String>()
    private var count = 0
    private var bound = 0
    private var closing: Job? = null

    fun trusts(packageName: String) = packageName in trusted

    fun trust(packageName: String) {
        trusted += packageName
    }

    /** It's logged in. From now on it can come back with the number and the key */
    fun enter(connection: Connection, who: String, uid: Int): Guest {
        val key = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val guest = Guest(++count, key, uid, who, connection)
        guests.update { it + guest }
        // So it can be seen, and ended
        SessionService.start(app)
        app.scope.launch {
            connection.state.first { it is Connection.State.Lost }
            leave(guest)
        }
        closeLater()
        return guest
    }

    /** @throws SecurityException if it belongs to another app, or to nobody any more */
    fun guest(id: Int, key: String?, uid: Int): Guest =
        guests.value.find { it.id == id && it.key == key && it.uid == uid } ?: throw SecurityException("There's no such session")

    fun leave(guest: Guest) {
        if (guest !in guests.value) return
        guests.update { it - guest }
        guest.connection.end()
        for (one in guest.listeners) runCatching { one.onSessionFinished() }
    }

    fun run(guest: Guest, command: String, listener: ISessionExecuteListener) {
        diary.write(guest.who, Diary.RAN, guest.connection.host.title, command)
        app.scope.launch(Dispatchers.Default) {
            try {
                listener.onCompleted(guest.connection.run(command, listener::onOutputLine))
            } catch (e: Exception) {
                Log.w(Connection.TAG, "A command of another app", e)
                runCatching { listener.onError(OTHER, e.said().text(app)) }
            }
        }
    }

    /** The services tell if there's still somebody who uses them */
    fun bound(change: Int) {
        bound += change
        closeLater()
    }

    /** Apps come and go while they're used. But if one doesn't come back, nothing should stay open for it */
    private fun closeLater() {
        closing?.cancel()
        if (bound > 0) return
        closing = app.scope.launch {
            delay(PATIENCE)
            guests.value.forEach(::leave)
        }
    }

    private companion object {
        const val PATIENCE = 5 * 60_000L

        /** JuiceSSH has 1 for connections that can't run commands. There are none of those here */
        const val OTHER = 2
    }
}

/** What other apps did here, the newest first */
class Diary(context: Context, private val scope: CoroutineScope) {
    /** @property what one of the words below */
    data class Entry(val time: Long, val who: String, val what: String, val server: String, val command: String)

    private val file = AtomicFile(File(context.filesDir, "other apps"))
    private val writing = Mutex()
    val entries = MutableStateFlow<List<Entry>?>(null)

    init {
        scope.launch(Dispatchers.IO) {
            val before = try {
                if (file.baseFile.exists()) read(String(file.readFully())) else emptyList()
            } catch (e: Exception) {
                Log.w(Connection.TAG, "The diary can't be read", e)
                emptyList()
            }
            entries.update { it.orEmpty() + before }
        }
    }

    fun write(who: String, what: String, server: String, command: String = "") {
        val new = Entry(System.currentTimeMillis(), who, what, server, command.take(LONGEST))
        entries.update { (listOf(new) + it.orEmpty()).take(MOST) }
        scope.launch {
            // One time is enough for several
            writing.withLock {
                withContext(Dispatchers.IO) {
                    val out = file.startWrite()
                    try {
                        out.write(text(entries.value.orEmpty()).toByteArray())
                        file.finishWrite(out)
                    } catch (e: Exception) {
                        file.failWrite(out)
                        Log.w(Connection.TAG, "The diary can't be written", e)
                    }
                }
            }
        }
    }

    companion object {
        const val LOGGED_IN = "logged in"
        const val REFUSED = "refused"
        const val RAN = "ran"
        private const val MOST = 300
        private const val LONGEST = 1000

        fun text(entries: List<Entry>) = JSONArray(
            entries.map { JSONObject().put("time", it.time).put("who", it.who).put("what", it.what).put("server", it.server).put("command", it.command) },
        ).toString()

        fun read(text: String): List<Entry> = JSONArray(text).let { all ->
            (0 until all.length()).map(all::getJSONObject).map {
                Entry(it.getLong("time"), it.getString("who"), it.getString("what"), it.getString("server"), it.getString("command"))
            }
        }
    }
}
