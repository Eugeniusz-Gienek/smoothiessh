package io.github.eugeniusz_gienek.smoothiessh

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.eugeniusz_gienek.smoothiessh.ui.Behind
import io.github.eugeniusz_gienek.smoothiessh.ui.DoorPage
import io.github.eugeniusz_gienek.smoothiessh.ui.SmoothieTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Another app wants to log in to a server. That's decided here, by whoever holds the phone, and here they enter a
 * password if one is necessary. The other app only gets a number and a key for the session.
 */
class DoorActivity : OwnActivity() {
    private var host by mutableStateOf<Host?>(null)
    private var connection by mutableStateOf<Connection?>(null)
    private var entered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val packageName = callingPackage
        val uid = packageName?.let(::uid)
        val id = intent.data?.host
        // Android only says who it is if they wait for the answer
        if (packageName == null || uid == null || id == null) {
            finish()
            return
        }
        val who = name(packageName)
        // Nobody can put something over the buttons, so that one doesn't see what they really are
        window.decorView.filterTouchesWhenObscured = true
        setContent {
            SmoothieTheme(window = false) {
                // If nobody has to decide or to enter something, nobody has to unlock it for that
                val question = connection?.question?.collectAsStateWithLifecycle()?.value
                Behind(app, app.lock.locked && host != null && (connection == null || question != null)) {
                    DoorPage(
                        who, packageName, host, connection,
                        no = {
                            host?.let { if (connection == null) app.door.diary.write(who, Diary.REFUSED, it.title) }
                            finish()
                        },
                    ) { always ->
                        if (always) app.door.trust(packageName)
                        login(who, uid)
                    }
                }
            }
        }
        lifecycleScope.launch {
            val found = app.store.ready().hosts.find { it.id == id && it.kind.ssh }
            host = found
            if (found == null) finish() else if (app.door.trusts(packageName)) login(who, uid)
        }
    }

    private fun login(who: String, uid: Int) {
        val host = host ?: return
        if (connection != null) return
        val new = Connection(app, host, quiet = true)
        connection = new
        new.connect()
        lifecycleScope.launch {
            new.state.first { it is Connection.State.Connected }
            val guest = app.door.enter(new, who, uid)
            entered = true
            app.door.diary.write(who, Diary.LOGGED_IN, host.title)
            setResult(RESULT_OK, Intent().putExtra("session_id", guest.id).putExtra("session_key", guest.key))
            finish()
        }
    }

    override fun onDestroy() {
        if (!entered) connection?.end()
        super.onDestroy()
    }

    private fun uid(packageName: String): Int? = try {
        packageManager.getPackageUid(packageName, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun name(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString().take(60)
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
}
