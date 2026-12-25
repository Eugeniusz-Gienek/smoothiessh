package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity

/** What all pages have in common: they speak the language that was chosen, and show nothing while the app is locked */
abstract class OwnActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Language.own(base.app)?.let(::applyOverrideConfiguration)
    }

    override fun onStart() {
        val before = app.lock.locked
        super.onStart()
        if (app.lock.locked && !before) {
            // What was there before would be on the screen for another moment
            cover(true)
            window.decorView.postDelayed({ cover(false) }, 1_000)
        }
    }

    fun cover(covered: Boolean) {
        findViewById<View>(android.R.id.content).visibility = if (covered) View.INVISIBLE else View.VISIBLE
    }

    @Deprecated("Android's own, everything with an answer goes through here")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        app.lock.errand()
        super.startActivityForResult(intent, requestCode, options)
    }
}
