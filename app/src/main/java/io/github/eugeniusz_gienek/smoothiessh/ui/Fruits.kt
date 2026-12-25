package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import io.github.eugeniusz_gienek.smoothiessh.Colors
import io.github.eugeniusz_gienek.smoothiessh.Look

/**
 * What the schemes are made of: the same colour from dark to light, as Material Design does it. The numbers behind the
 * names say how light it is, from 0 to 100.
 *
 * @property first, second, third of 10, 20, 30, 40, 80 and 90
 * @property grey of 4, 6, 10, 12, 17, 20, 22, 24, 87, 90, 92, 94, 95, 96 and 98
 * @property other a grey with a bit more colour, of 30, 50, 60, 80 and 90
 */
private class Tones(val first: List<Color>, val second: List<Color>, val third: List<Color>, val grey: List<Color>, val other: List<Color>)

private fun all(vararg colors: Int) = colors.map { Color(0xff000000 or it.toLong()) }

private val raspberry = Tones(
    all(0x3f001b, 0x65002f, 0x870943, 0xa8275a, 0xffb1c8, 0xffd9e2),
    all(0x2b151b, 0x43292f, 0x5b3f45, 0x75565d, 0xe3bdc5, 0xffd9e0),
    all(0x2c1600, 0x492900, 0x693c00, 0x8a5100, 0xffb86a, 0xffdcbc),
    all(0x130c10, 0x181115, 0x22191c, 0x261d20, 0x31282b, 0x372e31, 0x3c3236, 0x3f373a, 0xe6d6da, 0xefdfe2, 0xf5e4e8, 0xfaeaee, 0xfdedf0, 0xfff0f3, 0xfff8f9),
    all(0x514347, 0x847377, 0x9e8c90, 0xd6c2c6, 0xf2dde1),
)
private val blueberry = Tones(
    all(0x00174a, 0x002a77, 0x0d3fa1, 0x3158ba, 0xb4c5ff, 0xdbe1ff),
    all(0x151b2e, 0x2a2f44, 0x41465c, 0x585d75, 0xc1c5e0, 0xdde1fd),
    all(0x2b1700, 0x472a00, 0x653e00, 0x865300, 0xffb960, 0xffddb8),
    all(0x0d0e13, 0x121318, 0x1a1b21, 0x1e1f25, 0x292a2f, 0x2f3036, 0x34343a, 0x38393f, 0xdbd9e0, 0xe3e1e9, 0xe9e7ef, 0xefedf4, 0xf1f0f7, 0xf4f2fa, 0xfaf8ff),
    all(0x454650, 0x757681, 0x8f909b, 0xc5c5d1, 0xe2e1ee),
)
private val kiwi = Tones(
    all(0x102000, 0x1e3700, 0x2e4f00, 0x416907, 0xa5d56c, 0xc0f285),
    all(0x151e05, 0x2a3418, 0x404a2c, 0x576242, 0xbfcba4, 0xdbe8be),
    all(0x291800, 0x452b00, 0x624000, 0x825500, 0xffb94e, 0xffddb2),
    all(0x0d0f08, 0x12140d, 0x1b1c15, 0x1f2019, 0x292b23, 0x303129, 0x34362d, 0x383a32, 0xdbdbcf, 0xe3e3d7, 0xe9e9dd, 0xefefe2, 0xf2f1e5, 0xf5f4e8, 0xfafaee),
    all(0x45483b, 0x767969, 0x909282, 0xc6c8b6, 0xe2e4d2),
)
private val mango = Tones(
    all(0x2d1600, 0x4b2800, 0x6b3b00, 0x8d4f00, 0xffb875, 0xffdcc0),
    all(0x2b1701, 0x432b11, 0x5c4125, 0x76583a, 0xe7bf9a, 0xffdcbd),
    all(0x400010, 0x620d21, 0x812536, 0x9f3d4d, 0xffb2b9, 0xffdadc),
    all(0x140d06, 0x19120b, 0x221a12, 0x261e16, 0x312820, 0x382f26, 0x3d332a, 0x41372f, 0xe7d7ca, 0xf0e0d3, 0xf6e5d8, 0xfcebde, 0xffeee1, 0xfff1e7, 0xfff8f5),
    all(0x534437, 0x857465, 0xa08d7d, 0xd8c3b1, 0xf5dfcc),
)
private val blackcurrant = Tones(
    all(0x2d004f, 0x471470, 0x5f2f88, 0x7848a2, 0xdfb7ff, 0xf1daff),
    all(0x22172a, 0x372c40, 0x4e4257, 0x675970, 0xd1c1db, 0xeedcf7),
    all(0x410002, 0x60120f, 0x7f2923, 0x9e4038, 0xffb4ab, 0xffdad6),
    all(0x100d12, 0x151217, 0x1e1a20, 0x221e24, 0x2c292e, 0x332f35, 0x373339, 0x3c383e, 0xe0d8df, 0xe8e0e8, 0xeee6ed, 0xf4ebf3, 0xf7eef6, 0xfaf1f9, 0xfff7fe),
    all(0x4b444e, 0x7c747f, 0x968e99, 0xcdc3d0, 0xeadfec),
)
private val liquorice = Tones(
    all(0x1b1b20, 0x303035, 0x47464b, 0x5f5e63, 0xc8c5cb, 0xe5e1e7),
    all(0x1c1b1f, 0x313034, 0x47464a, 0x5f5e62, 0xc8c5ca, 0xe5e1e6),
    all(0x2b1700, 0x472a00, 0x653e00, 0x865300, 0xffb960, 0xffddb8),
    all(0x0e0e10, 0x131315, 0x1c1b1d, 0x201f21, 0x2a2a2c, 0x313032, 0x353436, 0x3a393b, 0xdcd9db, 0xe5e1e4, 0xebe7ea, 0xf1edef, 0xf3f0f2, 0xf6f2f5, 0xfcf8fb),
    all(0x47464a, 0x78767a, 0x929094, 0xc8c5ca, 0xe5e1e6),
)

