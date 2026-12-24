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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the connections open while another app is on the screen */
class SessionService : Service() {
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val connections = app.connections
        val door = app.door
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, ID, notification(connections.list.value, door.guests.value), type)
        if (intent?.action == END) {
            connections.list.value.forEach(connections::close)
            door.guests.value.forEach(door::leave)
        }
        if (watching == null) {
            watching = app.scope.launch {
                combine(connections.list, door.guests) { own, guests -> own to guests }.collect { (own, guests) ->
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

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    private fun notification(own: List<Connection>, guests: List<Door.Guest>): Notification {
        val all = own.map { it.host.title } + guests.map { getString(R.string.notification_guest, it.connection.host.title, it.who) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val end = PendingIntent.getService(this, 1, Intent(this, SessionService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(all.joinToString())
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(0, resources.getQuantityString(R.plurals.disconnect_all, all.size), end)
            .build()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "connections"
        private const val END = "end"

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java))
    }
}
