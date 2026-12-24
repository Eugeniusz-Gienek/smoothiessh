package io.github.eugeniusz_gienek.smoothiessh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** The bell of the terminals. Some programs ring it when something goes wrong, others when they're done */
class Ringer(private val app: App) {
    private var last = 0L

    fun ring(connection: Connection, tab: Tab) {
        val how = app.settings.bell
        // Binary files on the screen are full of bells
        val now = SystemClock.uptimeMillis()
        if (how == Bell.OFF || now - last < PAUSE) return
        last = now
        if (how == Bell.VIBRATE) vibrate() else if (app.shown !== tab) show(connection)
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            app.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            ContextCompat.getSystemService(app, Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    /** One for every server, not one for every ring */
    private fun show(connection: Connection) {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = connection.host.id
        val manager = NotificationManagerCompat.from(app)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.bell), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            app, id.hashCode(), Intent(app, MainActivity::class.java).putExtra(MainActivity.SERVER, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            id, ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(connection.host.title)
                .setContentText(app.getString(R.string.bell_rings))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Somebody is looking there now */
    fun forget(connection: Connection) = NotificationManagerCompat.from(app).cancel(connection.host.id, ID)

    private companion object {
        const val CHANNEL = "bell"
        const val ID = 2
        const val PAUSE = 500L
    }
}
