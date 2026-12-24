package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AuthorizeTest {
    private val key = Key(name = "My phone", type = "ssh-ed25519", public = "AAAAC3NzaC1lZDI1NTE5AAAAIPhone+/Key", private = "")
    private val line = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPhone+/Key SmoothieSSH"
    private val home: File = Files.createTempDirectory("home").toFile()
    private val file = File(home, ".ssh/authorized_keys")

    /** As a server does it: the shell of the user gets the command */
    private fun run(key: Key = this.key, shell: String = "sh"): Authorize.Answer {
        val process = ProcessBuilder(shell, "-c", Authorize.command(key)).directory(home).redirectErrorStream(true)
            .apply { environment()["HOME"] = home.path }.start()
        val lines = process.inputStream.bufferedReader().readLines()
        process.waitFor()
        assertTrue("$lines", Authorize.isLast(lines.last()))
        return Authorize.read(lines)
    }

    @Test
    fun `every shell understands it`() {
        val command = Authorize.command(key)
        assertTrue(command.startsWith("sh -c '") && command.endsWith("'"))
        val inside = command.removePrefix("sh -c '").removeSuffix("'")
        for (one in "'\\!\n\r") assertFalse("$one", one in inside)
    }

    @Test
    fun `a server that never had a key`() {
        val answer = run()
        assertTrue("$answer", answer.there)
        assertEquals(System.getProperty("user.name"), answer.user)
        assertEquals("", answer.others)
        assertEquals("$line\n", file.readText())
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
        assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.parentFile!!.toPath())))
        // Once more changes nothing
        assertTrue(run().there)
        assertEquals("$line\n", file.readText())
    }

    @Test
    fun `other keys stay as they are`() {
        file.parentFile!!.mkdirs()
        for (before in listOf("ssh-rsa AAAAB3Nza laptop", "ssh-rsa AAAAB3Nza laptop\n", "# mine\n\nssh-rsa AAAAB3Nza laptop\n\n")) {
            file.writeText(before)
            assertTrue(run().there)
            assertEquals(before + (if (before.endsWith("\n")) "" else "\n") + line + "\n", file.readText())
        }
    }

    @Test
    fun `a file that can't be written`() {
        // Something else is where the folder should be. That stops root, too
        File(home, ".ssh").writeText("")
        val answer = run()
        assertFalse(answer.there)
        assertTrue(answer.others, answer.others.isNotEmpty())
        assertEquals("", File(home, ".ssh").readText())
    }

    @Test
    fun `nothing strange gets into the command`() {
        assertThrows(IllegalArgumentException::class.java) { Authorize.command(key.copy(public = "AAAA'; reboot; '")) }
        assertThrows(IllegalArgumentException::class.java) { Authorize.command(key.copy(type = "ssh-ed25519 \$(reboot)")) }
        // The name of the key isn't part of it
        assertEquals(Authorize.command(key), Authorize.command(key.copy(name = "'; reboot")))
    }

    @Test
    fun `servers that say more or something else`() {
        val talking = Authorize.read(listOf("Welcome!", "\u001b[1msmoothiessh user root\r", "smoothiessh key added", "smoothiessh host ssh-ed25519 AAAAhost root@box", "smoothiessh host ssh-rsa AAAAother", "smoothiessh end"))
        assertEquals(Authorize.Answer("root", true, listOf("AAAAhost", "AAAAother"), "Welcome!"), talking)
        val router = Authorize.read(listOf("bad command name sh (line 1 column 1)"))
        assertEquals(Authorize.Answer("", false, emptyList(), "bad command name sh (line 1 column 1)"), router)
        assertEquals(Authorize.Answer("", false, emptyList(), ""), Authorize.read(emptyList()))
    }
}
