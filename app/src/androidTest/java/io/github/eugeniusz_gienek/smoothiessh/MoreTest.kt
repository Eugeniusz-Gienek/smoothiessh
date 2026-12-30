package io.github.eugeniusz_gienek.smoothiessh

import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.regex.Pattern
import kotlin.concurrent.thread
import kotlin.random.Random

/** What came with 1.1: Mosh, Telnet, ports, sudo, snippets, files for other apps and widgets */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MoreTest : OnPhone() {
    private fun text(connection: Connection, path: String) = runCatching { String(content(connection, path)) }.getOrNull()

    @Test
    fun a_mosh() {
        // The server is a new one, no matter who was there before
        main { app.store.replace(Saved()) }
        tap("Add a server")
        tap("Mosh")
        enter("Address", "tester@$address:2222")
        enter("Name (optional)", "Kitchen")
        device.pressBack()
        picture("70-mosh")
        goTo("Save and connect")
        tap("Save and connect")
        tap("Yes, connect")
        enter("Password of tester", password)
        tap("Remember it")
        tap("OK")
        val connection = app.connections.list.value.single()
        assertEquals(Kind.MOSH, connection.host.kind)
        wait("Mosh") { connection.tab.value?.apart?.value == true }
        val tab = connection.tab.value!!
        wait("its folder") { now { tab.place() }?.folder == "/home/tester" }
        // The keyboard comes up, and the terminal gets smaller
        Thread.sleep(3000)
        type(tab, "cd /srv; stty size > ~/mosh.txt; ps -o comm= -p \$PPID >> ~/mosh.txt\r")
        wait("the file") { text(connection, "/home/tester/mosh.txt")?.lines()?.size == 3 }
        val size = tab.emulator.dimensions
        assertEquals("${size.rows} ${size.columns}\nmosh-server\n", text(connection, "/home/tester/mosh.txt"))
        assertEquals("/srv", now { tab.place() }?.folder)

        // SSH is gone and can't come back for a while. That's only a problem for the files
        type(tab, "sudo setsid sh -c 'iptables -I INPUT -p tcp --dport 2222 -j REJECT; sleep 20; iptables -D INPUT -p tcp --dport 2222 -j REJECT' >/dev/null 2>&1 </dev/null & sleep 1; clear\r")
        Thread.sleep(2500)
        device.executeShellCommand("true")
        type(tab, "sudo pkill -KILL -f 'sshd.*tester'; cd /etc; echo without ssh > ~/mosh.txt\r")
        wait("the end of SSH") { connection.state.value is Connection.State.Returning }
        Thread.sleep(3000)
        assertTrue(connection.state.value is Connection.State.Returning)
        assertTrue(tab.apart.value && tab.alive)
        lookAgain()
        assertFalse(device.hasObject(By.text("Reconnecting…")))
        type(tab, "echo and still here >> ~/mosh.txt\r")
        picture("71-mosh-without-ssh")
        wait("SSH again", 60) { connection.state.value is Connection.State.Connected }
        assertEquals("without ssh\nand still here\n", text(connection, "/home/tester/mosh.txt"))
        assertEquals("/etc", now { tab.place() }?.folder)
        assertEquals(listOf(tab), connection.tabs.value)

        // Another one, in a folder, and files next to it
        main { connection.open("/srv/closed") }
        val second = connection.tab.value!!
        wait("the second one") { now { second.place() }?.folder == "/srv/closed" }
        tapIcon("Files")
        see("mine.txt")
        tapIcon("Back")
        type(second, "exit\r")
        wait("the end of the second one") { connection.tabs.value == listOf(tab) }
        main { app.connections.close(connection) }
        val other = connect(host())
        wait("nothing left on the server", 30) { now { other.run("pgrep -u tester -x mosh-server") }.isNullOrBlank() }
    }

    @Test
    fun b_withoutMoshOnTheServer() {
        val connection = connect(host { it.copy(kind = Kind.MOSH, mosh = "no-such-mosh") })
        val tab = connection.tab.value!!
        assertFalse(tab.apart.value)
        tap("Test server")
        Thread.sleep(1000)
        picture("72-no-mosh")
        type(tab, "cd /srv\r")
        wait("the folder") { now { tab.place() }?.folder == "/srv" }
    }

    @Test
    fun c_telnet() {
        val other = connect(host())
        now { other.run("rm -f telnet.txt") }
        val host = Host(name = "Old switch", address = address, port = 2323, kind = Kind.TELNET)
        main { app.store.put(host) }
        see("Telnet · $address:2323")
        tap("Old switch")
        val connection = app.connections.find(host.id)!!
        fun login(): Tab {
            wait("a connection") { connection.state.value is Connection.State.Connected && connection.tab.value?.alive == true }
            val tab = connection.tab.value!!
            Thread.sleep(3000)
            type(tab, "tester\r")
            Thread.sleep(2000)
            type(tab, "$password\r")
            Thread.sleep(3000)
            type(tab, "echo \$TERM \$(stty size) > ~/telnet.txt; cd /srv\r")
            val size = tab.emulator.dimensions
            wait("the file") { text(other, "/home/tester/telnet.txt") == "xterm-256color ${size.rows} ${size.columns}\n" }
            return tab
        }
        var tab = login()
        picture("73-telnet")
        assertFalse(device.hasObject(By.desc("Files")))
        // The server has had enough
        Thread.sleep(5000)
        now { other.run("rm -f telnet.txt; sudo pkill -KILL telnetd") }
        see("The server has closed the connection")
        picture("73-telnet-closed")
        tap("Reconnect")
        tab = login()
        type(tab, "exit\r")
        wait("the end") { app.connections.find(host.id) == null }

        // Nobody is there
        main { app.connections.open(host.copy(port = 2399)) }
        wait("no connection") { app.connections.find(host.id)!!.state.value is Connection.State.Lost }
        assertEquals("The server is there, but nothing answers on this port", (app.connections.find(host.id)!!.state.value as Connection.State.Lost).why.text(app))
    }

    @Test
    fun d_otherLetters() {
        val connection = connect(host { it.copy(letters = "ISO-8859-2") })
        val tab = connection.tab.value!!
        type(tab, "clear; cat > letters.txt\r")
        Thread.sleep(500)
        type(tab, "Zażółć gęślą\r")
        type(tab, "\u0004")
        val old = "Zażółć gęślą\n".toByteArray(charset("ISO-8859-2"))
        wait("the file") { runCatching { content(connection, "/home/tester/letters.txt") }.getOrNull()?.size == old.size }
        assertArrayEquals(old, content(connection, "/home/tester/letters.txt"))
        type(tab, "cat letters.txt\r")
        tap("Test server")
        Thread.sleep(500)
        picture("74-old-letters")
    }

    /** What the web server there says, or null if nobody is there */
    private fun page(port: Int, proxy: Int? = null): String? = runCatching {
        val socket = if (proxy == null) Socket() else Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", proxy)))
        socket.use {
            it.soTimeout = 10_000
            it.connect(if (proxy == null) InetSocketAddress("127.0.0.1", port) else InetSocketAddress.createUnresolved("localhost", port), 5_000)
            it.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".toByteArray())
            it.getInputStream().bufferedReader().readText().substringAfter("\r\n\r\n")
        }
    }.onFailure { Log.i("SmoothieSSHTest", "Port $port", it) }.getOrNull()

    @Test
    fun e_ports() {
        val own = ServerSocket(19090, 5, InetAddress.getByName("127.0.0.1"))
        thread {
            runCatching {
                while (true) own.accept().use {
                    it.getInputStream().read(ByteArray(1000))
                    it.getOutputStream().write("HTTP/1.0 200 OK\r\n\r\nhello from the phone\n".toByteArray())
                }
            }
        }
        try {
            val here = Forward(way = Forward.Way.HERE, port = 18080, address = "localhost", to = 8088)
            val there = Forward(way = Forward.Way.THERE, port = 28080, address = "localhost", to = 19090)
            val proxy = Forward(way = Forward.Way.ANYWHERE, port = 11080)
            val connection = connect(host { it.copy(name = "Kitchen", forwards = listOf(here, there, proxy)) })
            val states = connection.forwards.states
            wait("open ports") { states.value.values.count { it is Forwards.State.Open } == 3 }
            assertEquals("a page behind the server\n", page(18080))
            assertEquals("a page behind the server\n", page(8088, 11080))
            assertEquals("hello from the phone\n", now { connection.run("curl -s http://localhost:28080/") })

            tap("Kitchen")
            tapIcon("More")
            tap("Port forwarding")
            see("phone:18080 → localhost:8088")
            Thread.sleep(500)
            picture("75-ports")
            tap("phone:18080 → localhost:8088")
            wait("a closed port") { page(18080) == null }
            // A new one, on a port somebody has already: this test
            tap("Forward a port")
            enter("Port on the phone", "19090")
            enter("Port there", "8088")
            // The buttons are there together with the keyboard
            picture("76-new-port-keyboard")
            tap("OK")
            see("Port 19090 of the phone can't be opened. Maybe another app uses it already")
            picture("77-port-taken")
            assertEquals(4, app.store.host(connection.host.id)!!.forwards.size)
            tap("phone:18080 → localhost:8088")
            wait("an open port") { page(18080) == "a page behind the server\n" }
            tap("SOCKS5 · phone:11080")
            wait("no proxy") { proxy.id !in states.value }
            device.pressBack()

            // They come back with the connection, except for what somebody has closed
            val before = now { connection.run("echo \$PPID") }
            now { connection.run("sudo kill -9 \$PPID") }
            wait("another connection", 40) { connection.state.value is Connection.State.Connected && now { connection.run("echo \$PPID") }.let { it != null && it != before } }
            wait("the page again") { page(18080) == "a page behind the server\n" }
            wait("the phone again") { now { connection.run("curl -s http://localhost:28080/") } == "hello from the phone\n" }
            assertEquals(null, page(8088, 11080))
            main { app.connections.close(connection) }
            wait("the end") { page(18080) == null }
        } finally {
            own.close()
        }
    }

    @Test
    fun f_sudo() {
        // The password for logging in is the right one here, too
        val connection = connect(host { it.copy(name = "Kitchen", user = "berta") })
        tap("Kitchen")
        tapIcon("Files")
        tapIcon("As root (sudo)")
        wait("root") { connection.browser.root }
        see("root · Kitchen")
        main { connection.browser.go("/root") }
        see("secret.txt")
        picture("78-as-root")
        assertEquals("only for root\n", text(connection, "/root/secret.txt"))
        val data = Random(7).nextBytes(3_000_000)
        now { connection.files.write("/root/big.bin", false, data.inputStream()) { } }
        assertArrayEquals(data, content(connection, "/root/big.bin"))
        now { connection.files.delete(connection.files.look("/root/big.bin")!!) }
        // Not root any more
        tapIcon("As root (sudo)")
        wait("berta") { !connection.browser.root }
        assertEquals(null, text(connection, "/root/secret.txt"))

        // With a key nobody knows a password, so it has to ask. The first answer is wrong
        val key = now { Keys.create(app, "My phone") }
        now { connection.run("mkdir -p -m 700 .ssh; echo '${key.line}' > .ssh/authorized_keys") }
        main {
            app.connections.close(connection)
            app.store.put(key)
        }
        val second = connect(host { it.copy(name = "Cellar", user = "berta", password = null, key = key.id) })
        tap("Cellar")
        tapIcon("Files")
        tapIcon("As root (sudo)")
        see("Password for sudo")
        enter("Password of berta", "wrong")
        tap("OK")
        see("That wasn't right. Try again.")
        picture("79-password-for-sudo")
        enter("Password of berta", password)
        tap("OK")
        wait("root") { second.browser.root }
        assertEquals("only for root\n", text(second, "/root/secret.txt"))
        main { app.connections.close(second) }

        // And who isn't allowed to do that at all
        val third = connect(host { it.copy(name = "Attic", user = "carl") })
        tap("Attic")
        tapIcon("Files")
        tapIcon("As root (sudo)")
        seePart("You can't use sudo on this server")
        picture("80-no-sudo")
        assertFalse(third.browser.root)
        now { third.files.list("/home/carl") }
    }

    @Test
    fun g_snippets() {
        tapIcon("More")
        tap("Snippets")
        see("No snippets yet")
        tap("Bring snippets over from JuiceSSH")
        allow(1)
        see("New snippets: 2. In JuiceSSH there are 2")
        see("Disk space")
        picture("81-snippets")
        assertEquals(listOf("Disk space" to "df -h", "Update" to "sudo apt update\nsudo apt upgrade"), now { app.store.ready() }.snippets.map { it.name to it.text })
        device.pressBack()

        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        now { connection.run("rm -f snippet.txt") }
        tap("Kitchen")
        tapIcon("More")
        tap("Snippets")
        see("Disk space")
        tap("Add a snippet")
        enter("Name (optional)", "Two lines")
        enter("Command", "cd /srv\npwd > ~/snippet.txt")
        device.pressBack()
        tap("Save")
        Thread.sleep(500)
        picture("82-snippets-in-the-terminal")
        tap("Two lines")
        wait("what it does") { text(connection, "/home/tester/snippet.txt") == "/srv\n" }

        // One that's only written
        val careful = Snippet(name = "Careful", text = "echo careful > ~/snippet.txt", enter = false)
        main { app.store.put(careful) }
        tapIcon("More")
        tap("Snippets")
        tap("Careful")
        Thread.sleep(1500)
        assertEquals("/srv\n", text(connection, "/home/tester/snippet.txt"))
        type(tab, "\r")
        wait("the other one") { text(connection, "/home/tester/snippet.txt") == "careful\n" }
    }

    private fun document(host: Host, path: String) = DocumentsContract.buildDocumentUri(Shelf.AUTHORITY, "${host.id}:$path")

    @Test
    fun h_serverFilesInOtherApps() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val host = connection.host
        now { connection.run("rm -rf shelf; mkdir shelf; echo 'a line from the server' > shelf/note.txt; head -c 20000000 /dev/urandom > shelf/big.bin; sha256sum < shelf/big.bin > /tmp/sum") }
        // From here on, the app has to log in by itself
        main { app.connections.close(connection) }
        device.executeShellCommand("am start -n ${app.packageName}.test/io.github.eugeniusz_gienek.smoothiessh.Opener")
        inPicker("Servers", "Kitchen")
        see("Kitchen").click()
        picture("83-servers-in-the-picker")
        see("shelf").click()
        see("note.txt").click()
        val said = see(By.textStartsWith("Before:"), "what the other app says", 30).text
        assertEquals("Before: a line from the server\nNow: a line from the server\nand one from another app", said)
        device.pressBack()
        val other = connect(host { it.copy(name = "Another way") })
        wait("the file on the server", 30) { text(other, "/home/tester/shelf/note.txt") == "a line from the server\nand one from another app\n" }

        // As every app can do it, but without somebody who taps
        val resolver = app.contentResolver
        val begin = SystemClock.elapsedRealtime()
        val big = resolver.openInputStream(document(host, "/home/tester/shelf/big.bin"))!!.use { it.readBytes() }
        Log.i("SmoothieSSHTest", "Through Android: ${big.size / 1000 / (SystemClock.elapsedRealtime() - begin)} MB/s")
        val sum = java.security.MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
        assertEquals(now { other.run("cut -c-64 /tmp/sum") }!!.trim(), sum)
        // The end first, as with a ZIP file
        resolver.openFileDescriptor(document(host, "/home/tester/shelf/big.bin"), "r")!!.use { file ->
            java.io.FileInputStream(file.fileDescriptor).channel.use {
                assertEquals(big.size.toLong(), it.size())
                for (place in listOf(big.size - 100, 5_000_000, 12)) {
                    val part = java.nio.ByteBuffer.allocate(100)
                    it.read(part, place.toLong())
                    assertArrayEquals(big.copyOfRange(place, place + 100), part.array())
                }
            }
        }
        val folder = document(host, "/home/tester/shelf")
        val new = DocumentsContract.createDocument(resolver, folder, "text/plain", "new.txt")!!
        resolver.openOutputStream(new)!!.use { it.write("new\n".toByteArray()) }
        wait("the new one", 30) { text(other, "/home/tester/shelf/new.txt") == "new\n" }
        resolver.openOutputStream(new, "wa")!!.use { it.write("and more\n".toByteArray()) }
        wait("more of it", 30) { text(other, "/home/tester/shelf/new.txt") == "new\nand more\n" }
        // Written, read and written again at once, by somebody who's faster than the news about it. And the phone is busy, too
        fun read() = resolver.openInputStream(new)!!.use { String(it.readBytes()) }
        Handler(Looper.getMainLooper()).post { Thread.sleep(1500) }
        for (i in 1..20) {
            resolver.openOutputStream(new, "wt")!!.use { it.write("$i\n".toByteArray()) }
            assertEquals("$i\n", read())
            resolver.openOutputStream(new, "wa")!!.use { it.write("and $i\n".toByteArray()) }
            assertEquals("$i\nand $i\n", read())
        }
        // One letter instead of another one. It's as long as before
        resolver.openFileDescriptor(new, "rw")!!.use { java.io.FileOutputStream(it.fileDescriptor).write("3".toByteArray()) }
        assertEquals("30\nand 20\n", read())
        wait("all of them on their way", 60) { File(app.filesDir, "outbox").list().isNullOrEmpty() }
        assertEquals("30\nand 20\n", text(other, "/home/tester/shelf/new.txt"))
        // Many apps save like that: into another file first, and then that one gets the right name
        resolver.openOutputStream(new, "wt")!!.use { it.write("new\nand more\n".toByteArray()) }
        val renamed = DocumentsContract.renameDocument(resolver, new, "renamed.txt")!!
        val inside = DocumentsContract.createDocument(resolver, folder, DocumentsContract.Document.MIME_TYPE_DIR, "inside")!!
        val moved = DocumentsContract.moveDocument(resolver, renamed, folder, inside)!!
        assertEquals("new\nand more\n", text(other, "/home/tester/shelf/inside/renamed.txt"))
        assertTrue(DocumentsContract.deleteDocument(resolver, moved))
        assertEquals("", now { other.run("ls shelf/inside") })

        // What can't be saved there isn't lost
        val notSaved = File(app.phone.home, "Not saved")
        notSaved.deleteRecursively()
        resolver.openOutputStream(document(host, "/etc/hostname"), "wt")!!.use { it.write("mine\n".toByteArray()) }
        wait("it's back", 30) { File(notSaved, "hostname").let { it.exists() && it.readText() == "mine\n" } }
        val told = app.getSystemService(NotificationManager::class.java)
        wait("a notification") { told.activeNotifications.any { it.notification.extras.getString("android.title") == "hostname couldn't be saved on Kitchen" } }
        device.openNotification()
        Thread.sleep(3000)
        picture("84-not-saved")
        device.executeShellCommand("cmd statusbar collapse")
        told.cancelAll()

        // Without a saved password there's nobody who could be asked
        val asks = host { it.copy(name = "Asks", user = "berta", password = null) }
        main { app.store.put(asks) }
        resolver.query(DocumentsContract.buildChildDocumentsUri(Shelf.AUTHORITY, "${asks.id}:"), null, null, null, null)!!.use {
            assertEquals(0, it.count)
            assertEquals("Connect to it once in SmoothieSSH, and let it remember the password", it.extras.getString(DocumentsContract.EXTRA_ERROR))
        }
        // And if somebody doesn't want all that
        main { app.settings.shelf = false }
        try {
            assertTrue(runCatching { resolver.openInputStream(document(host, "/home/tester/shelf/note.txt")) }.isFailure)
        } finally {
            main { app.settings.shelf = true }
        }
    }

    @Test
    fun i_widgets() {
        val other = "${app.packageName}.test"
        device.executeShellCommand("appwidget grantbind --package $other --user 0")
        val kitchen = host { it.copy(name = "Kitchen") }
        val cellar = host { it.copy(name = "Cellar") }
        val snippet = Snippet(name = "Lights on", text = "echo on > ~/lights.txt")
        main {
            app.store.add(mapOf(kitchen to listOf("Home"), cellar to emptyList()))
            app.store.put(snippet)
        }
        val first = connect(kitchen)
        now { first.run("rm -f lights.txt") }
        main { app.connections.close(first) }
        fun home(widget: String) = device.executeShellCommand("am start -n $other/io.github.eugeniusz_gienek.smoothiessh.HomeScreen --es widget $widget")
        home("ServersWidget")
        see("Which servers?")
        picture("85-which-servers")
        tap("Home")
        see("Kitchen")
        assertFalse(device.hasObject(By.text("Cellar")))
        home("ServerWidget")
        see("Which server?")
        tap("Kitchen")
        see("And then?")
        tap("Lights on")
        see("Lights on")
        Thread.sleep(1000)
        picture("86-widgets")

        // One runs the snippet, the other one goes to the server that's open already
        tap("Lights on")
        wait("a connection") { app.connections.find(kitchen.id)?.state?.value is Connection.State.Connected }
        val connection = app.connections.find(kitchen.id)!!
        wait("the lights") { text(connection, "/home/tester/lights.txt") == "on\n" }
        see(By.desc("Paste"), "the terminal", 20)
        val tab = connection.tab.value
        device.executeShellCommand("am start -n $other/io.github.eugeniusz_gienek.smoothiessh.HomeScreen")
        steady { see(By.res(Pattern.compile(".*widget_name")).text("Kitchen"), "the list", 20).click() }
        see(By.desc("Paste"), "the terminal", 20)
        assertEquals(listOf(tab), connection.tabs.value)
        // The snippet once more, in a new terminal: nobody knows what's going on in the first one
        now { connection.run("rm -f lights.txt") }
        device.executeShellCommand("am start -n $other/io.github.eugeniusz_gienek.smoothiessh.HomeScreen")
        tap("Lights on")
        wait("the lights again") { text(connection, "/home/tester/lights.txt") == "on\n" }
        assertEquals(2, connection.tabs.value.size)

        // Another name, and it's there, too
        main { app.store.put(kitchen.copy(name = "New kitchen")) }
        device.executeShellCommand("am start -n $other/io.github.eugeniusz_gienek.smoothiessh.HomeScreen")
        see("New kitchen")
        main { app.settings.look = Look.GREEN }
        Thread.sleep(1500)
        picture("87-widgets-in-green")
        device.executeShellCommand("am start -n $other/io.github.eugeniusz_gienek.smoothiessh.HomeScreen --ez end true")
        Thread.sleep(1000)
        device.executeShellCommand("am start -W -n ${app.packageName}/.MainActivity")
        // No other app can do what a widget does
        assertFalse(app.packageManager.getActivityInfo(android.content.ComponentName(app, JumpActivity::class.java), PackageManager.GET_META_DATA).exported)
    }

    @Test
    fun j_savedAndBackAgain() {
        val all = Saved(
            hosts = listOf(
                Host(
                    "1", "Box", "box.example.org", 22, "me", kind = Kind.MOSH, mosh = "/opt/mosh-server", moshPorts = "60000:60010",
                    forwards = listOf(Forward("a", Forward.Way.HERE, 8080, "localhost", 80), Forward("b", Forward.Way.ANYWHERE, 1080, begin = false, others = true)),
                ),
                Host("2", "Old switch", "10.0.0.2", 23, kind = Kind.TELNET, letters = "IBM437", asking = Asking.NEVER),
            ),
            snippets = listOf(Snippet("s", "Logs", "journalctl -f", enter = false)),
        )
        assertEquals(all, Saved.from(JSONObject(all.json().toString())))
        // What version 1.0 has written
        val old = """{"hosts":[{"id":"1","name":"","address":"a","port":22,"user":"me"}],"keys":[],"known":[]}"""
        assertEquals(Saved(listOf(Host("1", "", "a", 22, "me"))), Saved.from(JSONObject(old)))
    }
}
