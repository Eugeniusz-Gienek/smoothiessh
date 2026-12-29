package io.github.eugeniusz_gienek.smoothiessh

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import io.github.eugeniusz_gienek.smoothiessh.ui.Pad
import io.github.eugeniusz_gienek.smoothiessh.ui.copy
import java.nio.charset.Charset
import java.util.regex.Pattern
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** The editor, with files on a real server */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class EditorTest : OnPhone() {
    override fun clean() {
        main {
            app.desk.papers.forEach(app.desk::remove)
            app.settings.editorColors = null
            app.settings.editorFont = Font.PHONE
            app.settings.editorSize = 14f
            app.settings.editorWrap = true
            app.settings.editorNumbers = true
            app.settings.editorHues = true
            app.settings.hiddenFiles = false
        }
        super.clean()
    }

    private val nginx = "# The kitchen's own page\nserver {\n\tlisten 80;\n\tserver_name kitchen.example.com;\n\troot \"/srv/it's here\";\n\n\tlocation / {\n\t\ttry_files \$uri \$uri/ =404;\n\t}\n}\n"

    private fun run(connection: Connection, command: String) = now { connection.run(command) }.orEmpty().trim()

    private fun text(connection: Connection, path: String) = String(content(connection, path))

    private fun pad(): Pad {
        fun find(view: View): Pad? = view as? Pad ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        var found: Pad? = null
        wait("the editor") {
            activity.onActivity { found = find(it.window.decorView) }
            found?.layout != null
        }
        return found!!
    }

    /** As a keyboard does it */
    private fun write(text: String) = pad().let { pad -> main { pad.onCreateInputConnection(EditorInfo())!!.commitText(text, 1) } }

    private fun put(at: Int) = pad().let { pad -> main { pad.setSelection(at) } }

    /** With the speed of a finger, however busy the phone is */
    private fun swipe(pad: Pad, x: Float, y: Float) = main {
        val begin = SystemClock.uptimeMillis() - 200
        val (fromX, fromY) = (if (x < 0) pad.width - 50f else 200f) to (if (y < 0) pad.height - 50f else 200f)
        for (i in 0..10) {
            val action = when (i) { 0 -> MotionEvent.ACTION_DOWN; 10 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val part = minOf(i, 9) / 9f
            MotionEvent.obtain(begin, begin + i * 12, action, fromX + x * part, fromY + y * part, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }.let {
                pad.dispatchTouchEvent(it)
                it.recycle()
            }
        }
    }

    private fun paper() = app.desk.papers.single()

    private fun ready() = wait("the text") { app.desk.papers.singleOrNull()?.state == Paper.State.Ready }

    /** A new folder for this test, with these files */
    private fun prepare(connection: Connection, commands: String = "true") = run(connection, "rm -rf edit; mkdir edit; cd edit; $commands")

    /** From the list of servers to a file in this folder */
    private fun files(connection: Connection, folder: String = "/home/tester/edit") {
        tap(connection.host.title)
        tapIcon("Files")
        wait("the files") { connection.browser.folder != null && !connection.browser.loading }
        main { connection.browser.go(folder) }
        wait("the folder") { connection.browser.folder == folder && !connection.browser.loading }
    }

    private fun open(name: String) {
        tap(name)
        tap("Open in the editor")
    }

    private fun save() {
        tapIcon("Save")
        wait("saving") { !paper().saving && (!paper().changed || paper().obstacle != null) }
    }

    @Test
    fun a_aConfig() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        now { connection.files.write("/home/tester/edit/nginx.conf", false, nginx.toByteArray().inputStream()) { } }
        run(connection, "cd edit; chmod 640 nginx.conf; ln -s nginx.conf link.conf")
        files(connection)
        tap("link.conf")
        picture("90-open-in-the-editor")
        tap("Open in the editor")
        ready()
        assertEquals(nginx, paper().text.toString())
        Thread.sleep(500)
        picture("91-editor")
        // Only looking at it changes nothing
        tapIcon("Back")
        see("nginx.conf")
        assertEquals(0, app.desk.papers.size)

        open("nginx.conf")
        ready()
        // A tap opens the keyboard, and the keys are above it
        val pad = pad()
        device.click(pad.width / 2, 700)
        device.wait(Until.hasObject(By.desc("Paste")), 20_000)
        assertNotNull(device.findObject(By.desc("Paste")))
        picture("92-editor-keyboard")
        put(nginx.indexOf("80;") + 3)
        // The next line begins below this one
        write("\n")
        write("listen 443 ssl;")
        assertTrue(paper().text.contains("\n\tlisten 80;\n\tlisten 443 ssl;\n\tserver_name"))
        see("• nginx.conf")
        save()
        assertEquals(nginx.replace("80;\n", "80;\n\tlisten 443 ssl;\n"), text(connection, "/home/tester/edit/nginx.conf"))
        assertEquals("640 tester", run(connection, "stat -c '%a %U' edit/nginx.conf"))
        assertEquals("nginx.conf", run(connection, "readlink edit/link.conf"))
        see("nginx.conf")

        // Back to what it was, and forward again
        tapIcon("Undo")
        tapIcon("Undo")
        assertFalse(paper().text.contains("443"))
        repeat(4) { if (paper().canUndo) tapIcon("Undo") }
        assertEquals(nginx, paper().text.toString())
        assertTrue(paper().changed)
        while (paper().canRedo) tapIcon("Redo")
        assertFalse(paper().changed)
        assertTrue(paper().text.contains("443"))

        // The keys
        put(0)
        tap("Tab")
        assertTrue(paper().text.startsWith("\t# The"))
        tapIcon("→")
        tap("/")
        assertTrue(paper().text.toString().take(9), paper().text.startsWith("\t#/ The"))
        main { app.copy("one\r\ntwo\r\n") }
        tapIcon("Paste")
        assertTrue(paper().text.startsWith("\t#/one\ntwo\n The"))
        // A long press is about what's below the finger
        device.pressBack()
        Thread.sleep(800)
        val density = app.resources.displayMetrics.density
        val at = IntArray(2).also { place -> main { pad.getLocationOnScreen(place) } }
        val y = at[1] + (2.5f * app.settings.editorSize * density * 1.35f).toInt()
        device.swipe((90 * density).toInt(), y, (90 * density).toInt(), y, 160)
        device.wait(Until.hasObject(By.text(Pattern.compile("copy", Pattern.CASE_INSENSITIVE))), 5_000)
        picture("93-selected")
        assertTrue("${pad.selectionStart} ${pad.selectionEnd}", pad.selectionEnd > pad.selectionStart)
        steady { see(By.text(Pattern.compile("copy", Pattern.CASE_INSENSITIVE)), "Copy", 10).click() }
        assertTrue(clipboard().orEmpty(), clipboard().orEmpty().isNotBlank() && clipboard()!! in paper().text)

        // Everything that was typed is gone, and the file is as it was saved
        tapIcon("Back")
        see("Save nginx.conf?")
        picture("94-not-saved-yet")
        tap("Discard changes")
        see("link.conf")
        assertEquals(0, app.desk.papers.size)
        assertTrue(text(connection, "/home/tester/edit/nginx.conf").startsWith("# The"))
    }

    /** The keyboard has just been thrown out of the memory. Android loses it then every now and then, but one tap has to be enough */
    @Test
    fun b_aKeyboardThatWasGone() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "echo text > note.txt")
        files(connection)
        repeat(8) { round ->
            device.executeShellCommand("am force-stop com.google.android.inputmethod.latin")
            device.executeShellCommand("am force-stop com.android.inputmethod.latin")
            Thread.sleep(500)
            open("note.txt")
            ready()
            device.click(pad().width / 2, 700)
            assertTrue("$round", device.wait(Until.hasObject(By.desc("Paste")), 20_000) == true)
            device.pressBack()
            Thread.sleep(1000)
            if (device.hasObject(By.desc("Save"))) tapIcon("Back")
            see("note.txt")
        }
    }

    @Test
    fun b_findAndReplace() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val lines = (1..3000).joinToString("") { "line $it # Server\n" }
        prepare(connection)
        now { connection.files.write("/home/tester/edit/long.conf", false, lines.toByteArray().inputStream()) { } }
        files(connection)
        open("long.conf")
        ready()
        val pad = pad()
        // One swipe goes a long way
        swipe(pad, 0f, -900f)
        Thread.sleep(2500)
        assertTrue("${pad.scrollY}", pad.scrollY > pad.height)
        picture("95-long-text")
        tapIcon("More")
        tap("Go to line")
        enter("Line, 1 to 3001", "2000")
        tap("OK")
        wait("the line") { pad.selectionStart == lines.indexOf("line 2000 ") }
        see("Line 2000, column 1")
        tapIcon("More")
        tap("Find and replace")
        Thread.sleep(500)
        lookAgain()
        field(0, "server")
        see("2000/3000")
        tapIcon("Next one")
        see("2001/3000")
        tapIcon("Previous one")
        tapIcon("Previous one")
        see("1999/3000")
        field(1, "client")
        Thread.sleep(500)
        picture("96-find-and-replace")
        device.findObjects(By.text("Replace")).minByOrNull { it.visibleBounds.top }!!.click()
        wait("the first one") { paper().text.contains("line 1999 # client\nline 2000 # Server") }
        see("1999/2999")
        tap("Capital letters matter")
        see("0")
        tap("Capital letters matter")
        see("1999/2999")
        tap("All")
        wait("all of them") { !paper().text.contains("Server") }
        assertEquals(lines.replace("Server", "client"), paper().text.toString())
        tapIcon("Close")
        tapIcon("Undo")
        assertEquals(lines.replace("line 1999 # Server", "line 1999 # client"), paper().text.toString())
        tapIcon("Undo")
        wait("how it was") { !paper().changed }
        assertEquals(lines, paper().text.toString())
    }

    @Test
    fun c_anotherName() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "mkdir site; echo 'a = 1' > config1.txt; echo old > site/there.txt")
        files(connection)
        open("config1.txt")
        ready()
        write("b = 2\n")
        tapIcon("More")
        tap("Save as…")
        see("config1.txt")
        name("config2.txt")
        picture("97-save-as")
        tap("Save")
        wait("the other file") { runCatching { text(connection, "/home/tester/edit/config2.txt") }.getOrNull() == "b = 2\na = 1\n" }
        assertEquals("a = 1\n", text(connection, "/home/tester/edit/config1.txt"))
        wait("the new name") { paper().path == "/home/tester/edit/config2.txt" && !paper().changed }
        see("config2.txt")

        // In another folder, where there's one with this name already
        write("c = 3\n")
        tapIcon("More")
        tap("Save as…")
        tap("site")
        tap("there.txt")
        tap("Save")
        see("There's already a file there.txt")
        picture("98-already-there")
        assertEquals("old\n", text(connection, "/home/tester/edit/site/there.txt"))
        tap("Another name")
        see("config2.txt")
        name("new.txt")
        tap("site")
        see("there.txt")
        tap("Save")
        wait("the new file") { paper().path == "/home/tester/edit/site/new.txt" && !paper().changed }
        assertEquals("b = 2\nc = 3\na = 1\n", text(connection, "/home/tester/edit/site/new.txt"))
        assertEquals("old\n", text(connection, "/home/tester/edit/site/there.txt"))
        assertEquals("b = 2\na = 1\n", text(connection, "/home/tester/edit/config2.txt"))
        tapIcon("Back")
        // The list knows about it
        see("config2.txt")
    }

    private fun name(text: String) {
        lookAgain()
        steady { see(By.clazz("android.widget.EditText"), "the name", 10).text = text }
        Thread.sleep(300)
    }

    @Test
    fun d_somebodyElseChangesIt() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "echo one > shared.txt")
        files(connection)
        open("shared.txt")
        ready()
        write("mine ")
        run(connection, "echo somebody else was here > edit/shared.txt")
        save()
        see("shared.txt was changed on the server")
        picture("99-changed-on-the-server")
        assertEquals("somebody else was here\n", text(connection, "/home/tester/edit/shared.txt"))
        tap("Cancel")
        assertTrue(paper().changed)
        save()
        tap("Overwrite it")
        wait("saving") { !paper().changed }
        assertEquals("mine one\n", text(connection, "/home/tester/edit/shared.txt"))
        // It's the same file, not a new one with the same name
        run(connection, "cd edit; ln shared.txt other.txt; chmod 600 shared.txt; echo; cat shared.txt")
        write("a much longer line than before, ")
        save()
        if (paper().obstacle != null) tap("Overwrite it")
        wait("saving") { !paper().changed }
        assertEquals("mine a much longer line than before, one", run(connection, "cat edit/other.txt"))
        assertEquals("600 2", run(connection, "stat -c '%a %h' edit/shared.txt"))
        tapIcon("Undo")
        save()
        assertEquals("mine one\n", text(connection, "/home/tester/edit/other.txt"))
        // It knows what it has written itself
        write("really ")
        save()
        assertNull(paper().obstacle)
        assertEquals("mine really one\n", text(connection, "/home/tester/edit/shared.txt"))

        run(connection, "rm edit/shared.txt")
        write("again ")
        save()
        see("shared.txt isn't on the server any more")
        tap("Create it again")
        wait("saving") { !paper().changed }
        assertEquals("mine really again one\n", text(connection, "/home/tester/edit/shared.txt"))
        // And what's there now instead of the own changes
        run(connection, "echo new > edit/shared.txt")
        write("x")
        tapIcon("More")
        tap("Load it from the server again")
        tap("Discard changes")
        wait("the new one") { paper().state == Paper.State.Ready && paper().text.toString() == "new\n" }
        assertFalse(paper().changed)
    }

    @Test
    fun e_filesOfRoot() {
        val connection = connect(host { it.copy(name = "Kitchen", user = "berta") })
        run(connect(host { it.copy(id = "helper", name = "Helper") }), "sudo mkdir -p /etc/kitchen; echo 'Port 22' | sudo tee /etc/kitchen/kitchen.conf; echo 'key = 1' | sudo install -m 600 /dev/stdin /etc/kitchen/kitchen.key")
        files(connection, "/etc/kitchen")
        open("kitchen.conf")
        ready()
        write("# mine\n")
        save()
        see("kitchen.conf isn't saved")
        picture("100-save-with-sudo")
        tap("Save with sudo")
        wait("root") { !paper().changed }
        assertTrue(paper().root)
        assertEquals("# mine\nPort 22\n", text(connection, "/etc/kitchen/kitchen.conf"))
        assertEquals("root 644", run(connection, "stat -c '%U %a' /etc/kitchen/kitchen.conf"))
        seePart("root · Kitchen")
        // The file manager itself isn't root because of that
        assertFalse((connection.files as ServerFiles).root)
        tapIcon("Back")
        open("kitchen.key")
        tap("Open it with sudo")
        ready()
        assertEquals("key = 1\n", paper().text.toString())
        picture("101-as-root")
        write("# x\n")
        save()
        assertEquals("root 600", run(connection, "stat -c '%U %a' /etc/kitchen/kitchen.key"))
        assertEquals("# x\nkey = 1\n", String(content(connection, now { connection.files(true) }, "/etc/kitchen/kitchen.key")))
    }

    private fun content(connection: Connection, files: Files, path: String): ByteArray {
        check(connection.works)
        return now { java.io.ByteArrayOutputStream().also { files.read(path, it) { } }.toByteArray() }
    }

    @Test
    fun f_theConnectionBreaks() {
        main { app.settings.reconnect = false }
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "echo one > lost.txt")
        files(connection)
        open("lost.txt")
        ready()
        write("before ")
        now { connection.run("sudo pkill -f 'sshd.*tester' &") }
        wait("the loss") { connection.state.value is Connection.State.Lost }
        seePart("You can go on writing")
        write("after ")
        picture("102-no-connection")
        save()
        see("Save when it's back")
        picture("103-no-connection-save")
        tap("Save when it's back")
        see("It's saved as soon as the connection is back")
        write("later ")
        // It's on the phone, whatever happens
        wait("the copy") { runCatching { Desk.text(place(paper())) }.getOrNull() == "before after later one\n" }
        main { connection.connect() }
        wait("the connection") { connection.state.value is Connection.State.Connected }
        wait("saving") { !paper().changed }
        assertEquals("before after later one\n", text(connection, "/home/tester/edit/lost.txt"))
        wait("no copy") { !place(paper()).exists() }
        // Again, but this time with a button in the editor
        now { connection.run("sudo pkill -f 'sshd.*tester' &") }
        wait("the loss") { connection.state.value is Connection.State.Lost }
        tap("Reconnect")
        wait("the connection") { connection.state.value is Connection.State.Connected }
        assertTrue(device.wait(Until.gone(By.text("Reconnect")), 10_000))
    }

    /** Reading what's kept on the phone never costs what's being written there just then */
    @Test
    fun f_theDraftIsSafe() {
        val place = java.io.File(app.cacheDir, "draft")
        var going = true
        val reader = kotlin.concurrent.thread { while (going) runCatching { Desk.text(place) } }
        try {
            for (i in 1..500) {
                Desk.write(place, org.json.JSONObject(), "$i".toByteArray())
                assertEquals("$i", Desk.text(place))
            }
        } finally {
            going = false
            reader.join()
            place.deleteRecursively()
        }
    }

    private fun place(paper: Paper) = java.io.File(java.io.File(app.filesDir, "papers"), paper.id)

    @Test
    fun g_notYet() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "echo one > wait.txt")
        files(connection)
        open("wait.txt")
        ready()
        write("not yet ")
        tapIcon("Back")
        tap("Not yet, keep them here")
        see("wait.txt has changes that aren't saved on the server yet")
        seePart("Not saved yet · ")
        picture("104-changes-wait")
        assertEquals("one\n", text(connection, "/home/tester/edit/wait.txt"))
        // Android could end the app now. The next one only has what's on the phone
        wait("the copy") { place(paper()).exists() }
        val desk = Desk(app)
        val again = now { desk.find(paper().id) }!!
        assertTrue(again.changed)
        main { again.wake() }
        wait("the text") { again.state == Paper.State.Ready }
        assertEquals("not yet one\n", again.text.toString())
        assertEquals("/home/tester/edit/wait.txt", again.path)
        assertFalse(again.canUndo)

        // Without a connection, from the list of servers
        main { app.connections.close(connection) }
        see("Add a server")
        tap("Continue")
        ready()
        seePart("There's no connection right now")
        picture("105-from-the-list-of-servers")
        tap("Reconnect")
        wait("the connection") { app.connections.find(connection.host.id)?.state?.value is Connection.State.Connected }
        seePart("These are your changes from")
        save()
        wait("saving") { !paper().changed }
        assertEquals("not yet one\n", text(app.connections.find(connection.host.id)!!, "/home/tester/edit/wait.txt"))
        tapIcon("Back")
        see("Add a server")
        assertEquals(0, app.desk.papers.size)
    }

    @Test
    fun h_howItIsWritten() {
        val connection = connect(host { it.copy(name = "Kitchen", letters = "ISO-8859-2") })
        val old = "# żółty\r\nname = łąka\r\n"
        val latin = Charset.forName("ISO-8859-2")
        prepare(connection)
        now { connection.files.write("/home/tester/edit/old.ini", false, old.toByteArray(latin).inputStream()) { } }
        files(connection)
        open("old.ini")
        ready()
        assertEquals("# żółty\nname = łąka\n", paper().text.toString())
        see("CR LF")
        see("ISO-8859-2")
        write("# ćma\n")
        save()
        assertArrayEquals(("# ćma\r\n" + old).toByteArray(latin), content(connection, "/home/tester/edit/old.ini"))
        write("# їжак\n")
        save()
        see("Some letters don't exist in ISO-8859-2")
        picture("106-other-letters")
        tap("Save as UTF-8")
        wait("saving") { !paper().changed }
        assertEquals("# ćma\r\n# їжак\r\n$old", text(connection, "/home/tester/edit/old.ini"))
    }

    @Test
    fun i_bigOnes() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "yes 'location /api { # the \"api\" is here' | head -c 990000 > big.conf; head -c 200000 /dev/zero | tr '\\0' x > wide.txt; seq 1 400000 | iconv -t UTF-16 > wide.log; head -c 5000 /bin/ls > program")
        files(connection)
        for (name in listOf("big.conf", "wide.txt")) {
            val begin = SystemClock.uptimeMillis()
            tap(name)
            see("Open in the editor")
            device.findObject(By.text("Open in the editor")).click()
            ready()
            val pad = pad()
            main { }
            Log.i("SmoothieSSHTest", "$name is there after ${SystemClock.uptimeMillis() - begin} ms, ${paper().text.length} letters")
            val times = List(20) {
                Thread.sleep(150)
                val from = SystemClock.uptimeMillis()
                main { pad.onCreateInputConnection(EditorInfo())!!.commitText("a", 1) }
                main { }
                SystemClock.uptimeMillis() - from
            }
            Log.i("SmoothieSSHTest", "$name, a letter takes $times ms")
            val turn = SystemClock.uptimeMillis()
            main { app.settings.editorWrap = false }
            Thread.sleep(100)
            main { }
            Log.i("SmoothieSSHTest", "$name without wrapping after ${SystemClock.uptimeMillis() - turn} ms")
            picture("107-$name")
            main { app.settings.editorWrap = true }
            tapIcon("Back")
            tap("Discard changes")
            see("program")
        }
        // Two bytes for each letter: nobody can begin to read that somewhere in the middle
        open("wide.log")
        see("Too big to edit")
        picture("108-too-big")
        tap("Show the end")
        wait("the end") { paper().state == Paper.State.Ready || paper().state == Paper.State.Strange }
        tapIcon("Back")
        see("program")
        open("program")
        see("That's not a text")
        see("Open in hex")
        picture("110-no-text")
        device.findObjects(By.text("Back")).last().click()
        see("wide.log")
    }

    @Test
    fun j_itsOwnLook() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        val compose = "# My services\nservices:\n  web:\n    image: \"nginx:1.27\"  # the page\n    ports:\n      - \"80:80\"\n    restart: always\n    environment:\n      DEBUG: false\n      WORKERS: 4\n      A_VERY_LONG_NAME_FOR_SOMETHING: https://example.com/a/very/long/address/that/does/not/fit\n"
        prepare(connection)
        now { connection.files.write("/home/tester/edit/docker-compose.yml", false, compose.toByteArray().inputStream()) { } }
        files(connection)
        open("docker-compose.yml")
        ready()
        Thread.sleep(500)
        picture("111-yaml")
        tapIcon("More")
        tap("Look of the editor")
        Thread.sleep(700)
        picture("112-look-of-the-editor")
        tap("Colours of the editor")
        tap("Amber monitor")
        tap("Font")
        tap("VT323")
        Thread.sleep(500)
        picture("113-look-amber")
        assertEquals(Colors.AMBER, app.settings.editorColors)
        assertEquals(Font.SCREEN, app.settings.editorFont)
        device.pressBack()
        main { app.settings.editorSize = 18f }
        picture("114-amber")
        main {
            app.settings.editorColors = null
            app.settings.night = Night.DARK
            app.settings.editorFont = Font.JETBRAINS
            app.settings.editorSize = 13f
            app.settings.editorWrap = false
        }
        picture("115-dark")
        // Sideways, and it stays there
        val pad = pad()
        swipe(pad, -600f, 0f)
        Thread.sleep(1500)
        assertTrue("${pad.scrollX}", pad.scrollX > 50)
        picture("116-sideways")
        main { app.settings.look = Look.DOS }
        picture("117-dos")
        // Read only
        tapIcon("More")
        readOnly()
        write("x")
        assertEquals(compose, paper().text.toString())
        // When the phone is turned, everything is still there
        tapIcon("More")
        readOnly()
        write("# mine\n")
        device.setOrientationLeft()
        try {
            Thread.sleep(2500)
            assertEquals("# mine\n$compose", pad().text.toString())
            tapIcon("Undo")
            assertEquals(compose, pad().text.toString())
            tapIcon("Redo")
            picture("118-turned")
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
        Thread.sleep(2000)
    }

    /** One of the fields at the top, the text of the editor is one, too */
    private fun field(number: Int, text: String) {
        device.wait(Until.hasObject(By.clazz("android.widget.EditText")), 10_000)
        steady { device.findObjects(By.clazz("android.widget.EditText")).sortedBy { it.visibleBounds.top }[number].text = text }
    }

    /** Not what's at the bottom, that's only to know it */
    private fun readOnly() {
        see("Look of the editor")
        steady { device.findObjects(By.text("Read only")).minBy { it.visibleBounds.top }.click() }
        device.waitForIdle()
    }

    @Test
    fun k_aNewOne() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        files(connection)
        tapIcon("Upload files")
        tap("New text file")
        enter("Name of the file", "hello.sh")
        tap("OK")
        ready()
        assertTrue(paper().fresh)
        write("#!/bin/sh\necho hello\n")
        save()
        wait("saving") { !paper().changed }
        assertEquals("hello", run(connection, "sh edit/hello.sh"))
        tapIcon("Back")
        see("hello.sh")
        // And one of the phone's own terminal
        main { app.connections.close(connection) }
        see("Add a server")
        val home = now { app.phoneFiles.home() }
        java.io.File(home, "notes.txt").writeText("one\n")
        main { app.connections.open(app.phone.host()) }
        tap("This phone")
        tapIcon("Files")
        open("notes.txt")
        ready()
        write("zero\n")
        save()
        wait("saving") { !paper().changed }
        assertEquals("zero\none\n", java.io.File(home, "notes.txt").readText())
    }

    @Test
    fun l_noAppForThat() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection, "echo 'a = 1' > thing.conf; head -c 3000 /dev/urandom > thing.xyz")
        files(connection)
        tap("thing.xyz")
        tap("Open in another app")
        see("There's no app for this kind of file")
        seePart("If you install one that can open it")
        assertNull(device.findObject(By.text("Open in the editor")))
        picture("119-no-app")
        tap("Cancel")
        // A config is a text for other apps, too. Android's own one can't be used everywhere: the phone with Android 8 has no web view
        device.executeShellCommand("pm disable-user --user 0 com.android.htmlviewer")
        try {
            tap("thing.conf")
            tap("Open in another app")
            val said = By.textStartsWith("It says:")
            if (!device.wait(Until.hasObject(said), 10_000)) {
                // There are more of them
                picture("120-which-app")
                tap("Reader")
                Thread.sleep(1000)
                device.findObject(By.text(Pattern.compile("just once", Pattern.CASE_INSENSITIVE)))?.click()
            }
            assertEquals("It says: a = 1", see(said, "what the other app says", 20).text)
            picture("121-config-in-another-app")
        } finally {
            device.executeShellCommand("pm enable com.android.htmlviewer")
            device.pressBack()
        }
        see("thing.conf")
    }

    /** The worst moment for that: the old file isn't there any more, and the new one not yet */
    @Test
    fun m_brokenOffInTheMiddle() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        // No room for more than 256 kB in there
        prepare(connection, "mkdir small; sudo mount -t tmpfs -o size=256k,mode=777 tmpfs small; cd small; seq 1 20000 > part.txt")
        val path = "/home/tester/edit/small/part.txt"
        try {
            val before = text(connection, path)
            files(connection, Paths.parent(path)!!)
            open("part.txt")
            ready()
            val more = ("a line that's new ".repeat(5) + "\n").repeat(4000)
            main { paper().text.insert(0, more) }
            save()
            wait("the problem") { paper().obstacle?.why == Paper.Why.OTHER }
            seePart("Usually its disk is full")
            picture("122-no-room")
            assertTrue(paper().half)
            assertNotEquals(before, text(connection, path))
            tap("Cancel")
            seePart("Saving broke off")
            picture("123-broken-off")
            // It's still known tomorrow
            wait("the copy") { place(paper()).exists() }
            val again = now { Desk(app).find(paper().id) }!!
            assertTrue(again.half && again.changed)
            tapIcon("Back")
            see("Not yet, keep them here")
            seePart("Save it once more to repair it")
            picture("124-broken-off-close")
            tap("Cancel")
            // Nobody asks if somebody else has changed it. It was the phone itself
            run(connection, "sudo mount -o remount,size=2m /home/tester/edit/small")
            tap("Save")
            wait("saving") { !paper().changed }
            assertNull(paper().obstacle)
            assertFalse(paper().half)
            assertEquals(more + before, text(connection, path))
            assertTrue(device.wait(Until.gone(By.textContains("Saving broke off")), 5_000))
        } finally {
            run(connection, "sudo umount -l /home/tester/edit/small")
        }
    }

    // Files that stay on the server, with only a part of them here

    private val long = " of a very long log"

    /** It may take longer than usual */
    private fun slowly(connection: Connection, command: String): String {
        val said = StringBuilder()
        now { connection.run(command) { said.appendLine(it) } }
        return said.toString().trim()
    }

    /** The number that's written in the line at the top of the screen */
    private fun top(pad: Pad): Int {
        val layout = pad.layout
        val line = layout.getLineForVertical(pad.scrollY)
        return pad.text.substring(layout.getLineStart(line), layout.getLineEnd(line)).substringAfter("line ").substringBefore(' ').toInt()
    }

    private fun wide(): Paper = paper().also { assertNotNull(it.glass) }

    /** Everything that's here belongs together, and the lines have the right numbers */
    private fun check(paper: Paper) = main {
        val lines = paper.text.toString().trimEnd('\n').lines()
        val first = lines.first().substringAfter("line ").substringBefore(' ').toLong()
        paper.above?.let { assertEquals(first, it + 1) }
        for ((i, line) in lines.withIndex()) assertEquals("line ${first + i}$long", line)
    }

    @Test
    fun n_theMagnifyingGlass() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 2000000 > huge.log; chmod 640 huge.log")
        val size = run(connection, "stat -c %s edit/huge.log").toLong()
        files(connection)
        val begin = SystemClock.uptimeMillis()
        tap("huge.log")
        see("Open in the editor").click()
        ready()
        val pad = pad()
        Log.i("SmoothieSSHTest", "$size bytes are there after ${SystemClock.uptimeMillis() - begin} ms")
        val paper = wide()
        assertTrue(paper.text.startsWith("line 1$long\n"))
        Thread.sleep(1500)
        see("Line 1, column 1")
        picture("130-big-file")
        // Slowly down, a bit with each frame. Whatever comes and goes, nothing may jump
        val height = pad.lineHeight
        var last = 1
        var longest = 0L
        var most = 0
        for (i in 0 until 1500) {
            main {
                val now = top(pad)
                assertEquals("after $i steps", last, now)
                val from = SystemClock.uptimeMillis()
                pad.scrollBy(0, 4 * height)
                longest = maxOf(longest, SystemClock.uptimeMillis() - from)
                last = top(pad)
                assertTrue("$i: from $now to $last", last - now in 3..5)
                most = maxOf(most, paper.text.length)
            }
            if (i % 200 == 0) check(paper)
            // With a slower server it would have to wait at the edge
            wait("more") { pad.layout.height - pad.scrollY > 3 * pad.height }
        }
        Log.i("SmoothieSSHTest", "At line $last, never more than $most letters, a step takes up to $longest ms")
        assertTrue("$last", last > 5000)
        assertTrue("$most", most < 400_000)
        assertTrue("${paper.above}", paper.above!! > 1000)
        check(paper)
        // And back again
        for (i in 0 until 300) {
            main {
                assertEquals(last, top(pad))
                pad.scrollBy(0, -10 * height)
                last = top(pad)
            }
            wait("more") { pad.scrollY > pad.height || paper.glass!!.atBegin }
        }
        check(paper)
        // As people do it
        repeat(12) {
            swipe(pad, 0f, -900f)
            Thread.sleep(700)
        }
        Thread.sleep(3000)
        val far = top(pad)
        Log.i("SmoothieSSHTest", "After some swipes at line $far")
        assertTrue("$far after $last", far > last + 300)
        check(paper)
        picture("131-after-some-swipes")
        // Nothing goes on if nobody does anything
        var drawn = 0
        val listener = android.view.ViewTreeObserver.OnDrawListener { drawn++ }
        main { pad.viewTreeObserver.addOnDrawListener(listener) }
        Thread.sleep(3000)
        main { pad.viewTreeObserver.removeOnDrawListener(listener) }
        assertTrue("Drawn $drawn times", drawn < 10)

        // All the way
        tapIcon("More")
        tap("Show the end")
        wait("the end") { !paper.busy && paper.text.endsWith("line 2000000$long\n") && paper.above != null }
        check(paper)
        Thread.sleep(1500)
        assertEquals(1f, pad.part)
        picture("132-the-end")
        // Into the middle with the handle
        val handle = icon("Place in the file")
        val at = handle.visibleBounds
        device.swipe(at.centerX(), at.centerY(), at.centerX(), at.centerY() / 2, 40)
        wait("the middle") { !paper.busy && (paper.above ?: 0) in 500_000L..1_500_000L }
        check(paper)
        Thread.sleep(1000)
        picture("133-the-middle")
        val line = SystemClock.uptimeMillis()
        tapIcon("More")
        tap("Go to line")
        enter("Line", "1234567")
        tap("OK")
        wait("the line") { paper.text.startsWith("line 1234567$long", maxOf(0, pad.selectionStart)) }
        Log.i("SmoothieSSHTest", "Line 1234567 after ${SystemClock.uptimeMillis() - line} ms, with typing")
        see("Line 1234567, column 1")
        check(paper)

        // Something here, and something at the very beginning
        write("changed ")
        assertTrue(paper.changed)
        tapIcon("More")
        tap("Show the beginning")
        wait("the beginning") { paper.text.startsWith("line 1$long") }
        put(0)
        write("first\n")
        wait("the copy") { place(paper).exists() }
        assertTrue(java.io.File(place(paper), "text").length() < 100)
        picture("134-changed")
        tapIcon("Undo")
        wait("the first one is gone") { paper.text.startsWith("line 1$long") }
        assertTrue(paper.changed)
        // That one was far away
        tapIcon("Undo")
        wait("the other one is gone") { !paper.changed && paper.text.contains("\nline 1234567$long") }
        wait("its number") { paper.above != null }
        check(paper)
        picture("135-undone-far-away")
        tapIcon("Redo")
        wait("the first change") { paper.text.contains("\nchanged line 1234567$long") }
        tapIcon("Redo")
        wait("the other change") { paper.text.startsWith("first\nline 1$long") }

        // Only what's new goes to the server
        val saving = SystemClock.uptimeMillis()
        save()
        assertNull(paper.obstacle)
        assertFalse(paper.changed)
        Log.i("SmoothieSSHTest", "Saved after ${SystemClock.uptimeMillis() - saving} ms")
        val lines = slowly(connection, "cd edit; sed -n '1,2p;1234568p;\$p' huge.log; wc -lc < huge.log | tr -s ' '; stat -c %a huge.log; ls -A | grep smoothiessh; sed '1d;1234568s/^changed //' huge.log | cmp - <(seq -f 'line %.0f$long' 1 2000000) && echo the same")
        assertEquals("first\nline 1$long\nchanged line 1234567$long\nline 2000000$long\n 2000001 ${size + 14}\n640\nthe same", lines.replace("\n2000001", "\n 2000001"))
        assertFalse(place(paper).exists())
        // It goes on from there
        tapIcon("More")
        tap("Show the end")
        wait("the end") { !paper.busy && paper.text.endsWith("line 2000000$long\n") && paper.above != null }
        assertEquals(2000001L, paper.above!! + paper.text.count { it == '\n' })
    }

    @Test
    fun o_findsItSomewhere() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 2000000 > huge.log")
        files(connection)
        open("huge.log")
        ready()
        val paper = wide()
        val pad = pad()
        fun selected() = pad.text.substring(pad.selection().first, pad.selection().second)
        tapIcon("More")
        tap("Find and replace")
        Thread.sleep(500)
        lookAgain()
        val begin = SystemClock.uptimeMillis()
        field(0, "LINE 1999000 of")
        wait("it") { selected() == "line 1999000 of" }
        Log.i("SmoothieSSHTest", "Found after ${SystemClock.uptimeMillis() - begin} ms, with 600 of waiting")
        wait("the number") { paper.above != null }
        check(paper)
        picture("136-found-far-away")
        field(1, "row 1999000 of")
        device.findObjects(By.text("Replace")).minByOrNull { it.visibleBounds.top }!!.click()
        wait("the new one") { paper.text.contains("\nrow 1999000 of") }
        // There was only this one
        see("0")
        tap("All")
        assertTrue(paper.text.contains("\nrow 1999000 of"))
        // Back to the beginning, and from there back to the end
        field(0, "line 77 of")
        wait("the first one") { !paper.busy && selected() == "line 77 of" }
        // The lines are counted after that
        wait("its number") { paper.above == 0L }
        field(0, "$long")
        wait("the next one") { selected() == long }
        tapIcon("Previous one")
        tapIcon("Previous one")
        wait("one before") { selected() == long }
        tap("Capital letters matter")
        field(0, "ROW 1999000")
        see("0")
        field(0, "row 1999000")
        wait("what's new, too") { selected() == "row 1999000" }
        tapIcon("Close")
        save()
        assertNull(paper.obstacle)
        assertEquals("1\n2000000", slowly(connection, "grep -c '^row 1999000$long$' edit/huge.log; wc -l < edit/huge.log"))
    }

    @Test
    fun p_bigOnesOfRoot() {
        val connection = connect(host { it.copy(name = "Kitchen", user = "berta") })
        val helper = connect(host { it.copy(id = "helper", name = "Helper") })
        slowly(helper, "sudo mkdir -p /etc/kitchen; seq -f 'line %.0f$long' 1 200000 | sudo install -m 600 /dev/stdin /etc/kitchen/big.key")
        files(connection, "/etc/kitchen")
        open("big.key")
        tap("Open it with sudo")
        ready()
        val paper = wide()
        assertTrue(paper.root)
        tapIcon("More")
        tap("Show the end")
        wait("the end") { !paper.busy && paper.text.endsWith("line 200000$long\n") && paper.above != null }
        check(paper)
        val pad = pad()
        put(pad.text.length)
        write("the end\n")
        save()
        assertNull(paper.obstacle?.said?.text(app), paper.obstacle)
        assertEquals("root 600 200001", slowly(helper, "sudo stat -c '%U %a' /etc/kitchen/big.key; sudo cat /etc/kitchen/big.key | wc -l; sudo ls -A /etc/kitchen | grep smoothiessh").replace('\n', ' '))
        // Without root, and without the right to make something next to it
        slowly(helper, "seq -f 'line %.0f$long' 1 200000 | sudo tee /srv/closed/mine.log > /dev/null; sudo chown tester: /srv/closed/mine.log")
        tapIcon("Back")
        tapIcon("Back")
        tapIcon("Back")
        files(helper, "/srv/closed")
        open("mine.log")
        ready()
        write("mine\n")
        save()
        assertNull(paper().obstacle?.said?.text(app), paper().obstacle)
        assertEquals("mine\n200001 tester", slowly(helper, "head -n 1 /srv/closed/mine.log; echo \$(wc -l < /srv/closed/mine.log) \$(stat -c %U /srv/closed/mine.log); sudo rm /srv/closed/mine.log"))
    }

    @Test
    fun q_logsGoOn() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 200000 > kitchen.log")
        files(connection)
        open("kitchen.log")
        ready()
        val paper = wide()
        write("# mine\n")
        run(connection, "cd edit; echo 'line 200001$long' >> kitchen.log")
        save()
        see("kitchen.log has grown since you opened it")
        picture("137-has-grown")
        tap("Save anyway")
        wait("saving") { !paper.changed }
        assertEquals("# mine\nline 200001$long", run(connection, "cd edit; head -n 1 kitchen.log; tail -n 1 kitchen.log"))
        // It's always the newest end
        run(connection, "cd edit; echo 'line 200002$long' >> kitchen.log")
        tapIcon("More")
        tap("Show the end")
        wait("the end") { !paper.busy && paper.text.endsWith("line 200002$long\n") }
        put(paper.text.length)
        write("my own end\n")
        // A new day begins
        run(connection, "cd edit; mv kitchen.log kitchen.log.1; seq -f 'line %.0f$long' 1 100000 > kitchen.log")
        save()
        see("kitchen.log is another file now")
        picture("138-another-file")
        tap("Copy my changes")
        wait("the changes") {
            var text = ""
            main { text = app.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
            text == "my own end\n"
        }
        tapIcon("More")
        tap("Load it from the server again")
        tap("Discard changes")
        wait("the new one") { paper.state == Paper.State.Ready && !paper.changed && paper.text.startsWith("line 1$long") }
        assertFalse(paper.replaced)
        assertEquals("100000", run(connection, "wc -l < edit/kitchen.log"))
    }

    /** What's changed waits on the phone, and what isn't needed right now stays on the server */
    @Test
    fun r_bigOnesTomorrow() {
        main { app.settings.reconnect = false }
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 200000 > huge.log")
        files(connection)
        open("huge.log")
        ready()
        val paper = wide()
        main { paper.goToLine(149_999) }
        wait("the line") { !paper.busy && paper.text.contains("\nline 150000$long") }
        write("here ")
        now { connection.run("sudo pkill -f 'sshd.*tester' &") }
        wait("the loss") { connection.state.value is Connection.State.Lost }
        // What's here can be changed without the server
        write("and there ")
        seePart("You can go on writing")
        wait("the copy") { runCatching { Desk.text(place(paper)) }.getOrNull() == "here and there " }
        save()
        see("Save when it's back")
        tap("Cancel")
        // Somebody waits at the edge, without doing anything
        val pad = pad()
        main { pad.scrollTo(0, pad.layout.height - pad.height) }
        main { connection.connect() }
        wait("the connection") { connection.state.value is Connection.State.Connected }
        wait("more lines") { pad.layout.height - pad.scrollY > 3 * pad.height }
        // Android has ended the app in the meantime
        val again = now { Desk(app).find(paper.id) }!!
        assertTrue(again.changed)
        main { again.wake() }
        wait("the text") { again.state == Paper.State.Ready }
        wait("the number") { again.above != null }
        assertTrue(again.text.contains("\nhere and there line 150000$long\n"))
        assertTrue(again.let { now { it.save() } || error("${it.obstacle?.why} ${it.obstacle?.said?.text(app)}") })
        assertEquals("here and there line 150000$long", slowly(connection, "sed -n 150000p edit/huge.log"))
        // This one still thinks that it's changed. It isn't the same file any more
        main { app.desk.remove(paper) }

        // The server is in the middle of it when the connection breaks: the old one isn't there any more, the new one not yet
        slowly(connection, "mkdir -p slow; printf '#!/bin/sh\nfor i in 1 2 3 4 5 6; do sleep 1; done; exec /bin/cat \"\$@\"\n' > slow/cat; chmod +x slow/cat; sed -i '1i[ -d ~/slow ] \\&\\& PATH=~/slow:\$PATH' .bashrc; head -n 1 .bashrc")
        try {
            lateinit var third: Paper
            main { third = app.desk.open("kitchen".let { connection.host.id }, "/home/tester/edit/huge.log", false) }
            wait("the text") { third.state == Paper.State.Ready }
            main { third.text.insert(0, "slowly\n") }
            var done: Boolean? = null
            val thread = Thread { done = now { third.save() } }.apply { start() }
            wait("the moment", 30) { run(connection, "stat -c %s edit/huge.log") == "0" }
            now { connection.run("sudo pkill -f 'sshd.*tester' &") }
            thread.join(60_000)
            assertEquals(false, done)
            assertTrue(third.unsure)
            main { connection.connect() }
            wait("the connection") { connection.state.value is Connection.State.Connected }
            run(connection, "rm -r slow")
            // It waits until the server is done, and finds out that everything is fine
            assertTrue(third.obstacle?.why.toString(), now { third.save() })
            assertFalse(third.unsure || third.changed)
            assertEquals("slowly\nline 1$long\n200001", slowly(connection, "head -n 2 edit/huge.log; wc -l < edit/huge.log; ls -A edit | grep smoothiessh"))
        } finally {
            if (!connection.works) {
                main { connection.connect() }
                wait("the connection") { connection.state.value is Connection.State.Connected }
            }
            slowly(connection, "rm -rf slow; sed -i '/slow/d' .bashrc")
        }
    }

    /** Some servers have only SFTP. Then everything has to come through the phone */
    @Test
    fun s_bigOnesWithoutAShell() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 200000 > huge.log")
        val files = now { connection.files(false) } as ServerFiles
        ServerFiles::class.java.getDeclaredField("deaf").apply { isAccessible = true }.set(files, connection.client)
        files(connection)
        open("huge.log")
        ready()
        val paper = wide()
        val pad = pad()
        tapIcon("More")
        tap("Find")
        Thread.sleep(500)
        lookAgain()
        field(0, "line 190000 of")
        wait("it") { pad.selection().let { (from, to) -> pad.text.substring(from, to) } == "line 190000 of" }
        wait("its number") { paper.above != null }
        check(paper)
        tapIcon("Close")
        write("another line")
        save()
        assertNull(paper.obstacle?.said?.text(app), paper.obstacle)
        assertEquals("another line$long".replace(" of", ""), slowly(connection, "sed -n 190000p edit/huge.log").replace(" of", ""))
        assertEquals("200000", slowly(connection, "wc -l < edit/huge.log"))
        assertFalse(place(paper).exists())
    }

    /** With another name, on the phone, and in the phone's own terminal. And lines that never end */
    @Test
    fun t_bigOnesElsewhere() {
        val connection = connect(host { it.copy(name = "Kitchen") })
        prepare(connection)
        slowly(connection, "cd edit; seq -f 'line %.0f$long' 1 200000 > huge.log; head -c 3000000 /dev/zero | tr '\\0' x > endless.txt")
        fun open(server: String, path: String): Paper {
            lateinit var paper: Paper
            main { paper = app.desk.open(server, path, false) }
            wait("the text") { paper.state == Paper.State.Ready }
            assertNotNull(paper.glass)
            return paper
        }
        val paper = open(connection.host.id, "/home/tester/edit/huge.log")
        main { paper.goTo(1f) }
        wait("the end") { !paper.busy && paper.text.endsWith("line 200000$long\n") }
        main { paper.text.append("the end\n") }
        assertTrue(now { paper.save(Paper.Wish("/home/tester/edit/another.log", false)) })
        assertEquals("another.log", paper.name)
        assertEquals("the end\n200001\n200000", slowly(connection, "cd edit; tail -n 1 another.log; wc -l < another.log; wc -l < huge.log"))
        assertEquals(run(connection, "umask 022; touch edit/usual; stat -c %a edit/usual"), run(connection, "stat -c %a edit/another.log"))
        // Not over another one without asking
        main { paper.text.append("and more\n") }
        assertFalse(now { paper.save(Paper.Wish("/home/tester/edit/huge.log", false)) })
        assertEquals(Paper.Why.EXISTS, paper.obstacle?.why)
        val copy = java.io.File(app.cacheDir, "copy.log").apply { createNewFile() }
        now { paper.copyTo(android.net.Uri.fromFile(copy)) }
        assertTrue(copy.readText().endsWith("line 200000$long\nthe end\nand more\n"))
        assertEquals(200_002, copy.readLines().size)

        // A file of the phone itself
        val own = java.io.File(app.phone.home, "copy.log")
        app.phone.home.mkdirs()
        copy.renameTo(own)
        val near = open(Phone.ID, own.path)
        main { near.goToLine(100_000) }
        wait("the line") { !near.busy && near.text.contains("line 100001$long") }
        wait("its number") { near.above != null }
        check(near)
        main { near.text.insert(0, "mine\n") }
        assertTrue(now { near.save() })
        assertEquals(200_003, own.readLines().size)
        assertEquals("mine", own.readLines()[near.above!!.toInt()])
        own.delete()

        files(connection)
        open("endless.txt")
        wait("the text") { app.desk.papers.any { it.name == "endless.txt" && it.state == Paper.State.Ready } }
        val endless = app.desk.papers.first { it.name == "endless.txt" }
        Thread.sleep(4000)
        assertTrue("${endless.text.length}", endless.text.length < 200_000)
        picture("139-endless")
        main { endless.goTo(0.5f) }
        wait("the middle") { !endless.busy && endless.glass!!.from > 1_000_000 }
        write("y")
        assertTrue(now { endless.save() })
        assertEquals("3000001 1", run(connection, "echo \$(stat -c %s edit/endless.txt) \$(tr -d x < edit/endless.txt | wc -c)"))
    }
}
