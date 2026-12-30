package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Asking
import io.github.eugeniusz_gienek.smoothiessh.Bell
import io.github.eugeniusz_gienek.smoothiessh.BuildConfig
import io.github.eugeniusz_gienek.smoothiessh.Colors
import io.github.eugeniusz_gienek.smoothiessh.Family
import io.github.eugeniusz_gienek.smoothiessh.Language
import io.github.eugeniusz_gienek.smoothiessh.Letters
import io.github.eugeniusz_gienek.smoothiessh.Locking
import io.github.eugeniusz_gienek.smoothiessh.Look
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Night
import io.github.eugeniusz_gienek.smoothiessh.Phone
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsPage(app: App, go: Navigation) = Page(stringResource(R.string.settings), go::back) { inside ->
    val settings = app.settings
    // For those who hear the page and don't see it
    val names = listOf(R.string.interface_size, R.string.text_size, R.string.margin).associateWith { stringResource(it) }
    val activity = LocalActivity.current as? MainActivity
    val scope = rememberCoroutineScope()
    var lock by remember { mutableStateOf<Locking?>(null) }
    var lockMissing by remember { mutableStateOf(false) }
    // Not only to open it: whoever turns it on should know that it works, and nobody else should turn it off
    val owner = rememberOwner(stringResource(R.string.lock_who), stringResource(R.string.lock_who_more)) { lock?.let { settings.lock = it } }
    fun Modifier.named(id: Int) = padding(horizontal = 20.dp).semantics { contentDescription = names.getValue(id) }
    // From a terminal, it would stay
    NoKeyboard()
    Column(Modifier.padding(inside).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Title(stringResource(R.string.look))
        Pick(
            stringResource(R.string.language), listOf("") + Language.ALL, Language.chosen(app),
            { if (it.isEmpty()) stringResource(R.string.language_phone) else Language.name(it) },
        ) {
            if (activity != null && it != Language.chosen(app)) {
                scope.launch {
                    // The page is built anew, and an older Android would leave the menu behind if it's still there
                    delay(400)
                    Language.choose(activity, it)
                }
            }
        }
        Fruits(settings)
        Pick(stringResource(R.string.night), Night.entries, settings.night, { stringResource(it.label) }, enabled = settings.look.dark == null) { settings.night = it }
        OnOff(stringResource(R.string.black), stringResource(R.string.black_more), settings.black, enabled = settings.look.dark == null) { settings.black = it }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.interface_size), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.percent, (settings.interfaceSize * 100).roundToInt()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            settings.interfaceSize, { settings.interfaceSize = (it * 20).roundToInt() / 20f }, Modifier.named(R.string.interface_size),
            valueRange = Settings.SMALLEST_INTERFACE..Settings.BIGGEST_INTERFACE, steps = 11,
        )
        Title(stringResource(R.string.text_size))
        Text(
            "me@server:~$ ls",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(Color(settings.colors.background)).padding(16.dp),
            color = Color(settings.colors.text), fontFamily = FontFamily.Monospace, fontSize = settings.textSize.sp, lineHeight = (settings.textSize * 1.3f).sp, maxLines = 1,
        )
        Slider(
            settings.textSize, { settings.textSize = it.roundToInt().toFloat() }, Modifier.named(R.string.text_size),
            valueRange = Settings.SMALLEST..Settings.BIGGEST, steps = (Settings.BIGGEST - Settings.SMALLEST).toInt() - 1,
        )
        OnOff(stringResource(R.string.volume_keys), stringResource(R.string.volume_keys_more), settings.volumeKeys) { settings.volumeKeys = it }
        OnOff(stringResource(R.string.screen_on), stringResource(R.string.screen_on_more), settings.screenOn) { settings.screenOn = it }
        Title(stringResource(R.string.terminal))
        OnOff(stringResource(R.string.two_rows), stringResource(R.string.two_rows_more), settings.twoRows) { settings.twoRows = it }
        OnOff(stringResource(R.string.keys_above), stringResource(R.string.keys_above_more), settings.keysAbove) { settings.keysAbove = it }
        OnOff(stringResource(R.string.come_back), stringResource(R.string.come_back_more), settings.reconnect) { settings.reconnect = it }
        Pick(stringResource(R.string.asking), Asking.entries, settings.asking, { stringResource(it.label) }, more = stringResource(R.string.asking_more)) { settings.asking = it }
        Pick(stringResource(R.string.bell), Bell.entries, settings.bell, { stringResource(it.label) }, more = stringResource(R.string.bell_more)) {
            settings.bell = it
            if (it == Bell.NOTIFY) activity?.askForNotifications()
        }
        Pick(stringResource(R.string.terminal_type), Settings.TERMINALS, settings.terminal, { it }, more = stringResource(R.string.terminal_type_more)) { settings.terminal = it }
        Pick(stringResource(R.string.letters), Letters.ALL, settings.letters, { lettersName(it) }, more = stringResource(R.string.letters_more)) { settings.letters = it }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.margin), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.margin_now, settings.margin), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.margin_more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            settings.margin.toFloat(), { settings.margin = it.roundToInt() }, Modifier.named(R.string.margin),
            valueRange = 0f..Settings.WIDEST_MARGIN.toFloat(), steps = Settings.WIDEST_MARGIN / 4 - 1,
        )
        Title(stringResource(R.string.terminal_colors), stringResource(R.string.colors_more))
        for (colors in Colors.entries) {
            if (colors == Colors.entries.first { it.family == colors.family }) Subtitle(colors.family.label)
            Row(Modifier.fillMaxWidth().clickable { settings.colors = colors }.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                RadioButton(settings.colors == colors, { settings.colors = colors })
                Text(stringResource(colors.label), Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(colors.background)).padding(8.dp), Arrangement.spacedBy(4.dp)) {
                    for (i in 1..6) Box(Modifier.size(12.dp).background(Color(colors.palette[i]), CircleShape))
                }
            }
        }
        Title(stringResource(R.string.editor))
        EditorSettings(settings)
        PhoneSettings(app)
        Title(stringResource(R.string.lock))
        val open = settings.lock != Locking.OFF && !app.lock.possible
        Pick(
            stringResource(R.string.lock_app), Locking.entries, settings.lock, { stringResource(it.label) },
            more = stringResource(if (open) R.string.lock_open else R.string.lock_more),
        ) {
            if (it != Locking.OFF && !app.lock.possible) {
                lockMissing = true
            } else if (it != settings.lock) {
                lock = it
                owner()
            }
        }
        Title(stringResource(R.string.backup))
        val last = settings.lastBackup
        Line(
            stringResource(R.string.backup_make),
            if (last == 0L) stringResource(R.string.backup_never) else stringResource(R.string.backup_last, DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)),
            Modifier.clickable { go.go(Page.BACKUP) },
        )
        Line(stringResource(R.string.backup_restore), stringResource(R.string.backup_restore_more), Modifier.clickable { go.go(Page.RESTORE) })
        Title(stringResource(R.string.guests))
        OnOff(stringResource(R.string.shelf), stringResource(R.string.shelf_more), settings.shelf) { settings.shelf = it }
        Line(stringResource(R.string.guests_page), stringResource(R.string.guests_page_more), Modifier.clickable { go.go(Page.GUESTS) })
        Title(stringResource(R.string.about, BuildConfig.VERSION_NAME), stringResource(R.string.about_more))
        Line(stringResource(R.string.licences), null, Modifier.clickable { go.go(Page.LICENCES) })
    }
    if (lockMissing) {
        Ask(stringResource(R.string.lock_missing), stringResource(R.string.lock_missing_more), stringResource(R.string.lock_missing_set), { lockMissing = false }) {
            runCatching { activity?.startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) }
        }
    }
}

