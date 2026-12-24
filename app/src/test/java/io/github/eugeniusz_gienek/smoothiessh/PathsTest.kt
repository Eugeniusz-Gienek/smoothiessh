package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PathsTest {
    @Test
    fun aroundTheRoot() {
        assertEquals("/etc", Paths.join("/", "etc"))
        assertEquals("/etc/ssh", Paths.join("/etc", "ssh"))
        assertNull(Paths.parent("/"))
        assertEquals("/", Paths.parent("/etc"))
        assertEquals("/etc", Paths.parent("/etc/ssh/"))
        assertEquals("/", Paths.name("/"))
        assertEquals("ssh", Paths.name("/etc/ssh"))
    }

    @Test
    fun steps() {
        assertEquals(listOf("/" to "/"), Paths.steps("/"))
        assertEquals(listOf("/" to "/", "srv" to "/srv", "a b" to "/srv/a b"), Paths.steps("/srv/a b"))
    }

    @Test
    fun freeNames() {
        assertEquals("a.txt", Paths.free("a.txt", emptySet()))
        assertEquals("a (2).txt", Paths.free("a.txt", setOf("a.txt", "a (1).txt")))
        assertEquals(".bashrc (1)", Paths.free(".bashrc", setOf(".bashrc")))
        assertEquals("Makefile (1)", Paths.free("Makefile", setOf("Makefile")))
    }

    @Test
    fun rights() {
        assertEquals("rwxr-xr-x", Paths.rights("755".toInt(8)))
        assertEquals("rw-r-----", Paths.rights("100640".toInt(8)))
    }
}
