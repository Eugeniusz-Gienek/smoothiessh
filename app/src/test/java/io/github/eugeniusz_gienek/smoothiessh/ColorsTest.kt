package io.github.eugeniusz_gienek.smoothiessh

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import io.github.eugeniusz_gienek.smoothiessh.ui.Ink
import io.github.eugeniusz_gienek.smoothiessh.ui.black
import io.github.eugeniusz_gienek.smoothiessh.ui.ink
import io.github.eugeniusz_gienek.smoothiessh.ui.scheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nice colours are no use if somebody can't read what's written in them */
class ColorsTest {
    private fun contrast(one: Color, other: Color): Float {
        val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun readable(what: String, text: Color, back: Color, least: Double) {
        val contrast = contrast(text, back)
        assertTrue("$what: only $contrast", contrast >= least)
    }

    @Test
    fun everythingInTheTerminalCanBeRead() {
        for (colors in Colors.entries) {
            val palette = colors.palette.map { Color(it) }
            assertEquals(colors.name, 16, palette.size)
            assertTrue(colors.name, (palette + Color(colors.text) + Color(colors.background)).all { it.alpha == 1f })
            val back = Color(colors.background)
            readable("${colors.name}, text", Color(colors.text), back, 7.0)
            // Black and white are also there to be the background, on one side of it or the other
            for (i in 1..6) readable("${colors.name}, $i", palette[i], back, 3.7)
            for (i in 9..15) readable("${colors.name}, $i", palette[i], back, if (i == 11 || i == 15) 2.9 else 3.5)
            // Comments and the like
            readable("${colors.name}, 8", palette[8], back, 3.2)
            // Midnight Commander writes white on blue, tmux black on green, and menus are black on cyan or white
            readable("${colors.name}, white on blue", palette[7], palette[4], 2.4)
            readable("${colors.name}, bright white on blue", palette[15], palette[4], 2.6)
            readable("${colors.name}, yellow on blue", palette[11], palette[4], 2.3)
            for (i in listOf(2, 3, 6, 7)) readable("${colors.name}, black on $i", palette[0], palette[i], 2.6)
        }
    }

    @Test
    fun everythingInTheAppCanBeRead() {
        for (look in Look.entries) {
            if (look == Look.WALLPAPER) continue
            val dark = scheme(look, true)!!
            readable("${look.name} by night", dark)
            readable("${look.name} by day", scheme(look, false)!!)
            if (look.dark == null) readable("${look.name} in black", dark.black())
        }
    }

    private fun readable(name: String, colors: ColorScheme) = with(colors) {
        for ((what, pair) in mapOf(
            "primary" to (onPrimary to primary), "primary container" to (onPrimaryContainer to primaryContainer),
            "secondary" to (onSecondary to secondary), "secondary container" to (onSecondaryContainer to secondaryContainer),
            "tertiary" to (onTertiary to tertiary), "tertiary container" to (onTertiaryContainer to tertiaryContainer),
            "error" to (onError to error), "error container" to (onErrorContainer to errorContainer), "message" to (inverseOnSurface to inverseSurface),
        )) readable("$name, $what", pair.first, pair.second, 4.4)
        readable("$name, button of a message", inversePrimary, inverseSurface, 4.0)
        for ((where, back) in mapOf(
            "page" to surface, "low" to surfaceContainerLow, "container" to surfaceContainer, "high" to surfaceContainerHigh, "highest" to surfaceContainerHighest,
        )) {
            readable("$name, text, $where", onSurface, back, 4.5)
            readable("$name, small text, $where", onSurfaceVariant, back, 4.0)
            readable("$name, titles and buttons, $where", primary, back, 3.6)
            readable("$name, mistakes, $where", error, back, 3.0)
        }
        readable("$name, edges", outline, surface, 3.0)
    }

    /** The editor has the background of the app, or that of a terminal */
    @Test
    fun everythingInTheEditorCanBeRead() {
        fun check(name: String, ink: Ink) {
            val back = Color(ink.background)
            readable("$name, text", Color(ink.text), back, 7.0)
            readable("$name, line numbers", Color(ink.pale), back, 3.2)
            for ((i, hue) in ink.hues.withIndex()) readable("$name, ${Hue.entries[i]}", Color(hue), back, 3.2)
        }
        for (colors in Colors.entries) check(colors.name, colors.ink())
        for (look in Look.entries) {
            if (look == Look.WALLPAPER) continue
            for (dark in listOf(true, false)) {
                val scheme = scheme(look, dark)!!
                val base = look.retro ?: if (dark) Colors.SMOOTHIE else Colors.PAPER
                for (one in listOfNotNull(scheme, if (dark && look.dark == null) scheme.black() else null)) {
                    check("${look.name}, dark: $dark", base.ink(one.onBackground.toArgb(), one.background.toArgb(), one.onSurfaceVariant.toArgb(), one.primary.toArgb()))
                }
            }
        }
    }

    @Test
    fun oldScreensStayAsTheyWere() {
        assertEquals(Colors.entries.filter { it.family == Family.RETRO }, Look.entries.mapNotNull { it.retro })
        for (look in Look.entries) {
            assertEquals(look.name, look.family == Family.SMOOTHIE, look.dark == null)
            if (look.retro != null) assertEquals(look.name, scheme(look, true)!!.primary, scheme(look, false)!!.primary)
        }
        assertEquals(true, Look.GREEN.dark)
        assertEquals(true, Look.DOS.dark)
        assertEquals(false, Look.LCD.dark)
    }
}
