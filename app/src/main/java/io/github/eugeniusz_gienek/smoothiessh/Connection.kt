package io.github.eugeniusz_gienek.smoothiessh

import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.security.KeyPair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.PingResult
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning

/** All connections that are open, or were and may come back */
class Connections(private val app: App) {
    private val state = MutableStateFlow<List<Connection>>(emptyList())
    val list: StateFlow<List<Connection>> = state

    /** Counts whenever somebody looks at one of them */
    val looks = MutableStateFlow(0)

    fun look(connection: Connection) {
        connection.look = looks.value + 1
        looks.value = connection.look
    }

    /** The one somebody has looked at last comes first */
    val recent get() = state.value.sortedByDescending { it.look }

    fun find(id: String?) = state.value.find { it.host.id == id }

    /** The connection to this server: the one there is, or a new one */
    /** @param snippet what to run there, in a new terminal */
    fun open(host: Host, snippet: Snippet? = null): Connection {
        find(host.id)?.let {
            if (it.host.kind != host.kind) {
                // It's something else altogether now
                close(it)
                return@let
            }
            if (snippet != null) {
                if (it.works) {
                    it.open(then = snippet)
                    return it
                }
                it.then = snippet
            }
            when (it.state.value) {
                is Connection.State.Lost -> it.connect(host)
                is Connection.State.Returning -> if (it.host == host) it.hurry() else it.connect(host)
                else -> Unit
            }
            return it
        }
        val connection = Connection(app, host)
        connection.then = snippet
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
 * Not all of them have SSH: the terminals of the phone itself need no connection, and with Telnet each has its own one.
 * With Mosh there is one, but its terminals don't care if it's gone for a while.
 *
 * @param quiet if it's for another app, that has no use for a terminal
 */
class Connection(val app: App, host: Host, val quiet: Boolean = false) {
    var host = host
        internal set

    sealed interface State {
        data object Connecting : State

        data object Connected : State

        /** It broke, and comes back by itself as soon as that's possible */
        data class Returning(val why: Said) : State

        /** @property passing if it's worth to try it again later, without anybody doing something about it */
        data class Lost(val why: Said, val passing: Boolean = true) : State
    }

    private val scope = CoroutineScope(SupervisorJob(app.scope.coroutineContext.job) + Dispatchers.Main.immediate)
    private var login: Job? = null

    /** Tells when the server hangs up */
    private var listening: Job? = null

    /** Looks if the server is still there */
    private var watching: Job? = null

    /** null while there's no connection */
    @Volatile
    var client: SshClient? = null
        private set

    val state = MutableStateFlow<State>(State.Connecting)
    val question = MutableStateFlow<Question?>(null)
    val tabs = MutableStateFlow<List<Tab>>(emptyList())
    val tab = MutableStateFlow<Tab?>(null)

    /** The higher, the later somebody has looked at it */
    var look = 0

    /** The terminal whose bell has rung while nobody was looking */
    var rang: Tab? = null

    /** If there's somebody who could answer a question */
    val watched = MutableStateFlow(false)
    val sudo = Sudo(this)
    val files: Files = if (host.kind == Kind.PHONE) PhoneFiles(app.phone) else ServerFiles(this)
    val forwards = Forwards(this, scope)

    // For those who always work with the same rights, whatever the file manager does in the meantime
    private val asUser by lazy { ServerFiles(this) }
    private val asRoot by lazy { ServerFiles(this) }

    /** The files, as root or not. If they're shared with the file manager, nothing new has to be opened */
    suspend fun files(root: Boolean): Files {
        val own = files as? ServerFiles ?: return files
        if (own.root == root) return own
        return if (root) asRoot.also { if (!it.root) it.become(true) } else asUser
    }

    /** While there are terminals that go on without this connection */
    val apart = MutableStateFlow(false)

    /** If there's something to lose: it's connected, or tries to be again */
    val there get() = state.value.let { it is State.Connected || it is State.Returning } || apart.value

    /** If something can be done with it: files, or another terminal */
    val works get() = client != null || (!host.kind.ssh && state.value is State.Connected)
    val transfers = Transfers(this, scope)
    val browser = Browser(this, scope)

    /** Only one terminal is opened at a time, so it's clear which process on the server belongs to it */
    val opening = Mutex()
    private var count = 0

    /** What to run as soon as it's connected */
    var then: Snippet? = null

    /** What somebody typed in to log in here. As long as the connection is open, it isn't asked for again */
    var password: String? = null
        get() = field ?: host.password
        private set
    private var unlocked: Pair<Key, KeyPair>? = null

    /** While it's logging in without anybody having asked for that */
    private var byItself = false

    /** This time there was a question, and that there was nobody to answer it */
    private var asked = false
    private var unanswered = false

    /** When the last question went away, and since when it's trying to come back, 0 while it only waits */
    private var answeredAt = 0L
    private var trying = 0L

    /** Since when it's connected, and how often it broke right after that */
    private var since = 0L
    private var network = 0
    private var brief = 0
    private val hurry = Channel<Unit>(Channel.CONFLATED)

    /** When there was the last sign of life */
    @Volatile
    private var heard = 0L

    /** When somebody has typed something */
    private val typed = Channel<Long>(Channel.CONFLATED)

    /** Because somebody wants to */
    fun connect(to: Host = host) {
        if (state.value is State.Connecting && login?.isActive == true) return
        if (to.password != host.password) password = null
        host = to
        login?.cancel()
        brief = 0
        state.value = State.Connecting
        login = scope.launch {
            try {
                when (host.kind) {
                    Kind.PHONE -> arrive(null)
                    Kind.TELNET -> arrive(telnet())
                    else -> enter(login(byItself = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No connection", e)
                // Nobody expects that any more when it works some other time
                then = null
                state.value = State.Lost(e.said(), (e as? Problem)?.passing != false)
            }
        }
    }

    /** Don't wait any longer until the next try, or for one that doesn't get anywhere */
    fun hurry() {
        val now = state.value
        if (now is State.Returning && trying > 0 && SystemClock.uptimeMillis() - trying > 3_000 && question.value == null) comeBack(now.why) else hurry.trySend(Unit)
    }

    /** Something came from the server */
    fun heard() {
        heard = SystemClock.uptimeMillis()
    }

    /** Something was sent that usually gets an answer */
    fun typed() {
        typed.trySend(SystemClock.uptimeMillis())
    }

    private fun enter(client: SshClient) {
        this.client = client
        since = SystemClock.elapsedRealtime()
        network = app.network.changes.value
        state.value = State.Connected
        if (listening?.isActive != true) {
            // It has hung up already
            lost(client, null)
            return
        }
        if (quiet) return
        watching = scope.launch { watch(client) }
        forwards.enter(client)
        begin { tabs.value.forEach { if (!it.apart.value) it.start(client) } }
    }

    /**
     * There's no connection that all terminals share.
     *
     * @param line the one for the first terminal that has none
     */
    private fun arrive(line: Line?) {
        state.value = State.Connected
        val waiting = tabs.value.filter { !it.alive }
        begin(line) {
            waiting.forEachIndexed { i, tab -> tab.start(null, line.takeIf { i == 0 }) }
            if (waiting.isEmpty()) line?.close()
        }
    }

    /** The first terminal, or those that were there already. And what somebody wants to have run in one */
    private fun begin(line: Line? = null, again: () -> Unit) {
        val then = then
        this.then = null
        if (tabs.value.isNotEmpty()) {
            again()
            if (then != null) open(then = then)
        } else if (then != null && !host.start.isNullOrBlank()) {
            // With tmux, there can be anything in the first one, like an editor
            open(first = true, line = line)
            open(then = then)
        } else {
            open(first = true, line = line, then = then)
        }
    }

    /** A new connection for a terminal */
    suspend fun telnet(): TelnetLine {
        var line: TelnetLine? = null
        try {
            withContext(Dispatchers.IO) { line = TelnetLine.open(host.address, host.port, host.terminal ?: app.settings.terminal) }
            return line!!
        } catch (e: CancellationException) {
            line?.close()
            throw e
        }
    }

    /** Without SSH, the terminals notice that themselves. The first one that does tells it for all of them */
    fun broke(why: Said) {
        if (!host.kind.ssh && state.value is State.Connected) state.value = State.Lost(why)
    }

    /** Starts Mosh on the server. Returns what that says */
    suspend fun mosh(client: SshClient, folder: String?): String = withContext(Dispatchers.Default) {
        val said = StringBuffer()
        withTimeoutOrNull(20_000) {
            val session = client.openSession() ?: return@withTimeoutOrNull
            try {
                if (!session.requestExec(Mosh.command(host.mosh, host.moshPorts, folder))) return@withTimeoutOrNull
                val errors = launch { for (part in session.stderr) said.append(String(part)) }
                for (part in session.stdout) {
                    said.append(String(part))
                    // It closes everything itself after that. But if it doesn't, it's nobody's business any more
                    if (Mosh.read(said.toString())?.process != null) break
                }
                withTimeoutOrNull(1_000) { errors.join() }
                errors.cancel()
            } finally {
                session.close()
            }
        }
        said.toString()
    }

    /**
     * After it broke. It keeps on trying, less and less often. It doesn't wait if the phone gets into another network or if
     * somebody comes to look, and if nobody looks for long, only these two count.
     */
    private fun comeBack(why: Said) {
        state.value = State.Returning(why)
        login?.cancel()
        trying = 0
        login = scope.launch {
            var tries = brief
            while (true) {
                if (tries > 0 && pause(tries)) tries = 0
                tries++
                val before = app.network.changes.value
                trying = SystemClock.uptimeMillis()
                try {
                    // Somebody may have changed something about it in the meantime
                    app.store.host(host.id)?.let { host = it.copy(kind = host.kind) }
                    enter(login(byItself = true))
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.i(TAG, "Not back yet", e)
                    trying = 0
                    if (unanswered) {
                        watched.first { it }
                        tries = 0
                        continue
                    }
                    if (asked || (e is Problem && !e.passing)) {
                        then = null
                        state.value = State.Lost(e.said())
                        return@launch
                    }
                    state.value = State.Returning(e.said())
                    if (app.network.changes.value != before) tries = 0
                }
            }
        }
    }

    /** @return true if there's a reason to try again before the time is over */
    private suspend fun pause(tries: Int): Boolean {
        val time = if (tries > PATIENCE && !watched.value) Long.MAX_VALUE else PAUSES[minOf(tries, PAUSES.size) - 1] * 1000L
        return withTimeoutOrNull(time) { merge(news(), hurry.receiveAsFlow()).first() } != null
    }

    /** When the phone is in another network than now, or somebody comes to look */
    private fun news() = merge(app.network.changes.drop(1), watched.drop(1).filter { it })

    /** When somebody types and nothing comes back. That can be fine, but nobody should wait for long to find out */
    private fun silence() = typed.receiveAsFlow().filter {
        delay(4_000)
        heard < it
    }

    /** A server that's gone doesn't say goodbye, and a network that's gone doesn't either */
    private suspend fun watch(client: SshClient) {
        while (true) {
            val soon = withTimeoutOrNull(BEAT) { merge(news(), silence()).first() } != null
            if (!isThere(client, if (soon) 10_000 else 30_000)) {
                Log.i(TAG, "No answer any more")
                lost(client, null)
                return
            }
        }
    }

    /** For a connection nobody has looked after for a while */
    suspend fun answers(): Boolean = client?.let { isThere(it, 5_000) } == true

    /** With a lot on its way, the answer can take a while. But then something else arrives in the meantime */
    private suspend fun isThere(client: SshClient, patience: Long): Boolean {
        val answer = scope.async(Dispatchers.Default) {
            try {
                when (client.ping()) {
                    is PingResult.Success -> true
                    // Older ones don't know that. It doesn't matter if they really open something, only that they answer
                    is PingResult.NotSupported -> {
                        client.openSession()?.close()
                        true
                    }
                    else -> false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "Not there", e)
                false
            }
        }
        try {
            while (true) {
                val before = heard
                withTimeoutOrNull(patience) { answer.await() }?.let { return it }
                if (heard == before) return false
            }
        } finally {
            answer.cancel()
        }
    }

    /**
     * A new terminal, in this folder or where the server puts it.
     *
     * @param first if it's the one that comes with the connection
     */
    fun open(folder: String? = null, first: Boolean = false, line: Line? = null, then: Snippet? = null): Tab? {
        if (!works) return null
        val new = Tab(this, scope, ++count, folder, first, then)
        tabs.update { it + new }
        tab.value = new
        new.start(client, line)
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

    /** What's going on in these terminals. A server that takes too long is one that doesn't tell */
    suspend fun busy(tabs: List<Tab>): Map<Tab, Busy.Answer> {
        if (tabs.none { it.alive }) return emptyMap()
        val all = try {
            if (host.kind == Kind.PHONE) withContext(Dispatchers.IO) { Busy.here() } else withTimeoutOrNull(3_000) { run(Busy.list()) }?.let(Busy::read)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "Nobody knows what's running", e)
            null
        }
        return tabs.associateWith { it.busy(all) }
    }

    /** What this process has started, if there's exactly one */
    suspend fun child(process: Int): Int? {
        for (pause in listOf(200L, 800L, 2_000L)) {
            delay(pause)
            run(Where.children(process))?.let(Where::readTerminals)?.singleOrNull()?.let { return it }
        }
        return null
    }

    /** The processes of all the terminals on the server */
    suspend fun terminals(): Set<Int>? = run(Where.terminals())?.let(Where::readTerminals)

    fun end() {
        val tabs = tabs.value
        this.tabs.value = emptyList()
        tab.value = null
        login?.cancel()
        watching?.cancel()
        listening?.cancel()
        password = null
        unlocked = null
        sudo.forget()
        forwards.lost()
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
        watching?.cancel()
        listening?.cancel()
        forwards.lost()
        app.scope.launch(Dispatchers.Default) { runCatching { client.disconnect() } }
        val why = Said(R.string.problem_lost)
        // On a train, the server can't do anything about it. But one that throws everybody out doesn't get any better by trying
        brief = if (SystemClock.elapsedRealtime() - since < STEADY && app.network.changes.value == network) brief + 1 else 0
        if (quiet || !app.settings.reconnect || brief > BRIEF) state.value = State.Lost(why) else comeBack(why)
    }

    /** @param byItself if nobody asked for it, so there may be nobody who could answer a question */
    private suspend fun login(byItself: Boolean): SshClient {
        this.byItself = byItself
        asked = false
        unanswered = false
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
        var ears: Job? = null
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
                throw Problem(Said(R.string.problem_no_answer), passing = true)
            }
            check(patiently(attempt))
            if (host.agent) client.enableAgentForwarding(Agent(app))
            // Before anything else, not to miss it
            ears = scope.launch(start = CoroutineStart.UNDISPATCHED) { lost(client, client.disconnectedFlow.first()) }
            listening = ears
            patiently(scope.async { authenticate(client) })
            fine = true
            return client
        } finally {
            if (!fine) {
                ears?.cancel()
                withContext(NonCancellable + Dispatchers.Default) { runCatching { client.disconnect() } }
            }
        }
    }

    /** The network can also go away in the middle of it. But whoever has to answer a question has all the time there is */
    private suspend fun <T> patiently(work: Deferred<T>): T {
        val begin = SystemClock.uptimeMillis()
        try {
            while (true) {
                withTimeoutOrNull(1_000) { work.join() }
                if (work.isCompleted) return work.await()
                if (question.value == null && SystemClock.uptimeMillis() - maxOf(begin, answeredAt) > STUCK) {
                    throw Problem(Said(R.string.problem_no_answer), passing = true)
                }
            }
        } finally {
            work.cancel()
        }
    }

    private suspend fun isRight(server: String, key: PublicKey): Boolean {
        val encoded = Base64.encodeToString(key.encoded, Base64.NO_WRAP)
        val known = app.store.ready().known.filter { it.server == server }
        if (known.any { it.key == encoded }) return true
        val before = known.firstOrNull()?.let { KeyFingerprint.sha256(Base64.decode(it.key, Base64.NO_WRAP)) }
        val fine = mayAsk() && ask(Question.Server(host.title, key.type, KeyFingerprint.sha256(key.encoded), before)) { it.answer.await() }
        if (fine) app.store.trust(Known(server, key.type, encoded))
        return fine
    }

    /** If nobody is there, it waits until somebody comes to look, and then begins anew. The server wouldn't wait that long */
    private fun mayAsk(): Boolean {
        if (byItself && !watched.value) unanswered = true
        return !unanswered
    }

    private suspend fun <Q : Question, A> ask(question: Q, answer: suspend (Q) -> A): A {
        if (!mayAsk()) throw Problem(R.string.problem_cancelled)
        asked = true
        this.question.value = question
        try {
            return answer(question)
        } finally {
            answeredAt = SystemClock.uptimeMillis()
            // There may be another one by now
            this.question.compareAndSet(question, null)
        }
    }

    /** @throws Problem if somebody said "Cancel" */
    suspend fun askForSudo(wrong: Boolean): String = ask(
        Question.Secret(Said(R.string.sudo_title), Said(R.string.password_of, host.user), shown = false, keep = false, wrong = wrong),
    ) { it.answer.await() }?.text ?: throw Problem(R.string.problem_sudo_cancelled)

    private suspend fun authenticate(client: SshClient) {
        val pair = app.store.key(host.key)?.let { unlock(it) }
        var password = this.password
        var typed: Question.Secret.Answer? = null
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
                    typed = answer
                    return answer.text
                }
            }
            when (val result = withContext(Dispatchers.Default) { client.authenticate(host.user, handler) }) {
                is AuthResult.Success -> {
                    typed?.let { new ->
                        this.password = new.text
                        if (new.keep) app.store.host(host.id)?.let { app.store.put(it.copy(password = new.text)) }
                    }
                    return
                }
                is AuthResult.Failure -> {
                    if (!given) throw Problem(if (pair == null) R.string.problem_wants_key else R.string.problem_key_refused)
                    this.password = null
                }
                is AuthResult.Error -> throw result.cause as? Problem ?: Problem(Said(R.string.problem_other, result.message), result.cause, passing = true)
            }
        }
        throw Problem(R.string.problem_wrong_password)
    }

