package io.github.eugeniusz_gienek.smoothiessh.ui

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Bell
import io.github.eugeniusz_gienek.smoothiessh.BuildConfig
import io.github.eugeniusz_gienek.smoothiessh.Colors
import io.github.eugeniusz_gienek.smoothiessh.Language
import io.github.eugeniusz_gienek.smoothiessh.Locking
import io.github.eugeniusz_gienek.smoothiessh.Look
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Night
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
        Pick(stringResource(R.string.night), Night.entries, settings.night, { stringResource(it.label) }) { settings.night = it }
        OnOff(stringResource(R.string.black), stringResource(R.string.black_more), settings.black) { settings.black = it }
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
        OnOff(stringResource(R.string.come_back), stringResource(R.string.come_back_more), settings.reconnect) { settings.reconnect = it }
        Pick(stringResource(R.string.bell), Bell.entries, settings.bell, { stringResource(it.label) }, more = stringResource(R.string.bell_more)) {
            settings.bell = it
            if (it == Bell.NOTIFY) activity?.askForNotifications()
        }
        Pick(stringResource(R.string.terminal_type), Settings.TERMINALS, settings.terminal, { it }, more = stringResource(R.string.terminal_type_more)) { settings.terminal = it }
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
            Row(Modifier.fillMaxWidth().clickable { settings.colors = colors }.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                RadioButton(settings.colors == colors, { settings.colors = colors })
                Text(stringResource(colors.label), Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(colors.background)).padding(8.dp), Arrangement.spacedBy(4.dp)) {
                    for (i in 1..6) Box(Modifier.size(12.dp).background(Color(colors.palette[i]), CircleShape))
                }
            }
        }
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
        Line(stringResource(R.string.guests_page), stringResource(R.string.guests_page_more), Modifier.clickable { go.go(Page.GUESTS) })
        Title(stringResource(R.string.about, BuildConfig.VERSION_NAME), stringResource(R.string.about_more))
    }
    if (lockMissing) {
        Ask(stringResource(R.string.lock_missing), stringResource(R.string.lock_missing_more), stringResource(R.string.lock_missing_set), { lockMissing = false }) {
            runCatching { activity?.startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) }
        }
    }
}

/** The colours, each as a slice of what it looks like right now */
@Composable
private fun Fruits(settings: Settings) = Column {
    Row(Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        for (look in Look.entries) {
            if (look == Look.WALLPAPER && !wallpaperWorks) continue
            val colors = colors(look)
            val name = stringResource(look.label)
            val chosen = settings.look == look
            Box(
                Modifier.size(56.dp).clip(CircleShape).selectable(chosen, role = Role.RadioButton) { settings.look = look }.semantics { contentDescription = name }.padding(6.dp)
                    .then(if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).padding(5.dp),
                Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
                    drawRect(colors.primary)
                    drawRect(colors.primaryContainer, Offset(0f, size.height / 2), Size(size.width / 2, size.height / 2))
                    drawRect(colors.tertiary, Offset(size.width / 2, size.height / 2), Size(size.width / 2, size.height / 2))
                }
            }
        }
    }
    Text(stringResource(settings.look.label), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Title(text: String, more: String? = null) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

