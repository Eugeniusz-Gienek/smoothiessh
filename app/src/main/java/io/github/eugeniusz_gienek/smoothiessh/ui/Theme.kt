package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Raspberry, with some mango */
private val light = lightColorScheme(
    primary = Color(0xffa8275a), onPrimary = Color.White,
    primaryContainer = Color(0xffffd9e2), onPrimaryContainer = Color(0xff3f001b),
    secondary = Color(0xff75565d), onSecondary = Color.White,
    secondaryContainer = Color(0xffffd9e0), onSecondaryContainer = Color(0xff2b151b),
    tertiary = Color(0xff8a5100), onTertiary = Color.White,
    tertiaryContainer = Color(0xffffdcbc), onTertiaryContainer = Color(0xff2c1600),
    background = Color(0xfffff8f9), onBackground = Color(0xff22191c),
    surface = Color(0xfffff8f9), onSurface = Color(0xff22191c),
    surfaceVariant = Color(0xfff2dde1), onSurfaceVariant = Color(0xff514347),
    outline = Color(0xff847377), outlineVariant = Color(0xffd6c2c6),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xfffff0f3), surfaceContainer = Color(0xfffaeaee),
    surfaceContainerHigh = Color(0xfff5e4e8), surfaceContainerHighest = Color(0xffefdfe2),
)
private val dark = darkColorScheme(
    primary = Color(0xffffb1c8), onPrimary = Color(0xff65002f),
    primaryContainer = Color(0xff870943), onPrimaryContainer = Color(0xffffd9e2),
    secondary = Color(0xffe3bdc5), onSecondary = Color(0xff43292f),
    secondaryContainer = Color(0xff5b3f45), onSecondaryContainer = Color(0xffffd9e0),
    tertiary = Color(0xffffb86a), onTertiary = Color(0xff492900),
    tertiaryContainer = Color(0xff693c00), onTertiaryContainer = Color(0xffffdcbc),
    background = Color(0xff181115), onBackground = Color(0xffefdfe2),
    surface = Color(0xff181115), onSurface = Color(0xffefdfe2),
    surfaceVariant = Color(0xff514347), onSurfaceVariant = Color(0xffd6c2c6),
    outline = Color(0xff9e8c90), outlineVariant = Color(0xff514347),
    surfaceContainerLowest = Color(0xff130c10), surfaceContainerLow = Color(0xff22191c), surfaceContainer = Color(0xff261d20),
    surfaceContainerHigh = Color(0xff31282b), surfaceContainerHighest = Color(0xff3c3236),
)

@Composable
fun SmoothieTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
