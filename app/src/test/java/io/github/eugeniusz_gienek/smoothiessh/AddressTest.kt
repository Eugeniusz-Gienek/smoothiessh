package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressTest {
    private fun check(text: String, host: String, user: String? = null, port: Int? = null) =
        assertEquals(text, Address(host, user, port), Address.read(text))

    @Test
    fun allTheWaysToWriteIt() {
        check("server", "server")
        check(" 192.168.0.5 ", "192.168.0.5")
        check("root@server", "server", "root")
        check("me@server:2222", "server", "me", 2222)
        check("ssh me@server -p 2222", "server", "me", 2222)
        check("ssh -p2222 -l me server", "server", "me", 2222)
        check("ssh://me@server:22/", "server", "me", 22)
        check("fd00::1", "fd00::1")
        check("me@[fd00::1]:2222", "fd00::1", "me", 2222)
        check("server:99999", "server")
        check("", "")
    }
}
