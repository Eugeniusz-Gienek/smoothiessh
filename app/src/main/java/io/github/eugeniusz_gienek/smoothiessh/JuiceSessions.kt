package io.github.eugeniusz_gienek.smoothiessh

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import com.sonelli.juicessh.pluginlibrary.IConnectionPluginService
import com.sonelli.juicessh.pluginlibrary.IPluginService
import com.sonelli.juicessh.pluginlibrary.listeners.ISessionExecuteListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Connections JuiceSSH opens for its plugins. It logs in by itself and doesn't tell how, but it runs commands there.
 * Whatever is done this way, JuiceSSH writes down in its own log.
 *
 * It works like in https://github.com/Sonelli/juicessh-pluginlibrary, which is where the interfaces come from.
 */
class JuiceSessions(private val context: Context, private val scope: CoroutineScope) : AutoCloseable {
    class Session(val id: Int, val key: String)

    private val commands = Door("com.sonelli.juicessh.pluginservice")
    private val connections = Door("com.sonelli.juicessh.connectionpluginservice")

    private inner class Door(action: String) : ServiceConnection {
        private val inside = MutableStateFlow<IBinder?>(null)
        private val service = context.packageManager.resolveService(Intent(action).setPackage(JuiceSsh.app(context)), 0)?.serviceInfo

        fun open() {
            if (service == null) throw Problem(R.string.handover_too_old)
            val open = try {
                context.bindService(Intent().setClassName(service.packageName, service.name), this, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                throw Problem(Said(R.string.juicessh_not_allowed_login), e)
            }
            if (!open) throw Problem(R.string.juicessh_silent)
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            inside.value = binder
        }

        /** Android starts it again and says so */
        override fun onServiceDisconnected(name: ComponentName) {
            inside.value = null
        }

        suspend fun get(): IBinder = withTimeoutOrNull(10_000) { inside.filterNotNull().first() } ?: throw Problem(R.string.juicessh_silent)
    }

    suspend fun open() {
        commands.open()
        connections.open()
        commands.get()
        connections.get()
    }

    override fun close() {
        // Also if it was never open
        for (door in listOf(commands, connections)) runCatching { context.unbindService(door) }
    }

    /** Has to be opened from a page, as JuiceSSH may have to ask something. It ends when JuiceSSH is logged in */
    suspend fun intent(server: String): Intent {
        val service = IConnectionPluginService.Stub.asInterface(connections.get())
        // Only for its log
        withContext(Dispatchers.IO) { service.connect(server) }
        return Intent(Intent.ACTION_VIEW, Uri.parse("ssh://$server"))
            // There may be others who feel responsible for ssh://
            .setPackage(JuiceSsh.app(context))
            .setFlags(Intent.FLAG_ACTIVITY_CLEAR_WHEN_TASK_RESET)
            .putExtra("background", true)
    }

    /** What the page of JuiceSSH left behind, null if it didn't log in */
    fun session(result: Intent?): Session? {
        val key = result?.getStringExtra("session_key") ?: return null
        return Session(result.getIntExtra("session_id", 0), key)
    }

    /**
     * Runs a command and returns what it says.
     *
     * @param isLast if there's nothing to wait for after this line
     */
    suspend fun run(session: Session, command: String, isLast: (String) -> Boolean): List<String> {
        repeat(TRIES - 1) {
            try {
                return once(session, command, isLast)
            } catch (e: Problem) {
                if (e.said.id == R.string.problem_no_answer) throw e
                // It might not be completely there yet
                delay(2_000)
            }
        }
        return once(session, command, isLast)
    }

    private suspend fun once(session: Session, command: String, isLast: (String) -> Boolean): List<String> {
        val service = IPluginService.Stub.asInterface(commands.get())
        val lines = CopyOnWriteArrayList<String>()
        val all = CompletableDeferred<Unit>()
        val end = CompletableDeferred<Unit>()
        val listener = object : ISessionExecuteListener.Stub() {
            override fun onOutputLine(line: String?) {
                lines += line.orEmpty()
                if (isLast(line.orEmpty())) all.complete(Unit)
            }

            override fun onCompleted(returnCode: Int) {
                end.complete(Unit)
            }

            override fun onError(reason: Int, message: String?) {
                end.completeExceptionally(Problem(R.string.problem_other, message?.ifBlank { null } ?: "JuiceSSH: $reason"))
            }
        }
        // Nobody knows if it comes back at once or when the command is done
        scope.launch(Dispatchers.IO) {
            try {
                service.executeCommandOnSession(session.id, session.key, command, listener)
            } catch (e: Exception) {
                end.completeExceptionally(Problem(Said(R.string.juicessh_silent_why, e.message ?: e.javaClass.simpleName), e))
            }
        }
        withTimeoutOrNull(30_000) {
            select {
                all.onAwait { }
                end.onAwait { }
            }
            // The end might be faster than the last lines
            withTimeoutOrNull(1_000) { all.await() }
            true
        } ?: throw Problem(R.string.problem_no_answer)
        return lines
    }

    suspend fun close(session: Session) {
        val service = IConnectionPluginService.Stub.asInterface(connections.get())
        withContext(Dispatchers.IO) { service.disconnect(session.id, session.key) }
    }

    private companion object {
        const val TRIES = 6
    }
}
