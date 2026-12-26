package io.github.eugeniusz_gienek.smoothiessh

import android.os.Build
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import io.github.eugeniusz_gienek.smoothiessh.ui.copy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** The terminal of the phone itself, and its files */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PhoneTest : OnPhone() {
    private val home get() = app.phone.home

    /** What this command says, through a file */
    private fun ask(tab: Tab, command: String): String {
        val answer = File(home, "answer")
        val done = File(home, "done")
        done.delete()
        type(tab, "$command > ~/answer 2>&1; touch ~/done\r")
        wait("an answer to $command") { done.exists() }
        return answer.readText().trim().also {
            answer.delete()
            done.delete()
        }
    }

    /** An editor, until it's closed. It reads ahead: what's typed before that is gone with it, not only here */
    private fun edit(tab: Tab, command: String, work: () -> Unit) {
        val closed = File(home, "closed")
        type(tab, "$command; touch ~/closed\r")
        work()
        wait("the end of $command") { closed.exists() }
        closed.delete()
    }

    private fun open(): Tab {
        tapIcon("More")
        tap("Terminal of this phone")
        wait("the shell") { now { app.connections.find(Phone.ID)?.tab?.value?.place() }?.folder == home.canonicalPath }
        return app.connections.find(Phone.ID)!!.tab.value!!
    }

    @Test
    fun a_shellNanoAndVi() {
        home.deleteRecursively()
        val tab = open()
        assertEquals("it works 42", ask(tab, "echo it works $((6*7))"))
        // Every tool that's in there can be started by its name, and Android's own ones, too
        val names = File(home.parentFile, "usr/bin").list()!!.sorted()
        assertTrue(names.toString(), names.size > 100 && names.containsAll(listOf("sh", "vi", "nano", "less", "tar", "awk", "grep")))
        assertEquals("", ask(tab, "for i in ~/../usr/bin/*; do [ -x \$i ] || echo \$i; done"))
        assertEquals("one two", ask(tab, "printf 'two\\none\\n' | sort | tr '\\n' ' ' | awk '{print \$1, \$2}'"))
        assertEquals(Build.VERSION.SDK_INT.toString(), ask(tab, "getprop ro.build.version.sdk"))
        assertEquals("żółć 4", ask(tab, "x=żółć; echo \$x \${#x}"))

        // As on a server: a text with tabs, pasted into nano
        val text = "server {\n\tlisten 80;\n    root /srv/it's here;\n}\n"
        type(tab, "mkdir -p site; cd site; clear\r")
        wait("the folder") { now { tab.place() }?.folder == "${home.canonicalPath}/site" }
        edit(tab, "nano -i new.conf") {
            Thread.sleep(2000)
            main { app.copy(text) }
            tapIcon("Paste")
            Thread.sleep(1000)
            picture("60-phone-nano")
            type(tab, "\u000f\r\u0018")
        }
        assertEquals(text, File(home, "site/new.conf").readText().trimEnd() + "\n")

        edit(tab, "vi new.conf") {
            Thread.sleep(1500)
            type(tab, "ddO# from vi")
            Thread.sleep(300)
            picture("61-phone-vi")
            type(tab, "\u001b")
            Thread.sleep(500)
            type(tab, ":wq\r")
        }
        assertEquals("# from vi\n" + text.substringAfter("\n"), File(home, "site/new.conf").readText().trimEnd() + "\n")

        // A script, as everywhere else. Android itself doesn't want to start one
        assertEquals("a script for you", ask(tab, "printf '#!/usr/bin/env bash\\necho a script for \$1\\n' > run.sh; chmod +x run.sh; ./run.sh you"))
        assertEquals("tidy", ask(tab, "nano --syntax=sh --version > /dev/null && echo tidy"))

        // Colours, a picture with a bit of everything, and the size of the window
        type(tab, "clear; ls -la; ls --color ~/../usr/bin | head -n 12; head -n 3 new.conf\r")
        Thread.sleep(1000)
        picture("62-phone-terminal")
        val size = tab.emulator.dimensions
        assertEquals("${size.rows} ${size.columns}", ask(tab, "stty size"))
        // Ctrl+C ends what's running, and the shell goes on
        type(tab, "sleep 100\r")
        Thread.sleep(500)
        type(tab, "\u0003")
        assertEquals("still here", ask(tab, "echo still here"))
        // A background job doesn't keep the terminal open. The last one takes the page with it
        type(tab, "sleep 200 &\r")
        type(tab, "exit\r")
        wait("the end") { app.connections.list.value.isEmpty() }
        see("Add a server")
    }

    /** All files of the phone, if somebody allows that */
    @Test
    fun c_theWholeStorage() {
        val tab = open()
        val link = File(home, Phone.STORAGE)
        assertFalse(link.exists())
        val public = File(Environment.getExternalStorageDirectory(), "Download/from-the-terminal.txt")
        device.executeShellCommand("rm -f ${public.path}")
        if (Build.VERSION.SDK_INT >= 30) {
            device.executeShellCommand("appops set --uid ${app.packageName} MANAGE_EXTERNAL_STORAGE allow")
        } else {
            for (what in listOf("READ", "WRITE")) device.executeShellCommand("pm grant ${app.packageName} android.permission.${what}_EXTERNAL_STORAGE")
        }
        wait("the permission") { app.phone.wholeStorage }
        // The page for it notices that
        tapIcon("More")
        tap("Settings")
        goTo("All files of the phone")
        wait("the link") { link.exists() }
        picture("66-phone-settings")
        tapIcon("Back")
        type(tab, "cd ~/storage/Download && echo hello everybody > from-the-terminal.txt\r")
        wait("the file") { device.executeShellCommand("cat /sdcard/Download/from-the-terminal.txt").trim() == "hello everybody" }
        assertEquals("hello everybody", ask(tab, "cat ~/storage/Download/from*"))
    }

    @Test
    fun b_itsFilesInOtherApps() {
        val tab = open()
        type(tab, "mkdir -p 'from the phone'; echo 'a line from the terminal' > 'from the phone/note.txt'; ln -sfn /system out; cd 'from the phone'\r")
        val note = File(home, "from the phone/note.txt")
        wait("the file") { note.exists() }
        // In our own file manager
        tapIcon("Files")
        see("note.txt")
        picture("63-phone-files")
        tapIcon("Back")

        // Another app opens it with Android's file picker, changes it, and the terminal sees that
        device.executeShellCommand("am start -n ${app.packageName}.test/io.github.eugeniusz_gienek.smoothiessh.Opener")
        inPicker("This phone's terminal", "from the phone")
        picture("64-phone-in-the-picker")
        see("from the phone").click()
        see("note.txt").click()
        val said = see(By.textStartsWith("Before:"), "what the other app says", 20).text
        assertEquals("Before: a line from the terminal\nNow: a line from the terminal\nand one from another app", said)
        assertEquals("a line from the terminal\nand one from another app\n", note.readText())
        picture("65-another-app")
        device.pressBack()
    }
}
