package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** What can be set up, and what the app remembers about how it was used last */
class Settings(context: Context) {
    private val file: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Of the terminal, in sp */
    var textSize by saved("text size", 12f, SharedPreferences::getFloat, SharedPreferences.Editor::putFloat)
    var volumeKeys by saved("volume keys", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    var screenOn by saved("screen on", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    var hiddenFiles by saved("hidden files", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    private var colorsName by saved("colors", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var orderName by saved("order", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    var colors: Colors
        get() = Colors.entries.find { it.name == colorsName } ?: Colors.SMOOTHIE
        set(value) { colorsName = value.name }

    var order: Order
        get() = Order.entries.find { it.name == orderName } ?: Order.NAME
        set(value) { orderName = value.name }

    fun changeTextSize(by: Float) {
        textSize = (textSize + by).coerceIn(SMALLEST, BIGGEST)
    }

    /** A setting that Compose notices when it changes */
    private fun <T> saved(
        name: String,
        usual: T,
        read: SharedPreferences.(String, T) -> T,
        write: SharedPreferences.Editor.(String, T) -> SharedPreferences.Editor,
    ) = object : ReadWriteProperty<Settings, T> {
        private var value by mutableStateOf(file.read(name, usual))

        override fun getValue(thisRef: Settings, property: KProperty<*>) = value

        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) {
            this.value = value
            file.edit { write(name, value) }
        }
    }

    companion object {
        const val SMALLEST = 6f
        const val BIGGEST = 30f
    }
}

enum class Order { NAME, DATE, SIZE }

/** Colours of the terminal: the 16 everybody has, the text and the background */
enum class Colors(val label: Int, val text: Int, val background: Int, vararg val palette: Int) {
    SMOOTHIE(
        R.string.colors_smoothie, 0xfff3e9ef.toInt(), 0xff1d1420.toInt(),
        0xff3a2c3f.toInt(), 0xffff5c7a.toInt(), 0xff8fd45f.toInt(), 0xffffc34d.toInt(), 0xff7fa7ff.toInt(), 0xffe58cff.toInt(), 0xff5fd8c8.toInt(), 0xffd9cbd6.toInt(),
        0xff85738a.toInt(), 0xffff8a9f.toInt(), 0xffb2ea8a.toInt(), 0xffffd98a.toInt(), 0xffa9c4ff.toInt(), 0xfff0b5ff.toInt(), 0xff93eadd.toInt(), 0xffffffff.toInt(),
    ),
    BLACK(
        R.string.colors_black, 0xffe5e5e5.toInt(), 0xff000000.toInt(),
        0xff000000.toInt(), 0xffcd3131.toInt(), 0xff0dbc79.toInt(), 0xffe5e510.toInt(), 0xff3b8eea.toInt(), 0xffbc3fbc.toInt(), 0xff11a8cd.toInt(), 0xffe5e5e5.toInt(),
        0xff767676.toInt(), 0xfff14c4c.toInt(), 0xff23d18b.toInt(), 0xfff5f543.toInt(), 0xff6cb0ff.toInt(), 0xffd670d6.toInt(), 0xff29b8db.toInt(), 0xffffffff.toInt(),
    ),
    PAPER(
        R.string.colors_paper, 0xff2e2a2f.toInt(), 0xfffbf7f2.toInt(),
        0xff2e2a2f.toInt(), 0xffc0264b.toInt(), 0xff3f7d20.toInt(), 0xff966400.toInt(), 0xff2f5fc4.toInt(), 0xff8f3fae.toInt(), 0xff0f7a78.toInt(), 0xffd8d0c8.toInt(),
        0xff77706f.toInt(), 0xffd8365c.toInt(), 0xff4f9428.toInt(), 0xffad7600.toInt(), 0xff4273dc.toInt(), 0xffa655c4.toInt(), 0xff178f8c.toInt(), 0xff100e10.toInt(),
    ),
}
