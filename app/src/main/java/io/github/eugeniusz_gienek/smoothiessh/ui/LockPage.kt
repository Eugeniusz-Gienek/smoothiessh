package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Locking
import io.github.eugeniusz_gienek.smoothiessh.OwnActivity
import io.github.eugeniusz_gienek.smoothiessh.R

/**
 * Asks whoever holds the phone to show that it's theirs: with a finger, the face, or the PIN.
 *
 * @return a function that begins to ask. If the phone has no screen lock, there's nothing to ask for
 */
@Composable
fun rememberOwner(title: String, more: String?, yes: () -> Unit): () -> Unit {
    val activity = LocalActivity.current!!
    val then by rememberUpdatedState(yes)
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) then() }
    val stop = remember { mutableStateOf<CancellationSignal?>(null) }
    DisposableEffect(activity) { onDispose { stop.value?.cancel() } }

    /** A whole page of Android's own. It's older, but it's there on every phone */
    fun page() {
        @Suppress("DEPRECATION")
        val ask = activity.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, more)
        if (ask == null) then() else page.launch(ask)
    }
    return {
        if (Build.VERSION.SDK_INT >= 30) {
            stop.value?.cancel()
            stop.value = CancellationSignal().also { prompt(activity, title, more, it, { then() }, ::page) }
        } else {
            page()
        }
    }
}

/** @param other if that doesn't work on this phone */
@RequiresApi(30)
private fun prompt(activity: Activity, title: String, more: String?, stop: CancellationSignal, yes: () -> Unit, other: () -> Unit) {
    val answer = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = yes()

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            Log.i(Connection.TAG, "Not unlocked: $errorCode $errString")
            when (errorCode) {
                // Somebody didn't want to, or was too slow. There's a button to try it again
                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> Unit
                else -> other()
            }
        }
    }
    try {
        BiometricPrompt.Builder(activity).setTitle(title).apply { if (more != null) setDescription(more) }
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            // With a face, looking at it is enough
            .setConfirmationRequired(false)
            .build().authenticate(stop, activity.mainExecutor, answer)
    } catch (e: RuntimeException) {
        Log.w(Connection.TAG, "This phone can't ask like that", e)
        other()
    }
}

/**
 * A page of the app, or only a lock.
 *
 * @param locked if there's something on the page that isn't for everybody
 */
@Composable
fun Behind(app: App, locked: Boolean = app.lock.locked, page: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val secret = app.settings.lock != Locking.OFF
    LaunchedEffect(activity, secret) {
        // There's a picture of every app in the list of the last ones, and that one is never locked
        if (Build.VERSION.SDK_INT >= 33) {
            activity?.setRecentsScreenshotEnabled(!secret)
        } else {
            // It can't be had without forbidding screenshots, too
            activity?.window?.setFlags(if (secret) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    // So everybody finds what they were doing afterwards
    val holder = rememberSaveableStateHolder()
    if (locked) LockPage(app) else holder.SaveableStateProvider("page", page)
}

/** Instead of everything else, as long as the app is locked. It says nothing about what's behind it */
@Composable
fun LockPage(app: App) {
    val ask = rememberOwner(stringResource(R.string.lock_title), null) { app.lock.unlock() }
    val activity = LocalActivity.current as? OwnActivity
    LaunchedEffect(activity) { activity?.cover(false) }
    LifecycleResumeEffect(Unit) {
        // Somebody may have turned off the screen lock of the phone since then
        if (!app.lock.possible) {
            app.lock.unlock()
        } else if (app.lock.asks()) {
            ask()
        }
        onPauseOrDispose { }
    }
    NoKeyboard()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.locked), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Button(ask) { Text(stringResource(R.string.unlock)) }
        }
    }
}
