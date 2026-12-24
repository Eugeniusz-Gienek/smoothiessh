package io.github.eugeniusz_gienek.smoothiessh

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import com.sonelli.juicessh.pluginlibrary.IConnectionPluginService
import com.sonelli.juicessh.pluginlibrary.IPluginService
import com.sonelli.juicessh.pluginlibrary.listeners.IPingListener
import com.sonelli.juicessh.pluginlibrary.listeners.ISessionExecuteListener
import com.sonelli.juicessh.pluginlibrary.listeners.ISessionFinishedListener
import kotlinx.coroutines.launch

/**
 * The same interfaces as in JuiceSSH, so an app that knows how to talk to one can also talk to the other. JuiceSSH has
 * two services for it, and its library expects them to be two.
 */
abstract class DoorService : Service() {
    override fun onCreate() {
        super.onCreate()
        app.door.bound(1)
    }

    override fun onDestroy() {
        app.door.bound(-1)
        super.onDestroy()
    }

    /** Whoever is calling right now */
    protected fun guest(id: Int, key: String?) = app.door.guest(id, key, Binder.getCallingUid())

    protected fun leave(id: Int, key: String?) {
        val guest = guest(id, key)
        app.scope.launch { app.door.leave(guest) }
    }

    protected fun listen(id: Int, key: String?, listener: ISessionFinishedListener?) {
        guest(id, key).listeners += listener ?: return
    }
}

class ConnectionsService : DoorService() {
    override fun onBind(intent: Intent?): IBinder = object : IConnectionPluginService.Stub() {
        override fun ping(listener: IPingListener?) {
            listener?.pong()
        }

        /** Only a word before the page is opened. That one does the work and writes it down */
        override fun connect(id: String?) = Unit

        override fun disconnect(sessionId: Int, sessionKey: String?) = leave(sessionId, sessionKey)

        override fun addSessionFinishedListener(sessionId: Int, sessionKey: String?, listener: ISessionFinishedListener?) = listen(sessionId, sessionKey, listener)
    }
}

class CommandsService : DoorService() {
    override fun onBind(intent: Intent?): IBinder = object : IPluginService.Stub() {
        override fun ping(listener: IPingListener?) {
            listener?.pong()
        }

        override fun connect(id: String?) = Unit

        override fun disconnect(sessionId: Int, sessionKey: String?) = leave(sessionId, sessionKey)

        override fun addSessionFinishedListener(sessionId: Int, sessionKey: String?, listener: ISessionFinishedListener?) = listen(sessionId, sessionKey, listener)

        override fun executeCommandOnSession(sessionId: Int, sessionKey: String?, command: String?, listener: ISessionExecuteListener?) {
            app.door.run(guest(sessionId, sessionKey), command ?: return, listener ?: return)
        }

        // There's no terminal that belongs to it
        override fun attach(sessionId: Int, sessionKey: String?) = throw UnsupportedOperationException("SmoothieSSH can't show this session")

        override fun writeToSession(sessionId: Int, sessionKey: String?, command: String?) = throw UnsupportedOperationException("This session has no terminal")
    }
}
