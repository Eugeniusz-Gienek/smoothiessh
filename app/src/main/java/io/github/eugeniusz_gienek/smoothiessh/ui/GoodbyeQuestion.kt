package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Goodbye
import io.github.eugeniusz_gienek.smoothiessh.Goodbye.Ending
import io.github.eugeniusz_gienek.smoothiessh.Kind
import io.github.eugeniusz_gienek.smoothiessh.R

/** Before a connection ends, wherever somebody has tapped to end it */
@Composable
fun GoodbyeQuestion(app: App) {
    val plan by app.goodbye.plan.collectAsStateWithLifecycle()
    plan?.takeIf { it.asking }?.let { key(it.connections, it.tab) { GoodbyeQuestion(app, it) } }
}

@Composable
private fun GoodbyeQuestion(app: App, plan: Goodbye.Plan) {
    var never by rememberSaveable { mutableStateOf(false) }
    val guests by app.door.guests.collectAsStateWithLifecycle()
    val others = if (plan.guests) guests.size else 0
    val one = plan.connections.singleOrNull()?.takeIf { others == 0 }
    val phone = one?.host?.kind == Kind.PHONE
    val lost = plan.ending.orEmpty().any { it is Ending.Copying || (it is Ending.Program && !it.stays) }
    AlertDialog(
        onDismissRequest = app.goodbye::no,
        title = {
            Text(
                when {
                    plan.tab != null -> stringResource(R.string.goodbye_tab, plan.tab.number)
                    phone -> stringResource(R.string.goodbye_phone)
                    one != null -> stringResource(R.string.goodbye_title, one.host.title)
                    else -> (plan.connections.size + others).let { pluralStringResource(R.plurals.goodbye_all, it, it) }
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Endings(plan)
                Row(Modifier.fillMaxWidth().toggleable(never, role = Role.Checkbox) { never = it }.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Checkbox(never, null)
                    Column {
                        Text(stringResource(if (phone) R.string.goodbye_never_phone else if (plan.connections.size == 1) R.string.goodbye_never else R.string.goodbye_never_all))
                        Text(
                            stringResource(if (phone) R.string.goodbye_never_phone_more else R.string.goodbye_never_more),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ app.goodbye.yes(never) }) {
                Text(stringResource(if (phone || plan.tab != null) R.string.close else R.string.disconnect), color = if (lost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(app.goodbye::no) { Text(stringResource(R.string.cancel)) } },
    )
}

/** What ends together with it */
@Composable
private fun Endings(plan: Goodbye.Plan) {
    val all = plan.ending
    if (all == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.goodbye_looking))
        }
        return
    }
    if (all.isEmpty()) Text(stringResource(R.string.goodbye_nothing))
    val programs = all.filterIsInstance<Ending.Program>()
    val lost = programs.filter { !it.stays }
    if (lost.isNotEmpty()) {
        Text(stringResource(R.string.goodbye_running))
        for (one in lost) {
            Column {
                val where = listOfNotNull(
                    one.connection.host.title.takeIf { plan.connections.size > 1 },
                    one.terminal?.takeIf { plan.tab == null }?.let { stringResource(R.string.terminal_number, it) },
                )
                if (where.isNotEmpty()) Text(where.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    one.title ?: stringResource(R.string.goodbye_program), color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace.takeIf { one.title != null },
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    for (name in programs.filter { it.stays }.mapNotNull { it.title?.substringBefore(' ')?.substringAfterLast('/')?.trimEnd(':') }.distinct()) Text(stringResource(R.string.goodbye_stays, name))
    for (one in all) {
        when (one) {
            is Ending.Unknown -> Text(stringResource(R.string.goodbye_unknown, one.connection.host.title))
            is Ending.Copying -> Text(stringResource(R.string.goodbye_copying, one.connection.host.title))
            is Ending.Program -> Unit
        }
    }
}
