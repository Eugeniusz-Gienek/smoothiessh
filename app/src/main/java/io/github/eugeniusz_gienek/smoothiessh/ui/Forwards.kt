@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Forward
import io.github.eugeniusz_gienek.smoothiessh.Forwards
import io.github.eugeniusz_gienek.smoothiessh.R

/** What it does, in one line */
@Composable
fun Forward.text(): String {
    val here = stringResource(R.string.forward_phone)
    val there = stringResource(R.string.forward_server)
    return when (way) {
        Forward.Way.HERE -> "$here:$port → $address:$to"
        Forward.Way.THERE -> "$there:$port → " + if (address in Forward.OWN) "$here:$to" else "$address:$to"
        Forward.Way.ANYWHERE -> "SOCKS5 · $here:$port"
    }
}

/** The forwards of a server, to change them */
@Composable
fun ForwardList(all: List<Forward>, change: (List<Forward>) -> Unit) = Column {
    var edit by remember { mutableStateOf<Forward?>(null) }
    var add by remember { mutableStateOf(false) }
    // On smaller screens, the keyboard of the page would cover half of the dialog
    val focus = LocalFocusManager.current
    Text(stringResource(R.string.forwards), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(stringResource(R.string.forwards_more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (forward in all) {
        Row(Modifier.fillMaxWidth().clickable { focus.clearFocus(); edit = forward }, verticalAlignment = Alignment.CenterVertically) {
            Text(forward.text(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            IconButton({ change(all - forward) }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
        }
    }
    TextButton({ focus.clearFocus(); add = true }) {
        Icon(Icons.Filled.Add, null)
        Text(stringResource(R.string.forward_add), Modifier.padding(start = 8.dp))
    }
    if (add) ForwardDialog(null, all, { add = false }) { change(all + it) }
    edit?.let { old -> ForwardDialog(old, all - old, { edit = null }) { new -> change(all.map { if (it.id == old.id) new else it }) } }
}

@Composable
fun ForwardDialog(old: Forward?, others: List<Forward>, no: () -> Unit, done: (Forward) -> Unit) {
    var way by remember { mutableStateOf(old?.way ?: Forward.Way.HERE) }
    var port by remember { mutableStateOf(old?.port?.toString().orEmpty()) }
    var address by remember { mutableStateOf(old?.address ?: "localhost") }
    var to by remember { mutableStateOf(old?.to?.takeIf { it > 0 }?.toString().orEmpty()) }
    var begin by remember { mutableStateOf(old?.begin != false) }
    var open by remember { mutableStateOf(old?.others == true) }
    val here = way != Forward.Way.THERE
    val anywhere = way == Forward.Way.ANYWHERE
    fun number(text: String) = text.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    // Android gives the smaller ones to nobody
    val low = here && (number(port) ?: 1024) < 1024
    val taken = others.any { it.port == number(port) && (it.way == Forward.Way.THERE) == !here }
    val fine = number(port) != null && !low && !taken && (anywhere || number(to) != null && address.isNotBlank())
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
    FormDialog(
        stringResource(if (old == null) R.string.forward_add else R.string.forward_edit), no,
        yes = {
            TextButton({
                no()
                val new = old ?: Forward(port = 0)
                done(new.copy(way = way, port = number(port)!!, address = if (anywhere) "" else address.trim(), to = if (anywhere) 0 else number(to)!!, begin = begin, others = open))
            }, enabled = fine) { Text(stringResource(R.string.ok)) }
        },
    ) {
        for (one in Forward.Way.entries) {
            Row(Modifier.fillMaxWidth().clickable { way = one }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(way == one, { way = one })
                Column(Modifier.weight(1f)) {
                    Text(stringResource(one.label))
                    Text(stringResource(one.more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        OutlinedTextField(
            port, { port = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(if (here) R.string.forward_port_phone else R.string.forward_port_server)) },
            supportingText = if (low) { { Text(stringResource(R.string.forward_low)) } } else if (taken) { { Text(stringResource(R.string.forward_taken)) } } else null,
            isError = low || taken, singleLine = true, keyboardOptions = numbers,
        )
        if (!anywhere) {
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(if (here) R.string.forward_to_server else R.string.forward_to_phone)) },
                singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.forward_to_port)) }, singleLine = true, keyboardOptions = numbers.copy(imeAction = ImeAction.Done))
        }
        OnOff(stringResource(R.string.forward_begin), stringResource(R.string.forward_begin_more), begin, sides = 0.dp) { begin = it }
        OnOff(stringResource(R.string.forward_others), stringResource(if (here) R.string.forward_others_here else R.string.forward_others_there), open, sides = 0.dp) { open = it }
    }
}

private val Forward.Way.label
    get() = when (this) {
        Forward.Way.HERE -> R.string.forward_here
        Forward.Way.THERE -> R.string.forward_there
        Forward.Way.ANYWHERE -> R.string.forward_anywhere
    }

private val Forward.Way.more
    get() = when (this) {
        Forward.Way.HERE -> R.string.forward_here_more
        Forward.Way.THERE -> R.string.forward_there_more
        Forward.Way.ANYWHERE -> R.string.forward_anywhere_more
    }

/** While it's connected: opens and closes them */
@Composable
fun ForwardSheet(app: App, connection: Connection, no: () -> Unit) {
    val states by connection.forwards.states.collectAsStateWithLifecycle()
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val host = saved?.hosts?.find { it.id == connection.host.id } ?: connection.host
    var add by remember { mutableStateOf(false) }
    Sheet(no) {
        Text(stringResource(R.string.forwards), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        if (host.forwards.isEmpty()) {
            Text(stringResource(R.string.forwards_more), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (forward in host.forwards) {
            val state = states[forward.id]
            val toggle = { if (state == null || state is Forwards.State.Failed) connection.forwards.open(forward) else connection.forwards.close(forward) }
            Line(
                forward.text(),
                when (state) {
                    null -> stringResource(R.string.forward_closed)
                    is Forwards.State.Opening -> stringResource(R.string.forward_opening)
                    is Forwards.State.Open -> stringResource(R.string.forward_open)
                    is Forwards.State.Failed -> state.why.text()
                },
                Modifier.clickable(onClick = toggle).testTag("forward ${forward.port}"),
                end = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state is Forwards.State.Open && forward.way == Forward.Way.HERE) {
                            IconButton({
                                // Whoever has another scheme in mind can change it there
                                val address = (if (forward.to == 443 || forward.to == 8443) "https" else "http") + "://localhost:${state.port}/"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri())) }
                            }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.forward_browser)) }
                        }
                        Switch(state is Forwards.State.Open || state is Forwards.State.Opening, { toggle() }, Modifier.padding(end = 12.dp))
                    }
                },
            )
        }
        Item(stringResource(R.string.forward_add), Icons.Filled.Add) { add = true }
    }
    if (add) {
        ForwardDialog(null, host.forwards, { add = false }) { new ->
            app.store.put(host.copy(forwards = host.forwards + new))
            connection.host = connection.host.copy(forwards = host.forwards + new)
            connection.forwards.open(new)
        }
    }
}
