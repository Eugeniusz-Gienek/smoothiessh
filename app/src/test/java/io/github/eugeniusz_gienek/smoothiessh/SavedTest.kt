package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedTest {
    private val all = Saved(
        hosts = listOf(
            Host(
                "1", "Box", "box.example.org", 22, "me", kind = Kind.MOSH, letters = null, mosh = "/opt/mosh-server", moshPorts = "60000:60010",
                forwards = listOf(Forward("a", Forward.Way.HERE, 8080, "localhost", 80), Forward("b", Forward.Way.ANYWHERE, 1080, begin = false, others = true)),
            ),
            Host("2", "Old switch", "10.0.0.2", 23, kind = Kind.TELNET, letters = "IBM437"),
        ),
        snippets = listOf(Snippet("s", "Logs", "journalctl -f", enter = false)),
    )

    @Test
    fun titles() {
        assertEquals("10.0.0.2", all.hosts[1].subtitle)
        assertEquals("10.0.0.2:22", all.hosts[1].copy(port = 22).subtitle)
        assertEquals("df -h", Snippet(text = "\ndf -h\nuptime").title)
    }

    @Test
    fun snippetsOnlyOnce() {
        val more = all.snippets.with(listOf(Snippet(name = "Other name", text = "journalctl -f\n"), Snippet(name = "Disk", text = "df -h")))
        assertEquals(listOf("Disk", "Logs"), more.map { it.title })
        assertEquals(more, more.with(more))
    }
}
