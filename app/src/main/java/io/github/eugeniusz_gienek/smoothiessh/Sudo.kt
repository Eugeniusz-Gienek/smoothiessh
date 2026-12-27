package io.github.eugeniusz_gienek.smoothiessh

import android.util.Log
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshSession
import org.connectbot.sshlib.getOrThrow

/**
 * The files of a server with the rights of root: the program that usually works for the SSH server is started with sudo
 * instead. Nothing has to be set up for it, except that one may use sudo there at all.
 */
class Sudo(private val connection: Connection) {
    /** What somebody typed in for it. It isn't asked for again as long as the connection is open */
    private var password: String? = null

    fun forget() {
        password = null
    }

    suspend fun open(client: SshClient): SftpClient = withContext(Dispatchers.Default) {
        val session = client.openSession() ?: throw Problem(R.string.problem_server_refused)
        var fine = false
        try {
            if (!session.requestExec(COMMAND)) throw Problem(R.string.problem_server_refused)
            greet(session)
            val sftp = suspendCoroutineUninterceptedOrReturn { SftpOver.open(session, PATIENCE, it) }.getOrThrow()
            fine = true
            sftp
        } finally {
            if (!fine) session.close()
        }
    }

    /**
     * Runs a script, as root or as the one who's logged in. It may take as long as it wants.
     *
     * @return how it ended, and what it said
     */
    suspend fun run(client: SshClient, script: String, root: Boolean): Pair<Int, String> = withContext(Dispatchers.Default) {
        val session = client.openSession() ?: throw Problem(R.string.problem_server_refused)
        try {
            val all = "echo \"$READY\"; $script"
            if (!session.requestExec(if (root) asRoot(all) else "exec sh -c ${Where.quote(all)}")) throw Problem(R.string.problem_server_refused)
            // Some servers only have SFTP and wait for that. They never say that they're ready
            val said = StringBuilder(greet(session, if (root) PATIENCE else SHORT))
            coroutineScope {
                launch { while (session.stderr.receiveCatching().isSuccess) connection.heard() }
                for (part in session.stdout) said.append(String(part))
            }
            val end = (withTimeoutOrNull(2_000) { session.exitInfo.await() } as? SessionExit.Status)?.code?.toInt() ?: -1
            end to said.toString()
        } finally {
            session.close()
        }
    }

    /** Answers questions until it says that it's ready. Returns what it has said after that already */
    private suspend fun greet(session: SshSession, patience: Long = PATIENCE): String {
        val said = StringBuilder()
        val errors = StringBuilder()
        var asked = 0
        var known = password ?: connection.password
        var typed: String? = null
        while (true) {
            val (own, text) = hear(session.stdout, session.stderr, patience) ?: throw refused(errors.toString())
            (if (own) said else errors).append(text)
            if (READY in said) {
                typed?.let { password = it }
                return said.substring(said.indexOf(READY) + READY.length).removePrefix("\n")
            }
            if (MISSING in said) throw Problem(R.string.problem_no_sftp_program)
            val questions = Regex.fromLiteral(QUESTION).findAll(errors).count()
            if (questions > asked) {
                asked = questions
                // Usually it's the one for logging in
                val answer = known ?: connection.askForSudo(wrong = typed != null).also { typed = it }
                known = null
                session.write((answer + "\n").toByteArray())
            }
        }
    }

    /** What comes next, and if that's on the usual way (and not among the errors). null if there's nothing more */
    private suspend fun hear(out: ReceiveChannel<ByteArray>, errors: ReceiveChannel<ByteArray>, patience: Long): Pair<Boolean, String>? = coroutineScope {
        val first = select<Pair<Boolean, ByteArray?>> {
            // If both have something, the question comes first
            if (!errors.isClosedForReceive) errors.onReceiveCatching { false to it.getOrNull() }
            out.onReceiveCatching { true to it.getOrNull() }
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            onTimeout(patience) { throw Problem(R.string.problem_no_answer) }
        }
        when {
            first.second != null -> first.first to String(first.second!!)
            // One of them has ended, but the other one may still have something to say
            first.first -> errors.receiveCatching().getOrNull()?.let { false to String(it) }
            else -> out.receiveCatching().getOrNull()?.let { true to String(it) }
        }
    }

    private fun refused(errors: String): Problem {
        Log.w(Connection.TAG, "No sudo: $errors")
        val why = errors.replace(QUESTION, "\n").lines().lastOrNull { it.isNotBlank() }?.trim()
        return if (why == null) Problem(R.string.problem_no_sudo) else Problem(R.string.problem_no_sudo_why, why)
    }

    companion object {
        private const val PATIENCE = 30_000L
        private const val SHORT = 10_000L

        // Nothing that could be part of what sudo says itself
        private const val QUESTION = "[smoothiessh asks]"
        private const val READY = "[smoothiessh is ready]"
        private const val MISSING = "[smoothiessh finds no sftp-server]"

        /** The places where it can be. What the SSH server is told in its settings comes first, only root may read them */
        private const val START =
            """for s in ${'$'}(sed -n "s/^[[:space:]]*[Ss]ubsystem[[:space:]][[:space:]]*sftp[[:space:]][[:space:]]*//p" /etc/ssh/sshd_config /etc/ssh/sshd_config.d/*.conf 2>/dev/null) """ +
                """/usr/lib/openssh/sftp-server /usr/libexec/openssh/sftp-server /usr/lib/ssh/sftp-server /usr/lib64/ssh/sftp-server """ +
                """/usr/lib64/misc/sftp-server /usr/lib/misc/sftp-server /usr/libexec/sftp-server /usr/lib/sftp-server """ +
                """/usr/local/libexec/sftp-server /usr/local/lib/sftp-server ${'$'}(command -v sftp-server); do """ +
                """case ${'$'}s in /*) if [ -x "${'$'}s" ]; then echo "$READY"; exec "${'$'}s"; fi;; esac; done; echo "$MISSING""""

        /** doas is what some have instead, it can only be used without a password here */
        private fun asRoot(script: String) = "exec sh -c " + Where.quote(
            "if command -v sudo >/dev/null 2>&1; then exec sudo -S -p \"$QUESTION\" sh -c ${Where.quote(script)}; " +
                "else exec doas -n sh -c ${Where.quote(script)}; fi",
        )

        val COMMAND = asRoot(START)
    }
}
