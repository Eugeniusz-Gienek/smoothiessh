package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

/** A backup is added to what's on the phone already */
class MergeTest {
    private val key = Key(id = "k", name = "My phone", type = "ssh-ed25519", public = "AAAA", private = "p")
    private val media = Host(id = "1", name = "Media box", address = "192.168.0.11", user = "root", key = "k")
    private val router = Host(id = "2", name = "Router", address = "192.168.0.1", user = "admin", password = "x")
    private val backup = Saved(listOf(media, router), listOf(key), listOf(Known("192.168.0.11:22", "ssh-ed25519", "HHHH")), listOf(Group("g", "Home", setOf("1", "2"))))

    @Test
    fun `on an empty phone everything comes back`() {
        assertEquals(backup, Saved().with(backup))
    }

    @Test
    fun `what's here stays as it is`() {
        assertEquals(backup, backup.with(backup))
        val changed = media.copy(name = "Cinema", password = "new")
        val here = Saved(listOf(changed), known = listOf(Known("192.168.0.11:22", "ssh-ed25519", "NEW")))
        val together = here.with(backup)
        assertEquals(listOf(changed, router), together.hosts)
        assertEquals(listOf(key), together.keys)
        assertEquals("NEW", together.known.single().key)
        assertEquals(backup.groups, together.groups)
    }

    @Test
    fun `the same thing with another id`() {
        val here = Saved(
            listOf(media.copy(id = "a", address = "192.168.0.11", key = "b")),
            listOf(key.copy(id = "b", name = "Pixel")),
            groups = listOf(Group("h", "home", setOf("a")), Group("w", "Work")),
        )
        val more = backup.copy(hosts = backup.hosts + Host(id = "3", address = "box", user = "me", key = "k"), groups = listOf(Group("g", "Home", setOf("1", "2", "3"))))
        val together = here.with(more)
        assertEquals(listOf("a", "2", "3"), together.hosts.map { it.id })
        // It uses the key that's here
        assertEquals("b", together.hosts.last().key)
        assertEquals(listOf("Pixel"), together.keys.map { it.name })
        assertEquals(listOf(Group("h", "home", setOf("a", "2", "3")), Group("w", "Work")), together.groups)
        assertEquals(together, together.with(more))
    }
}
