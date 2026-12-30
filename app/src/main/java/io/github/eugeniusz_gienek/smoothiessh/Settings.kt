package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.json.JSONObject

/** What can be set up, and what the app remembers about how it was used last */
class Settings(context: Context) {
    private val file: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val all = mutableListOf<Setting<*>>()

    /** Texts of the app itself, 1 is as usual */
    var interfaceSize by saved("interface size", 1f, SharedPreferences::getFloat, SharedPreferences.Editor::putFloat)

    /** Black instead of nearly black, whenever it's dark */
    var black by saved("black", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    private var lookName by saved("look", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var nightName by saved("night", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    /** Of the terminal, in sp */
    var textSize by saved("text size", 12f, SharedPreferences::getFloat, SharedPreferences.Editor::putFloat)
    var volumeKeys by saved("volume keys", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    var screenOn by saved("screen on", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If a connection that breaks comes back by itself */
    var reconnect by saved("reconnect", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    private var askingName by saved("ask before disconnecting", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var phoneAskingName by saved("ask before closing the phone", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    var hiddenFiles by saved("hidden files", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** Around the terminal, in dp */
    var margin by saved("margin", 0, SharedPreferences::getInt, SharedPreferences.Editor::putInt)

    /** What terminals say they are, if the server has nothing else */
    var terminal by saved("terminal type", TERMINALS.first(), { name, usual -> getString(name, usual)!! }, SharedPreferences.Editor::putString)

    /** The encoding of the servers, if one has nothing else. See [Letters] */
    var letters by saved("letters", Letters.UTF, { name, usual -> getString(name, usual)!! }, SharedPreferences.Editor::putString)

    /** Of the editor, in sp. It can look different from the terminal and from the rest of the app */
    var editorSize by saved("editor text size", 14f, SharedPreferences::getFloat, SharedPreferences.Editor::putFloat)
    var editorWrap by saved("editor wrap", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    var editorNumbers by saved("editor line numbers", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If comments, names and so on have colours of their own */
    var editorHues by saved("editor syntax", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    private var editorColorsName by saved("editor colors", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var editorFontName by saved("editor font", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    /** If other apps can get at the files of the servers, in Android's file picker */
    var shelf by saved("shelf", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If the keys above the keyboard are in two rows that never move, and not in one that scrolls */
    var twoRows by saved("two rows", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If those of the terminal are at the top */
    var keysAbove by saved("keys above", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If the file manager goes along when somebody goes to another folder in the terminal */
    var follow by saved("follow", true, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** If the terminal of the phone itself is in the list of servers, even if it isn't open */
    var phoneListed by saved("phone listed", false, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)

    /** The group of servers that's shown, empty for all */
    var group by saved("group", "", { name, usual -> getString(name, usual)!! }, SharedPreferences.Editor::putString)
    private var bellName by saved("bell", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var colorsName by saved("colors", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)
    private var orderName by saved("order", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    private var lockName by Setting("lock", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    /** The language of the app before Android 13, empty for the one of the phone. Since then Android remembers it */
    var language by Setting("language", "", { name, _ -> getString(name, "")!! }, SharedPreferences.Editor::putString)

    /** If the app is locked. Not part of a backup: an old one shouldn't open what somebody has locked since then */
    var lock: Locking
        get() = Locking.entries.find { it.name == lockName } ?: Locking.OFF
        set(value) { lockName = value.name }

    /** When the last backup was made, or 0. Of this phone, so it isn't part of one */
    var lastBackup by Setting("last backup", 0L, SharedPreferences::getLong, SharedPreferences.Editor::putLong)

    var look: Look
        get() = Look.entries.find { it.name == lookName } ?: Look.RASPBERRY
        set(value) { lookName = value.name }

    var night: Night
        get() = Night.entries.find { it.name == nightName } ?: Night.PHONE
        set(value) { nightName = value.name }

    var colors: Colors
        get() = Colors.entries.find { it.name == colorsName } ?: Colors.SMOOTHIE
        set(value) { colorsName = value.name }

    /** null if they are those of the app */
    var editorColors: Colors?
        get() = Colors.entries.find { it.name == editorColorsName }
        set(value) { editorColorsName = value?.name.orEmpty() }

    var editorFont: Font
        get() = Font.entries.find { it.name == editorFontName } ?: Font.PHONE
        set(value) { editorFontName = value.name }

    var bell: Bell
        get() = Bell.entries.find { it.name == bellName } ?: Bell.OFF
        set(value) { bellName = value.name }

    /** For servers that have no choice of their own */
    var asking: Asking
        get() = Asking.of(askingName) ?: Asking.ALWAYS
        set(value) { askingName = value.name }

    /** For the terminal of the phone itself. null if it's as with the servers */
    var phoneAsking: Asking?
        get() = Asking.of(phoneAskingName)
        set(value) { phoneAskingName = value?.name.orEmpty() }

    var order: Order
        get() = Order.entries.find { it.name == orderName } ?: Order.NAME
        set(value) { orderName = value.name }

    fun changeTextSize(by: Float) {
        textSize = (textSize + by).coerceIn(SMALLEST, BIGGEST)
    }

    fun changeEditorSize(by: Float) {
        editorSize = (editorSize + by).coerceIn(SMALLEST, BIGGEST)
    }

    /** For a backup */
    fun json() = JSONObject().also { json -> all.forEach { it.put(json) } }

    /** From a backup. What isn't in there, or is something else, stays as it is */
    fun take(json: JSONObject) {
        all.forEach { it.take(json) }
        textSize = textSize.coerceIn(SMALLEST, BIGGEST)
        editorSize = editorSize.coerceIn(SMALLEST, BIGGEST)
        margin = margin.coerceIn(0, WIDEST_MARGIN)
        interfaceSize = interfaceSize.coerceIn(SMALLEST_INTERFACE, BIGGEST_INTERFACE)
    }

    /** One that's part of a backup */
    private fun <T : Any> saved(
        name: String,
        usual: T,
        read: SharedPreferences.(String, T) -> T,
        write: SharedPreferences.Editor.(String, T) -> SharedPreferences.Editor,
    ) = Setting(name, usual, read, write).also { all += it }

    /** Compose notices when it changes */
    private inner class Setting<T : Any>(
        private val name: String,
        private val usual: T,
        read: SharedPreferences.(String, T) -> T,
        private val write: SharedPreferences.Editor.(String, T) -> SharedPreferences.Editor,
    ) : ReadWriteProperty<Settings, T> {
        private var value by mutableStateOf(file.read(name, usual))

        override fun getValue(thisRef: Settings, property: KProperty<*>) = value

        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) = set(value)

        private fun set(new: T) {
            value = new
            file.edit { write(name, new) }
        }

        fun put(json: JSONObject) {
            // It would become 12.300000190734863 otherwise
            json.put(name, (value as? Float)?.toString()?.toDouble() ?: value)
        }

        fun take(json: JSONObject) {
            val new: Any = when (usual) {
                is Float -> (json.opt(name) as? Number)?.toFloat()
                is Int -> (json.opt(name) as? Number)?.toInt()
                else -> json.opt(name)
            } ?: return
            @Suppress("UNCHECKED_CAST")
            if (new::class == usual::class) set(new as T)
        }
    }

    companion object {
        const val SMALLEST = 6f
        const val BIGGEST = 30f
        const val WIDEST_MARGIN = 32
        const val SMALLEST_INTERFACE = 0.8f
        const val BIGGEST_INTERFACE = 1.4f

        /** The first one is what it really is. The others are for servers that don't know it, or want something simpler */
        val TERMINALS = listOf("xterm-256color", "xterm-color", "xterm", "linux", "vt100")
    }
}

/** What the colours are about */
enum class Family(val label: Int) { SMOOTHIE(R.string.family_smoothie), RETRO(R.string.family_retro) }

/** Colours of the app itself. The terminal has its own, see [Colors], and the old screens are made from those */
enum class Look(val label: Int, val retro: Colors? = null) {
    RASPBERRY(R.string.look_raspberry), BLUEBERRY(R.string.look_blueberry), KIWI(R.string.look_kiwi), MANGO(R.string.look_mango),
    BLACKCURRANT(R.string.look_blackcurrant), LIQUORICE(R.string.look_liquorice), WALLPAPER(R.string.look_wallpaper),
    GREEN(Colors.GREEN), AMBER(Colors.AMBER), WHITE(Colors.WHITE), DOS(Colors.DOS),
    HOME(Colors.HOME), TELETEXT(Colors.TELETEXT), CGA(Colors.CGA), LCD(Colors.LCD),
    ;

    constructor(retro: Colors) : this(retro.label, retro)

    val family = if (retro == null) Family.SMOOTHIE else Family.RETRO

    /** Null if it can be both. An old screen was what it was, no matter what time it is */
    val dark: Boolean? = retro?.let { Color(it.background).luminance() < 0.5f }
}

/**
 * For the editor. Most of them have the same width for each letter, so what's below each other in a file is that here, too.
 *
 * @property title for those that have a name
 */
enum class Font(val label: Int, val title: String? = null, val file: Int? = null, val usual: Typeface = Typeface.MONOSPACE) {
    PHONE(R.string.font_phone),
    JETBRAINS(R.string.as_it_is, "JetBrains Mono", R.font.jetbrains_mono),
    PLEX(R.string.as_it_is, "IBM Plex Mono", R.font.ibm_plex_mono),
    SCREEN(R.string.as_it_is, "VT323", R.font.vt323),
    SANS(R.string.font_sans, usual = Typeface.SANS_SERIF),
    SERIF(R.string.font_serif, usual = Typeface.SERIF),
    ;

    fun typeface(context: Context): Typeface = file?.let { runCatching { context.resources.getFont(it) }.getOrNull() } ?: usual
}

/** When it's dark */
enum class Night(val label: Int) { PHONE(R.string.night_phone), LIGHT(R.string.night_light), DARK(R.string.night_dark) }

/** After how many minutes in other apps the app is locked */
enum class Locking(val label: Int, val minutes: Int) {
    OFF(R.string.lock_off, 0), AT_ONCE(R.string.lock_at_once, 0), MINUTE(R.string.lock_minute, 1), MINUTES(R.string.lock_minutes, 5), LONG(R.string.lock_long, 30),
}

/** What happens when a program on the server rings */
enum class Bell(val label: Int) { OFF(R.string.bell_off), VIBRATE(R.string.bell_vibrate), NOTIFY(R.string.bell_notify) }

/** When somebody is asked before a connection ends, see [Goodbye] */
enum class Asking(val label: Int) {
    ALWAYS(R.string.asking_always),

    /** Only if something would be lost, see [Busy] */
    BUSY(R.string.asking_busy),
    NEVER(R.string.asking_never),
    ;

    companion object {
        fun of(name: String?) = entries.find { it.name == name }
    }
}

enum class Order { NAME, DATE, SIZE }

/**
 * Colours of the terminal: the 16 everybody has, the text and the background. Blue is dark enough for white text on it, as
 * Midnight Commander and others do that, and still readable as a text. Bold text has the brighter one. Where the background
 * is light, bright white and yellow are in the middle: they get written on that one and on dark blue
 */
enum class Colors(val family: Family, val label: Int, val text: Int, val background: Int, vararg val palette: Int) {
    SMOOTHIE(
        Family.SMOOTHIE, R.string.colors_smoothie, 0xfff3e9ef.toInt(), 0xff1d1420.toInt(),
        0xff3a2c3f.toInt(), 0xffff5c7a.toInt(), 0xff8fd45f.toInt(), 0xffffc34d.toInt(), 0xff5279ee.toInt(), 0xffe58cff.toInt(), 0xff5fd8c8.toInt(), 0xffe6dbe4.toInt(),
        0xff85738a.toInt(), 0xffff8a9f.toInt(), 0xffb2ea8a.toInt(), 0xffffd98a.toInt(), 0xffa9c4ff.toInt(), 0xfff0b5ff.toInt(), 0xff93eadd.toInt(), 0xffffffff.toInt(),
    ),
    BLACK(
        Family.SMOOTHIE, R.string.colors_black, 0xffe5e5e5.toInt(), 0xff000000.toInt(),
        0xff000000.toInt(), 0xffcd3131.toInt(), 0xff0dbc79.toInt(), 0xffe5e510.toInt(), 0xff2f7fdc.toInt(), 0xffbc3fbc.toInt(), 0xff11a8cd.toInt(), 0xffe5e5e5.toInt(),
        0xff767676.toInt(), 0xfff14c4c.toInt(), 0xff23d18b.toInt(), 0xfff5f543.toInt(), 0xff6cb0ff.toInt(), 0xffd670d6.toInt(), 0xff29b8db.toInt(), 0xffffffff.toInt(),
    ),
    PAPER(
        Family.SMOOTHIE, R.string.colors_paper, 0xff2e2a2f.toInt(), 0xfffbf7f2.toInt(),
        0xff2e2a2f.toInt(), 0xffc0264b.toInt(), 0xff3f7d20.toInt(), 0xff966400.toInt(), 0xff1f479c.toInt(), 0xff8f3fae.toInt(), 0xff0f7a78.toInt(), 0xffd8d0c8.toInt(),
        0xff77706f.toInt(), 0xffd8365c.toInt(), 0xff4f9428.toInt(), 0xffb87e00.toInt(), 0xff4273dc.toInt(), 0xffa655c4.toInt(), 0xff178f8c.toInt(), 0xff948e8a.toInt(),
    ),
    GREEN(
        Family.RETRO, R.string.colors_green, 0xff33ff66.toInt(), 0xff000000.toInt(),
        0xff043810.toInt(), 0xff199237.toInt(), 0xff23be4a.toInt(), 0xff2de45b.toInt(), 0xff14802f.toInt(), 0xff1c9e3c.toInt(), 0xff28d152.toInt(), 0xff33ff66.toInt(),
        0xff11742a.toInt(), 0xff20b144.toInt(), 0xff2bde58.toInt(), 0xff61ff7d.toInt(), 0xff1a983a.toInt(), 0xff25c44d.toInt(), 0xff31f562.toInt(), 0xffb2ffb9.toInt(),
    ),
    AMBER(
        Family.RETRO, R.string.colors_amber, 0xffffb000.toInt(), 0xff000000.toInt(),
        0xff382300.toInt(), 0xff9e6c00.toInt(), 0xffc48600.toInt(), 0xffe8a000.toInt(), 0xff8f6100.toInt(), 0xffab7400.toInt(), 0xffd79400.toInt(), 0xffffb000.toInt(),
        0xff805600.toInt(), 0xffba8000.toInt(), 0xffe19b00.toInt(), 0xffffba46.toInt(), 0xffa47000.toInt(), 0xffce8d00.toInt(), 0xfff5a900.toInt(), 0xffffe1b4.toInt(),
    ),
    WHITE(
        Family.RETRO, R.string.colors_white, 0xffe2e8e4.toInt(), 0xff000000.toInt(),
        0xff303231.toInt(), 0xff7b7f7d.toInt(), 0xffa8aca9.toInt(), 0xffcad0cc.toInt(), 0xff6b6f6c.toInt(), 0xff8c908d.toInt(), 0xffb9beba.toInt(), 0xffe2e8e4.toInt(),
        0xff666967.toInt(), 0xff9ca19e.toInt(), 0xffc4cac6.toInt(), 0xffe8ede9.toInt(), 0xff868a87.toInt(), 0xffadb2af.toInt(), 0xffd9dfdb.toInt(), 0xfff9fafa.toInt(),
    ),
    // Its real blue can't be read on the blue behind it, so that one is lighter
    DOS(
        Family.RETRO, R.string.colors_dos, 0xffffffff.toInt(), 0xff0000aa.toInt(),
        0xff000000.toInt(), 0xffff7a7a.toInt(), 0xff55ff55.toInt(), 0xffffb655.toInt(), 0xff6f86ff.toInt(), 0xffff7dff.toInt(), 0xff55ffff.toInt(), 0xffe4e4e4.toInt(),
        0xff9a9ae0.toInt(), 0xffffa0a0.toInt(), 0xff9dff9d.toInt(), 0xffffff55.toInt(), 0xff9db0ff.toInt(), 0xffffa8ff.toInt(), 0xffa8ffff.toInt(), 0xffffffff.toInt(),
    ),
    HOME(
        Family.RETRO, R.string.colors_home, 0xffbdb5ff.toInt(), 0xff251b60.toInt(),
        0xff000000.toInt(), 0xffe08a7f.toInt(), 0xff9ad284.toInt(), 0xffe0c36b.toInt(), 0xff7d70da.toInt(), 0xffd08ae0.toInt(), 0xff84cfd6.toInt(), 0xffdcdcf0.toInt(),
        0xff8a80c8.toInt(), 0xfff0aba2.toInt(), 0xffb7ee9f.toInt(), 0xfff2ea8d.toInt(), 0xff9d92f5.toInt(), 0xffe6a8f2.toInt(), 0xffa9ecf2.toInt(), 0xffffffff.toInt(),
    ),
    TELETEXT(
        Family.RETRO, R.string.colors_teletext, 0xffffffff.toInt(), 0xff000000.toInt(),
        0xff2c2c2c.toInt(), 0xffff3b3b.toInt(), 0xff00ff00.toInt(), 0xffffff00.toInt(), 0xff4a68ff.toInt(), 0xffff3cff.toInt(), 0xff00ffff.toInt(), 0xffececec.toInt(),
        0xff808080.toInt(), 0xffff7070.toInt(), 0xff70ff70.toInt(), 0xffffff80.toInt(), 0xff8098ff.toInt(), 0xffff80ff.toInt(), 0xff80ffff.toInt(), 0xffffffff.toInt(),
    ),
    CGA(
        Family.RETRO, R.string.colors_cga, 0xffffffff.toInt(), 0xff000000.toInt(),
        0xff2c2c2c.toInt(), 0xffff55ff.toInt(), 0xff55ffff.toInt(), 0xffffffff.toInt(), 0xff1f8f8f.toInt(), 0xffd048d0.toInt(), 0xff55ffff.toInt(), 0xffececec.toInt(),
        0xff808080.toInt(), 0xffff8cff.toInt(), 0xff9affff.toInt(), 0xffffffff.toInt(), 0xff3cc4c4.toInt(), 0xffff70ff.toInt(), 0xffb4ffff.toInt(), 0xffffffff.toInt(),
    ),
    LCD(
        Family.RETRO, R.string.colors_lcd, 0xff0a2a0c.toInt(), 0xffcbdb9b.toInt(),
        0xff0a2a0c.toInt(), 0xff39532d.toInt(), 0xff526b40.toInt(), 0xff566f43.toInt(), 0xff173515.toInt(), 0xff405a32.toInt(), 0xff546d42.toInt(), 0xffb2c488.toInt(),
        0xff5c7447.toInt(), 0xff274320.toInt(), 0xff3c5730.toInt(), 0xff637a4c.toInt(), 0xff0f2e10.toInt(), 0xff2e4a25.toInt(), 0xff3e5831.toInt(), 0xff667d4f.toInt(),
    ),
}
