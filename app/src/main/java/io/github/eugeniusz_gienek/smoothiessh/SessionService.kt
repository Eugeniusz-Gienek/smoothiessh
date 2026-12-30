package io.github.eugeniusz_gienek.smoothiessh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.eugeniusz_gienek.smoothiessh.ui.Page
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Keeps the connections open while another app is on the screen */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionService : Service() {
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val connections = app.connections
        val door = app.door
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, ID, notification(connections.recent, door.guests.value), type)
        if (intent?.action == END) {
            connections.list.value.forEach(connections::close)
            door.guests.value.forEach(door::leave)
        }
        if (watching == null) {
            watching = app.scope.launch {
                // Whether there's a question before the end can be changed at any time
                val asking = combine(app.store.saved, snapshotFlow { listOf(app.settings.asking, app.settings.phoneAsking) }) { _, _ -> }
                combine(connections.list.flatMapLatest(::states), door.guests, connections.list, connections.looks, asking) { _, guests, _, _, _ -> guests }.collect { guests ->
                    val own = connections.recent
                    if (own.isEmpty() && guests.isEmpty()) {
                        ServiceCompat.stopForeground(this@SessionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        getSystemService(NotificationManager::class.java).notify(ID, notification(own, guests))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Something new whenever one of them breaks or comes back */
    private fun states(own: List<Connection>): Flow<Any> = if (own.isEmpty()) flowOf(own) else combine(own.flatMap { listOf(it.state, it.apart) }) { it.toList() }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    /** A tap on it goes to the first one, and the next ones have a button. Android has room for three */
    private fun notification(own: List<Connection>, guests: List<Door.Guest>): Notification {
        val all = own.map { it.host.title } + guests.map { app.getString(R.string.notification_guest, it.connection.host.title, it.who) }
        val returning = own.isNotEmpty() && own.all { it.state.value is Connection.State.Returning && !it.apart.value }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        // A question needs the window. If there's none, it ends right from here
        val end = if (own.any(app.goodbye::mayAsk)) {
            MainActivity.end(this)
        } else {
            PendingIntent.getService(this, 1, Intent(this, SessionService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(if (returning) R.string.returning else R.string.notification_title))
            .setContentText(all.joinToString())
            .setContentIntent(MainActivity.way(this, own.firstOrNull()?.host?.id ?: Page.GUESTS))
            .setOngoing(true)
            .setShowWhen(false)
            .apply { for (one in own.drop(1).take(2)) addAction(0, one.host.title, MainActivity.way(app, one.host.id)) }
            .addAction(0, app.resources.getQuantityString(R.plurals.disconnect_all, all.size), end)
            .build()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "connections"
        private const val END = "end"

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java))
    }
}
