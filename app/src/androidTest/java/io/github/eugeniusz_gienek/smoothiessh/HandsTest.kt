package io.github.eugeniusz_gienek.smoothiessh

import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import io.github.eugeniusz_gienek.smoothiessh.ui.copy
import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** What makes it something for real fingers: keys, selecting, folders, and files that aren't texts */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class HandsTest : OnPhone() {
    override fun clean() {
        main { app.desk.papers.forEach(app.desk::remove) }
        super.clean()
    }

    private fun run(connection: Connection, command: String) = now { connection.run(command) }.orEmpty().trim()

    private fun there(connection: Connection, folder: String) = wait("$folder, and not ${connection.browser.folder}") { connection.browser.folder == folder && !connection.browser.loading }

    private fun go(connection: Connection, folder: String) {
        main { connection.browser.go(folder) }
        there(connection, folder)
    }

    private fun terminal(tab: Tab, what: String, folder: String) {
        type(tab, "$what\r")
        wait(folder) { now { tab.place() }?.folder == folder }
    }

    @Test
    fun a_foldersOfRoot() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        run(connection, "sudo rm -rf hands /etc/hands.conf; mkdir -p hands/theirs; sudo chown root: hands/theirs; sudo touch hands/theirs/one hands/theirs/two; sudo mkdir -m 700 hands/closed; sudo touch hands/closed/inside")
        tap("Kitchen")
        tapIcon("Files")
        there(connection, "/home/tester")
        go(connection, "/home/tester/hands")
        tap("closed")
        see("Only root may do that")
        picture("170-only-root")
        // No is no: it's still the same folder
        tap("Cancel")
        there(connection, "/home/tester/hands")
        assertFalse(connection.browser.root)
        tap("closed")
        tap("With sudo")
        see("inside")
        assertTrue(connection.browser.root)
        picture("171-as-root")
        // Without root, nobody can be in there
        tapIcon("As root (sudo)")
        there(connection, "/home/tester")
        assertFalse(connection.browser.root)
        assertNull(connection.browser.denied)

        // The same for changing something
        go(connection, "/home/tester/hands/theirs")
        for (name in listOf("one", "two")) {
            val (x, y) = see(name).visibleCenter.let { it.x to it.y }
            device.swipe(x, y, x, y, 160)
        }
        tapIcon("Delete")
        tap("Delete")
        see("Only root may do that")
        assertEquals("one\ntwo", run(connection, "ls hands/theirs"))
        tap("With sudo")
        see("Nothing in here")
        assertEquals("", run(connection, "ls hands/theirs"))
        tapIcon("As root (sudo)")
        wait("tester") { !connection.browser.root }

        // And for something that comes from the phone
        go(connection, "/etc")
        val file = File(app.cacheDir, "shared/test/hands.conf").apply { parentFile!!.mkdirs(); writeText("from the phone\n") }
        main { app.incoming.value = listOf(FileProvider.getUriForFile(app, app.packageName + ".files", file)) }
        tap("Put here")
        see("With sudo")
        picture("172-not-uploaded")
        tap("With sudo")
        wait("the file") { run(connection, "cat /etc/hands.conf") == "from the phone" }
        wait("root") { connection.browser.root }
        run(connection, "sudo rm -rf /etc/hands.conf hands")
    }

    @Test
    fun b_goesAlong() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        terminal(tab, "cd /usr", "/usr")
        tapIcon("Files")
        there(connection, "/usr")
        // Somebody changes something in another folder, and does something about it in the terminal
        go(connection, "/etc")
        tapIcon("Terminal")
        type(tab, "echo restarted\r")
        tapIcon("Files")
        there(connection, "/etc")
        tapIcon("Terminal")
        // Now the terminal goes somewhere else
        terminal(tab, "cd /var/log", "/var/log")
        tapIcon("Files")
        there(connection, "/var/log")
        go(connection, "/etc")
        tapIcon("To the folder of the terminal")
        there(connection, "/var/log")
        picture("173-to-the-terminal")

        tapIcon("More")
        see("Go along with the terminal")
        picture("174-menu-of-files")
        tap("Go along with the terminal")
        wait("the setting") { !app.settings.follow }
        tapIcon("Terminal")
        terminal(tab, "cd /usr", "/usr")
        tapIcon("Files")
        Thread.sleep(2000)
        there(connection, "/var/log")
        tapIcon("To the folder of the terminal")
        there(connection, "/usr")
    }

    /** Nobody is as fast as a test, and what's faster than anybody could be is taken for the same finger */
    private fun press(key: String) {
        if (key in "←↓↑→" || key.length > 20) tapIcon(key) else tap(key)
        Thread.sleep(100)
    }

    @Test
    fun c_keys() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        val size = { tab.emulator.dimensions.let { "${it.columns}x${it.rows}" } }
        see("Esc")
        /** What the server gets if these are pressed */
        fun pressed(what: () -> Unit): String {
            type(tab, "clear; cat -v > keys.txt\r")
            Thread.sleep(800)
            what()
            Thread.sleep(200)
            type(tab, "\r\u0004")
            wait("the prompt") { run(connection, "pgrep -u tester -x cat || echo none") == "none" }
            return run(connection, "cat keys.txt")
        }
        assertEquals("/|-^[[A^[[B^[[D^[[C", pressed {
            for (key in listOf("/", "|", "-")) press(key)
            for (key in listOf("↑", "↓", "←", "→")) press(key)
        })
        assertEquals("^[^[[H^[[F^[[5~^[[6~", pressed { for (key in listOf("Esc", "Home", "End", "PgUp", "PgDn")) press(key) })
        picture("175-two-rows")
        val before = size()
        tap("Fn")
        see("F12")
        picture("176-more-keys")
        assertEquals("^[OP^[[15~^[[24~^[[2~^[[3~~", pressed { for (key in listOf("F1", "F5", "F12", "Ins", "Del", "~")) press(key) })
        tap("Fn")
        assertEquals(before, size())

        // Held
        val held = pressed { icon("↑").visibleCenter.let { place -> fingers(0 to List(100) { place.x to place.y }) } }
        // One at once, then nothing for 400 ms, and 20 in a second after that
        assertTrue(held, held.count { it == 'A' } in 6..16)
        // A finger that touches two of them, one that bounces, and one that isn't still
        fun at(key: String) = see(key).visibleCenter.let { it.x to it.y }
        val (one, other) = at("/") to at("|")
        val (x, y) = one
        assertEquals("/", pressed { fingers(0 to List(9) { one }, 10 to List(7) { other }) })
        assertEquals("/", pressed { fingers(0 to List(6) { one }, 80 to List(3) { one }) })
        assertEquals("/", pressed { fingers(0 to List(8) { x + it * 4 to y + it * 3 }) })
        // And two real taps are two
        assertEquals("//", pressed { fingers(0 to List(5) { one }, 160 to List(5) { one }) })
        assertEquals("/|", pressed { fingers(0 to List(5) { one }, 130 to List(5) { other }) })

        // The keyboard goes and comes
        val all = sizes(tab) { tapIcon("Keyboard") }
        assertEquals("$all", 2, all.size)
        assertEquals(listOf(all.last(), before), sizes(tab) { tapIcon("Keyboard") })
        // Also if it was somebody else who closed it
        device.pressBack()
        wait("more room") { size() == all.last() }
        tapIcon("Keyboard")
        wait("the keyboard") { size() == before }

        main { app.settings.keysAbove = true }
        Thread.sleep(1000)
        assertTrue(see("Esc").visibleCenter.y < letter(0, 0).second)
        assertEquals(before, size())
        picture("177-keys-above")
        main {
            app.settings.keysAbove = false
            app.settings.twoRows = false
        }
        assertTrue(device.wait(Until.gone(By.text("Fn")), 5_000))
        see("Esc")
        assertEquals("^[^[[A", pressed { for (key in listOf("Esc", "↑")) { tap(key); Thread.sleep(100) } })
        picture("178-one-row")
        main { app.settings.twoRows = true }
        // All of them next to each other
        device.setOrientationLandscape()
        try {
            see("Fn")
            wait("one row") { see("Esc").visibleCenter.y == see("Tab").visibleCenter.y }
            picture("179-wide")
        } finally {
            device.setOrientationPortrait()
        }
        wait("upright") { app.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        run(connection, "rm -f keys.txt")
    }

    @Test
    fun d_pen() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        run(connection, "printf 'first line\\nsee /etc/nginx/nginx.conf: fine\\n\\nhttps://example.com/a?b=c and more\\nlast line\\n' > pen.txt")
        type(tab, "PS1='me@server:~$ '; clear; touch pen.ready\r")
        wait("the shell") { run(connection, "rm pen.ready && echo yes") == "yes" }
        Thread.sleep(300)
        type(tab, "cat pen.txt\r")
        Thread.sleep(1500)

        fun begin() {
            longPress(5)
            tap("Select")
            icon("Copy")
            Thread.sleep(300)
        }
        // A path, its line, everything the command has said, and the path again
        begin()
        tapLetter(2, 12)
        picture("180-a-path")
        assertEquals("/etc/nginx/nginx.conf", copied())
        begin()
        tapLetter(2, 12)
        tapLetter(2, 12)
        assertEquals("see /etc/nginx/nginx.conf: fine", copied())
        begin()
        repeat(3) { tapLetter(2, 12) }
        picture("181-a-block")
        assertEquals("first line\nsee /etc/nginx/nginx.conf: fine", copied())
        begin()
        repeat(4) { tapLetter(2, 12) }
        assertEquals("/etc/nginx/nginx.conf", copied())
        begin()
        // Between two lines, where nothing is. The nearest one is meant
        letter(3, 10).let { (x, y) -> device.click(x, y + (letter(4, 10).second - y) / 3) }
        Thread.sleep(300)
        assertEquals("https://example.com/a?b=c", copied())
        // Only the command, without what's before it
        begin()
        repeat(2) { tapLetter(0, 17) }
        assertEquals("cat pen.txt", copied())

        // Drawn from one letter to another one
        begin()
        drag(letter(1, 6), letter(2, 6))
        picture("182-drawn")
        assertEquals("line\nsee /et", copied())
        // The phone has something else to do, at the beginning or just before the end. The finger hasn't waited for that
        for (busy in listOf(0L, 100L, 340L)) {
            begin()
            // Only just into the last letter
            val (from, to) = letter(4, 0) to letter(4, 24).let { (x, y) -> x - 6 to y }
            Handler(Looper.getMainLooper()).postDelayed({ Thread.sleep(500) }, busy)
            drag(from, to)
            Thread.sleep(700)
            assertEquals("busy after $busy ms", "https://example.com/a?b=c", copied())
        }
        // One end is moved, letter by letter. It doesn't go over the other one
        begin()
        drag(letter(1, 6), letter(1, 9))
        press("Beginning one letter to the left")
        press("Beginning one letter to the left")
        press("End one letter to the left")
        assertEquals("t lin", copied())
        begin()
        drag(letter(1, 1), letter(1, 3))
        repeat(5) { press("End one letter to the left") }
        repeat(2) { press("End one letter to the right") }
        assertEquals("irs", copied())
        // The handle at the end, with a finger
        begin()
        drag(letter(1, 0), letter(1, 4))
        val high = letter(1, 0).second - letter(0, 0).second
        letter(1, 4).let { (x, y) -> drag(x + 8 to y + high * 3 / 4, letter(2, 2).let { (x, y) -> x + 8 to y + high * 3 / 4 }) }
        assertEquals("first line\nsee", copied())

        // Held still: it's looked for, and nothing is drawn
        begin()
        val (from, to) = letter(2, 1) to letter(4, 1)
        fingers(0 to List(45) { from } + (1..20).map { i -> from.first + (to.first - from.first) * i / 20 to from.second + (to.second - from.second) * i / 20 } + List(30) { to })
        assertEquals("https://example.com/a?b=c", copied())
        // The finger rolls a bit when it leaves
        begin()
        val (a, b, c) = Triple(letter(1, 0), letter(1, 4), letter(1, 6))
        fingers(0 to (0..20).map { i -> a.first + (b.first - a.first) * i / 20 to a.second } + List(40) { b } + List(3) { c })
        assertEquals("first", copied())
        // A tap with two places and a shaky finger is still a tap
        begin()
        val (x, y) = letter(2, 12)
        fingers(0 to List(9) { x + it * 2 to y + it }, 20 to List(5) { x + 60 to y + 20 })
        assertEquals("/etc/nginx/nginx.conf", copied())

        // The line, all of it, and nothing after all
        begin()
        tapLetter(4, 30)
        tap("Line")
        assertEquals("https://example.com/a?b=c and more", copied())
        begin()
        tap("All")
        assertTrue(copied()!!.contains("me@server:~$ cat pen.txt\nfirst line\n"))
        begin()
        tapIcon("Cancel")
        see("Esc")
        assertFalse(tab.still.value)
        begin()
        // The first ones are for the keyboard
        for (i in 1..4) {
            if (!tab.still.value) break
            device.pressBack()
            Thread.sleep(1000)
        }
        assertFalse(tab.still.value)
        see("Esc")

        // It stands still, whatever happens in the meantime
        type(tab, "clear; for i in 1 2 3 4 5 6 7 8 9; do echo number \$i; sleep 1; done\r")
        Thread.sleep(2500)
        begin()
        tapLetter(0, 8)
        Thread.sleep(3000)
        assertEquals("1", copied())
        Thread.sleep(6000)
        begin()
        repeat(3) { tapLetter(8, 1) }
        assertEquals((1..9).joinToString("\n") { "number $it" }, copied())
        // Whoever types wants to see that
        begin()
        tapLetter(8, 1)
        type(tab, "echo typed\r")
        wait("the end of it") { !tab.still.value }
        see("Esc")

        // More than the screen has room for: two fingers move it, and the edge does, too
        type(tab, "clear; seq 1001 1200\r")
        Thread.sleep(2000)
        begin()
        val down = letter(12, 5)
        val up = letter(2, 5)
        val rows = letter(10, 0).second - letter(0, 0).second
        fingers(0 to (0..40).map { down.first to up.second + rows * it / 40 }, 0 to (0..40).map { down.first + 500 to up.second + rows * it / 40 })
        Thread.sleep(300)
        tapLetter(5, 1)
        picture("183-further-up")
        val last = 1200
        val number = copied()!!.toInt()
        assertTrue("$number", number in 1010..last - 12)
        type(tab, "clear; seq 1001 1200\r")
        Thread.sleep(2000)
        begin()
        val (ex, ey) = letter(0, 3)
        fingers(0 to (0..30).map { i -> letter(8, 3).let { (sx, sy) -> sx to sy + (ey - sy) * i / 30 } } + List(150) { ex to ey })
        val many = copied()!!.lines()
        assertTrue("${many.size}", many.size > 20)
        for (i in 1 until many.size) assertEquals(many[1].toInt() + i - 1, many[i].take(4).toInt())
        run(connection, "rm -f pen.txt")
    }

    /** Everything in the terminal, also what's further up */
    private fun all(): List<String> {
        longPress(9)
        tap("Select")
        icon("Copy")
        tap("All")
        return copied()!!.lines().map { it.trimEnd() }
    }

    /** The connection was gone. What was there before has to be there afterwards, and the new prompt below it */
    @Test
    fun d_stillThereToRead() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        fun lost() {
            val before = connection.client
            now { connection.run("sudo kill -9 \$PPID") }
            wait("the connection", 60) { connection.client !== before && connection.state.value is Connection.State.Connected }
            wait("the terminal") { now { tab.place() } != null }
            Thread.sleep(1500)
        }
        for (program in listOf("", "less /etc/passwd")) {
            type(tab, "clear; seq 101 108\r")
            Thread.sleep(1000)
            val before = all()
            assertEquals((101..108).map { "$it" }, before.take(8))
            if (program.isNotEmpty()) type(tab, "$program\r")
            Thread.sleep(1000)
            lost()
            val then = all()
            assertEquals("$then", before.take(8), then.take(8))
            assertTrue("$then", then.size >= 10)
        }
    }

    /** The phone is turned while a program has the whole screen for itself. The shell below it has to stay as it was */
    @Test
    fun d_turnedWithNano() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        fun turn(wide: Boolean) {
            if (wide) device.setOrientationLandscape() else device.setOrientationPortrait()
            wait("the turn") { (tab.emulator.dimensions.columns > 70) == wide }
            // The keyboard and nano need a moment, too
            Thread.sleep(2000)
        }
        try {
            // How it's held when nano is opened, and whether it's held like that again when it's closed
            for ((wide, back) in listOf(false to true, false to false, true to true, true to false)) {
                turn(wide)
                type(tab, "clear; seq 101 160\r")
                Thread.sleep(1000)
                type(tab, "nano -i turned.txt\r")
                Thread.sleep(1500)
                type(tab, "some words")
                turn(!wide)
                type(tab, " and more")
                if (back) turn(wide)
                Thread.sleep(500)
                picture("184-nano-turned-$wide-$back")
                type(tab, "\u0018n")
                Thread.sleep(1500)
                type(tab, "echo done\r")
                picture("184-turned-$wide-$back")
                turn(false)
                val then = all()
                assertEquals("$then", (101..160).map { "$it" }, then.take(60))
                assertTrue("$then", then[60].endsWith("nano -i turned.txt") && then[61].endsWith("echo done") && then[62] == "done")
                assertTrue("$then", then.size <= 64)
            }
        } finally {
            device.setOrientationPortrait()
        }
    }

    /** Nano remembers the cursor for itself while it scrolls. The shell's own one has to stay where it was */
    @Test
    fun d_scrolledInNano() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        run(connection, "seq -f 'setting %.0f on;' 1 200 > scrolled.conf")
        tap("Kitchen")
        see("Esc")
        // Only a bit, across the edge, and far up again
        for ((down, up) in listOf(5 to 0, 60 to 0, 90 to 80)) {
            type(tab, "clear; seq 101 160\r")
            Thread.sleep(1000)
            type(tab, "nano scrolled.conf\r")
            Thread.sleep(1500)
            for (key in List(down) { VTermKey.DOWN } + List(up) { VTermKey.UP }) {
                tab.emulator.dispatchKey(0, key)
                Thread.sleep(20)
            }
            Thread.sleep(1000)
            picture("185-nano-scrolled-$down-$up")
            type(tab, "\u0018")
            Thread.sleep(1500)
            type(tab, "echo done\r")
            Thread.sleep(500)
            picture("185-scrolled-$down-$up")
            val then = all()
            assertEquals("$then", (101..160).map { "$it" }, then.take(60))
            assertTrue("$then", then[60].endsWith("nano scrolled.conf") && then[61].endsWith("echo done") && then[62] == "done")
            assertTrue("$then", then.size <= 64)
        }
    }

    private fun paper() = app.desk.papers.single()

    private fun ready() = wait("the bytes") { app.desk.papers.singleOrNull()?.let { it.state == Paper.State.Ready && it.hex != null } == true }

    private fun row(what: String) = see(By.textContains(what), what, 20)

    private fun save() {
        tapIcon("Save")
        wait("saving") { !paper().saving && (!paper().changed || paper().obstacle != null) }
        assertNull(paper().obstacle?.said?.text(app), paper().obstacle)
    }

    @Test
    fun e_hex() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        // A program, a time as in wtmp, a word with letters that aren't in ASCII, and an end
        run(connection, "rm -rf hands; mkdir hands; cd hands; printf '\\177ELF\\001\\002\\000\\000\\200\\226\\230\\000Za\\305\\274\\303\\263\\305\\202\\304\\207 the end' > program; chmod 700 program; sudo install -m 600 program closed; printf 'just a text\\n' > text; printf 'a\\000b' > small.png")
        tap("Kitchen")
        tapIcon("Files")
        there(connection, "/home/tester")
        go(connection, "/home/tester/hands")
        tap("program")
        tap("Open in the editor")
        see("That's not a text")
        picture("184-not-a-text")
        tap("Open in hex")
        ready()
        row("7f 45 4c 46 01 02 00 00  ·ELF····")
        row("80 96 98 00 5a 61 c5 bc  ····Zaż ")
        picture("185-hex")
        // Nothing can happen by accident
        assertTrue(paper().locked)
        assertFalse(device.hasObject(By.text("Ins")))
        tapIcon("Change bytes")
        see("Ins")
        tap("4")
        tap("1")
        row("41 45 4c 46")
        assertTrue(paper().changed)
        tap("4")
        tap("2")
        row("41 42 4c 46 01 02 00 00  ABLF····")
        picture("186-changed")
        save()
        assertEquals("ABLF", run(connection, "head -c 4 hands/program"))
        assertEquals("30 700", run(connection, "stat -c '%s %a' hands/program"))
        // And back
        repeat(4) { tapIcon("Undo") }
        row("7f 45 4c 46")
        save()
        assertArrayEquals(byteArrayOf(0x7f, 0x45), content(connection, "/home/tester/hands/program").copyOf(2))

        // Something new between the others, and something away
        tap("Ins")
        tap("F")
        tap("F")
        tap("Ins")
        row("ff 7f 45 4c 46 01 02 00")
        assertEquals(31, paper().hex!!.length)
        tapIcon("Undo")
        tapIcon("Undo")
        row("7f 45 4c 46 01 02 00 00")
        tap("Del")
        wait("one less") { paper().hex!!.length == 29L }
        row("45 4c 46 01 02 00 00 80")
        tapIcon("Undo")

        // Looking for something, and copying it
        tapIcon("More")
        tap("Find")
        field("THE END")
        tap("Capital letters matter")
        wait("nothing") { tapIcon("Next one"); device.wait(Until.hasObject(By.text("0")), 1_000) }
        tap("Capital letters matter")
        tapIcon("Next one")
        see("7 B · 0x17 – 0x1D")
        picture("187-found")
        tap("Copy text")
        wait("the copy") { clipboard() == "the end" }
        tap("Hex: 7F 45 4C")
        field("c5 bc")
        tapIcon("Next one")
        see("2 B · 0xE – 0xF")
        tap("Copy hex")
        wait("the copy") { clipboard() == "c5 bc" }
        tapIcon("Close")

        // To a place, and a text from there on
        tapIcon("More")
        tap("Go to a byte")
        enter("Like 1234 or 0x4D2, up to 0x1D", "0x1b")
        tap("OK")
        seePart("0x1B · 27")
        tapIcon("More")
        tap("Write a text here")
        see("Write a text here")
        Thread.sleep(500)
        lookAgain()
        steady { see(By.clazz("android.widget.EditText").focused(true), "the field", 10).text = "żółw" }
        tap("OK")
        wait("the text") { paper().hex!!.length == 34L }
        save()
        assertTrue(String(content(connection, "/home/tester/hands/program")).endsWith("Zażółć the żółw"))

        // It's a text to somebody who only wants to read it, and one that is a text has bytes, too
        tapIcon("Back")
        tap("text")
        tap("Open in the editor")
        wait("the text") { app.desk.papers.singleOrNull()?.state == Paper.State.Ready }
        assertNull(paper().hex)
        main { paper().text.insert(0, "not ") }
        tapIcon("More")
        tap("Show in hex")
        see("Save it first?")
        tap("Save")
        ready()
        row("6e 6f 74 20 6a 75 73 74  not just")
        assertEquals("not just a text", run(connection, "cat hands/text"))
        tapIcon("More")
        tap("Show as text")
        wait("the text") { paper().state == Paper.State.Ready && paper().hex == null }
        assertEquals("not just a text\n", paper().text.toString())
        assertFalse(paper().locked)
        tapIcon("Back")

        // One of root, and one that's called a picture
        tap("closed")
        tap("Open in hex")
        see("Open it with sudo")
        tap("Open it with sudo")
        ready()
        row("7f 45 4c 46")
        assertTrue(paper().root)
        tapIcon("Back")
        tap("small.png")
        tap("Open in hex")
        ready()
        row("61 00 62  a·b")
        tapIcon("Back")
        // Something that isn't really a file
        go(connection, "/proc/self")
        main { app.desk.open(connection.host.id, "/proc/version", false, bytes = true) }
        ready()
        assertTrue(paper().fixed)
        assertEquals("Linux", now { String(paper().hex!!.read(0, 5)) })
        main { app.desk.remove(paper()) }
        run(connection, "sudo rm -rf hands")
    }

    /** A field that has no name of its own to tap on */
    private fun field(text: String) {
        lookAgain()
        steady { see(By.clazz("android.widget.EditText"), "the field", 10).text = text }
        Thread.sleep(300)
    }

    @Test
    fun f_hugeHex() {
        main { app.settings.reconnect = false }
        val connection = connect(host { it.copy(name = "Kitchen") })
        run(connection, "rm -rf hands; mkdir hands; cd hands; truncate -s 1400M wtmp; printf 'needle' | dd of=wtmp bs=1 seek=1000000003 conv=notrunc status=none; printf 'end' >> wtmp")
        tap("Kitchen")
        tapIcon("Files")
        there(connection, "/home/tester")
        go(connection, "/home/tester/hands")
        tap("wtmp")
        tap("Open in the editor")
        see("That's not a text")
        val begin = SystemClock.uptimeMillis()
        tap("Open in hex")
        ready()
        android.util.Log.i("SmoothieSSHTest", "1.4 GB open after ${SystemClock.uptimeMillis() - begin} ms")
        row("00000000  00 00 00")
        tapIcon("More")
        tap("Show the end")
        row("57800000  65 6e 64  end")
        picture("188-huge")
        // The server looks for it
        tapIcon("More")
        tap("Find")
        field("needle")
        val then = SystemClock.uptimeMillis()
        tapIcon("Next one")
        see(By.text("6 B · 0x3B9ACA03 – 0x3B9ACA08"), "the needle", 120)
        android.util.Log.i("SmoothieSSHTest", "Found after ${SystemClock.uptimeMillis() - then} ms")
        row("3b9aca00  00 00 00 6e 65 65 64 6c  ···needl")
        picture("189-needle")
        tapIcon("Close")
        tapIcon("Cancel")
        // It's changed and kept, even if the app is gone in the meantime
        tapIcon("Change bytes")
        main { paper().wanted = 1_000_000_003 }
        wait("the place") { paper().wanted == null }
        see("Ins")
        tap("4")
        tap("E")
        row("3b9aca00  00 00 00 4e 65 65 64 6c")
        now { paper().keep() }
        val again = now { Desk(app).find(paper().id) }!!
        assertTrue(again.changed)
        main { again.wake() }
        wait("the bytes") { again.state == Paper.State.Ready }
        assertNotNull(again.hex)
        assertEquals("Needle", now { String(again.hex!!.read(1_000_000_003, 6)) })
        tapIcon("Save")
        wait("saving", 180) { !paper().saving && (!paper().changed || paper().obstacle != null) }
        assertNull(paper().obstacle?.said?.text(app), paper().obstacle)
        assertEquals("Needle 1468006403", run(connection, "cd hands; echo \$(tail -c +1000000004 wtmp | head -c 6) \$(stat -c %s wtmp)"))
        // The connection is gone, and comes back. What's needed then comes by itself
        now { connection.run("sudo pkill -f 'sshd.*tester' &") }
        wait("the loss") { connection.state.value is Connection.State.Lost }
        main { paper().wanted = 500_000_000 }
        row("1dcd6500  .. .. ..")
        main { connection.connect() }
        wait("the connection") { connection.state.value is Connection.State.Connected }
        row("1dcd6500  00 00 00")
        run(connection, "rm -rf hands")
    }
}