    /** The key itself, if necessary with the passphrase asked for */
    private suspend fun unlock(key: Key): KeyPair {
        unlocked?.let { (before, pair) -> if (before.private == key.private) return pair }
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
                unlocked = key to pair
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

        /** Seconds until the next try, and after how many it stops if nobody looks */
        private val PAUSES = listOf(1, 2, 3, 5, 10, 15, 30)
        private const val PATIENCE = 20

        /** Some servers have to ask others about a password, that can take a while */
        private const val STUCK = 45_000L

        /** How often it looks if the server is still there */
        private const val BEAT = 30_000L

        /** After this time a connection was a good one. How often in a row it may be shorter than that */
        private const val STEADY = 20_000L
        private const val BRIEF = 5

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
            is ConnectResult.TransportError -> throw Problem(result.cause.said(), result.cause, passing = true)
            is ConnectResult.ProtocolError -> throw Problem(Said(R.string.problem_other, result.message), passing = true)
        }

        /** RSA keys go by several names when it's about the way they sign */
        fun knownFirst(algorithms: String, types: Set<String>): String {
            val (known, others) = algorithms.split(',').partition { (if (it.startsWith("rsa-sha2-")) "ssh-rsa" else it) in types }
            return (known + others).joinToString(",")
        }
    }
}
