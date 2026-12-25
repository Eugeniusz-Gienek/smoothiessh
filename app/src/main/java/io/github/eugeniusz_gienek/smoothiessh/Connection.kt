package io.github.eugeniusz_gienek.smoothiessh

import android.os.Build
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.io.ByteArrayOutputStream
import java.security.KeyPair

/** All connections that are open, or were and may come back */
class Connections(private val app: App) {
    private val state = MutableStateFlow<List<Connection>>(emptyList())
    val list: StateFlow<List<Connection>> = state

    fun find(id: String?) = state.value.find { it.host.id == id }

    /** The connection to this server: the one there is, or a new one */
    fun open(host: Host): Connection {
        find(host.id)?.let {
            if (it.state.value is Connection.State.Lost) {
                it.host = host
                it.connect()
            }
            return it
        }
        val connection = Connection(app, host)
        state.update { it + connection }
        SessionService.start(app)
        connection.connect()
        return connection
    }

    fun close(connection: Connection) {
        state.update { it - connection }
        connection.end()
    }
}

/**
 * One login on a server, with the terminals and the file manager that share it.
 *
 * @param quiet if it's for another app, that has no use for a terminal
 */
class Connection(val app: App, host: Host, private val quiet: Boolean = false) {
    var host = host
        internal set

    sealed interface State {
        data object Connecting : State

        data object Connected : State

        data class Lost(val why: Said) : State
    }

    private val scope = CoroutineScope(SupervisorJob(app.scope.coroutineContext.job) + Dispatchers.Main.immediate)
    private var login: Job? = null

    /** null while there's no connection */
    @Volatile
    var client: SshClient? = null
        private set

    val state = MutableStateFlow<State>(State.Connecting)
    val question = MutableStateFlow<Question?>(null)
    val tabs = MutableStateFlow<List<Tab>>(emptyList())
    val tab = MutableStateFlow<Tab?>(null)
    val files = Files(this)
    val transfers = Transfers(this, scope)
    val browser = Browser(this, scope)

    /** Only one terminal is opened at a time, so it's clear which process on the server belongs to it */
    val opening = Mutex()
    private var count = 0

