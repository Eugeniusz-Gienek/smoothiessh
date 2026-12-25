package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.UiModeManager
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import io.github.eugeniusz_gienek.smoothiessh.Look
import io.github.eugeniusz_gienek.smoothiessh.Night
import io.github.eugeniusz_gienek.smoothiessh.app

/** The wallpaper only has something to say from Android 12 on */
val wallpaperWorks = Build.VERSION.SDK_INT >= 31

/** The colours of one of them, as it looks right now */
@Composable
fun colors(look: Look, dark: Boolean = look.dark ?: isNight()): ColorScheme {
    val context = LocalContext.current
    val black = context.app.settings.black
    return remember(look, dark, black) { plainColors(context, look, dark, black) }
}

/** Also for what isn't on a page of the app */
fun plainColors(context: Context, look: Look, dark: Boolean, black: Boolean): ColorScheme {
    val scheme = when {
        look != Look.WALLPAPER -> scheme(look, dark)!!
        !wallpaperWorks -> scheme(Look.RASPBERRY, dark)!!
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
    return if (dark && black && look.dark == null) scheme.black() else scheme
}

@Composable
fun isDark(): Boolean = LocalContext.current.app.settings.look.dark ?: isNight()

@Composable
private fun isNight(): Boolean = when (LocalContext.current.app.settings.night) {
    Night.PHONE -> isSystemInDarkTheme()
    Night.LIGHT -> false
    Night.DARK -> true
}

/** @param window if the window has a colour of its own, and not another app behind it */
@Composable
fun SmoothieTheme(window: Boolean = true, content: @Composable () -> Unit) {
    val settings = LocalContext.current.app.settings
    val dark = isDark()
    val colors = colors(settings.look, dark)
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, settings.night, settings.look.dark) {
        // So Android also knows it the next time, before there's anything of ours on the screen
        if (Build.VERSION.SDK_INT >= 31) {
            activity?.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (settings.look.dark ?: when (settings.night) { Night.PHONE -> null; Night.LIGHT -> false; Night.DARK -> true }) {
                    null -> UiModeManager.MODE_NIGHT_AUTO
                    false -> UiModeManager.MODE_NIGHT_NO
                    true -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }
    }
    LaunchedEffect(activity, dark) {
        // The time and the battery have to be readable on it, too. The colours behind the buttons are Android's own
        activity?.enableEdgeToEdge(
            SystemBarStyle.auto(0, 0) { dark },
            SystemBarStyle.auto(0xe6ffffff.toInt(), 0x801b1b1b.toInt()) { dark },
        )
    }
    if (window) LaunchedEffect(activity, colors.background) { activity?.window?.setBackgroundDrawable(ColorDrawable(colors.background.toArgb())) }
    MaterialTheme(colorScheme = colors, typography = remember(settings.interfaceSize) { typography(settings.interfaceSize) }, content = content)
}

/** All the usual sizes, but bigger or smaller. Whatever the phone itself is set to comes on top of that */
private fun typography(size: Float): Typography {
    fun TextStyle.sized() = copy(fontSize = fontSize * size, lineHeight = lineHeight * size)
    return Typography().run {
        Typography(
            displayLarge.sized(), displayMedium.sized(), displaySmall.sized(),
            headlineLarge.sized(), headlineMedium.sized(), headlineSmall.sized(),
            titleLarge.sized(), titleMedium.sized(), titleSmall.sized(),
            bodyLarge.sized(), bodyMedium.sized(), bodySmall.sized(),
            labelLarge.sized(), labelMedium.sized(), labelSmall.sized(),
        )
    }
}
