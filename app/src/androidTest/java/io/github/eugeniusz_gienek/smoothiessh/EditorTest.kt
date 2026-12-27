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
        device.wait(Until.hasObject(By.desc("Paste")), 10_000)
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
        tap("→")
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
        prepare(connection, "yes 'location /api { # the \"api\" is here' | head -c 990000 > big.conf; head -c 200000 /dev/zero | tr '\\0' x > wide.txt; seq 1 4000000 > huge.log; head -c 5000 /bin/ls > program")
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
        open("huge.log")
        see("Too big to edit")
        picture("108-too-big")
        tap("Show the end")
        ready()
        assertTrue(paper().text.endsWith("\n3999999\n4000000\n"))
        // It can also be seen
        pad().let { pad -> assertTrue("${pad.lineCount}", pad.text.length == paper().text.length && pad.lineCount > 10_000) }
        assertNull(paper().text.toString().lines().first().toIntOrNull()?.takeIf { it < 1_000_000 })
        seePart("Only the last")
        see("No line numbers, the beginning isn't loaded")
        picture("109-the-end")
        write("nothing")
        assertFalse(paper().changed)
        tap("Show the beginning")
        wait("the beginning") { paper().text.startsWith("1\n2\n3\n") }
        tapIcon("Back")
        open("program")
        see("That's not a text")
        picture("110-no-text")
        device.findObjects(By.text("Back")).last().click()
        see("huge.log")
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
}
