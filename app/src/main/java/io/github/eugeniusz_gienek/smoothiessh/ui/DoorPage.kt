@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Diary
import io.github.eugeniusz_gienek.smoothiessh.Host
import io.github.eugeniusz_gienek.smoothiessh.Question
import io.github.eugeniusz_gienek.smoothiessh.R

/** In front of another app that wants to log in to a server. It says who that is and what they could do then */
@Composable
fun DoorPage(who: String, packageName: String, host: Host?, connection: Connection?, no: () -> Unit, yes: (Boolean) -> Unit) {
    BackHandler(onBack = no)
    if (host == null) return
    val state = connection?.state?.collectAsStateWithLifecycle()?.value
    val question = connection?.question?.collectAsStateWithLifecycle()?.value
    when {
        host.user.isEmpty() -> Front {
            Text(stringResource(R.string.no_user, host.title))
            TextButton(no) { Text(stringResource(R.string.close)) }
        }
        connection == null -> Front {
            var always by rememberSaveable { mutableStateOf(false) }
            Text(stringResource(R.string.door_question, who, host.title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.door_question_more, host.subtitle), style = MaterialTheme.typography.bodyMedium)
            Text(packageName, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            Row(Modifier.fillMaxWidth().clickable { always = !always }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(always, { always = it })
                Text(stringResource(R.string.door_always), style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(no) { Text(stringResource(R.string.door_no)) }
                Button({ yes(always) }) { Text(stringResource(R.string.door_yes)) }
            }
        }
        state is Connection.State.Lost -> Front {
            Text(state.why.text())
            TextButton(no) { Text(stringResource(R.string.close)) }
        }
        question == null -> Front {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            Text(stringResource(R.string.connecting, host.title))
            TextButton(no) { Text(stringResource(R.string.cancel)) }
        }
    }
    when (question) {
        is Question.Secret -> key(question) { SecretQuestion(question) }
        is Question.Server -> key(question) { ServerQuestion(question) }
        null -> Unit
    }
}

/** Not a dialog, but a part of this page: only then Android keeps others from putting something over it */
@Composable
private fun Front(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).safeDrawingPadding().padding(24.dp), Alignment.Center) {
    ElevatedCard(Modifier.widthIn(max = 420.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Which apps are logged in somewhere, and what they did before */
@Composable
fun GuestsPage(app: App, go: Navigation) = Page(stringResource(R.string.guests), go::back) { inside ->
    val guests by app.door.guests.collectAsStateWithLifecycle()
    val entries by app.door.diary.entries.collectAsStateWithLifecycle()
    NoKeyboard()
    LazyColumn(Modifier.padding(inside).fillMaxSize()) {
        item { Text(stringResource(R.string.guests_how), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
        items(guests, { it.id }) { guest ->
            Line(guest.who, stringResource(R.string.guest_now, guest.connection.host.title), end = { TextButton({ app.door.leave(guest) }) { Text(stringResource(R.string.disconnect)) } })
        }
        val all = entries.orEmpty()
        if (all.isEmpty()) item { Text(stringResource(R.string.guests_none), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(all) { entry ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val what = when (entry.what) {
                    Diary.LOGGED_IN -> R.string.guest_logged_in
                    Diary.REFUSED -> R.string.guest_refused
                    else -> R.string.guest_ran
                }
                Text(stringResource(what, entry.who, entry.server), style = MaterialTheme.typography.bodyLarge)
                if (entry.command.isNotEmpty()) Code(entry.command)
                Text(
                    DateUtils.formatDateTime(app, entry.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
