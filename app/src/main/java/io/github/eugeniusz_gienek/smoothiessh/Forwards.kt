package io.github.eugeniusz_gienek.smoothiessh

import android.util.Log
import java.net.InetSocketAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.PortForwarder
import org.connectbot.sshlib.SshClient

/** The ports of a connection that lead somewhere else */
class Forwards(private val connection: Connection, private val scope: CoroutineScope) {
    sealed interface State {
        data object Opening : State

        /** @property port the one that was given, if it was 0 */
        data class Open(val port: Int) : State

        data class Failed(val why: Said) : State
    }

    private val mutable = MutableStateFlow<Map<String, State>>(emptyMap())

    /** By the id of what's open or should be. What isn't in there is closed */
    val states: StateFlow<Map<String, State>> = mutable

    /** What somebody wants to have open. It also comes back with the connection */
    private val wanted = LinkedHashMap<String, Forward>()
    private val open = HashMap<String, PortForwarder>()
    private val jobs = HashMap<String, Job>()
    private var begun = false

    /** There's a connection. With the first one, what should always be open is opened */
    fun enter(client: SshClient) {
        if (!begun) connection.host.forwards.filter { it.begin }.forEach { wanted[it.id] = it }
        begun = true
        // What there was belonged to the last connection
        open.clear()
        for (forward in wanted.values) begin(client, forward)
    }

    fun open(forward: Forward) {
        wanted[forward.id] = forward
        begin(connection.client ?: return, forward)
    }

    fun close(forward: Forward) {
        wanted -= forward.id
        val before = jobs.remove(forward.id)
        val one = open.remove(forward.id)
        mutable.update { it - forward.id }
        connection.app.scope.launch(Dispatchers.IO) {
            before?.cancel()
            runCatching { one?.stop() }.onFailure { Log.w(Connection.TAG, "Not closed properly", it) }
        }
    }

    fun lost() {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        val before = open.values.toList()
        open.clear()
        mutable.value = emptyMap()
        // The ones on the phone are still there, and would be in the way of the next ones
        connection.app.scope.launch(Dispatchers.IO) { for (one in before) runCatching { one.stop() } }
    }

    private fun begin(client: SshClient, forward: Forward) {
        val before = jobs[forward.id]
        mutable.update { it + (forward.id to State.Opening) }
        jobs[forward.id] = scope.launch {
            before?.cancel()
            before?.join()
            open.remove(forward.id)?.let { withContext(Dispatchers.IO) { runCatching { it.stop() } } }
            val state = try {
                val new = withContext(Dispatchers.IO) { start(client, forward) }
                if (new == null) {
                    State.Failed(Said(if (forward.way == Forward.Way.THERE) R.string.problem_forward_there else R.string.problem_forward_here, forward.port))
                } else {
                    open[forward.id] = new
                    State.Open(new.boundPort)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "No forwarding", e)
                State.Failed(e.said())
            }
            mutable.update { it + (forward.id to state) }
        }
    }

    private suspend fun start(client: SshClient, forward: Forward): PortForwarder? {
        // A connection that broke may have left it occupied for a moment
        for (attempt in 1..TRIES) {
            val here = InetSocketAddress(if (forward.others) "0.0.0.0" else "127.0.0.1", forward.port)
            val new = when (forward.way) {
                Forward.Way.HERE -> client.localPortForward(here, forward.address, forward.to)
                Forward.Way.THERE -> client.remotePortForward(if (forward.others) "" else "localhost", forward.port, forward.address, forward.to)
                Forward.Way.ANYWHERE -> client.dynamicPortForward(here)
            }
            if (new != null) return new
            if (attempt < TRIES) delay(400)
        }
        return null
    }

    private companion object {
        const val TRIES = 3
    }
}
