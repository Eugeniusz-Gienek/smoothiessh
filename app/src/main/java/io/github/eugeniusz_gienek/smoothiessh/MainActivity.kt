package io.github.eugeniusz_gienek.smoothiessh

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import io.github.eugeniusz_gienek.smoothiessh.ui.Behind
import io.github.eugeniusz_gienek.smoothiessh.ui.Main
import io.github.eugeniusz_gienek.smoothiessh.ui.Page
import io.github.eugeniusz_gienek.smoothiessh.ui.SmoothieTheme

class MainActivity : OwnActivity() {
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) take(intent)
        setContent { SmoothieTheme { Behind(app) { Main(app) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** What a notification or another app wants */
    private fun take(intent: Intent) {
        // Not once more if somebody comes back to the app later
        val again = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!again && intent.getStringExtra(END) == app.goodbye.secret) app.goodbye.endAll()
        intent.getStringExtra(SERVER)?.let { app.wanted.value = Wanted(it, bell = intent.getBooleanExtra(BELL, false)) }
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // Nobody else can open our own private files through us
        app.incoming.value = files.filter { it.scheme == "content" && it.authority != "$packageName.files" }
    }

    /** The notification shows that there's a connection, and has a button to end it */
    fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // It's a method of Android itself, only the library's version of it is marked as internal
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val change = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> 1f
            KeyEvent.KEYCODE_VOLUME_DOWN -> -1f
            else -> 0f
        }
        if (change != 0f && (terminalVisible || editorVisible) && app.settings.volumeKeys) {
            if (event.action == KeyEvent.ACTION_DOWN) if (editorVisible) app.settings.changeEditorSize(change) else app.settings.changeTextSize(change)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** The id of a server that's connected, or [Page.GUESTS] */
        private const val SERVER = "server"
        private const val BELL = "bell"
        private const val END = "end"

        /** The way back from a notification to the connection it's about, or to the terminal there whose bell has rung */
        fun way(context: Context, server: String, bell: Boolean = false): PendingIntent = PendingIntent.getActivity(
            context, "$server $bell".hashCode(), Intent(context, MainActivity::class.java).putExtra(SERVER, server).putExtra(BELL, bell),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Ends everything, but asks before that, see [Goodbye] */
        fun end(context: Context): PendingIntent = PendingIntent.getActivity(
            context, END.hashCode(), Intent(context, MainActivity::class.java).putExtra(END, context.app.goodbye.secret), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Only then the volume keys have another meaning */
        var terminalVisible = false
        var editorVisible = false
    }
}
