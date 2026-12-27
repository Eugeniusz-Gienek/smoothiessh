package io.github.eugeniusz_gienek.smoothiessh

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.eugeniusz_gienek.smoothiessh.ui.clipboard
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import kotlin.concurrent.thread
import kotlin.math.abs

/** What the tests on a phone have in common: hands and eyes */
abstract class OnPhone {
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

    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val device = UiDevice.getInstance(instrumentation)
    protected val app = instrumentation.targetContext.app
    protected lateinit var activity: ActivityScenario<MainActivity>
    protected val address = InstrumentationRegistry.getArguments().getString("host") ?: "10.0.2.2"
    protected val password = "a secret"
    protected val config = "server {\n\tlisten 80;\n    root /srv/it's here;\n    location / {\n        try_files \$uri =404;\n    }\n}\n"

    protected open fun clean() = runBlocking {
        device.executeShellCommand("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        val saved = app.store.ready()
        main {
            app.connections.list.value.forEach(app.connections::close)
            saved.hosts.forEach(app.store::remove)
            saved.keys.forEach(app.store::remove)
            saved.groups.forEach(app.store::remove)
            saved.snippets.forEach(app.store::remove)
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

    protected fun close() {
        main { app.connections.list.value.forEach(app.connections::close) }
        activity.close()
    }

    protected fun main(what: () -> Unit) = instrumentation.runOnMainSync(what)

    protected fun wait(what: String, seconds: Int = 20, until: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!until()) {
            if (SystemClock.uptimeMillis() > end) {
                throw AssertionError("Waited too long for: $what")
            }
            Thread.sleep(50)
        }
    }

    protected fun <T> now(what: suspend () -> T): T = runBlocking { withTimeout(60_000) { what() } }

    @Suppress("DEPRECATION")
    protected val webp = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    protected fun picture(name: String) {
        Thread.sleep(1000)
        val folder = File(app.getExternalFilesDir(null), "pictures").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { picture ->
            File(folder, "$name.webp").outputStream().use { picture.compress(webp, 70, it) }
        }
    }

    // Used from outside, as a finger would

    protected fun see(text: String, seconds: Int = 20) = see(By.text(text), text, seconds)

    protected fun seePart(text: String) = see(By.textContains(text), text, 20)

    protected fun see(what: BySelector, text: String, seconds: Int): UiObject2 {
        repeat(seconds / 4) {
            device.wait(Until.findObject(what), 4_000)?.let { return it }
            lookAgain()
        }
        throw AssertionError("Not on the screen: $text")
    }

    /** It remembers what was on the screen and doesn't always notice a change */
    protected fun lookAgain() {
        val eyes = instrumentation.uiAutomation
        // Before Android 14, that's a side effect of this
        if (Build.VERSION.SDK_INT >= 34) eyes.clearCache() else eyes.serviceInfo = eyes.serviceInfo
    }

    protected fun tap(text: String) {
        steady { see(text).click() }
        device.waitForIdle()
    }

    /** A page can be drawn once more between finding something and touching it */
    protected fun <T> steady(what: () -> T): T {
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
    protected fun icon(description: String): UiObject2 {
        device.wait(Until.hasObject(By.desc(description)), 20_000)
        return device.findObjects(By.desc(description)).minByOrNull { it.visibleBounds.top } ?: throw AssertionError("Not on the screen: $description")
    }

    protected fun tapIcon(description: String) {
        steady { icon(description).click() }
        device.waitForIdle()
    }

    /** All at once. Pressing the keys from outside sometimes loses one while the keyboard opens, and nobody types that fast */
    protected fun enter(field: String, text: String) {
        // The keyboard may push a dialog up just now. A finger would be next to it then, and that closes it
        var before: android.graphics.Rect? = null
        for (i in 0 until 20) {
            val now = steady { see(field).visibleBounds }
            if (now == before) break
            before = now
            Thread.sleep(250)
        }
        tap(field)
        Thread.sleep(700)
        lookAgain()
        steady { see(By.clazz("android.widget.EditText").focused(true), "the field", 10).text = text }
        Thread.sleep(300)
    }

    /** Every size the terminal had while something was done */
    protected fun sizes(tab: Tab, what: () -> Unit): List<String> {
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
    protected fun longPress(line: Int) {
        val density = app.resources.displayMetrics.density
        val top = icon("Back").visibleBounds.centerY() + 24 * density
        val x = (30 * density).toInt()
        val y = (top + (line + 0.5f) * app.settings.textSize * density * 1.17f).toInt()
        device.swipe(x, y, x, y, 160)
        Thread.sleep(500)
    }

    /** Next to a selection there's a "Copy", too. This one is in the menu, right above the others */
    protected fun copyFromMenu() {
        val left = see("Select all").visibleBounds.left
        device.findObjects(By.text("Copy")).minBy { abs(it.visibleBounds.left - left) }.click()
        device.waitForIdle()
    }

    /** Further down on the page, if there's more of it */
    protected fun down(pages: Float) {
        Thread.sleep(300)
        lookAgain()
        // Some rows scroll sideways
        steady { device.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.height() }?.scroll(Direction.DOWN, pages) }
        device.waitForIdle()
    }

    /** Down to something that's further down on a long page */
    protected fun goTo(text: String) {
        repeat(24) {
            lookAgain()
            val found = device.findObject(By.text(text))
            // What's below it should be there, too
            if (found != null && found.visibleBounds.bottom < device.displayHeight * 4 / 5) return
            down(if (found == null) 0.4f else 0.2f)
        }
        see(text)
    }

    /** What Android asks, until it doesn't ask any more */
    protected fun allow(times: Int) {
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

    protected fun clipboard(): String? {
        var text: String? = null
        activity.onActivity { text = it.clipboard() }
        return text
    }

    protected fun host(change: (Host) -> Host = { it }) = change(Host(name = "Test server", address = address, port = 2222, user = "tester", password = password))

    /** Without the pages, for what has nothing to do with them */
    protected fun connect(host: Host): Connection {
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

    protected fun type(tab: Tab, text: String) = text.forEach {
        if (it < ' ' && it != '\r' && it != '\u001b') tab.emulator.dispatchCharacter(4, it.code + 64 + 32) else tab.emulator.dispatchCharacter(0, it.code)
    }

    protected fun content(connection: Connection, path: String): ByteArray = now { ByteArrayOutputStream().also { connection.files.read(path, it) { } }.toByteArray() }

    protected fun input(view: View): View? {
        if (view.javaClass.simpleName == "ImeInputView") return view
        return (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { input(group.getChildAt(it)) } }
    }

    /** In Android's own window for files */
    protected fun inFiles(text: String) {
        val button = By.text(Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE))
        repeat(3) {
            steady { see(button, text, 20).click() }
            // It doesn't always listen yet
            if (device.wait(Until.gone(button), 6_000)) return
            lookAgain()
        }
    }

    /** Chooses one of the places in Android's file picker. Something has to be there then */
    protected fun inPicker(place: String, then: String) {
        val drawer = By.desc(Pattern.compile("show roots", Pattern.CASE_INSENSITIVE))
        repeat(4) {
            device.wait(Until.hasObject(drawer), 10_000)
            runCatching { device.findObject(drawer)?.click() }
            // The list still moves while it's asking all the apps
            Thread.sleep(3000)
            lookAgain()
            runCatching { device.findObject(By.text(place))?.click() }
            if (device.wait(Until.hasObject(By.text(then)), 8_000)) return
            lookAgain()
        }
        throw AssertionError("$place isn't in the file picker")
    }
}
