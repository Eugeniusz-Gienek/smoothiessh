package io.github.eugeniusz_gienek.smoothiessh

import android.content.Intent
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.util.concurrent.atomic.AtomicBoolean

/**
 * JuiceSSH never says how it logs in, but it does log in when it's asked to. So it opens the door once more on every
 * server, and a key of SmoothieSSH is left there for the next time.
 */
class Handover(private val app: App) {
    sealed interface Step {
        data object Waiting : Step

        data class Working(val what: Said) : Step

        /** @property but null if SmoothieSSH could log in with the key, or why it couldn't */
        data class Done(val but: Said?) : Step

        data class Failed(val why: Said) : Step
    }

    data class One(val server: JuiceSsh.Server, val step: Step = Step.Waiting)

    /** A page of JuiceSSH that a page of ours has to open, as it only gives its answer to a page */
    class Opening(val intent: Intent) {
        /** What it left behind, null if it didn't log in */
        val result = CompletableDeferred<Intent?>()
        private val taken = AtomicBoolean()

        /** True only once, or it would be opened again when the phone is turned */
        fun take() = !taken.getAndSet(true)
    }

    val all = MutableStateFlow<List<One>>(emptyList())
    val running = MutableStateFlow(false)
    val problem = MutableStateFlow<Said?>(null)
    val opening = MutableStateFlow<Opening?>(null)
    private var work: Job? = null

    fun choose(servers: List<JuiceSsh.Server>) {
        stop()
        problem.value = null
        all.value = servers.map { One(it) }
    }

    /** Everything that isn't done yet */
    fun start(key: Key) {
        if (work?.isActive == true) return
        running.value = true
        problem.value = null
        // Not at once, but when it's known which one this is
        work = app.scope.launch(Dispatchers.Main) {
            try {
                app.store.ready()
                if (app.store.key(key.id) == null) app.store.put(key)
                val open = all.value.filter { it.step !is Step.Done }.map { it.server }
                all.update { all -> all.map { if (it.step is Step.Failed) it.copy(step = Step.Waiting) else it } }
                JuiceSessions(app, app.scope).use { sessions ->
                    sessions.open()
                    for (server in open) {
                        val step = try {
                            one(sessions, server, key)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(Connection.TAG, "No key on a server", e)
                            Step.Failed(e.said())
                        }
                        set(server, step)
                        // Enough time to say "Stop", before JuiceSSH is in front of everything again
                        if (step is Step.Failed && server != open.last()) delay(3_000)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "JuiceSSH", e)
                problem.value = e.said()
            } finally {
                // There may be a new one already
                if (work === currentCoroutineContext().job) finished()
            }
        }
    }

    /** What's done stays as it is */
    fun stop() {
        work?.cancel()
        work = null
        finished()
    }

    private fun finished() {
        running.value = false
        opening.value = null
        all.update { all -> all.map { if (it.step is Step.Working) it.copy(step = Step.Waiting) else it } }
    }

    private fun set(server: JuiceSsh.Server, step: Step) = all.update { all -> all.map { if (it.server.id == server.id) it.copy(step = step) else it } }

    private suspend fun one(sessions: JuiceSessions, server: JuiceSsh.Server, key: Key): Step {
        set(server, Step.Working(Said(R.string.handover_login)))
        val page = Opening(sessions.intent(server.id))
        opening.value = page
        val session = sessions.session(page.result.await())
        opening.value = null
        if (session == null) return Step.Failed(Said(R.string.handover_no_login))
        val answer = try {
            set(server, Step.Working(Said(R.string.handover_adding)))
            Authorize.read(sessions.run(session, Authorize.command(key), Authorize::isLast))
        } finally {
            withContext(NonCancellable) { runCatching { sessions.close(session) } }
        }
        if (!answer.there) return Step.Failed(if (answer.others.isEmpty()) Said(R.string.handover_silent) else Said(R.string.handover_refused, answer.others))
        val host = server.host(answer.user, null, key.id)
        app.store.add(mapOf(host to server.groups))
        set(server, Step.Working(Said(R.string.handover_trying)))
        return Step.Done(
            try {
                attempt(host, key, answer.servers)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "The key is there, but", e)
                e.said()
            },
        )
    }

    /**
     * Logs in with nothing but the key.
     *
     * @param shown the keys of the server. JuiceSSH knows this server already, and these were read on it. So if one of
     * them is shown now, it's the same server, and nobody has to compare fingerprints
     */
    private suspend fun attempt(host: Host, key: Key, shown: List<String>) {
        if (key.locked && key.passphrase == null) throw Problem(R.string.handover_locked)
        app.ready.await()
        val pair = withContext(Dispatchers.Default) { SshKeys.decodePemPrivateKey(key.private, key.passphrase) }
        val server = Known.name(host.address, host.port)
        val known = app.store.ready().known.filter { it.server == server }
        val right = if (known.isEmpty()) shown else known.map { it.key }
        val client = Connection.client(host, known) {
            val encoded = Base64.encodeToString(it.encoded, Base64.NO_WRAP)
            val fine = encoded in right
            if (fine && known.isEmpty()) app.store.trust(Known(server, it.type, encoded))
            fine
        }
        val handler = object : AuthHandler {
            override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = listOf(SshSigning.encodePublicKey(pair))

            override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray? =
                SshSigning.signWithKeyPair(key.algorithmName, pair, dataToSign)

            override suspend fun onKeyboardInteractivePrompt(name: String, instruction: String, prompts: List<KeyboardInteractiveCallback.Prompt>): List<String> =
                throw Problem(R.string.handover_not_enough)

            override suspend fun onPasswordNeeded(): String = throw Problem(R.string.handover_not_enough)
        }
        // Not everything in there can be interrupted
        val login = app.scope.async(Dispatchers.IO) {
            when (val result = client.connect()) {
                is ConnectResult.HostKeyRejected -> throw Problem(R.string.handover_stranger)
                else -> Connection.check(result)
            }
            when (val result = client.authenticate(host.user, handler)) {
                is AuthResult.Success -> Unit
                is AuthResult.Failure -> throw Problem(R.string.handover_not_enough)
                is AuthResult.Error -> throw result.cause as? Problem ?: Problem(R.string.problem_other, result.message)
            }
        }
        try {
            withTimeoutOrNull(25_000) { login.await() } ?: throw Problem(R.string.problem_no_answer)
        } finally {
            login.cancel()
            withContext(NonCancellable + Dispatchers.Default) { runCatching { client.disconnect() } }
        }
    }
}
