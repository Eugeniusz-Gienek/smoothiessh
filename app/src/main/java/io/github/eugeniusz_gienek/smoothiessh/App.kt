package io.github.eugeniusz_gienek.smoothiessh

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Looper
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.connectbot.sshlib.SshKeys

class App : Application() {
    /** Lives as long as the app, not only as long as there's something on the screen */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store
        private set
    lateinit var settings: Settings
        private set
    lateinit var connections: Connections
        private set
    lateinit var lock: Lock
        private set

    /** Notifications and so on speak the same language as the pages. null if that's the one of the phone */
    private var translated: Resources? = null

    /** Not before there's a connection */
    val network by lazy { Network(this) }
    val handover by lazy { Handover(this) }
    val ringer by lazy { Ringer(this) }
    val door by lazy { Door(this) }
    val goodbye by lazy { Goodbye(this) }

    /** What the phone itself has for a terminal, and its files */
    val phone by lazy { Phone(this) }
    val phoneFiles by lazy { PhoneFiles(phone) }

    /** The files of the servers for other apps, see [Shelf] */
    val visits by lazy { Visits(this) }
    val outbox by lazy { Outbox(this) }

    /** The texts somebody works on */
    val desk by lazy { Desk(this) }

    /** The terminal somebody is looking at */
    var shown: Tab? = null

    val widgets by lazy { Widgets(this) }

    /** The server whose terminals should be opened, as somebody tapped on a notification or a widget */
    val wanted = MutableStateFlow<Wanted?>(null)

    /** Files another app wants to send to a server. They wait here until somebody says where to */
    val incoming = MutableStateFlow<List<Uri>>(emptyList())

    /** Older phones don't know Ed25519 keys, the library brings its own then. Finding that out takes a moment */
    val ready = scope.async(Dispatchers.Default, CoroutineStart.LAZY) { SshKeys.ensureEd25519Support() }

    override fun onCreate() {
        super.onCreate()
        check(Looper.getMainLooper().isCurrentThread)
        settings = Settings(this)
        translate()
        lock = Lock(this)
        store = Store(this, scope)
        connections = Connections(this)
        ready.start()
        started.complete(Unit)
        widgets.watch(scope)
        Shelf.watch(this, scope)
        val begin = System.currentTimeMillis() - 2_000
        // What was shared or opened the last time
        scope.launch(Dispatchers.IO) {
            File(cacheDir, SHARED).deleteRecursively()
            outbox.tidy(begin)
        }
    }

    /** Only before Android 13, see [Language] */
    fun translate() {
        translated = Language.own(this)?.let { createConfigurationContext(it).resources }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // It could be dark now
        widgets.update()
    }

    override fun getResources(): Resources = translated ?: super.getResources()

    companion object {
        const val SHARED = "shared"

        /** Android opens a [DoorProvider] before that */
        val started = CompletableDeferred<Unit>()
    }
}

/**
 * Something somebody has tapped on outside of the app.
 *
 * @property connect if it should be connected if it isn't yet
 * @property snippet the id of what should be run there
 */
data class Wanted(val server: String, val connect: Boolean = false, val snippet: String? = null, val bell: Boolean = false)

val Context.app get() = applicationContext as App
