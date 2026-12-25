package io.github.eugeniusz_gienek.smoothiessh.ui

import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Bell
import io.github.eugeniusz_gienek.smoothiessh.BuildConfig
import io.github.eugeniusz_gienek.smoothiessh.Colors
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import kotlin.math.roundToInt

@Composable
fun SettingsPage(app: App, go: Navigation) = Page(stringResource(R.string.settings), go::back) { inside ->
    val settings = app.settings
    Column(Modifier.padding(inside).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Title(stringResource(R.string.text_size))
        Text(
            "me@server:~$ ls",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(Color(settings.colors.background)).padding(16.dp),
            color = Color(settings.colors.text), fontFamily = FontFamily.Monospace, fontSize = settings.textSize.sp, lineHeight = (settings.textSize * 1.3f).sp, maxLines = 1,
        )
        Slider(
            settings.textSize, { settings.textSize = it.roundToInt().toFloat() }, Modifier.padding(horizontal = 20.dp),
            valueRange = Settings.SMALLEST..Settings.BIGGEST, steps = (Settings.BIGGEST - Settings.SMALLEST).toInt() - 1,
        )
        OnOff(stringResource(R.string.volume_keys), stringResource(R.string.volume_keys_more), settings.volumeKeys) { settings.volumeKeys = it }
        OnOff(stringResource(R.string.screen_on), stringResource(R.string.screen_on_more), settings.screenOn) { settings.screenOn = it }
        Title(stringResource(R.string.terminal))
        val activity = LocalActivity.current as? MainActivity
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
            settings.margin.toFloat(), { settings.margin = it.roundToInt() }, Modifier.padding(horizontal = 20.dp).testTag("margin"),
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
}

@Composable
private fun Title(text: String, more: String? = null) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

