package io.github.eugeniusz_gienek.smoothiessh


/**
 * Finds out which folder a terminal is in, without typing anything into it and without anything to set up on the server.
 *
 * All terminals of a connection are started by the same process on the server, and a command that's run over the same
 * connection next to them is its child, too. So it can see them, and Linux says for each process where it is.
 * Works with everything that has /proc: with OpenSSH and Dropbear, in BusyBox as well.
 */
object Where {
    /** @property certain false if the terminal belongs to another user now (sudo, su) and doesn't let us look */
    data class Place(val folder: String, val certain: Boolean)

    // Neither of them may contain a single quote

    private const val TERMINALS =
        """for d in /proc/[0-9]*; do p=${'$'}{d#/proc/}; q=; """ +
            """while read -r k v x; do case ${'$'}k in PPid:) q=${'$'}v; break;; esac; done < ${'$'}d/status; """ +
            """if [ "${'$'}q" = "${'$'}PPID" ] && [ "${'$'}p" != "${'$'}${'$'}" ]; then """ +
            """case ${'$'}(readlink ${'$'}d/fd/0) in /dev/pts/*|/dev/tty*) echo ${'$'}p;; esac; fi; done 2>/dev/null"""

    private const val CHILDREN =
        """for d in /proc/[0-9]*; do """ +
            """while read -r k v x; do case ${'$'}k in PPid:) [ "${'$'}v" != "${'$'}1" ] || echo ${'$'}{d#/proc/}; break;; esac; done < ${'$'}d/status; """ +
            """done 2>/dev/null"""

    // The program in the foreground knows best: it can be another shell, or an editor. With tmux it's only the window to
    // it, and tmux has to be asked itself
    private const val PLACE =
        """p=${'$'}1; s=${'$'}(cat /proc/${'$'}p/stat) || exit; s=${'$'}{s##*) }; set -- ${'$'}s; f=${'$'}6; c=; k=; """ +
            """if [ "${'$'}f" -gt 0 ]; then """ +
            """case ${'$'}(cat /proc/${'$'}f/comm) in """ +
            """tmux*) c=${'$'}(tmux display-message -c "${'$'}(readlink /proc/${'$'}f/fd/0)" -p "#{pane_current_path}");; """ +
            """*) c=${'$'}(readlink /proc/${'$'}f/cwd);; esac; fi 2>/dev/null; """ +
            """[ -n "${'$'}c" ] || { k=unsure; c=${'$'}(readlink /proc/${'$'}p/cwd); }; echo "${'$'}c"; echo ${'$'}k"""

    /** The command that lists the processes of the terminals that are open on this connection */
    fun terminals() = command(TERMINALS)

    fun readTerminals(answer: String): Set<Int> = answer.lines().mapNotNull { it.trim().toIntOrNull() }.toSet()

    /** The command that lists what this process has started. The answer looks the same */
    fun children(process: Int) = command(CHILDREN) + " " + process

    /** The command that tells where the terminal with this process is */
    fun place(process: Int) = command(PLACE) + " " + process

    fun readPlace(answer: String): Place? {
        val lines = answer.split('\n')
        val folder = lines[0]
        return if (folder.startsWith('/')) Place(folder, lines.getOrNull(1).isNullOrEmpty()) else null
    }

    /** The command for a terminal that begins in a folder: the user's own shell, as after a login */
    fun shellIn(folder: String) = "cd " + quote(folder) + " && exec \"\$SHELL\" -l"

    /** For the shell of the user, whichever that is */
    fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"

    private fun command(script: String) = "exec sh -c '$script' smoothiessh"
}
