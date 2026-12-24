package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** With the shells of the computer it's built on. The whole way over SSH is in the tests on the phone */
class WhereTest {
    @Test
    fun readsAnswers() {
        assertEquals(setOf(12, 345), Where.readTerminals("12\n345\n"))
        assertEquals(emptySet<Int>(), Where.readTerminals("sh: not found\n"))
        assertEquals(Where.Place("/srv/a b", true), Where.readPlace("/srv/a b\n\n"))
        assertEquals(Where.Place("/home/me", false), Where.readPlace("/home/me\nunsure\n"))
        assertNull(Where.readPlace(""))
        assertNull(Where.readPlace("\nunsure\n"))
    }

    @Test
    fun quotes() {
        assertEquals("'it'\\''s here'", Where.quote("it's here"))
    }

    @Test
    fun commandsHaveNoQuotesInside() {
        // One pair around the script, and that's it
        assertEquals(2, Where.terminals().count { it == '\'' })
        assertEquals(2, Where.place(1).count { it == '\'' })
    }

    @Test
    fun understoodByShells() {
        assumeTrue(File("/proc/self/stat").exists())
        for (shell in listOf("/bin/sh", "/bin/bash", "/bin/dash")) {
            if (!File(shell).exists()) continue
            for (command in listOf(Where.terminals(), Where.place(File("/proc/self").canonicalFile.name.toInt()))) {
                val run = ProcessBuilder(shell, "-c", command).start()
                val errors = run.errorStream.reader().readText()
                run.waitFor()
                assertTrue("$shell: $errors", "yntax" !in errors && "not found" !in errors)
            }
        }
    }
}
