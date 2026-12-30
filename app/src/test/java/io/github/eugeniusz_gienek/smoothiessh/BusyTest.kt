package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class BusyTest {
    /** The shell is always number 100 */
    private fun look(vararg lines: String) = when (val answer = Busy.look(100, Busy.read(lines.joinToString("\n") + "\n"))) {
        is Busy.Answer.Something -> answer.process?.title ?: "something"
        else -> "$answer"
    }

    private val alone = arrayOf("100 S 90 100 100 100 bash", "-bash ")

    @Test
    fun onlyAPrompt() {
        assertEquals("Nothing", look(*alone))
        assertEquals("Nothing", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 fish", "fish "))
        // Something in the background, and somebody else's editor
        assertEquals("Nothing", look(*alone, "105 S 100 105 100 100 sleep", "sleep 77 ", "300 S 290 300 290 300 nano", "nano other.txt "))
    }

    @Test
    fun aProgram() {
        assertEquals("nano my file.txt", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 nano", "nano my file.txt "))
        // A script isn't a shell somebody types into, whoever runs it
        assertEquals("bash backup.sh", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 bash", "bash backup.sh "))
        assertEquals("sh -c sleep 5; ls", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 sh", "sh -c sleep 5; ls "))
        // "cat log | less", and there's nothing left to do for the first one
        assertEquals("less", look("100 S 90 100 100 101 bash", "-bash ", "102 S 100 101 100 101 less", "less "))
        // It belongs to somebody else, and this server doesn't show us those
        assertEquals("something", look("100 S 90 100 100 101 bash", "-bash "))
    }

    @Test
    fun stoppedAndForgotten() {
        assertEquals("nano a.txt", look(*alone, "101 T 100 101 100 100 nano", "nano a.txt "))
        // And another shell above it
        assertEquals("nano a.txt", look("100 S 90 100 100 102 bash", "-bash ", "101 T 100 101 100 102 nano", "nano a.txt ", "102 S 100 102 100 102 bash", "bash "))
    }

    /** Newer versions of sudo have a terminal of their own for what they run */
    @Test
    fun asRoot() {
        val sudo = arrayOf(
            "100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 sudo", "sudo -i ",
            "102 S 101 102 102 103 sudo", "sudo -i ",
        )
        assertEquals("Nothing", look(*sudo, "103 S 102 103 102 103 bash", "-bash "))
        assertEquals("nano /etc/fstab", look(*sudo, "103 S 102 103 102 104 bash", "-bash ", "104 S 103 104 102 104 nano", "nano /etc/fstab "))
        assertEquals("sudo apt upgrade", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 sudo", "sudo apt upgrade ", "102 S 101 102 102 102 apt", "apt upgrade "))
        // Without a terminal of its own, the shell of root is right there
        assertEquals("Nothing", look("100 S 90 100 100 102 bash", "-bash ", "101 S 100 101 100 102 su", "su - ", "102 S 101 102 100 102 bash", "-bash "))
    }

    @Test
    fun whatStays() {
        val all = Busy.read("100 S 90 100 100 101 bash\n-bash \n101 S 100 101 100 101 tmux: client\ntmux new -A -s phone \n")
        assertTrue(all[1].stays)
        assertFalse(all[0].stays)
        assertEquals("tmux: client", all[1].name)
        assertEquals("tmux new -A -s phone", (Busy.look(100, all) as Busy.Answer.Something).process?.title)
    }

    @Test
    fun noAnswer() {
        assertEquals("Unknown", look(""))
        assertEquals("Unknown", look("sh: /proc: not found", "sorry"))
        assertEquals("Unknown", look("7 S 1 7 7 7 bash", "-bash"))
        assertEquals("Unknown", look("100 S 90 100 100 -1 bash", "-bash"))
        // No colours or worse from a program that calls itself something funny
        assertEquals("[31mhello", look("100 S 90 100 100 101 bash", "-bash ", "101 S 100 101 100 101 x", "\u001b[31mhello "))
    }

    @Test
    fun understoodByShells() {
        assertEquals(2, Busy.list().count { it == '\'' })
        assumeTrue(File("/proc/self/stat").exists())
        for (shell in listOf("/bin/sh", "/bin/bash", "/bin/dash")) {
            if (!File(shell).exists()) continue
            val run = ProcessBuilder(shell, "-c", Busy.list()).start()
            val said = run.inputStream.reader().readText()
            assertEquals(shell, "", run.errorStream.reader().readText())
            // Maybe nobody has a terminal there, but whatever comes has to be complete
            assertEquals(shell, said.lines().size / 2, Busy.read(said).size)
        }
    }
}