    fun connect() {
        if (login?.isActive == true) return
        state.value = State.Connecting
        login = scope.launch {
            try {
                val client = login()
                this@Connection.client = client
                state.value = State.Connected
                if (quiet) return@launch
                if (tabs.value.isEmpty()) open() else tabs.value.forEach { it.start(client) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No connection", e)
                state.value = State.Lost(e.said())
            }
        }
    }

    /** A new terminal, in this folder or where the server puts it */
    fun open(folder: String? = null): Tab? {
        val client = client ?: return null
        val new = Tab(this, scope, ++count, folder)
        tabs.update { it + new }
        tab.value = new
        new.start(client)
        return new
    }

    /** The last one takes the connection with it */
    fun close(tab: Tab) {
        val all = tabs.value
        val place = all.indexOf(tab)
        if (place < 0) return
        val rest = all - tab
        if (rest.isEmpty()) {
            app.connections.close(this)
            return
        }
        if (this.tab.value == tab) this.tab.value = rest[minOf(place, rest.size - 1)]
        tabs.value = rest
        tab.end()
    }

    /** Runs a command next to the terminals and returns what it says, or null if the server doesn't want that */
    suspend fun run(command: String): String? = withContext(Dispatchers.Default) {
        val client = client ?: return@withContext null
        withTimeoutOrNull(5_000) {
            val session = client.openSession() ?: return@withTimeoutOrNull null
            try {
                if (!session.requestExec(command)) return@withTimeoutOrNull null
                val said = ByteArrayOutputStream()
                val errors = launch { drain(session.stderr) }
                for (part in session.stdout) said.write(part)
                errors.join()
                said.toString("UTF-8")
            } finally {
                session.close()
            }
        }
    }

    /**
     * For another app: it gets every line as soon as it's there, and there's no hurry.
     *
     * @return how the command ended, or -1 if the server doesn't say
     */
    suspend fun run(command: String, line: (String) -> Unit): Int = withContext(Dispatchers.Default) {
        val session = (client ?: throw Problem(R.string.problem_lost)).openSession() ?: throw Problem(R.string.problem_server_refused)
        try {
            if (!session.requestExec(command)) throw Problem(R.string.problem_server_refused)
            val errors = launch { drain(session.stderr) }
            val lines = Lines(line)
            for (part in session.stdout) lines.add(part)
            lines.end()
            errors.join()
            (withTimeoutOrNull(2_000) { session.exitInfo.await() } as? SessionExit.Status)?.code?.toInt() ?: -1
        } finally {
            session.close()
        }
    }

    private suspend fun drain(channel: ReceiveChannel<ByteArray>) {
        while (channel.receiveCatching().isSuccess) {
            // Nobody wants to know
        }
    }

    /** The processes of all the terminals on the server */
    suspend fun terminals(): Set<Int>? = run(Where.terminals())?.let(Where::readTerminals)

    fun end() {
        val tabs = tabs.value
        this.tabs.value = emptyList()
        tab.value = null
        login?.cancel()
        val client = client
        this.client = null
        app.scope.launch {
            tabs.forEach { it.end() }
            withContext(Dispatchers.Default) { runCatching { client?.disconnect() } }
            scope.cancel()
        }
    }

    /** Can be told by several at once, only the first one counts */
    internal fun lost(client: SshClient, cause: Throwable?) {
        if (this.client !== client) return
        Log.i(TAG, "Connection lost", cause)
        this.client = null
        state.value = State.Lost(Said(R.string.problem_lost))
        app.scope.launch(Dispatchers.Default) { runCatching { client.disconnect() } }
    }

    private suspend fun login(): SshClient {
        val saved = app.store.ready()
        app.ready.await()
        val server = Known.name(host.address, host.port)
        val known = saved.known.filter { it.server == server }
        val answered = CompletableDeferred<Unit>()
        val client = client(host, known) {
            answered.complete(Unit)
            isRight(server, it)
        }
        var fine = false
        try {
            val attempt = scope.async(Dispatchers.IO) { client.connect() }
            val inTime = withTimeoutOrNull(20_000) {
                select {
                    attempt.onJoin { }
                    answered.onAwait { }
                }
                true
            }
            if (inTime == null) {
                attempt.cancel()
                throw Problem(R.string.problem_no_answer)
            }
            check(attempt.await())
            if (host.agent) client.enableAgentForwarding(Agent(app))
            // Before anything else, not to miss it
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                client.disconnectedFlow.collect { lost(client, it) }
            }
            authenticate(client)
            fine = true
            return client
        } finally {
            if (!fine) withContext(NonCancellable + Dispatchers.Default) { runCatching { client.disconnect() } }
        }
    }

    private suspend fun isRight(server: String, key: PublicKey): Boolean {
        val encoded = Base64.encodeToString(key.encoded, Base64.NO_WRAP)
        val known = app.store.ready().known.filter { it.server == server }
        if (known.any { it.key == encoded }) return true
        val before = known.firstOrNull()?.let { KeyFingerprint.sha256(Base64.decode(it.key, Base64.NO_WRAP)) }
        val fine = ask(Question.Server(host.title, key.type, KeyFingerprint.sha256(key.encoded), before)) { it.answer.await() }
        if (fine) app.store.trust(Known(server, key.type, encoded))
        return fine
    }

    private suspend fun <Q : Question, A> ask(question: Q, answer: suspend (Q) -> A): A {
        this.question.value = question
        try {
            return answer(question)
        } finally {
            this.question.value = null
        }
    }