/** About the terminal of the phone itself */
@Composable
private fun PhoneSettings(app: App) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var whole by remember { mutableStateOf(app.phone.wholeStorage) }
    fun look() {
        whole = app.phone.wholeStorage
        scope.launch { app.phone.storageChanged() }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { look() }
    // It's decided on a page of Android
    LifecycleResumeEffect(Unit) {
        look()
        onPauseOrDispose { }
    }
    Title(stringResource(R.string.phone_terminal), stringResource(R.string.phone_terminal_more))
    OnOff(stringResource(R.string.phone_listed), stringResource(R.string.phone_listed_more), app.settings.phoneListed) { app.settings.phoneListed = it }
    Pick(
        stringResource(R.string.asking_phone), listOf<Asking?>(null) + Asking.entries, app.settings.phoneAsking,
        { it?.let { one -> stringResource(one.label) } ?: stringResource(R.string.asking_phone_usual, stringResource(app.settings.asking.label)) },
    ) { app.settings.phoneAsking = it }
    OnOff(stringResource(R.string.phone_storage), stringResource(R.string.phone_storage_more, "~/" + Phone.STORAGE), whole) {
        val own = "package:${context.packageName}".toUri()
        app.lock.errand()
        when {
            Build.VERSION.SDK_INT >= 30 -> runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, own)) }
                .onFailure { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
            whole -> context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own))
            else -> permission.launch(Phone.STORAGE_PERMISSIONS)
        }
    }
}

/** The colours, each as a slice of what it looks like right now */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Fruits(settings: Settings) = Column {
    for (family in Family.entries) {
        Subtitle(family.label)
        // All of them have to be there to see, on a narrow screen in two rows
        FlowRow(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp)) {
            for (look in Look.entries) if (look.family == family && (look != Look.WALLPAPER || wallpaperWorks)) Fruit(settings, look)
        }
    }
    Text(stringResource(settings.look.label), Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), style = MaterialTheme.typography.bodyLarge)
    if (settings.look.dark != null) {
        Text(
            stringResource(R.string.look_fixed), Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Subtitle(label: Int) =
    Text(stringResource(label), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge)

/** One of them: a slice of a fruit, or an old screen that waits for a command */
@Composable
private fun Fruit(settings: Settings, look: Look) {
    val colors = colors(look)
    val name = stringResource(look.label)
    val chosen = settings.look == look
    val shape = if (look.retro == null) CircleShape else RoundedCornerShape(14.dp)
    val edge = if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier
    Box(
        Modifier.size(48.dp).clip(shape).selectable(chosen, role = Role.RadioButton) { settings.look = look }.semantics { contentDescription = name }.padding(3.dp).then(edge).padding(5.dp),
        Alignment.Center,
    ) {
        if (look.retro == null) {
            Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
                drawRect(colors.primary)
                drawRect(colors.primaryContainer, Offset(0f, size.height / 2), Size(size.width / 2, size.height / 2))
                drawRect(colors.tertiary, Offset(size.width / 2, size.height / 2), Size(size.width / 2, size.height / 2))
            }
        } else {
            // Black on black would be nothing at all, so it has an edge
            Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(colors.background).border(1.dp, colors.outline, RoundedCornerShape(8.dp))) {
                fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
                val line = 2.5.dp.toPx()
                fun color(number: Int) = Color(look.retro.palette[number])
                drawLine(color(6), at(0.24f, 0.32f), at(0.44f, 0.5f), line, StrokeCap.Round)
                drawLine(color(5), at(0.44f, 0.5f), at(0.24f, 0.68f), line, StrokeCap.Round)
                drawLine(color(3), at(0.54f, 0.68f), at(0.76f, 0.68f), line)
            }
        }
    }
}

@Composable
private fun Title(text: String, more: String? = null) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

