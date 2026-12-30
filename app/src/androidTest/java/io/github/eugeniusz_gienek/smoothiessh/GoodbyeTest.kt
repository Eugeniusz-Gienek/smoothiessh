package io.github.eugeniusz_gienek.smoothiessh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** The end of a connection: one wrong tap shouldn't cost anybody a file */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class GoodbyeTest : OnPhone() {
    private val none get() = app.connections.list.value.isEmpty()

    /** What it's busy with, as somebody would see it */
    private fun busy(connection: Connection, tab: Tab = connection.tab.value!!) = when (val answer = now { connection.busy(listOf(tab)) }[tab]) {
        is Busy.Answer.Something -> answer.process?.title
        else -> "$answer"
    }

    private fun wait(connection: Connection, what: String, tab: Tab = connection.tab.value!!) = wait(what) { busy(connection, tab) == what }

    /** Not there, and not only not there yet */
    private fun nothing(text: String) {
        Thread.sleep(1500)
        lookAgain()
        assertFalse(text, device.hasObject(By.text(text)))
    }

    private fun quit(tab: Tab) = type(tab, "\u0018n")

    @Test
    fun a_beforeDisconnecting() {
        val host = host { it.copy(name = "Kitchen") }
        var connection = connect(host)
        var tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        // The keyboard comes up, and the terminal gets smaller
        Thread.sleep(3000)

        // Always, as nobody has chosen anything. The terminal doesn't change behind it
        val sizes = sizes(tab) {
            tapIcon("Disconnect")
            see("Disconnect from Kitchen?")
            see("Nothing is running there at the moment.")
            picture("200-nothing")
            tap("Cancel")
            nothing("Disconnect from Kitchen?")
        }
        assertEquals("$sizes", 1, sizes.size)
        type(tab, "nano draft.txt\r")
        wait(connection, "nano draft.txt")
        type(tab, "not saved yet")
        tapIcon("Disconnect")
        see("nano draft.txt")
        picture("200-nano")
        device.pressBack()
        nothing("Disconnect from Kitchen?")
        assertEquals("nano draft.txt", busy(connection))
        picture("200-still-there")

        // From the menu, too
        main { app.settings.asking = Asking.BUSY }
        tapIcon("More")
        tap("Disconnect")
        see("nano draft.txt")
        tap("Cancel")
        nothing("Disconnect from Kitchen?")

        // Stopped, so only the prompt is there to see. After that, what root does
        type(tab, "\u0018n")
        wait(connection, "Nothing")
        type(tab, "sleep 1000\r")
        wait(connection, "sleep 1000")
        type(tab, "\u001a")
        Thread.sleep(1000)
        assertEquals("sleep 1000", busy(connection))
        type(tab, "kill %1; sudo -i\r")
        wait(connection, "Nothing")
        Thread.sleep(1000)
        type(tab, "nano /etc/fstab\r")
        wait(connection, "nano /etc/fstab")
        quit(tab)
        wait(connection, "Nothing")

        // Now it's only a prompt, so it just ends
        tapIcon("Disconnect")
        wait("the end") { none }

        // Never again for this server
        connection = connect(host)
        tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        type(tab, "nano draft.txt\r")
        wait(connection, "nano draft.txt")
        tapIcon("Disconnect")
        tap("Don't ask again for this server")
        picture("200-never")
        tap("Disconnect")
        wait("the end") { none }
        assertEquals(Asking.NEVER, app.store.host(host.id)?.asking)
        assertEquals(Asking.BUSY, app.settings.asking)
        connection = connect(app.store.host(host.id)!!)
        tab = connection.tab.value!!
        tap("Kitchen")
        see("Esc")
        type(tab, "nano draft.txt\r")
        wait(connection, "nano draft.txt")
        tapIcon("Disconnect")
        wait("the end") { none }

        // And back
        see("Kitchen")
        tapIcon("More", last = true)
        tap("Edit")
        goTo("Ask before disconnecting")
        see("Never")
        tap("Ask before disconnecting")
        picture("201-server")
        tap("As in the settings (Only if something is still running)")
        goTo("Save")
        tap("Save")
        wait("the change") { app.store.host(host.id)?.asking == null }
        tapIcon("More")
        tap("Settings")
        goTo("Ask before disconnecting")
        picture("201-settings")
    }

    @Test
    fun b_severalAtOnce() {
        val kitchen = connect(host { it.copy(name = "Kitchen") })
        val cellar = connect(host { it.copy(id = "cellar", name = "Cellar") })
        val first = kitchen.tab.value!!
        type(cellar.tab.value!!, "sleep 1000\r")
        main { kitchen.open() }
        val second = kitchen.tab.value!!
        wait("another terminal") { now { second.place() } != null }
        type(second, "nano draft.txt\r")
        wait(kitchen, "nano draft.txt")
        wait(cellar, "sleep 1000")

        // From the notification
        device.pressHome()
        wait("the home screen") { !kitchen.watched.value }
        tapAbove("Disconnect all", "202-above")
        see("End 2 connections?")
        see("Kitchen · Terminal 2")
        see("nano draft.txt")
        see("sleep 1000")
        picture("202-all")
        tap("Cancel")
        nothing("End 2 connections?")
        assertEquals(2, app.connections.list.value.size)

        // Only one terminal. Where nothing is running, there's nothing to ask
        tap("Kitchen")
        tapIcon("More")
        tap("Close this terminal")
        see("Close terminal 2?")
        see("nano draft.txt")
        picture("202-terminal")
        tap("Cancel")
        main { kitchen.open() }
        val third = kitchen.tab.value!!
        wait("a third one") { now { third.place() } != null }
        tapIcon("More")
        tap("Close this terminal")
        wait("only two") { kitchen.tabs.value == listOf(first, second) }
        main { kitchen.tab.value = second }
        tapIcon("More")
        tap("Close this terminal")
        tap("Close")
        wait("only one") { kitchen.tabs.value == listOf(first) }

        // It ends by itself while somebody thinks about it
        tapIcon("Disconnect")
        see("Disconnect from Kitchen?")
        type(first, "exit\r")
        wait("the end") { app.connections.list.value == listOf(cellar) }
        nothing("Disconnect from Kitchen?")

        // Without a question, and without the window of the app
        main { app.settings.asking = Asking.NEVER }
        device.pressHome()
        Thread.sleep(1000)
        tapAbove("Disconnect", "202-never")
        wait("the end") { none }
        assertNull(app.shown)
        device.executeShellCommand("cmd statusbar collapse")
    }

    /** With Telnet there's nobody to ask, and tmux goes on without us */
    @Test
    fun c_whoDoesntTell() {
        main { app.settings.asking = Asking.BUSY }
        val host = Host(name = "Old switch", address = address, port = 2323, kind = Kind.TELNET)
        main { app.store.put(host) }
        tap("Old switch")
        val connection = app.connections.find(host.id)!!
        wait("a connection") { connection.state.value is Connection.State.Connected && connection.tab.value?.alive == true }
        Thread.sleep(3000)
        type(connection.tab.value!!, "tester\r")
        Thread.sleep(1000)
        tapIcon("Disconnect")
        see("Old switch doesn't tell whether something is still running there.")
        picture("203-telnet")
        tap("Disconnect")
        wait("the end") { none }

        val other = connect(host { it.copy(name = "Kitchen", start = "tmux new -A -s goodbye") })
        tap("Kitchen")
        wait("tmux") { busy(other)?.startsWith("tmux") == true }
        main { app.settings.asking = Asking.ALWAYS }
        tapIcon("Disconnect")
        see("tmux goes on without you, and you can come back to it.")
        picture("203-tmux")
        tap("Cancel")
        main { app.settings.asking = Asking.BUSY }
        tapIcon("Disconnect")
        wait("the end") { none }

        // A small server, as on many routers
        val router = connect(host { it.copy(id = "router", name = "Router", port = 2225) })
        type(router.tab.value!!, "sleep 1000\r")
        wait(router, "sleep 1000")
        assertTrue(now { router.run("tmux kill-session -t goodbye; echo done") }!!.endsWith("done\n"))
    }

    @Test
    fun d_thePhoneItself() {
        main { app.connections.open(app.phone.host()) }
        val connection = app.connections.find(Phone.ID)!!
        wait("a shell") { connection.tab.value?.alive == true }
        wait(connection, "Nothing")
        tap("This phone")
        see("Esc")
        Thread.sleep(2000)
        type(connection.tab.value!!, "nano notes.txt\r")
        wait(connection, "nano notes.txt")
        tapIcon("Close")
        see("Close the terminal of this phone?")
        see("nano notes.txt")
        picture("204-phone")
        tap("Don't ask again for this terminal")
        tap("Close")
        wait("the end") { none }
        assertEquals(Asking.NEVER, app.settings.phoneAsking)
    }
}
