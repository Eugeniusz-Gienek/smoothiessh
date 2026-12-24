package io.github.eugeniusz_gienek.smoothiessh

/** Puts a key on a server, as ssh-copy-id does */
object Authorize {
    /** At the end of the line, so everybody knows later where it came from */
    private const val NAME = "SmoothieSSH"

    /** In front of what the command says, as some servers have more to say than they were asked */
    private const val MARK = "smoothiessh"
    private val SAFE = Regex("[A-Za-z0-9@.+/=-]+")

    /**
     * What the server said.
     *
     * @property there if the key is there now
     * @property servers the keys the server shows to everybody who connects
     * @property others everything else it said, so probably what went wrong
     */
    data class Answer(val user: String, val there: Boolean, val servers: List<String>, val others: String)

    fun line(key: Key) = "${key.type} ${key.public} $NAME"

    /**
     * One command that adds the line to ~/.ssh/authorized_keys, if it's not there yet. It only ever adds something to the
     * end of the file.
     *
     * The shell of that user sees it first, and it may be fish or csh. So the part for sh has no ', no \, no ! and no
     * new line in it.
     */
    fun command(key: Key): String {
        require(SAFE.matches(key.type) && SAFE.matches(key.public))
        val isThere = "grep -qsF \"${key.public}\" \$f"
        val script = listOf(
            "exec 2>&1",
            "umask 077",
            "cd \"\$HOME\" || exit 1",
            "f=.ssh/authorized_keys",
            "echo \"$MARK user \$(id -un 2>/dev/null || whoami)\"",
            "if $isThere; then r=there",
            // Without a new line at the end of the file, two keys would become one
            "else mkdir -p .ssh",
            "{ if test -s \$f && test \"\$(tail -c 1 \$f | wc -l)\" -eq 0; then echo; fi; echo \"${line(key)}\"; } >> \$f",
            // Where SELinux is, a new file needs the right label
            "if type restorecon >/dev/null 2>&1; then restorecon -F .ssh \$f >/dev/null 2>&1; fi",
            "if $isThere; then r=added; else r=missing; fi",
            "fi",
            "echo \"$MARK key \$r\"",
            // The second place is LibreELEC's
            "for h in /etc/ssh/ssh_host_*_key.pub /storage/.cache/ssh/ssh_host_*_key.pub",
            "do if test -r \"\$h\"; then echo \"$MARK host \$(cat \"\$h\")\"; fi",
            "done",
            "echo \"$MARK end\"",
        ).joinToString("; ")
        return "sh -c '$script'"
    }

    fun isLast(line: String) = "$MARK end" in line

    fun read(lines: List<String>): Answer {
        fun all(what: String) = lines.mapNotNull { line -> line.substringAfter("$MARK $what ", "").trim().ifEmpty { null } }
        return Answer(
            user = all("user").firstOrNull().orEmpty(),
            there = all("key").any { it == "there" || it == "added" },
            servers = all("host").mapNotNull { it.split(' ').getOrNull(1) },
            others = lines.filter { "$MARK " !in it && it.isNotBlank() }.joinToString(" ") { it.trim() }.take(300),
        )
    }
}
