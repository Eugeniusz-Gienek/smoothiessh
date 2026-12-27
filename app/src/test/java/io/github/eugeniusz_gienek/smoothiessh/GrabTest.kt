package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrabTest {
    /** A terminal with so many columns. A line that's too long goes on in the next row */
    private class Screen(columns: Int, vararg lines: String) : Written {
        private val all = lines.flatMap { line -> line.chunked(columns).ifEmpty { listOf("") }.let { parts -> parts.mapIndexed { i, part -> part.padEnd(columns) to (i < parts.lastIndex) } } }
        override val rows = all.size
        override fun text(row: Int) = all[row].first
        override fun wrapped(row: Int) = all[row].second
        fun read(span: Span?): String? = span?.let {
            (it.from.row..it.to.row).joinToString("") { row ->
                val text = text(row).substring(if (row == it.from.row) it.from.column else 0, if (row == it.to.row) it.to.column + 1 else text(row).length)
                if (wrapped(row) || row == it.to.row) text else text.trimEnd() + "\n"
            }
        }
    }

    /** What's taken if somebody taps on the letter that has a mark before it */
    private fun tap(marked: String): String {
        val at = marked.indexOf('^')
        val text = marked.removeRange(at, at + 1)
        return text.substring(Grab.thing(text, at))
    }

    @Test
    fun pathsAndNames() {
        assertEquals("/etc/nginx/nginx.conf", tap("see /etc/ng^inx/nginx.conf for more"))
        assertEquals("/etc/nginx/nginx.conf", tap("/etc/nginx/nginx.con^f: syntax is ok"))
        assertEquals("~/.ssh/authorized_keys", tap("cat ~/.ssh/auth^orized_keys"))
        assertEquals("../lib", tap("cd ..^/lib"))
        assertEquals("..", tap("cd .^."))
        assertEquals("My\\ File.txt", tap("rm My\\ Fi^le.txt"))
        assertEquals("My File (1).txt", tap("-rw-r--r-- 1 me me 5 'My Fi^le (1).txt'"))
        assertEquals("/usr/bin", tap("PATH=/usr^/bin:"))
        assertEquals("PATH", tap("PA^TH=/usr/bin"))
        assertEquals("--color", tap("ls --col^or=auto"))
        assertEquals("sys-apps/openrc-0.55.1-r2", tap("[ebuild  N ] sys-apps/open^rc-0.55.1-r2  USE=\"ncurses\""))
        assertEquals("ncurses pam", tap("USE=\"ncu^rses pam\""))
        assertEquals("1,234,567", tap("total 1,2^34,567 bytes"))
        assertEquals("rw", tap("(r^w,noatime)"))
    }

    @Test
    fun addresses() {
        assertEquals("https://example.org/a?b=c&d=e", tap("(see https://exam^ple.org/a?b=c&d=e)"))
        assertEquals("https://example.org/a_b", tap("Look at https://example.org^/a_b."))
        assertEquals("https://example.org/a", tap("[here](https://example.org^/a)"))
        assertEquals("192.168.1.10:8080", tap("listening on 192.168^.1.10:8080, fine"))
        assertEquals("192.168.1.10", tap("ping: 192.168.1.1^0: no answer"))
        assertEquals("fe80::1%eth0/64", tap("inet6 fe80::^1%eth0/64"))
        assertEquals("me@example.org", tap("to <me@exam^ple.org>"))
        assertEquals("a1:b2:c3:d4:e5:f6", tap("ether a1:b2^:c3:d4:e5:f6 txqueuelen"))
    }

    @Test
    fun keysAndPrompts() {
        val key = "AAAAC3NzaC1lZDI1NTE5AAAAIB+/x9Q=="
        assertEquals(key, tap("ssh-ed25519 AAAAC3^NzaC1lZDI1NTE5AAAAIB+/x9Q== me"))
        assertEquals("me@server:~/work", tap("me@server:~/wo^rk$ ls"))
        assertEquals("50%", tap("used 5^0% of"))
    }

    @Test
    fun aFingerIsWide() {
        val page = Screen(40, "one    /etc/fstab    two", "", "x")
        val grab = Grab(page)
        assertEquals("/etc/fstab", page.read(grab.thing(Spot(0, 5))))
        assertEquals("/etc/fstab", page.read(grab.thing(Spot(0, 18))))
        assertNull(grab.thing(Spot(0, 20)).takeIf { page.read(it) != "two" })
        assertNull(grab.thing(Spot(0, 35)))
        assertNull(grab.thing(Spot(1, 3)))
        assertNull(grab.next(Spot(1, 3), null))
    }

    @Test
    fun moreAndMore() {
        val page = Screen(
            20,
            "tux ~ # cat /etc/a.conf",
            "first line",
            "path = /a/very/long/path/that/needs/rows",
            "last line",
            "tux ~ # ",
        )
        val grab = Grab(page)
        val at = Spot(4, 3)
        val thing = grab.next(at, null)
        assertEquals("/a/very/long/path/that/needs/rows", page.read(thing))
        val line = grab.next(at, thing)
        assertEquals("path = /a/very/long/path/that/needs/rows", page.read(line))
        val block = grab.next(at, line)
        assertEquals("first line\npath = /a/very/long/path/that/needs/rows\nlast line", page.read(block))
        assertEquals(thing, grab.next(at, block))
        // Somewhere else it begins anew
        assertEquals("last", page.read(grab.next(Spot(5, 1), thing)))
        // Only the command, or with the prompt before it
        assertEquals("cat /etc/a.conf", page.read(grab.line(Spot(0, 10))))
        assertEquals("tux ~ # cat /etc/a.conf", page.read(grab.line(Spot(0, 1))))
        assertEquals("tux ~ # cat /etc/a.conf\nfirst line\npath = /a/very/long/path/that/needs/rows\nlast line", page.read(grab.block(Spot(0, 10))))
    }

    @Test
    fun whatAPromptIs() {
        for (prompt in listOf("me@server:~$ ", "tux /etc # ", "me@tux ~/work $ ", "[me@server ~]$ ", "(venv) me@server:~$ ", "❯ ", "$ ")) {
            val page = Screen(60, prompt + "ls -l", "file")
            assertEquals(prompt, "ls -l", page.read(Grab(page).line(Spot(0, prompt.length + 1))))
            assertEquals(prompt, "file", page.read(Grab(page).block(Spot(1, 1))))
        }
        for (none in listOf("total 5", "drwxr-xr-x 2 me me 4096 .", "# a comment here", "a > b")) {
            val page = Screen(60, none, "file")
            assertEquals(none, page.read(Grab(page).line(Spot(0, none.length - 1))))
            assertEquals("$none\nfile", page.read(Grab(page).block(Spot(1, 1))))
        }
    }

    @Test
    fun oneLetterFurther() {
        val page = Screen(10, "ab", "", "cd")
        val grab = Grab(page)
        assertEquals(Spot(0, 1), grab.move(Spot(0, 0), 1))
        assertEquals(Spot(1, 0), grab.move(Spot(0, 1), 1))
        assertEquals(Spot(2, 0), grab.move(Spot(1, 0), 1))
        assertEquals(Spot(2, 1), grab.move(Spot(2, 1), 1))
        assertEquals(Spot(1, 0), grab.move(Spot(2, 0), -1))
        assertEquals(Spot(0, 1), grab.move(Spot(1, 0), -1))
        assertEquals(Spot(0, 0), grab.move(Spot(0, 0), -1))
        // Drawn over something empty on the right: at once to the last letter
        assertEquals(Spot(0, 1), grab.move(Spot(0, 8), -1))
    }

    @Test
    fun wideLetters() {
        val page = object : Written {
            override val rows = 1
            override fun text(row: Int) = "a日日b"
            override fun wrapped(row: Int) = false
            override fun half(row: Int, column: Int) = column == 2
        }
        val grab = Grab(page)
        assertEquals(Spot(0, 1), grab.move(Spot(0, 0), 1))
        assertEquals(Spot(0, 3), grab.move(Spot(0, 1), 1))
        assertEquals(Spot(0, 1), grab.move(Spot(0, 3), -1))
    }
}
