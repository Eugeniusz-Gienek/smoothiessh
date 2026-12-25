package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** With a real shell, but with a sudo that only pretends to be one */
class SudoTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun program(name: String, text: String) = File(folder.root, name).apply {
        writeText("#!/bin/sh\n$text\n")
        setExecutable(true)
    }

    private fun run(): String {
        assumeTrue(File("/bin/sh").exists())
        val process = ProcessBuilder("/bin/sh", "-c", Sudo.COMMAND).redirectErrorStream(true).apply { environment()["PATH"] = folder.root.path + ":/usr/bin:/bin" }.start()
        // The real program would wait for something to do
        process.outputStream.close()
        return process.inputStream.bufferedReader().readText()
    }

    @Test
    fun startsTheProgram() {
        // As if it were the real one: the options, then the command
        program("sudo", "[ \"\$1 \$2 \$3\" = \"-S -p [smoothiessh asks]\" ] || exit 9; shift 3; exec \"\$@\"")
        val said = run()
        assertTrue(said, said.startsWith("[smoothiessh is ready]\n") || said == "[smoothiessh finds no sftp-server]\n")
    }

    @Test
    fun whatItRefuses() {
        program("sudo", "echo 'Sorry, user me may not run sudo.' >&2; exit 1")
        assertEquals("Sorry, user me may not run sudo.\n", run())
    }
}