private fun light(tones: Tones): ColorScheme = with(tones) {
    lightColorScheme(
        primary = first[3], onPrimary = Color.White, primaryContainer = first[5], onPrimaryContainer = first[0], inversePrimary = first[4],
        secondary = second[3], onSecondary = Color.White, secondaryContainer = second[5], onSecondaryContainer = second[0],
        tertiary = third[3], onTertiary = Color.White, tertiaryContainer = third[5], onTertiaryContainer = third[0],
        background = grey[14], onBackground = grey[2], surface = grey[14], onSurface = grey[2], surfaceTint = first[3],
        surfaceVariant = other[4], onSurfaceVariant = other[0], outline = other[1], outlineVariant = other[3],
        inverseSurface = grey[5], inverseOnSurface = grey[12], surfaceBright = grey[14], surfaceDim = grey[8],
        surfaceContainerLowest = Color.White, surfaceContainerLow = grey[13], surfaceContainer = grey[11],
        surfaceContainerHigh = grey[10], surfaceContainerHighest = grey[9],
    )
}

private fun dark(tones: Tones): ColorScheme = with(tones) {
    darkColorScheme(
        primary = first[4], onPrimary = first[1], primaryContainer = first[2], onPrimaryContainer = first[5], inversePrimary = first[3],
        secondary = second[4], onSecondary = second[1], secondaryContainer = second[2], onSecondaryContainer = second[5],
        tertiary = third[4], onTertiary = third[1], tertiaryContainer = third[2], onTertiaryContainer = third[5],
        background = grey[1], onBackground = grey[9], surface = grey[1], onSurface = grey[9], surfaceTint = first[4],
        surfaceVariant = other[0], onSurfaceVariant = other[3], outline = other[2], outlineVariant = other[0],
        inverseSurface = grey[9], inverseOnSurface = grey[5], surfaceBright = grey[7], surfaceDim = grey[1],
        surfaceContainerLowest = grey[0], surfaceContainerLow = grey[2], surfaceContainer = grey[3],
        surfaceContainerHigh = grey[4], surfaceContainerHighest = grey[6],
    )
}

/** An old screen: its background and its text, and what's between them for everything that lies on top of each other */
private fun retro(colors: Colors): ColorScheme {
    val back = Color(colors.background)
    val text = Color(colors.text)
    val dark = back.luminance() < 0.5f
    val (first, second, third) = (if (dark) listOf(6, 2, 5) else listOf(12, 13, 10)).map { Color(colors.palette[it]) }
    fun Color.faint(much: Float) = lerp(back, this, much)
    // On real black, the first steps can't be seen
    val black = back == Color.Black
    fun step(number: Int) = text.faint((if (black) 0.1f else 0.05f) + number * (if (black) 0.06f else 0.03f))
    fun Color.container() = faint(if (black) 0.42f else 0.25f)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = first, onPrimary = back, primaryContainer = first.container(), onPrimaryContainer = text, inversePrimary = first.container(),
        secondary = second, onSecondary = back, secondaryContainer = text.container(), onSecondaryContainer = text,
        tertiary = third, onTertiary = back, tertiaryContainer = third.container(), onTertiaryContainer = text,
        background = back, onBackground = text, surface = back, onSurface = text, surfaceTint = first,
        surfaceVariant = step(4), onSurfaceVariant = text.faint(0.85f), outline = text.faint(0.6f), outlineVariant = text.faint(0.4f),
        inverseSurface = text, inverseOnSurface = back, surfaceBright = step(5), surfaceDim = back,
        surfaceContainerLowest = back, surfaceContainerLow = step(1), surfaceContainer = step(2), surfaceContainerHigh = step(3), surfaceContainerHighest = step(4),
    )
}

/** Null if it's not one of ours, but made from the wallpaper */
internal fun scheme(look: Look, dark: Boolean): ColorScheme? {
    look.retro?.let { return retro(it) }
    val tones = when (look) {
        Look.RASPBERRY -> raspberry
        Look.BLUEBERRY -> blueberry
        Look.KIWI -> kiwi
        Look.MANGO -> mango
        Look.BLACKCURRANT -> blackcurrant
        Look.LIQUORICE -> liquorice
        else -> return null
    }
    return if (dark) dark(tones) else light(tones)
}

/** For screens where black pixels are off. What lies on it stays a bit lighter, or there would be nothing to see */
internal fun ColorScheme.black(): ColorScheme {
    fun Color.darker() = lerp(Color.Black, this, 0.7f)
    return copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = surfaceContainerLow.darker(), surfaceContainer = surfaceContainer.darker(),
        surfaceContainerHigh = surfaceContainerHigh.darker(), surfaceContainerHighest = surfaceContainerHighest.darker(),
    )
}
