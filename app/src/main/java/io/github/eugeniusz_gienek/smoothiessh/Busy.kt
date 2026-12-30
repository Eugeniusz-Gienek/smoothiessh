package io.github.eugeniusz_gienek.smoothiessh

import java.io.File

/**
 * Finds out what's running in a terminal, so nobody loses a file that's open in nano with one wrong tap.
 *
 * A shell that waits for a command isn't anything to lose, and neither is one of root behind "sudo -i". Everything else is,
 * also what somebody has stopped with Ctrl+Z: it's easily forgotten, as only the prompt is there to see. What a shell runs
 * in the background doesn't count, as many prompts have helpers there.
 */
object Busy {
    /**
     * A program that has a terminal, as Linux knows it.
     *
     * @property state T if it's stopped
     * @property group all programs of one command are in the same one, like both in "ls | less"
     * @property session all programs of one terminal
     * @property front the group that has the terminal at the moment
     * @property name only the beginning, if it's long
     * @property command with everything it was told
     */
    data class Process(val id: Int, val state: Char, val parent: Int, val group: Int, val session: Int, val front: Int, val name: String, val command: String) {
        /** What somebody would recognize */
        val title get() = command.trim().ifEmpty { name }

        /** A shell that waits for somebody to type, and not one that's working on a script */
        val prompt get() = name in SHELLS && command.trim().split(' ').drop(1).all { it.startsWith("-") && !it.matches(SCRIPT) }

        /** It goes on without us, and one can come back to it */
        val stays get() = name.substringBefore(':') in STAYING
    }

    sealed interface Answer {
        /** Only a prompt */
        data object Nothing : Answer

        /** @property process null if it can't be seen what it is */
        data class Something(val process: Process?) : Answer

        /** The server doesn't let us look */
        data object Unknown : Answer
    }

    // May not contain a single quote. Two lines for each one, as its name can have spaces
    private const val LIST =
        """for d in /proc/[0-9]*; do read -r s < ${'$'}d/stat || continue; c=${'$'}{s#*[(]}; c=${'$'}{c%[)]*}; set -- ${'$'}{s##*[)]}; """ +
            """[ "${'$'}5" != 0 ] || continue; echo "${'$'}{d#/proc/} ${'$'}1 ${'$'}2 ${'$'}3 ${'$'}4 ${'$'}6 ${'$'}c"; """ +
            """echo "${'$'}(tr "\000\n" "  " < ${'$'}d/cmdline)"; done 2>/dev/null"""

    /** The command that lists all programs that have a terminal */
    fun list() = "exec sh -c '$LIST' smoothiessh"

    fun read(answer: String): List<Process> = answer.lines().chunked(2).mapNotNull { (it.getOrNull(1) ?: return@mapNotNull null).let { command -> read(it[0], command) } }

    private fun read(numbers: String, command: String): Process? {
        val parts = numbers.split(' ', limit = 7)
        val all = parts.mapIndexed { i, part -> if (i == 1 || i == 6) 0 else part.toIntOrNull() ?: return null }
        if (parts.size < 7 || parts[1].length != 1) return null
        return Process(all[0], parts[1][0], all[2], all[3], all[4], all[5], parts[6], command.filter { it >= ' ' && it != '\u007f' })
    }

    /** The same for the phone itself. It only shows us our own ones, but that's all we need */
    fun here(): List<Process> = File("/proc").list().orEmpty().filter { it.toIntOrNull() != null }.mapNotNull { id ->
        runCatching {
            val stat = File("/proc/$id/stat").readText()
            val after = stat.substringAfterLast(") ").split(' ')
            if (after[4] == "0") return@runCatching null
            val command = File("/proc/$id/cmdline").readText().replace('\u0000', ' ').replace('\n', ' ')
            read("$id ${after[0]} ${after[1]} ${after[2]} ${after[3]} ${after[5]} ${stat.substringAfter('(').substringBeforeLast(')')}", command)
        }.getOrNull()
    }

    /** What's going on in the terminal with this shell */
    fun look(shell: Int, all: List<Process>): Answer {
        var now = all.find { it.id == shell } ?: return Answer.Unknown
        // Instead of a shell, right after the login
        if (now.stays) return Answer.Something(now)
        val sessions = mutableSetOf<Int>()
        repeat(DEEP) {
            if (now.front <= 0) return Answer.Unknown
            sessions += now.session
            if (now.front == now.group) {
                val stopped = all.find { it.state == 'T' && it.session in sessions }
                return if (stopped == null) Answer.Nothing else Answer.Something(stopped)
            }
            val front = all.find { it.id == now.front }
            val next = when {
                front == null -> null
                front.prompt -> front
                front.name in CHANGERS -> all.find { it.prompt && isBehind(it, front, all) }
                else -> null
            }
            // The first one of "cat log | less" is done already, and the other one is still there
            now = next ?: return Answer.Something(front ?: all.find { it.group == now.front })
        }
        return Answer.Something(now)
    }

    /** With nothing but sudo and its friends in between */
    private fun isBehind(shell: Process, front: Process, all: List<Process>): Boolean {
        var above = shell
        repeat(DEEP) {
            above = all.find { it.id == above.parent } ?: return false
            if (above.id == front.id) return true
            if (above.name !in CHANGERS) return false
        }
        return false
    }

    private const val DEEP = 10
    private val SHELLS = setOf("sh", "bash", "zsh", "fish", "dash", "ash", "ksh", "mksh", "tcsh", "csh", "nu", "elvish")

    /** They only bring somebody to the shell of another user */
    private val CHANGERS = setOf("sudo", "su", "doas", "login", "newgrp", "sg")
    private val STAYING = setOf("tmux", "screen", "zellij", "dtach", "abduco")
    private val SCRIPT = Regex("-[a-zA-Z]*c")
}
