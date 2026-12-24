package io.github.eugeniusz_gienek.smoothiessh

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.connectbot.sshlib.SshKeys
import java.io.File

class App : Application() {
    /** Lives as long as the app, not only as long as there's something on the screen */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store
        private set
    lateinit var settings: Settings
        private set
    lateinit var connections: Connections
        private set

    val handover by lazy { Handover(this) }

    /** Files another app wants to send to a server. They wait here until somebody says where to */
    val incoming = MutableStateFlow<List<Uri>>(emptyList())

    /** Older phones don't know Ed25519 keys, the library brings its own then. Finding that out takes a moment */
    val ready = scope.async(Dispatchers.Default, CoroutineStart.LAZY) { SshKeys.ensureEd25519Support() }

    override fun onCreate() {
        super.onCreate()
        check(Looper.getMainLooper().isCurrentThread)
        settings = Settings(this)
        store = Store(this, scope)
        connections = Connections(this)
        ready.start()
        // What was shared or opened the last time
        scope.launch(Dispatchers.IO) { File(cacheDir, SHARED).deleteRecursively() }
    }

    companion object {
        const val SHARED = "shared"
    }
}

val Context.app get() = applicationContext as App
