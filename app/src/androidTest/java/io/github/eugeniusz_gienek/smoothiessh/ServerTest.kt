package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.eugeniusz_gienek.smoothiessh.ui.clipboard
import io.github.eugeniusz_gienek.smoothiessh.ui.copy
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random

/** With a real server: .github/servers.sh starts it on the computer the emulated phone runs on */
@RunWith(AndroidJUnit4::class)
@org.junit.FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ServerTest {
    @get:Rule
    val rule = object : TestWatcher() {
        override fun starting(description: Description) = clean()
        override fun failed(e: Throwable, description: Description) {
            // Sometimes there can't be a picture
            val all = ByteArrayOutputStream().also { runCatching { device.dumpWindowHierarchy(it) } }.toString()
            Log.i("SmoothieSSHTest", "On the screen: " + Regex("(?:text|content-desc)=\"([^\"]+)\"").findAll(all).joinToString(" | ") { it.groupValues[1] })
            picture("failed-${description.methodName}")
        }

        override fun finished(description: Description) = close()
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.app
    private lateinit var activity: ActivityScenario<MainActivity>
    private val address = InstrumentationRegistry.getArguments().getString("host") ?: "10.0.2.2"
    private val password = "a secret"
    private val config = "server {\n\tlisten 80;\n    root /srv/it's here;\n    location / {\n        try_files \$uri =404;\n    }\n}\n"

    private fun clean() = runBlocking {
        device.executeShellCommand("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        val saved = app.store.ready()
        main {
            app.connections.list.value.forEach(app.connections::close)
            saved.hosts.forEach(app.store::remove)
            saved.keys.forEach(app.store::remove)
            saved.groups.forEach(app.store::remove)
            app.settings.group = ""
            app.settings.margin = 0
            app.settings.lastBackup = 0
            app.settings.look = Look.RASPBERRY
            app.settings.colors = Colors.SMOOTHIE
            app.settings.night = Night.PHONE
            app.settings.black = false
            app.settings.interfaceSize = 1f
            app.settings.textSize = 12f
            app.settings.bell = Bell.OFF
            app.settings.terminal = Settings.TERMINALS.first()
            app.settings.reconnect = true
            app.settings.lock = Locking.OFF
            app.lock.unlock()
        }
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun close() {
        main { app.connections.list.value.forEach(app.connections::close) }
        activity.close()
    }

    private fun main(what: () -> Unit) = instrumentation.runOnMainSync(what)

    private fun wait(what: String, seconds: Int = 20, until: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!until()) {
            if (SystemClock.uptimeMillis() > end) {
                throw AssertionError("Waited too long for: $what")
            }
            Thread.sleep(50)
        }
    }

    private fun <T> now(what: suspend () -> T): T = runBlocking { withTimeout(60_000) { what() } }

    @Suppress("DEPRECATION")
    private val webp = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun picture(name: String) {
        Thread.sleep(1000)
        val folder = File(app.getExternalFilesDir(null), "pictures").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { picture ->
            File(folder, "$name.webp").outputStream().use { picture.compress(webp, 70, it) }
        }
    }

    // Used from outside, as a finger would

    private fun see(text: String, seconds: Int = 20) = see(By.text(text), text, seconds)

    private fun seePart(text: String) = see(By.textContains(text), text, 20)

    private fun see(what: BySelector, text: String, seconds: Int): UiObject2 {
        repeat(seconds / 4) {
            device.wait(Until.findObject(what), 4_000)?.let { return it }
            lookAgain()
        }
        throw AssertionError("Not on the screen: $text")
    }

    /** It remembers what was on the screen and doesn't always notice a change */
    private fun lookAgain() {
        val eyes = instrumentation.uiAutomation
        // Before Android 14, that's a side effect of this
        if (Build.VERSION.SDK_INT >= 34) eyes.clearCache() else eyes.serviceInfo = eyes.serviceInfo
    }

    private fun tap(text: String) {
        steady { see(text).click() }
        device.waitForIdle()
    }

    /** A page can be drawn once more between finding something and touching it */
    private fun <T> steady(what: () -> T): T {
        repeat(4) {
            try {
                return what()
            } catch (_: StaleObjectException) {
                Thread.sleep(300)
            }
        }
        return what()
    }

    /** One with this description. If there are several, the one at the top: Android has a "Back" at the bottom, too */
    private fun icon(description: String): UiObject2 {
        device.wait(Until.hasObject(By.desc(description)), 20_000)
        return device.findObjects(By.desc(description)).minByOrNull { it.visibleBounds.top } ?: throw AssertionError("Not on the screen: $description")
    }

    private fun tapIcon(description: String) {
        steady { icon(description).click() }
        device.waitForIdle()
    }

    /** All at once. Pressing the keys from outside sometimes loses one while the keyboard opens, and nobody types that fast */
    private fun enter(field: String, text: String) {
        tap(field)
        Thread.sleep(700)
        lookAgain()
        steady { see(By.clazz("android.widget.EditText").focused(true), "the field", 10).text = text }
        Thread.sleep(300)
    }

    /** Every size the terminal had while something was done */
    private fun sizes(tab: Tab, what: () -> Unit): List<String> {
        val all = mutableListOf<String>()
        val done = AtomicBoolean()
        val watcher = thread {
            while (!done.get()) {
                val now = tab.emulator.dimensions.let { "${it.columns}x${it.rows}" }
                if (all.lastOrNull() != now) all += now
                Thread.sleep(2)
            }
        }
        try {
            what()
            Thread.sleep(1500)
        } finally {
            done.set(true)
            watcher.join()
        }
        return all
    }

    /** On this line of the terminal, near its beginning */
    private fun longPress(line: Int) {
        val density = app.resources.displayMetrics.density
        val top = icon("Back").visibleBounds.centerY() + 24 * density
        val x = (30 * density).toInt()
        val y = (top + (line + 0.5f) * app.settings.textSize * density * 1.17f).toInt()
        device.swipe(x, y, x, y, 160)
        Thread.sleep(500)
    }

    /** Next to a selection there's a "Copy", too. This one is in the menu, right above the others */
    private fun copyFromMenu() {
        val left = see("Select all").visibleBounds.left
        device.findObjects(By.text("Copy")).minBy { abs(it.visibleBounds.left - left) }.click()
        device.waitForIdle()
    }

    /** Further down on the page, if there's more of it */
    private fun down(pages: Float) {
        Thread.sleep(300)
        lookAgain()
        // Some rows scroll sideways
        steady { device.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.height() }?.scroll(Direction.DOWN, pages) }
        device.waitForIdle()
    }

    /** Down to something that's further down on a long page */
    private fun goTo(text: String) {
        repeat(12) {
            lookAgain()
            val found = device.findObject(By.text(text))
            // What's below it should be there, too
            if (found != null && found.visibleBounds.bottom < device.displayHeight * 4 / 5) return
            down(if (found == null) 0.4f else 0.2f)
        }
        see(text)
    }

    /** What Android asks, until it doesn't ask any more */
    private fun allow(times: Int) {
        var done = 0
        for (attempt in 1..times * 8) {
            lookAgain()
            val button = device.wait(Until.findObject(By.text(Pattern.compile("allow", Pattern.CASE_INSENSITIVE))), 1_000)
            if (button == null) {
                if (done >= times) return
            } else if (runCatching { button.click() }.isSuccess) {
                done++
                Thread.sleep(1500)
            }
        }
    }

    private fun clipboard(): String? {
        var text: String? = null
        activity.onActivity { text = it.clipboard() }
        return text
    }

    private fun host(change: (Host) -> Host = { it }) = change(Host(name = "Test server", address = address, port = 2222, user = "tester", password = password))

    /** Without the pages, for what has nothing to do with them */
    private fun connect(host: Host): Connection {
        main {
            app.store.put(host)
            app.connections.open(host)
        }
        val connection = app.connections.find(host.id)!!
        wait("an answer") {
            (connection.question.value as? Question.Server)?.answer?.complete(true)
            connection.state.value !is Connection.State.Connecting
        }
        val state = connection.state.value
        assertTrue((state as? Connection.State.Lost)?.why?.text(app) ?: "", state is Connection.State.Connected)
        wait("a terminal") { now { connection.tab.value?.place() } != null }
        return connection
    }

    private fun type(tab: Tab, text: String) = text.forEach {
        if (it < ' ' && it != '\r') tab.emulator.dispatchCharacter(4, it.code + 64 + 32) else tab.emulator.dispatchCharacter(0, it.code)
    }

    private fun content(connection: Connection, path: String): ByteArray = now { ByteArrayOutputStream().also { connection.files.read(path, it) { } }.toByteArray() }

    private fun input(view: View): View? {
        if (view.javaClass.simpleName == "ImeInputView") return view
        return (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { input(group.getChildAt(it)) } }
    }

    @Test
    fun a_fromTheFirstPageToAFile() {
        picture("01-no-servers")
        tap("Add a server")
        enter("Address", "tester@$address:2222")
        enter("Name (optional)", "Kitchen")
        picture("02-new-server")
        device.pressBack()
        tap("Save and connect")
        see("Is this your server?")
        picture("03-fingerprint")
        tap("Yes, connect")
        // The wrong one first
        see("Password of tester")
        enter("Password of tester", "wrong")
        tap("OK")
        see("That wasn't right. Try again.")
        picture("04-password")
        enter("Password of tester", password)
        tap("Remember it")
        tap("OK")
        val connection = app.connections.list.value.single()
        wait("the terminal") { now { connection.tab.value?.place() } != null }
        assertEquals(password, app.store.host(connection.host.id)!!.password)
        val tab = connection.tab.value!!

        type(tab, "mkdir -p ~/site/conf; cd ~/site/conf; clear\r")
        wait("the folder") { now { tab.place() }?.folder == "/home/tester/site/conf" }
        type(tab, "nano -i new.conf\r")
        Thread.sleep(1500)
        main { app.copy(config) }
        tapIcon("Paste")
        picture("05-pasted-into-nano")
        type(tab, "\u000f\r")
        Thread.sleep(500)
        type(tab, "\u0018")
        wait("the file") { now { connection.files.look("/home/tester/site/conf/new.conf") } != null }
        assertEquals(config, String(content(connection, "/home/tester/site/conf/new.conf")))

        type(tab, "ls -la --color; head -c 700000 /dev/urandom > photo.jpg; mkdir -p backup; ln -sf /var/log logs; touch .hidden\r")
        picture("06-terminal")
        // Out of a full screen program, the background has to be the same as before
        val background = Colors.SMOOTHIE.background
        val whole = instrumentation.uiAutomation.takeScreenshot()!!.copy(Bitmap.Config.ARGB_8888, false)
        val black = (0 until whole.width step 3).sumOf { x -> (300 until 700 step 3).count { y -> whole.getPixel(x, y) == 0xff000000.toInt() } }
        assertTrue("$black black pixels on ${Integer.toHexString(background)}", black < 50)
        tapIcon("Files")
        see("new.conf")
        see("photo.jpg")
        see("logs")
        assertFalse(device.hasObject(By.text(".hidden")))
        picture("07-files")
        tap("photo.jpg")
        see("Save to another folder…")
        picture("08-what-to-do")
        if (Build.VERSION.SDK_INT >= 29) {
            tap("Save to Downloads")
            see("On your phone: photo.jpg")
            picture("09-downloaded")
            val transfer = connection.transfers.list.value.single()
            val uri = now { transfer.result.await() }.single()
            val saved = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertArrayEquals(content(connection, "/home/tester/site/conf/photo.jpg"), saved)
            app.contentResolver.delete(uri, null, null)
        } else {
            // It would need a permission for that
            assertFalse(device.hasObject(By.text("Save to Downloads")))
            device.pressBack()
        }

        // Into a folder, and up again on the way there
        tap("backup")
        see("Nothing in here")
        tap("conf")
        see("new.conf")

        // Somebody else's app sends a file that's there already
        val file = File(app.cacheDir, "shared/test/new.conf").apply { parentFile!!.mkdirs(); writeText("from the phone\n") }
        main { app.incoming.value = listOf(FileProvider.getUriForFile(app, app.packageName + ".files", file)) }
        see("Put here")
        picture("10-from-another-app")
        tap("Put here")
        see("Keep both")
        picture("11-already-there")
        tap("Keep both")
        see("new (1).conf")
        assertEquals("from the phone\n", String(content(connection, "/home/tester/site/conf/new (1).conf")))
        assertEquals(config, String(content(connection, "/home/tester/site/conf/new.conf")))
    }

    @Test
    fun b_clipboardOfTheKeyboard() {
        val connection = connect(host())
        val tab = connection.tab.value!!
        tap("Test server")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        type(tab, "cd; nano -i keyboard.txt\r")
        Thread.sleep(1500)
        // What a keyboard does when one taps something in its own clipboard
        activity.onActivity { it.window.decorView.let(::input)!!.onCreateInputConnection(EditorInfo())!!.commitText(config, 1) }
        Thread.sleep(700)
        type(tab, "\u000f\r")
        Thread.sleep(500)
        type(tab, "\u0018")
        wait("the file") { now { connection.files.look("/home/tester/keyboard.txt") } != null }
        assertEquals(config, String(content(connection, "/home/tester/keyboard.txt")))
    }

    @Test
    fun c_severalTerminals() {
        val connection = connect(host())
        val first = connection.tab.value!!
        main { connection.open("/usr/share") }
        val second = connection.tab.value!!
        assertTrue(first !== second)
        wait("the second one") { now { second.place() } != null }
        assertEquals(Where.Place("/usr/share", true), now { second.place() })
        type(first, "cd /var/log\r")
        wait("the first one") { now { first.place() }?.folder == "/var/log" }
        assertEquals("/usr/share", now { second.place() }?.folder)
        type(second, "sudo -i\r")
        wait("another user") { now { second.place() }?.certain == false }
        assertEquals("/usr/share", now { second.place() }?.folder)
        tap("Test server")
        see("Terminal 2")
        picture("12-two-terminals")
        // The shell ends, and the terminal with it
        type(second, "exit\r")
        wait("the user from before") { now { second.place() }?.certain == true }
        // sudo throws away what's typed while it ends
        Thread.sleep(1000)
        type(second, "exit\r")
        wait("the end of it") { connection.tabs.value.size == 1 }
        type(first, "exit\r")
        wait("the end of the connection") { app.connections.list.value.isEmpty() }
    }

    @Test
    fun d_bigFilesAndReplacing() {
        val connection = connect(host())
        val data = Random(1).nextBytes(30_000_000)
        val file = File(app.cacheDir, "shared/test/big.bin").apply { parentFile!!.mkdirs(); writeBytes(data) }
        val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
        connection.let { now { it.run("echo old > ~/big.bin; chmod 640 ~/big.bin") } }
        fun wait(transfer: Transfer): Float {
            val begin = SystemClock.elapsedRealtime()
            now { transfer.result.await() }
            assertEquals(emptyList<String>(), transfer.state.value.problems.map { "${it.first}: ${it.second.text(app)}" })
            return data.size / 1000f / (SystemClock.elapsedRealtime() - begin)
        }
        val up = wait(connection.transfers.upload(listOf(Transfers.Upload(uri, "big.bin", data.size.toLong(), true)), "/home/tester"))
        val there = now { connection.files.look("/home/tester/big.bin") }!!
        assertEquals(data.size.toLong(), there.size)
        assertEquals("rw-r-----", Paths.rights(there.mode))
        assertFalse(now { connection.files.list("/home/tester") }.any { "smoothiessh" in it.name })
        val copies = SharedCopies(app)
        val transfer = connection.transfers.download(listOf(there), copies)
        val down = wait(transfer)
        assertArrayEquals(data, app.contentResolver.openInputStream(now { transfer.result.await() }.single())!!.use { it.readBytes() })
        Log.i("SmoothieSSHTest", "Up %.1f MB/s, down %.1f MB/s".format(up, down))
        // Where nothing can be created, but the file itself may be changed
        val direct = connection.transfers.upload(listOf(Transfers.Upload(uri, "mine.txt", data.size.toLong(), true)), "/srv/closed")
        wait(direct)
        assertEquals(data.size.toLong(), now { connection.files.look("/srv/closed/mine.txt") }?.size)
        // And where nothing may be done at all, it says why
        val no = connection.transfers.upload(listOf(Transfers.Upload(uri, "new.txt", 1, false)), "/srv/closed")
        now { no.result.await() }
        assertEquals("You're not allowed to do that on the server", no.state.value.problems.single().second.text(app))
    }

    @Test
    fun e_foldersAndCleaningUp() {
        val connection = connect(host())
        now { connection.run("rm -rf ~/tree; mkdir -p ~/tree/a/b ~/tree/ż; echo 1 > ~/tree/1; echo 2 > ~/tree/a/b/2; echo 3 > ~/tree/ż/3; ln -s .. ~/tree/a/up") }
        val tree = now { connection.files.look("/home/tester/tree") }!!
        if (Build.VERSION.SDK_INT >= 29) {
            val transfer = connection.transfers.download(listOf(tree), DownloadFolder(app))
            val uris = now { transfer.result.await() }
            assertEquals(emptyList<String>(), transfer.state.value.problems.map { "${it.first}: ${it.second.text(app)}" })
            assertEquals(setOf("1\n", "2\n", "3\n"), uris.map { uri -> app.contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) } }.toSet())
            uris.forEach { app.contentResolver.delete(it, null, null) }
        }
        now { connection.files.rename("/home/tester/tree/1", "/home/tester/tree/one") }
        now { connection.files.newFolder("/home/tester/tree/new") }
        assertEquals(setOf("a", "one", "ż", "new"), now { connection.files.list("/home/tester/tree") }.map { it.name }.toSet())
        now { connection.files.delete(tree) }
        assertEquals(null, now { connection.files.look("/home/tester/tree") })
        // The link inside led to a folder above. That's still there
        assertTrue(now { connection.files.look("/home/tester") }!!.folder)
    }

    @Test
    fun f_keys() {
        val key = now { Keys.create(app, "My phone") }
        assertEquals("ssh-ed25519", key.type)
        val withPassword = connect(host())
        now { withPassword.run("mkdir -p ~/.ssh; echo '${key.line}' >> ~/.ssh/authorized_keys; chmod -R go= ~/.ssh") }
        // Others, made by ssh-keygen: with a passphrase, and an old one
        now { withPassword.run("rm -f ~/k1* ~/k2*; ssh-keygen -q -t ed25519 -N 'opens it' -f ~/k1; ssh-keygen -q -t rsa -b 3072 -m PEM -N '' -f ~/k2; cat ~/k1.pub ~/k2.pub >> ~/.ssh/authorized_keys") }
        val text1 = String(content(withPassword, "/home/tester/k1"))
        val text2 = String(content(withPassword, "/home/tester/k2"))
        assertTrue(runCatching { now { Keys.read(app, "k1", text1, null, true) } }.exceptionOrNull() is Keys.Locked)
        assertTrue(runCatching { now { Keys.read(app, "k1", text1, "wrong", true) } }.exceptionOrNull() is Keys.Locked)
        val locked = now { Keys.read(app, "k1", text1, "opens it", true) }
        val old = now { Keys.read(app, "k2", text2, null, true) }
        assertTrue(String(content(withPassword, "/home/tester/k2.pub")).startsWith("${old.type} ${old.public}"))
        main { app.connections.close(withPassword) }
        for (one in listOf(key, locked, old)) {
            main { app.store.put(one) }
            val connection = connect(host { it.copy(password = null, key = one.id) })
            main { app.connections.close(connection) }
        }
    }

    @Test
    fun g_lostAndBackAgain() {
        main { app.settings.reconnect = false }
        val connection = connect(host())
        val tab = connection.tab.value!!
        type(tab, "echo before\r")
        tap("Test server")
        now { connection.run("sudo pkill -f 'sshd.*tester' &") }
        wait("the loss") { connection.state.value is Connection.State.Lost }
        see("Reconnect")
        picture("13-lost")
        tap("Reconnect")
        wait("the connection") { connection.state.value is Connection.State.Connected }
        assertTrue(tab === connection.tab.value)
        wait("the terminal") { now { tab.place() } != null }
        type(tab, "cd /etc\r")
        wait("the folder") { now { tab.place() }?.folder == "/etc" }
        assertEquals("/etc", now { tab.place() }?.folder)
        assertTrue(now { connection.files.list("/etc") }.any { it.name == "passwd" })
    }

    @Test
    fun h_anotherServerAtTheSameAddress() {
        val host = host()
        connect(host).let { main { app.connections.close(it) } }
        val known = now { app.store.ready() }.known.single { it.server == "$address:2222" }
        main { app.store.trust(known.copy(key = "AAAA" + known.key.drop(4).reversed().replace("=", "A"))) }
        main { app.connections.open(host) }
        val connection = app.connections.find(host.id)!!
        wait("the question") { connection.question.value is Question.Server }
        tap("Test server")
        see("This isn't the same server as before!")
        picture("14-another-server")
        tap("Cancel")
        wait("the end") { connection.state.value is Connection.State.Lost }
        main { app.store.trust(known) }
        // Nobody there, and nothing listening
        for ((port, text) in listOf(2299 to "The server is there, but no SSH is running on this port")) {
            val nothing = host.copy(id = "nothing", port = port)
            main { app.connections.open(nothing) }
            wait("an answer", 30) { app.connections.find("nothing")!!.state.value is Connection.State.Lost }
            assertEquals(text, (app.connections.find("nothing")!!.state.value as Connection.State.Lost).why.text(app))
        }
    }

    @Test
    fun i_otherPages() {
        val key = now { Keys.create(app, "My phone") }
        main {
            app.store.put(key)
            app.store.put(host { it.copy(name = "Kitchen", key = key.id) })
            app.store.put(host { it.copy(name = "", address = "192.168.0.7", port = 22, user = "root") })
        }
        see("Kitchen")
        picture("15-servers")
        tapIcon("More")
        tap("Keys")
        see("My phone")
        picture("16-keys")
        tapIcon("Back")
        tapIcon("More")
        tap("Settings")
        see("Colours and text of the app")
        picture("17-settings")
        device.executeShellCommand("cmd uimode night yes")
        picture("18-settings-at-night")
        tapIcon("Back")
        picture("19-servers-at-night")
        device.executeShellCommand("cmd uimode night no")
    }

    @Test
    fun j_longPressIsTheRightButton() {
        val connection = connect(host())
        val tab = connection.tab.value!!
        tap("Test server")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        type(tab, "cd; rm -f right*.txt; clear; echo strawberry banana\r")
        Thread.sleep(3000)
        val size = tab.emulator.dimensions.let { "${it.columns}x${it.rows}" }

        // The menu, and closing it again with a tap next to it
        assertEquals(listOf(size), sizes(tab) {
            longPress(0)
            see("Select")
            see("Select all")
            assertFalse(device.hasObject(By.text("Copy")))
            picture("20-long-press")
            device.click(device.displayWidth - 20, device.displayHeight / 3)
            assertTrue(device.wait(Until.gone(By.text("Select all")), 5_000))
        })
        // Selecting a word and copying it
        assertEquals(listOf(size), sizes(tab) {
            longPress(0)
            tap("Select")
            see("Copy")
            picture("21-selected")
            longPress(6)
            see("Select all")
            assertFalse(device.hasObject(By.text("Select")))
            picture("22-long-press-with-something-selected")
            copyFromMenu()
            assertTrue(device.wait(Until.gone(By.text("Select all")), 5_000))
        })
        assertEquals("strawberry", clipboard())
        // Two taps select a word, too, and the menu of the terminal itself is there then
        assertEquals(listOf(size), sizes(tab) {
            longPress(0)
            tap("Select")
            tapIcon("More options")
            see("Mode: Character")
            Thread.sleep(1000)
            device.pressBack()
            Thread.sleep(1500)
            longPress(6)
            copyFromMenu()
        })

        // Pasting, from this menu and from the one at the top
        main { app.copy(config) }
        for ((name, paste) in listOf<Pair<String, () -> Unit>>("right1" to { longPress(3); tap("Paste") }, "right2" to { tapIcon("More"); tap("Paste") })) {
            type(tab, "nano -i $name.txt\r")
            Thread.sleep(1500)
            assertEquals(listOf(size), sizes(tab, paste))
            type(tab, "\u000f\r")
            Thread.sleep(500)
            type(tab, "\u0018")
            wait("the file") { now { connection.files.look("/home/tester/$name.txt") } != null }
            assertEquals(config, String(content(connection, "/home/tester/$name.txt")))
        }

        // The keyboard closes and opens: one step each, and the same as before
        val without = sizes(tab) { device.pressBack() }
        assertEquals("$without", 2, without.size)
        // It doesn't come back for the menu
        assertEquals(without.takeLast(1), sizes(tab) {
            longPress(0)
            tap("Select")
            see("Copy")
            longPress(8)
            copyFromMenu()
        })
        val again = sizes(tab) { device.click(device.displayWidth / 2, device.displayHeight / 2) }
        assertEquals(listOf(without.last(), size), again)
    }

    @Test
    fun k_fromJuiceSsh() {
        val key = now { Keys.create(app, "My phone") }
        main { app.store.put(key) }
        tapIcon("More")
        tap("Bring servers over from JuiceSSH")
        // Android asks, once for the servers and once for their groups
        allow(2)
        see("Import 8 servers")
        picture("23-from-juicessh")
        tap("Home")
        see("Import 2 servers")
        tap("Import 2 servers")
        tap("I'll enter the login")
        enter("User name", "root")
        tap("My phone")
        picture("24-who-are-you")
        tap("Import")
        see("Import 6 servers")
        see("Already here")
        tap("Import 6 servers")
        tap("I'll enter the login")
        tap("Import")
        see("That's all of them")
        picture("25-all-of-them")
        val hosts = now { app.store.ready() }.hosts.associateBy { it.title }
        assertEquals(setOf("Media box", "Router", "search.example.org", "Far away", "Cinema", "Aquarium", "Vault", "Attic"), hosts.keys)
        assertEquals("root@192.168.0.11", hosts["Media box"]!!.subtitle)
        assertEquals(key.id, hosts["Media box"]!!.key)
        assertEquals("root@192.168.0.1:2222", hosts["Router"]!!.subtitle)
        assertEquals("vpn.example.org:443", hosts["Far away"]!!.subtitle)
        assertEquals(null, hosts["Far away"]!!.key)
        val groups = now { app.store.ready() }.groups.associate { group -> group.name to group.hosts.map { app.store.host(it)!!.title }.toSet() }
        assertEquals(mapOf("Home" to setOf("Media box", "Router"), "Internet" to setOf("Far away"), "Rack" to setOf("Cinema", "Aquarium", "Vault", "Attic")), groups)
        // As if they came from a version without groups
        main { now { app.store.ready() }.groups.forEach(app.store::remove) }
        tap("Bring them, too")
        assertTrue(device.wait(Until.gone(By.text("Bring them, too")), 5_000))
        assertEquals(setOf("Home", "Internet", "Rack"), now { app.store.ready() }.groups.map { it.name }.toSet())
        tapIcon("Back")
        see("vpn.example.org:443 · user name missing")
        picture("26-brought-over")
        // Without a user name there's no connection, but the page to fill it in
        tap("Far away")
        see("Edit server")
    }

    @Test
    fun l_juiceSshLeavesAKey() {
        assertTrue(now { app.store.ready() }.known.none { it.server.endsWith(":2224") })
        tapIcon("More")
        tap("Bring servers over from JuiceSSH")
        allow(2)
        tap("Rack")
        tap("Import 4 servers")
        picture("27-two-ways")
        tap("With a key of its own")
        see("This line is added")
        picture("28-what-happens")
        // Nothing yet, not even the key
        assertTrue(now { app.store.ready() }.keys.isEmpty())
        tap("Add the key to 4 servers")
        allow(1)
        // Two of them can't work
        see("Add the key to 2 servers", 120)
        picture("29-keys-on-servers")
        assertEquals(2, device.findObjects(By.text("Works. SmoothieSSH can log in now")).size)
        see("JuiceSSH didn't log in. Nothing was changed there.")
        seePart("Permission denied")

        val saved = now { app.store.ready() }
        val key = saved.keys.single()
        val hosts = saved.hosts.associateBy { it.title }
        assertEquals(setOf("Cinema", "Aquarium"), hosts.keys)
        assertEquals("anna@10.0.2.2:2224", hosts["Cinema"]!!.subtitle)
        assertEquals("filip@10.0.2.2:2224", hosts["Aquarium"]!!.subtitle)
        assertTrue(hosts.values.all { it.key == key.id && it.password == null })
        // It's the server JuiceSSH knows, so nobody has to be asked
        assertEquals(1, saved.known.count { it.server == "10.0.2.2:2224" })

        // Trying again doesn't touch those that work
        tap("Add the key to 2 servers")
        see("Stop")
        see("Add the key to 2 servers", 90)
        tap("To my servers")
        tap("Rack")
        see("anna@10.0.2.2:2224")
        picture("30-servers-with-keys")
        assertEquals(2, now { app.store.ready() }.hosts.size)

        val cinema = connect(hosts["Cinema"]!!)
        assertEquals(Authorize.line(key) + "\n", String(content(cinema, "/home/anna/.ssh/authorized_keys")))
        val aquarium = connect(hosts["Aquarium"]!!)
        val lines = String(content(aquarium, "/home/filip/.ssh/authorized_keys")).lines()
        // The one from before had no new line at its end
        assertTrue("$lines", lines[0].startsWith("ssh-ed25519 ") && lines[0].endsWith(" laptop"))
        assertEquals(listOf(Authorize.line(key), ""), lines.drop(1))
    }

    @Test
    fun m_groups() {
        for (name in listOf("Kitchen", "Media box", "Router")) main { app.store.put(host { it.copy(name = name) }) }
        see("Kitchen")
        tapIcon("More")
        tap("New group")
        enter("Name of the group", "Home")
        device.pressBack()
        tap("Media box")
        tap("Router")
        picture("31-new-group")
        tap("Save")
        // It's the one that's shown now
        see("Home")
        see("Router")
        assertTrue(device.wait(Until.gone(By.text("Kitchen")), 5_000))
        picture("32-group")
        tap("All")
        see("Kitchen")
        tap("Home")

        // A new server goes there, too
        tap("Add a server")
        enter("Address", "me@192.168.0.9")
        device.pressBack()
        down(2f)
        tap("More options")
        down(2f)
        see("As in the settings (xterm-256color)")
        picture("33-more-options")
        tap("Terminal type")
        tap("vt100")
        tap("Save")
        see("me@192.168.0.9")
        val new = now { app.store.ready() }.hosts.single { it.user == "me" }
        assertEquals("vt100", new.terminal)
        assertFalse(new.agent)
        assertEquals(3, now { app.store.ready() }.groups.single().hosts.size)

        tapIcon("More")
        tap("Edit this group")
        tap("Router")
        tap("Save")
        see("Media box")
        // The page before needs a moment to go
        assertTrue(device.wait(Until.gone(By.text("Router")), 5_000))
        // Everything is still there after it was written down
        val saved = now { app.store.ready() }
        assertEquals(saved, Saved.from(JSONObject(saved.json().toString())))
        // And so is what somebody had in a version before there were groups
        val old = """{"version":1,"hosts":[{"id":"1","name":"Old one","address":"192.168.0.5","port":22,"user":"root","password":"x"},{"id":"2","name":"","address":"box","port":2222,"user":"me","key":"k"}],
            "keys":[{"id":"k","name":"My phone","type":"ssh-ed25519","public":"AAAA","private":"p","locked":false}],"known":[{"server":"box:2222","type":"ssh-ed25519","key":"AAAA"}]}"""
        val read = Saved.from(JSONObject(old))
        assertEquals(listOf(Host("1", "Old one", "192.168.0.5", 22, "root", password = "x"), Host("2", "", "box", 2222, "me", key = "k")), read.hosts)
        assertEquals(1, read.keys.size)
        assertEquals(1, read.known.size)
        assertTrue(read.groups.isEmpty())
        tapIcon("More")
        tap("Delete this group")
        see("Delete the group Home?")
        tap("Delete")
        see("Kitchen")
        see("Router")
        assertTrue(now { app.store.ready() }.groups.isEmpty())
        assertEquals(4, now { app.store.ready() }.hosts.size)
    }

    @Test
    fun n_typeOfTerminal() {
        fun type(connection: Connection): String {
            type(connection.tab.value!!, "cd; echo \$TERM > term.txt\r")
            Thread.sleep(1000)
            return String(content(connection, "/home/tester/term.txt")).trim()
        }
        assertEquals("xterm-256color", type(connect(host())))
        app.settings.terminal = "linux"
        val linux = connect(host { it.copy(id = "linux") })
        assertEquals("linux", type(linux))
        assertEquals("vt100", type(connect(host { it.copy(id = "vt100", terminal = "vt100") })))
        // Pasting is the same with all of them
        val tab = linux.tab.value!!
        type(tab, "rm -f linux.txt; nano -i linux.txt\r")
        Thread.sleep(1500)
        main { tab.paste(config) }
        Thread.sleep(500)
        type(tab, "\u000f\r")
        Thread.sleep(500)
        type(tab, "\u0018")
        wait("the file") { now { linux.files.look("/home/tester/linux.txt") } != null }
        assertEquals(config, String(content(linux, "/home/tester/linux.txt")))
    }

    @Test
    fun o_bellAndMargin() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val tab = connection.tab.value!!
        tap("Kitchen")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        Thread.sleep(1500)
        val before = tab.emulator.dimensions
        main { app.settings.margin = 16 }
        Thread.sleep(1500)
        val after = tab.emulator.dimensions
        assertTrue("$before $after", after.columns < before.columns && after.rows < before.rows)
        type(tab, "clear; echo \"nothing at the edges\"\r")
        picture("34-margin")

        main { app.settings.bell = Bell.VIBRATE }
        type(tab, "printf '\\a'\r")
        Thread.sleep(1000)
        main { app.settings.bell = Bell.NOTIFY }
        // Whoever looks at it sees it anyway
        type(tab, "printf '\\a'\r")
        Thread.sleep(1500)
        device.openNotification()
        assertFalse(device.wait(Until.hasObject(By.text("Something rang the bell")), 3_000))
        device.pressBack()
        type(tab, "sleep 4; printf '\\a'\r")
        device.pressHome()
        Thread.sleep(6000)
        device.openNotification()
        see("Something rang the bell")
        picture("35-bell")
        tap("Something rang the bell")
        assertTrue(device.wait(Until.hasObject(By.desc("Paste")), 10_000))
        wait("the terminal") { app.shown === tab }
    }

    @Test
    fun p_agent() {
        val key = now { Keys.create(app, "My phone") }
        main { app.store.put(key) }
        val connection = connect(host { it.copy(agent = true) })
        val other = connect(host { it.copy(id = "other") })
        // Several times, as cbssh 0.6.16 sometimes says no: it takes a question that arrives in two parts for two broken ones
        fun again(command: String) = "for i in 1 2 3 4 5; do $command && break; done"
        fun there(file: String) = again("ssh-add -l > $file 2>&1") + "; " +
            again("ssh -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -p 2222 tester@127.0.0.1 echo over there >> $file 2>/dev/null") + "; echo end >> $file\r"
        fun said(file: String): List<String> {
            fun now() = runCatching { String(content(connection, "/home/tester/$file")) }.getOrDefault("").trim()
            wait("the answer", 40) { now().endsWith("end") }
            return now().lines()
        }
        type(connection.tab.value!!, "cd; mkdir -p .ssh; cp .ssh/authorized_keys before.txt 2>/dev/null; echo '${key.line}' >> .ssh/authorized_keys; ${there("with.txt")}")
        val with = said("with.txt")
        assertTrue("$with", "ED25519" in with[0] && "My" in with[0])
        assertEquals(listOf("over there", "end"), with.drop(1))
        // Only if somebody allowed it
        type(other.tab.value!!, "cd; ${there("without.txt")}")
        val without = said("without.txt")
        assertFalse("$without", without.any { "ED25519" in it || it == "over there" })
        type(connection.tab.value!!, "mv before.txt .ssh/authorized_keys 2>/dev/null || rm .ssh/authorized_keys\r")
        Thread.sleep(500)
    }

    @Test
    fun q_visitor() {
        // The fingerprint is known after that
        val connection = connect(host { it.copy(name = "Kitchen") })
        main {
            app.connections.close(connection)
            app.store.group(mapOf(connection.host to listOf("Home")))
        }
        device.executeShellCommand("am start -W -n ${app.packageName}.test/io.github.eugeniusz_gienek.smoothiessh.Visitor")
        // Either to see them or to log in, Android decides what it asks first
        seePart("your servers")
        picture("36-android-asks")
        allow(2)
        see("Servers: Kitchen 10.0.2.2 2222")
        see("Groups: Home 1")
        tap("Log in")
        see("Let Visitor log in to Kitchen?")
        picture("37-visitor-asks")
        tap("No")
        see("Not let in")
        assertTrue(app.door.guests.value.isEmpty())
        tap("Log in")
        tap("Don't ask again for this app until SmoothieSSH is closed")
        tap("Let it in")
        see("Goodbye")
        for (text in listOf("Somebody else's session: There's no such session", "[tester]", "[zażółć 3 ]", "[]", "[last one]", "Ended with 3")) see(text)
        assertFalse(device.hasObject(By.textContains("oops")))
        picture("38-visitor")
        wait("the end") { app.door.guests.value.isEmpty() }
        // Without a question this time
        tap("Log in")
        assertTrue(device.wait(Until.gone(By.text("Let Visitor log in to Kitchen?")), 1_000))
        wait("a second visit") { app.door.diary.entries.value.orEmpty().count { it.what == Diary.RAN } == 2 }
        assertEquals(listOf(Diary.RAN, Diary.LOGGED_IN, Diary.RAN, Diary.LOGGED_IN, Diary.REFUSED), app.door.diary.entries.value!!.map { it.what })
        device.pressBack()

        tapIcon("More")
        tap("Settings")
        goTo("Terminal bell")
        picture("39-settings")
        goTo("What other apps did")
        tap("What other apps did")
        see("Visitor wasn't let in to Kitchen")
        picture("40-what-other-apps-did")
    }

    /** In Android's own window for files */
    private fun inFiles(text: String) {
        val button = By.text(Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE))
        repeat(3) {
            steady { see(button, text, 20).click() }
            // It doesn't always listen yet
            if (device.wait(Until.gone(button), 6_000)) return
            lookAgain()
        }
    }

    @Test
    fun r_backup() {
        val secret = "correct horse 7"
        device.executeShellCommand("rm -f /sdcard/Download/smoothiessh-*")
        val key = now { Keys.create(app, "My phone") }
        val media = Host(name = "Zażółć box", address = "192.168.0.11", user = "root", password = "tajne \"hasło\"", terminal = "linux", agent = true)
        main {
            app.store.put(key)
            app.store.add(mapOf(media to listOf("Home"), Host(name = "Router", address = "192.168.0.1", user = "admin", key = key.id) to listOf("Home", "Rack")))
            app.settings.margin = 8
            app.settings.bell = Bell.VIBRATE
            app.settings.textSize = 13f
        }
        val saved = now { app.store.ready() }
        // The phone has a PIN, so it has to ask for it
        device.executeShellCommand("locksettings set-pin 2580")
        try {
            tapIcon("More")
            tap("Settings")
            goTo("Make a backup")
            see("There's none yet")
            tap("Make a backup")
            see("2 servers, 1 key, 2 groups")
            enter("Password for the backup", secret)
            enter("Once more", secret)
            device.pressBack()
            picture("41-backup")
            // What did arrive there?
            repeat(2) { steady { device.findObjects(By.desc("Show what's typed"))[it].click() } }
            Thread.sleep(500)
            lookAgain()
            assertEquals(listOf(secret, secret), steady { device.findObjects(By.clazz("android.widget.EditText")).sortedBy { it.visibleBounds.top }.map { it.text } })
            tap("Save the backup")
            seePart("all your passwords and keys")
            picture("42-is-it-you")
            assertTrue(app.settings.lastBackup == 0L)
            device.executeShellCommand("input text 2580")
            device.executeShellCommand("input keyevent KEYCODE_ENTER")
            inFiles("Save")
            see("Your backup is saved")
            picture("43-backup-saved")
            assertTrue(app.settings.lastBackup > 0)
            tap("OK")
        } finally {
            device.executeShellCommand("locksettings clear --old 2580")
        }
        tapIcon("Back")

        // Everything is gone, as on a new phone
        main {
            saved.hosts.forEach(app.store::remove)
            saved.keys.forEach(app.store::remove)
            saved.groups.forEach(app.store::remove)
            app.settings.margin = 0
            app.settings.bell = Bell.OFF
            app.settings.textSize = 20f
        }
        val known = now { app.store.ready() }.known
        assertEquals(Saved(known = known), now { app.store.ready() })
        tap("Bring back a backup")
        tap("Choose the file")
        see(By.textStartsWith("smoothiessh-"), "the file", 20).click()
        enter("Password for the backup", "wrong horse")
        device.pressBack()
        tap("Open it")
        see("That's not the password of this backup")
        see(By.clazz("android.widget.EditText"), "the field", 10).clear()
        enter("Password for the backup", secret)
        device.pressBack()
        tap("Open it")
        seePart("Backup from")
        see("2 servers, 1 key, 2 groups")
        picture("44-bring-it-back")
        tap("Bring everything back")
        see("Zażółć box")
        assertEquals(saved, now { app.store.ready() })
        assertEquals(8, app.settings.margin)
        assertEquals(Bell.VIBRATE, app.settings.bell)
        assertEquals(13f, app.settings.textSize)

        // Now there's something on the phone, and one of the servers is missing
        main {
            app.store.remove(media)
            app.store.put(host { it.copy(name = "New one") })
        }
        tapIcon("More")
        tap("Settings")
        goTo("Bring back a backup")
        tap("Bring back a backup")
        tap("Choose the file")
        see(By.textStartsWith("smoothiessh-"), "the file", 20).click()
        enter("Password for the backup", secret)
        device.pressBack()
        tap("Open it")
        seePart("New: 1 server.")
        picture("45-add-or-replace")
        tap("Add what's missing here")
        see("New one")
        assertEquals(setOf("Zażółć box", "Router", "New one"), now { app.store.ready() }.hosts.map { it.title }.toSet())
        assertEquals(saved.groups, now { app.store.ready() }.groups)
        // The computer has a look at it, too, see .github/test-on-phone.sh
    }

    @Test
    fun s_look() {
        val key = now { Keys.create(app, "My phone") }
        main {
            app.store.put(key)
            app.store.add(
                mapOf(
                    host { it.copy(id = "kitchen", name = "Kitchen") } to listOf("Home"),
                    Host(name = "Media box", address = "192.168.0.11", user = "root", key = key.id) to listOf("Home"),
                    Host(name = "Website", address = "www.example.org", user = "me") to listOf("Internet"),
                ),
            )
        }
        see("Website")
        tapIcon("More")
        tap("Settings")
        steady { icon("Blueberry").click() }
        wait("another look") { app.settings.look == Look.BLUEBERRY }
        see("Blueberry")
        picture("46-look")
        tap("Light or dark")
        tap("Always dark")
        tap("Pure black")
        wait("the night") { app.settings.night == Night.DARK && app.settings.black }
        picture("47-look-at-night")
        // The slider, one step from where it is
        steady { icon("Text size of the app").visibleBounds }.let { device.click(it.left + it.width() * 9 / 10, it.centerY()) }
        wait("bigger text") { app.settings.interfaceSize > 1.2f }
        picture("48-big-text")
        tapIcon("Back")
        see("Website")
        picture("49-big-and-black")

        // Every one of them, by day and by night
        main { app.settings.black = false; app.settings.interfaceSize = 1f }
        for (look in Look.entries) {
            for (night in listOf(Night.LIGHT, Night.DARK)) {
                if (look.dark != null && night == Night.DARK) continue
                main {
                    app.settings.look = look
                    app.settings.night = night
                }
                picture("5${look.ordinal}-${look.name.lowercase()}-${night.name.lowercase()}")
            }
        }
        main {
            app.settings.look = Look.KIWI
            app.settings.night = Night.PHONE
        }
        // The terminal has its own size. Only what's around it changes
        val connection = connect(app.store.host("kitchen")!!)
        tap("Kitchen")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        Thread.sleep(1500)
        val before = connection.tab.value!!.emulator.dimensions
        main { app.settings.interfaceSize = 1.4f }
        picture("60-terminal-and-big-text")
        assertEquals(before, connection.tab.value!!.emulator.dimensions)
        // And it's all in a backup
        val saved = app.settings.json()
        main {
            app.settings.look = Look.MANGO
            app.settings.interfaceSize = 0.8f
            app.settings.take(saved)
        }
        assertEquals(Look.KIWI, app.settings.look)
        assertEquals(1.4f, app.settings.interfaceSize)
    }

    @Test
    fun t_search() {
        main {
            app.store.add(
                mapOf(
                    host { it.copy(id = "kitchen", name = "Kitchen") } to listOf("Home"),
                    Host(name = "Łódź", address = "192.168.0.11", user = "root") to listOf("Home"),
                    Host(name = "Website", address = "www.example.org", user = "me") to listOf("Internet"),
                ),
            )
            app.settings.group = app.store.saved.value!!.groups.first { it.name == "Internet" }.id
        }
        see("Website")
        assertFalse(device.hasObject(By.text("Kitchen")))
        tapIcon("Search")
        // It looks everywhere, no matter which group is on the screen
        see("Kitchen")
        device.executeShellCommand("input text home")
        assertTrue(device.wait(Until.gone(By.text("Website")), 5_000))
        see("Łódź")
        picture("61-search")
        device.executeShellCommand("input text %slodz")
        assertTrue(device.wait(Until.gone(By.text("Kitchen")), 5_000))
        see("Łódź")
        device.executeShellCommand("input text zzz")
        see("Nothing found")
        picture("62-nothing-found")
        tapIcon("Clear")
        see("Website")
        device.executeShellCommand("input text kit")
        assertTrue(device.wait(Until.gone(By.text("Website")), 5_000))
        // There's only one left, so that's the one
        device.executeShellCommand("input keyevent KEYCODE_ENTER")
        wait("a connection") { app.connections.find("kitchen") != null }
        main { app.connections.find("kitchen")!!.let { it.question.value.let { ask -> (ask as? Question.Server)?.answer?.complete(true) } } }
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        tapIcon("Back")
        see("Website")
        tapIcon("Search")
        see("Kitchen")
        Thread.sleep(1000)
        device.pressBack()
        device.pressBack()
        // The button is only there without the search
        see("Add a server")
        lookAgain()
        tapIcon("More")
        see("Settings")
        device.pressBack()
    }

    /** What happens to a connection from now on */
    private fun watch(connection: Connection) = CopyOnWriteArrayList<Connection.State>().also { all ->
        main { app.scope.launch { connection.state.collect { all += it } } }
    }

    /** The process on the server that has this connection */
    private fun process(connection: Connection) = now { connection.run("echo \$PPID") }!!.trim().toInt()

    private fun back(connection: Connection, states: List<Connection.State>, seconds: Int = 40) {
        wait("the loss", seconds) { states.any { it is Connection.State.Returning } }
        wait("the connection", seconds) { connection.state.value is Connection.State.Connected }
        wait("the terminal") { now { connection.tab.value?.place() } != null }
        assertFalse(states.any { it is Connection.State.Lost })
    }

    @Test
    fun u_comesBackByItself() {
        // The password isn't saved, only typed in once
        val host = host { it.copy(name = "Kitchen", password = null, start = "tmux new -A -s phone") }
        main {
            app.store.put(host)
            app.connections.open(host)
        }
        val connection = app.connections.find(host.id)!!
        wait("a login", 40) {
            when (val ask = connection.question.value) {
                is Question.Server -> ask.answer.complete(true)
                is Question.Secret -> ask.answer.complete(Question.Secret.Answer(password, false))
                null -> Unit
            }
            connection.state.value is Connection.State.Connected
        }
        assertEquals(null, app.store.host(host.id)!!.password)
        wait("a terminal") { connection.tab.value != null }
        val tab = connection.tab.value!!
        wait("tmux") { now { connection.run("tmux list-clients -t phone") }.orEmpty().isNotBlank() }
        type(tab, "cd /srv; MARK=still-here; clear\r")
        wait("the folder in tmux") { now { tab.place() }?.folder == "/srv" }
        val second = now { main { connection.open("/etc") }; connection.tab.value!! }
        wait("the second terminal") { now { second.place() }?.folder == "/etc" }
        main { connection.tab.value = tab }
        tap("Kitchen")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)

        // With the keyboard
        Thread.sleep(2000)
        val size = tab.emulator.dimensions
        val states = watch(connection)
        now { connection.run("sudo kill -9 \$PPID") }
        back(connection, states)
        assertEquals(size, tab.emulator.dimensions)
        // In tmux everything is as it was, and the other one is a new terminal in the same folder
        wait("tmux again") { now { connection.run("tmux list-clients -t phone") }.orEmpty().isNotBlank() }
        wait("the folder in tmux") { now { tab.place() }?.folder == "/srv" }
        type(tab, "echo \$MARK > ~/mark.txt\r")
        wait("the mark") { runCatching { String(content(connection, "/home/tester/mark.txt")) }.getOrNull() == "still-here\n" }
        wait("the second terminal") { now { second.place() }?.folder == "/etc" }
        assertEquals(1, now { connection.run("tmux list-clients -t phone") }!!.trim().lines().size)
        picture("63-back-in-tmux")
        assertEquals(null, connection.question.value)

        // The server restarts: first it ends the shells, and a moment later there's no connection any more
        states.clear()
        now { connection.run("exec sh -c 'pkill -KILL -P \$PPID -x bash; sleep 0.7; sudo kill -9 \$PPID'") }
        back(connection, states)
        assertEquals(listOf(tab, second), connection.tabs.value)
        wait("the folder in tmux") { now { tab.place() }?.folder == "/srv" }

        // The server doesn't say goodbye, it's only silent. Somebody who comes back to the app wants to go on
        states.clear()
        val frozen = process(connection)
        now { connection.run("sudo kill -STOP \$PPID") }
        device.pressHome()
        Thread.sleep(1500)
        device.executeShellCommand("am start -W -n ${app.packageName}/.MainActivity")
        back(connection, states)
        now { connection.run("sudo kill -9 $frozen") }

        // Nothing gets through, and nobody says so. Whoever types notices, and so does the app
        states.clear()
        val rule = "INPUT -p tcp --dport 2222 -j DROP"
        now { connection.run("sudo setsid sh -c 'iptables -I $rule; sleep 40; iptables -D $rule' > /dev/null 2>&1 < /dev/null &") }
        Thread.sleep(1000)
        val begin = SystemClock.uptimeMillis()
        for (i in 1..20) {
            type(tab, "x")
            Thread.sleep(2000)
            if (connection.state.value is Connection.State.Returning) break
        }
        Log.i("SmoothieSSHTest", "Noticed after ${SystemClock.uptimeMillis() - begin} ms")
        back(connection, states, 90)
        type(tab, "\u0015")

        // No network at all for a while. The emulator with Android 8 always keeps one
        if (Build.VERSION.SDK_INT >= 30) withoutNetwork(connection, states)
        type(tab, "exit\r")
        now { connection.run("tmux kill-server; rm -f mark.txt") }
    }

    private fun withoutNetwork(connection: Connection, states: MutableList<Connection.State>) {
        states.clear()
        device.executeShellCommand("svc wifi disable")
        device.executeShellCommand("svc data disable")
        try {
            wait("the loss", 90) { connection.state.value is Connection.State.Returning }
            see("Reconnecting…")
            Thread.sleep(4000)
            picture("64-reconnecting")
            tapIcon("Back")
            see("Reconnecting…")
            picture("65-reconnecting-in-the-list")
            tap("Kitchen")
        } finally {
            device.executeShellCommand("svc wifi enable")
            device.executeShellCommand("svc data enable")
        }
        back(connection, states, 90)
        Log.i("SmoothieSSHTest", "Back in the network")
    }

    @Test
    fun v_smallServer() {
        // Dropbear, as on many routers. It doesn't know the question if it's still there
        val connection = connect(host { it.copy(name = "Router", port = 2225) })
        tap("Router")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        assertTrue(now { connection.files.list("/etc") }.any { it.name == "passwd" })
        val states = watch(connection)
        repeat(2) {
            device.pressHome()
            Thread.sleep(1500)
            device.executeShellCommand("am start -W -n ${app.packageName}/.MainActivity")
            Thread.sleep(3000)
        }
        // Longer than it takes until it looks by itself
        Thread.sleep(35_000)
        assertEquals(listOf(Connection.State.Connected), states.toList())
        val frozen = process(connection)
        now { connection.run("sudo kill -STOP \$PPID") }
        device.pressHome()
        Thread.sleep(1500)
        device.executeShellCommand("am start -W -n ${app.packageName}/.MainActivity")
        back(connection, states)
        now { connection.run("sudo kill -9 $frozen") }

        // If there's something to enter, it waits until somebody is there, and asks then
        tapIcon("Back")
        see("Router")
        main { app.connections.close(connection) }
        val other = connect(host { it.copy(id = "typed", name = "Typed", port = 2225) })
        val later = watch(other)
        main { app.store.put(app.store.host("typed")!!.copy(password = null)) }
        now { other.run("sudo kill -9 \$PPID") }
        wait("the loss") { later.any { it is Connection.State.Returning } }
        Thread.sleep(6000)
        assertTrue("${other.state.value}", other.state.value is Connection.State.Returning)
        assertEquals(null, other.question.value)
        see("Reconnecting…")
        tap("Typed")
        see("Password of tester")
        picture("66-asks-when-somebody-is-there")
        enter("Password of tester", password)
        tap("OK")
        wait("the connection") { other.state.value is Connection.State.Connected }
    }

    /** Android's own page isn't always ready when it's on the screen */
    private fun pin(done: () -> Boolean) {
        repeat(4) {
            Thread.sleep(1500)
            device.executeShellCommand("input text 2580")
            device.executeShellCommand("input keyevent KEYCODE_ENTER")
            for (i in 1..40) if (done()) return else Thread.sleep(100)
        }
        throw AssertionError("The PIN didn't help")
    }

    private fun leaveAndComeBack() {
        device.pressHome()
        Thread.sleep(1500)
        // Without -W: it waits until the page is there, and there may be another one in front of it right away
        device.executeShellCommand("am start -n ${app.packageName}/.MainActivity")
        Thread.sleep(2500)
        lookAgain()
    }

    @Test
    fun w_lock() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        tapIcon("More")
        tap("Settings")
        goTo("Lock the app")
        tap("Lock the app")
        tap("As soon as I leave it")
        // There's nothing to lock it with
        see("Your phone has no screen lock")
        picture("67-no-screen-lock")
        tap("Cancel")
        assertEquals(Locking.OFF, app.settings.lock)
        device.executeShellCommand("locksettings set-pin 2580")
        try {
            tap("Lock the app")
            tap("As soon as I leave it")
            seePart("This changes the app lock")
            picture("68-is-it-you")
            assertEquals(Locking.OFF, app.settings.lock)
            pin { app.settings.lock == Locking.AT_ONCE }
            see("As soon as I leave it")
            picture("69-lock-in-the-settings")
            tapIcon("Back")
            see("Kitchen")

            leaveAndComeBack()
            assertTrue(app.lock.locked)
            seePart("Unlock SmoothieSSH")
            picture("70-locked")
            assertFalse(device.hasObject(By.text("Kitchen")))
            // No is an answer, too
            for (attempt in 1..3) {
                // The first one may only close the keyboard
                device.pressBack()
                lookAgain()
                if (device.wait(Until.hasObject(By.text("SmoothieSSH is locked")), 3_000)) break
            }
            see("SmoothieSSH is locked")
            picture("71-still-locked")
            assertFalse(device.hasObject(By.text("Kitchen")))
            assertTrue(app.lock.locked)
            tap("Unlock")
            seePart("Unlock SmoothieSSH")
            pin { !app.lock.locked }
            see("Kitchen")
            assertFalse(app.lock.locked)
            // Meanwhile, the connection was there all the time
            assertTrue(connection.state.value is Connection.State.Connected)

            // Everything is where it was, also what's half filled in
            tap("Add a server")
            enter("Address", "half.example.org")
            leaveAndComeBack()
            seePart("Unlock SmoothieSSH")
            pin { !app.lock.locked }
            see("half.example.org")
            see("New server")
            // The first one may only close the keyboard
            for (attempt in 1..3) {
                if (device.wait(Until.hasObject(By.text("Add a server")), 2_000)) break
                device.pressBack()
                lookAgain()
            }

            // Only choosing a file isn't leaving
            tapIcon("More")
            tap("Keys")
            tap("Import from a file")
            Thread.sleep(3000)
            device.pressBack()
            see("No keys yet")
            assertFalse(app.lock.locked)
            tapIcon("Back")

            // With a minute, it's still open after a moment
            main { app.settings.lock = Locking.MINUTE }
            leaveAndComeBack()
            assertFalse(app.lock.locked)
            see("Kitchen")
            // Another app wants to log in, and nobody but the owner decides that
            main { app.settings.lock = Locking.AT_ONCE }
            leaveAndComeBack()
            assertTrue(app.lock.locked)
        } finally {
            device.executeShellCommand("locksettings clear --old 2580")
        }
        // Without a screen lock on the phone, nobody is locked out
        device.pressBack()
        leaveAndComeBack()
        see("Kitchen")
        assertFalse(app.lock.locked)
    }

    /** The app's texts in this language, no matter which one it has right now */
    private fun texts(tag: String): Context = app.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag(tag)) })

    @Test
    fun x_languages() {
        val key = now { Keys.create(app, "id_phone") }
        main {
            app.store.put(key)
            app.store.add(
                mapOf(
                    host { it.copy(id = "kitchen", name = "Kitchen") } to listOf("Home"),
                    Host(id = "media", name = "Media box", address = "192.168.0.11", user = "root", key = key.id) to listOf("Home"),
                    Host(name = "Website", address = "www.example.org", user = "me") to listOf("Internet"),
                ),
            )
        }
        // The way somebody does it. They have to find back, too
        tapIcon("More")
        tap("Settings")
        tap("Language")
        see("Українська")
        picture("72-languages")
        tap("Polski")
        see("Ustawienia")
        see("Język")
        assertEquals("pl", Language.chosen(app))
        assertEquals("Ponowne łączenie…", app.getString(R.string.returning))
        tap("Język")
        tap("Jak w telefonie")
        see("Settings")
        assertEquals("Reconnecting…", app.getString(R.string.returning))
        tapIcon("Back")

        for (tag in Language.ALL - "en") {
            activity.onActivity { Language.choose(it, tag) }
            val texts = texts(tag)
            fun text(id: Int) = texts.getString(id)
            see(text(R.string.add_server))
            assertEquals(text(R.string.returning), app.getString(R.string.returning))
            picture("8-$tag-1-servers")
            tapIcon(text(R.string.search))
            picture("8-$tag-2-search")
            device.pressBack()
            device.pressBack()
            tapIcon(text(R.string.more))
            picture("8-$tag-3-menu")
            tap(text(R.string.settings))
            see(text(R.string.language))
            picture("8-$tag-4-settings")
            for (part in 5..7) {
                down(0.8f)
                picture("8-$tag-$part-settings")
            }
            tap(text(R.string.backup_make))
            picture("8-$tag-8-backup")
            repeat(2) { tapIcon(text(R.string.back)) }
            see(text(R.string.add_server))
            tap(text(R.string.add_server))
            see(text(R.string.server_address))
            down(5f)
            tap(text(R.string.more_options))
            down(5f)
            picture("8-$tag-9-server")
            device.pressBack()
            see(text(R.string.add_server))
        }
        activity.onActivity { Language.choose(it, "") }
        see("Add a server")
    }

    @Test
    fun y_retro() {
        main {
            app.store.add(
                mapOf(
                    host { it.copy(id = "kitchen", name = "Kitchen") } to listOf("Home"),
                    Host(name = "Media box", address = "192.168.0.11", user = "root") to listOf("Home"),
                    Host(name = "Website", address = "www.example.org", user = "me") to listOf("Internet"),
                ),
            )
            app.settings.night = Night.LIGHT
        }
        see("Website")
        tapIcon("More")
        tap("Settings")
        see("Retro")
        steady { icon("Green monitor").click() }
        wait("the old screen") { app.settings.look == Look.GREEN }
        see("Green monitor")
        see("Looks the same by day and by night")
        picture("90-retro")
        // It is what it is, so there's nothing to choose
        tap("Light or dark")
        Thread.sleep(500)
        lookAgain()
        assertFalse(device.hasObject(By.text("Always dark")))
        tap("Pure black")
        assertFalse(app.settings.black)
        goTo("Pocket LCD")
        picture("91-retro-terminals")
        tap("Amber monitor")
        wait("amber") { app.settings.colors == Colors.AMBER }
        val saved = app.settings.json()
        main {
            app.settings.look = Look.KIWI
            app.settings.colors = Colors.BLACK
        }
        see("Amber monitor")
        main { app.settings.take(saved) }
        assertEquals(Look.GREEN, app.settings.look)
        assertEquals(Colors.AMBER, app.settings.colors)
        tapIcon("Back")
        see("Website")

        val connection = connect(app.store.host("kitchen")!!)
        tap("Kitchen")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        assertEquals(Colors.AMBER, connection.tab.value!!.colors)
        for (colors in Colors.entries) {
            val before = connection.tab.value!!
            main {
                app.settings.colors = colors
                app.settings.look = Look.entries.find { it.retro == colors } ?: Look.RASPBERRY
                connection.open("/usr/share")
            }
            val tab = connection.tab.value!!
            assertEquals(colors, tab.colors)
            wait("the terminal") { now { tab.place() } != null }
            main { connection.close(before) }
            type(tab, "colours\r")
            Thread.sleep(700)
            picture("92-${colors.ordinal + 10}-${colors.name.lowercase()}-1")
            type(tab, "mc -a /etc /usr/share\r")
            Thread.sleep(1500)
            picture("92-${colors.ordinal + 10}-${colors.name.lowercase()}-2")
            tab.emulator.dispatchCharacter(0, 27)
            type(tab, "0")
            Thread.sleep(500)
        }
    }

    /** The ones for the page of the app, only if somebody asks for them: -e screenshots yes */
    @Test
    fun z_screenshots() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("screenshots") != null)
        fun shot(name: String) {
            device.waitForIdle()
            Thread.sleep(1500)
            val folder = File(app.getExternalFilesDir(null), "pictures").apply { mkdirs() }
            val picture = instrumentation.uiAutomation.takeScreenshot()!!
            File(folder, "page-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // No notifications, a full battery and ten o'clock
        device.executeShellCommand("settings put global sysui_demo_allowed 1")
        fun demo(what: String) = device.executeShellCommand("am broadcast -a com.android.systemui.demo -e command $what")
        demo("enter")
        demo("clock -e hhmm 1000")
        demo("battery -e level 100 -e plugged false")
        demo("network -e wifi show -e level 4 -e fully true")
        demo("network -e mobile hide")
        demo("notifications -e visible false")
        main {
            app.settings.night = Night.DARK
            app.store.add(
                mapOf(
                    host { it.copy(id = "kitchen", name = "Kitchen") } to listOf("Home"),
                    Host(name = "Media box", address = "192.168.0.11", user = "root") to listOf("Home"),
                    Host(name = "NAS", address = "192.168.0.20", user = "admin") to listOf("Home", "Backups"),
                    Host(name = "Printer in the basement", address = "192.168.0.31", user = "pi") to listOf("Home"),
                    Host(name = "Router", address = "192.168.0.1", user = "root") to listOf("Home"),
                    Host(name = "Website", address = "www.example.org", user = "me") to listOf("Internet"),
                    Host(name = "Offsite backup", address = "backup.example.net", port = 2222, user = "borg") to listOf("Internet", "Backups"),
                ),
            )
        }
        val connection = connect(app.store.host("kitchen")!!)
        now {
            connection.run(
                "cd; rm -rf homeassistant; mkdir -p homeassistant/custom_components homeassistant/themes homeassistant/www; cd homeassistant; " +
                    "for i in 1 2 3 4 5 6; do echo 'default_config:' >> configuration.yaml; done; echo '[]' > scripts.yaml; " +
                    "head -c 2300 /dev/zero | tr '\\0' '#' > automations.yaml; head -c 48000000 /dev/zero > home-assistant_v2.db; " +
                    "head -c 1200000 /dev/zero > floorplan.png; head -c 18000 /dev/zero > home-assistant.log; echo 'x: y' > secrets.yaml; chmod 600 secrets.yaml",
            )
        }
        see("Website")
        shot("1-servers")
        tap("Kitchen")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        val tab = connection.tab.value!!
        type(tab, "cd ~/homeassistant; clear; ls -l --color\r")
        Thread.sleep(700)
        type(tab, "nano -i docker-compose.yml\r")
        Thread.sleep(1500)
        main {
            app.copy(
                "services:\n  homeassistant:\n    image: ghcr.io/home-assistant/home-assistant:stable\n    volumes:\n      - ./:/config\n" +
                    "      - /etc/localtime:/etc/localtime:ro\n    network_mode: host\n    restart: unless-stopped\n\n" +
                    "  mosquitto:\n    image: eclipse-mosquitto:2\n    volumes:\n      - ./mosquitto:/mosquitto\n    ports:\n      - \"1883:1883\"\n    restart: unless-stopped\n",
            )
        }
        tapIcon("Paste")
        shot("2-paste")
        type(tab, "\u000f\r")
        Thread.sleep(500)
        type(tab, "\u0018")
        Thread.sleep(500)
        tapIcon("Files")
        see("docker-compose.yml")
        shot("3-files")
        tapIcon("Back")
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        // Something for a big screen, without the keyboard on it
        now { connection.run("sudo apt-get install -y -qq htop") }
        for ((colors, command) in listOf(Colors.AMBER to "htop -u root", Colors.GREEN to "mc -a . /etc", Colors.DOS to "mc . /etc")) {
            main {
                app.settings.colors = colors
                app.settings.look = Look.entries.first { it.retro == colors }
                connection.tabs.value.drop(1).forEach(connection::close)
                connection.open("/home/tester/homeassistant")
            }
            val another = connection.tab.value!!
            wait("the terminal") { now { another.place() } != null }
            device.pressBack()
            Thread.sleep(1000)
            type(another, "export LC_ALL=C.UTF-8 PS1='me@kitchen:\\w\\\$ '; clear; $command\r")
            Thread.sleep(2000)
            shot("4-${colors.name.lowercase()}")
            tapIcon("Back")
            see("Website")
            shot("5-${colors.name.lowercase()}")
            tap("Kitchen")
            device.wait(Until.hasObject(By.desc("Paste")), 10_000)
        }
        tapIcon("Back")
        see("Website")
        main {
            app.settings.look = Look.RASPBERRY
            app.settings.colors = Colors.SMOOTHIE
        }
        tapIcon("More")
        tap("Settings")
        see("Retro")
        shot("7-settings")
        demo("exit")
    }
}
