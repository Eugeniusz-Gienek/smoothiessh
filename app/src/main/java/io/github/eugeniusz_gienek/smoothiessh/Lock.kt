package io.github.eugeniusz_gienek.smoothiessh

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whoever holds an unlocked phone for a moment shouldn't be on all the servers with it. So the app can ask once more for
 * the fingerprint or the PIN of the phone. Connections don't care about that, they stay open.
 */
class Lock(private val app: App) : Application.ActivityLifecycleCallbacks {
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private var pages = 0

    /** When the last page of the app went away, 0 while there's one */
    private var left = 0L

    /** If it only went away because Android is asking something for us, like where to put a file */
    private var errand = false

    /** If it should ask without anybody touching something: only once each time, or there would be no way to say no */
    private var fresh = true

    /** Without a PIN, a pattern or a password on the phone there's nothing to ask for */
    val possible get() = keyguard.isDeviceSecure

    /** While it is, there's nothing of the app on the screen */
    var locked by mutableStateOf(app.settings.lock != Locking.OFF && possible)
        private set

    init {
        app.registerActivityLifecycleCallbacks(this)
    }

    fun unlock() {
        locked = false
    }

    /** True only once until it's locked the next time, or somebody comes back */
    fun asks() = (locked && fresh).also { fresh = false }

    /** Before another app's page is opened that comes back with an answer */
    fun errand() {
        errand = true
    }

    override fun onActivityStarted(activity: Activity) {
        if (pages++ > 0 || left == 0L) return
        val away = SystemClock.elapsedRealtime() - left
        val allowed = app.settings.lock.minutes * 60_000L
        val lock = app.settings.lock != Locking.OFF && possible && away >= if (errand) maxOf(allowed, ERRAND) else allowed
        if (lock) locked = true
        if (lock || !errand) fresh = true
        left = 0
    }

    override fun onActivityStopped(activity: Activity) {
        // In another language, for example, it's only built anew
        if (--pages == 0 && !activity.isChangingConfigurations) left = SystemClock.elapsedRealtime()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) {
        errand = false
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit

    private companion object {
        /** Enough to find a folder */
        const val ERRAND = 3 * 60_000L
    }
}
