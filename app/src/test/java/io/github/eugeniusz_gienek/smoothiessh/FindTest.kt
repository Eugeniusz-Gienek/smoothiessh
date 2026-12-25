package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

class FindTest {
    private val all = Saved(
        hosts = listOf(
            Host(id = "1", name = "Old media box", address = "192.168.0.11", user = "root"),
            Host(id = "2", name = "Media", address = "media.example.org", user = "me", port = 2222),
            Host(id = "3", name = "Łódź żółw", address = "10.0.0.3", user = "admin"),
            Host(id = "4", name = "", address = "київ.example.org", user = "root"),
        ),
        groups = listOf(Group(name = "Home", hosts = setOf("1", "3")), Group(name = "Їжак", hosts = setOf("2"))),
    )

    private fun find(text: String) = all.find(text).map { it.id }

    @Test
    fun `finds names, addresses, users and groups`() {
        assertEquals(listOf("1", "2", "3", "4"), find("  "))
        assertEquals(listOf("1"), find("168.0"))
        assertEquals(listOf("1", "4"), find("root"))
        assertEquals(listOf("1", "3"), find("home"))
        assertEquals(listOf("2"), find("2222"))
        assertEquals(emptyList<String>(), find("nothing"))
    }

    @Test
    fun `those that begin with it come first`() = assertEquals(listOf("2", "1"), find("MEDIA"))

    @Test
    fun `every word has to be there, in any order`() {
        assertEquals(listOf("1"), find("root media"))
        assertEquals(listOf("1"), find("home box"))
        assertEquals(emptyList<String>(), find("media admin"))
    }

    @Test
    fun `accents don't matter`() {
        assertEquals(listOf("3"), find("lodz"))
        assertEquals(listOf("3"), find("Zolw"))
        assertEquals(listOf("3"), find("ŁÓDŹ"))
        assertEquals(listOf("4"), find("Киів"))
        assertEquals(listOf("2"), find("їж"))
    }
}