    private suspend fun authenticate(client: SshClient) {
        val pair = app.store.key(host.key)?.let { unlock(it) }
        var password = host.password
        var asked: String? = null
        for (attempt in 1..TRIES) {
            // null if somebody said "Cancel"
            var given = false
            val handler = object : AuthHandler {
                override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = listOfNotNull(pair?.let(SshSigning::encodePublicKey))

                override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray? =
                    pair?.let { SshSigning.signWithKeyPair(key.algorithmName, it, dataToSign) }

                override suspend fun onKeyboardInteractivePrompt(
                    name: String,
                    instruction: String,
                    prompts: List<KeyboardInteractiveCallback.Prompt>,
                ): List<String> = prompts.map { prompt ->
                    // Usually it's nothing but the password, asked for in another way. If there's more, it's a code or so
                    if (!prompt.echo && prompts.size == 1 && !given) {
                        secret()
                    } else {
                        ask(
                            Question.Secret(Said(R.string.login_to, host.title), Said(R.string.as_it_is, prompt.text.trim().ifEmpty { instruction }), prompt.echo, keep = false, wrong = false),
                        ) { it.answer.await() }?.text ?: throw Problem(R.string.problem_cancelled)
                    }
                }

                override suspend fun onPasswordNeeded(): String = secret()

                private suspend fun secret(): String {
                    given = true
                    password?.let {
                        password = null
                        return it
                    }
                    val answer = ask(
                        Question.Secret(
                            Said(R.string.login_to, host.title), Said(R.string.password_of, host.user),
                            shown = false, keep = true, wrong = attempt > 1,
                        ),
                    ) { it.answer.await() } ?: throw Problem(R.string.problem_cancelled)
                    asked = answer.text.takeIf { answer.keep }
                    return answer.text
                }
            }
            when (val result = withContext(Dispatchers.Default) { client.authenticate(host.user, handler) }) {
                is AuthResult.Success -> {
                    asked?.let { new -> app.store.host(host.id)?.let { app.store.put(it.copy(password = new)) } }
                    return
                }
                is AuthResult.Failure -> if (!given) {
                    throw Problem(if (pair == null) R.string.problem_wants_key else R.string.problem_key_refused)
                }
                is AuthResult.Error -> throw result.cause as? Problem ?: Problem(R.string.problem_other, result.message)
            }
        }
        throw Problem(R.string.problem_wrong_password)
    }

    /** The key itself, if necessary with the passphrase asked for */
    private suspend fun unlock(key: Key): KeyPair {
        var passphrase = key.passphrase
        var wrong = false
        while (true) {
            var keep = false
            if (key.locked && passphrase == null) {
                val answer = ask(
                    Question.Secret(Said(R.string.login_to, host.title), Said(R.string.passphrase_of, key.name), shown = false, keep = true, wrong = wrong),
                ) { it.answer.await() } ?: throw Problem(R.string.problem_cancelled)
                passphrase = answer.text
                keep = answer.keep
            }
            try {
                val pair = withContext(Dispatchers.Default) { SshKeys.decodePemPrivateKey(key.private, passphrase) }
                if (keep) app.store.put(key.copy(passphrase = passphrase))
                return pair
            } catch (e: Exception) {
                if (!key.locked) throw Problem(Said(R.string.problem_key_unreadable), e)
                passphrase = null
                wrong = true
            }
        }
    }

    companion object {
        const val TAG = "SmoothieSSH"
        private const val TRIES = 3

        /** @param isRight if this is the key this server should have */
        fun client(to: Host, known: List<Known>, isRight: suspend (PublicKey) -> Boolean) = SshClient(
            SshClientConfig {
                host = to.address
                port = to.port
                clientVersion = "SSH-2.0-SmoothieSSH_" + BuildConfig.VERSION_NAME
                hostKeyVerifier = object : HostKeyVerifier {
                    override suspend fun verify(key: PublicKey): Boolean = isRight(key)
                }
                // Servers have several keys. The kind that's known already comes first, or it would look like another one
                hostKeyAlgorithms = knownFirst(hostKeyAlgorithms, known.map { it.type }.toSet())
                // Android 8 doesn't know this one yet. The library offers it anyway, and then nothing works with it
                if (Build.VERSION.SDK_INT < 28) encryptionAlgorithms = encryptionAlgorithms.split(',').filterNot { it.startsWith("chacha20") }.joinToString(",")
                // Some smaller servers don't have the newer ones
                macAlgorithms = "$macAlgorithms,hmac-sha2-256,hmac-sha2-512"
                autoDisconnectOnLastChannelClose = false
                // Somebody might want to compare the fingerprint first
                handshakeTimeoutMs = 0
                keepAliveIntervalMs = 30_000
            },
        )

        /** @throws Problem if there's no connection */
        fun check(result: ConnectResult) = when (result) {
            is ConnectResult.Success -> Unit
            is ConnectResult.HostKeyRejected -> throw Problem(R.string.problem_not_trusted)
            is ConnectResult.AlgorithmMismatch -> throw Problem(R.string.problem_nothing_in_common, result.message)
            is ConnectResult.TransportError -> throw Problem(result.cause.said(), result.cause)
            is ConnectResult.ProtocolError -> throw Problem(R.string.problem_other, result.message)
        }

        /** RSA keys go by several names when it's about the way they sign */
        fun knownFirst(algorithms: String, types: Set<String>): String {
            val (known, others) = algorithms.split(',').partition { (if (it.startsWith("rsa-sha2-")) "ssh-rsa" else it) in types }
            return (known + others).joinToString(",")
        }
    }
}
