package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class MoshTest {
    @Test
    fun whatTheServerSays() {
        val said = "\n\nMOSH CONNECT 60001 4NeCCgvZFe2RnPgrcU1PQw\r\n\nmosh-server (mosh 1.4.0) [build mosh 1.4.0]\n[mosh-server detached, pid = 4711]\n"
        assertEquals(Mosh.Answer(60001, "4NeCCgvZFe2RnPgrcU1PQw", 4711), Mosh.read(said))
        assertEquals(Mosh.Answer(60001, "4NeCCgvZFe2RnPgrcU1PQw", null), Mosh.read("MOSH CONNECT 60001 4NeCCgvZFe2RnPgrcU1PQw\n"))
        assertNull(Mosh.read("sh: 1: exec: mosh-server: not found\n"))
        assertNull(Mosh.read("MOSH CONNECT 60001 4NeCCgvZ"))
    }

    @Test
    fun ports() {
        for (good in listOf("60000", "60000:60010", " 2000:2000 ")) assertTrue(good, Mosh.ports(good))
        for (bad in listOf("", "0", "x", "60010:60000", "1:2:3", "70000", "60000-60010")) assertFalse(bad, Mosh.ports(bad))
    }

    /** With a real shell, and something that only pretends to be Mosh */
    private fun run(command: String): String {
        assumeTrue(File("/bin/sh").exists())
        val process = ProcessBuilder("/bin/sh", "-c", command).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader().readText().trim()
        assertTrue(process.waitFor(20, TimeUnit.SECONDS))
        return said
    }

    @Test
    fun commandForTheServer() {
        val said = run(Mosh.command("echo", null, null))
        assertTrue(said, Regex("new -s -c 256 -l LANG=(C|en_US)\\.UTF-8").matches(said))
        val more = run(Mosh.command(" echo ", "60000:60010", "/srv/it's here"))
        assertTrue(more, Regex("new -s -c 256 -p 60000:60010 -l LANG=\\S+ -- sh -c cd '/srv/it'\\\\''s here' && exec \"\\\$SHELL\" -l").matches(more))
        val none = run(Mosh.command("no-such-mosh", null, null))
        assertNull(Mosh.read(none))
        assertTrue(none, "not found" in none)
    }
}
