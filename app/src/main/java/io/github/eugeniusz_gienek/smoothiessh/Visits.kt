package io.github.eugeniusz_gienek.smoothiessh

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Connections for the files another app wants to have, see [Shelf]. If there's one on the screen already, it's that one.
 * Otherwise it logs in by itself, and stays for a while in case there's more to do.
 */
class Visits(private val app: App) {
    private class Visit(val connection: Connection, val files: ServerFiles) {
        var leaving: Job? = null
        var busy = 0
        var used = 0L
    }

    private val all = HashMap<String, Visit>()

    /** For each server: whoever comes second waits until the first one is logged in, and goes along */
    private val doors = HashMap<String, Mutex>()

    /** @throws Problem if there's no way to get there without asking somebody */
    suspend fun <T> files(id: String, what: suspend (Files) -> T): T {
        if (id == Phone.ID) return what(app.phoneFiles)
        val visit = withContext(Dispatchers.Main) {
            doors.getOrPut(id, ::Mutex).withLock {
                enter(id).also {
                    it.busy++
                    it.leaving?.cancel()
                }
            }
        }
        try {
            return what(visit.files)
        } finally {
            app.scope.launch {
                visit.busy--
                visit.used = SystemClock.elapsedRealtime()
                if (visit.busy == 0) leaveLater(id, visit)
            }
        }
    }

    private suspend fun enter(id: String): Visit {
        app.store.ready()
        val host = app.store.host(id)?.takeIf { it.kind.ssh } ?: throw Problem(R.string.problem_server_gone)
        val open = app.connections.find(id)?.takeIf { it.client != null }
        all[id]?.let { before ->
            // Whatever somebody has changed about the server counts from now on
            val right = if (before.connection.quiet) before.connection.host == host else before.connection === open
            // Android stops everything in an app that isn't used for a moment, so nobody noticed if it's gone in the meantime
            val idle = before.busy == 0 && SystemClock.elapsedRealtime() - before.used > IDLE
            if (right && before.connection.client != null && (!idle || before.connection.answers())) return before
            all -= id
            if (before.busy == 0) leave(before)
        }
        if (open != null) return Visit(open, ServerFiles(open)).also { all[id] = it }
        val connection = Connection(app, host, quiet = true)
        try {
            connection.connect()
            val (state, question) = combine(connection.state, connection.question) { state, question -> state to question }
                .first { (state, question) -> question != null || state !is Connection.State.Connecting }
            // Nobody is there who could answer
            if (question != null) throw Problem(R.string.problem_connect_once)
            if (state is Connection.State.Lost) throw Problem(state.why, passing = state.passing)
        } catch (e: Throwable) {
            connection.end()
            throw e
        }
        return Visit(connection, ServerFiles(connection)).also { all[id] = it }
    }

    private fun leave(visit: Visit) {
        visit.leaving?.cancel()
        // The other one belongs to somebody
        if (visit.connection.quiet) visit.connection.end()
    }

    private fun leaveLater(id: String, visit: Visit) {
        visit.leaving?.cancel()
        // There's a better one already
        if (all[id] !== visit) return leave(visit)
        visit.leaving = app.scope.launch {
            delay(PATIENCE)
            if (visit.busy == 0 && all[id] === visit) {
                all -= id
                if (visit.connection.quiet) visit.connection.end()
            }
        }
    }

    private companion object {
        const val PATIENCE = 3 * 60_000L
        const val IDLE = 15_000L
    }
}
