package io.github.eugeniusz_gienek.smoothiessh


/**
 * Mosh (https://mosh.org) logs in with SSH, starts its own server there, and from then on it doesn't need the connection
 * any more: it survives other networks and long breaks. Its part on the phone is a program of its own, see native/build.sh.
 */
object Mosh {
    const val SERVER = "mosh-server"
    const val CLIENT = "mosh-client"

    /**
     * What the server says after it has begun.
     *
     * @property process its number, null if it didn't tell
     */
    data class Answer(val port: Int, val key: String, val process: Int?)

    /**
     * The command that starts it.
     *
     * @param program null for the usual one
     * @param ports one, or several like 60000:60010, null for the usual ones
     * @param folder where the terminal should begin, null for wherever the server puts it
     */
    fun command(program: String?, ports: String?, folder: String?): String {
        // It wants to know a language with UTF-8. Not every server has the same ones
        val language = "case \$(locale -a 2>/dev/null) in *C.[uU][tT][fF]*) l=C.UTF-8;; *) l=en_US.UTF-8;; esac"
        val shell = if (folder == null) "" else " -- sh -c " + Where.quote(Where.shellIn(folder))
        val server = "exec ${program?.trim()?.ifEmpty { null } ?: SERVER} new -s -c 256${ports?.trim()?.ifEmpty { null }?.let { " -p $it" }.orEmpty()} -l LANG=\$l$shell"
        // Some have it in a folder that only counts after a real login. And one that's never heard of again ends after a month
        return "exec sh -c " + Where.quote("export MOSH_SERVER_NETWORK_TMOUT=\${MOSH_SERVER_NETWORK_TMOUT:-2592000} PATH=\$PATH:/usr/local/bin:/opt/homebrew/bin:/opt/bin:/snap/bin; $language; $server")
    }

    private val connect = Regex("""^MOSH CONNECT (\d{1,5}) (\S{22})\s*$""", RegexOption.MULTILINE)
    private val detached = Regex("""pid = (\d+)""")

    fun read(said: String): Answer? {
        val (port, key) = connect.find(said)?.destructured ?: return null
        return Answer(port.toInt(), key, detached.find(said)?.groupValues?.get(1)?.toIntOrNull())
    }

    fun ports(text: String): Boolean {
        val all = text.trim().split(':').map { it.toIntOrNull() ?: return false }
        return all.size in 1..2 && all.all { it in 1..65535 } && all.first() <= all.last()
    }
}
