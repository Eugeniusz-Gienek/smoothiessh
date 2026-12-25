@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.JuiceSsh
import io.github.eugeniusz_gienek.smoothiessh.Key
import io.github.eugeniusz_gienek.smoothiessh.Kind
import io.github.eugeniusz_gienek.smoothiessh.Problem
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import kotlinx.coroutines.CancellationException

/** Brings the servers over from JuiceSSH. The logins are another matter, there are two ways for those */
@Composable
fun ImportPage(app: App, go: Navigation) {
    val context = LocalContext.current
    val saved by app.store.saved.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var all by remember { mutableStateOf<List<JuiceSsh.Server>?>(null) }
    var problem by remember { mutableStateOf<Said?>(null) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var group by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }

    fun mayRead() = context.checkSelfPermission(JuiceSsh.PERMISSIONS[0]) == PackageManager.PERMISSION_GRANTED
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = mayRead() }

    LaunchedEffect(attempt) { if (mayRead()) allowed = true else permission.launch(JuiceSsh.PERMISSIONS) }
    LaunchedEffect(allowed, attempt) {
        problem = null
        when (allowed) {
            null -> Unit
            false -> problem = Said(R.string.juicessh_not_allowed)
            true -> try {
                val hosts = app.store.ready().hosts
                val read = JuiceSsh.read(context)
                all = read
                chosen = read.filter { it.kind.usable && !it.isSaved(hosts) }.map { it.id }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(Connection.TAG, "JuiceSSH", e)
                problem = (e as? Problem)?.said ?: Said(R.string.juicessh_silent_why, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    val hosts = saved?.hosts.orEmpty()
    val servers = all.orEmpty()
    val (there, left) = servers.filter { it.kind.usable }.partition { it.isSaved(hosts) }
    val others = servers.filter { !it.kind.usable }
    val groups = left.flatMap { it.groups }.distinct().sorted()
    val shown = left.filter { group == null || group in it.groups }
    val now = shown.filter { it.id in chosen }

    NoKeyboard()
    Page(
        stringResource(R.string.from_juicessh), go::back,
        bottom = {
            if (left.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val whole = now.size == shown.size
                    TextButton({ chosen = if (whole) chosen - shown.map { it.id }.toSet() else chosen + shown.map { it.id } }) {
                        Text(stringResource(if (whole) R.string.select_none else R.string.select_all))
                    }
                    Button({
                        // With Telnet one logs in in the terminal, so there's nothing to know about these
                        val (ssh, telnet) = now.partition { it.kind.own?.ssh == true }
                        app.store.add(telnet.associate { it.host("", null, null) to it.groups })
                        chosen = chosen - telnet.map { it.id }.toSet()
                        choosing = ssh.isNotEmpty()
                    }, Modifier.weight(1f), enabled = now.isNotEmpty()) {
                        Text(pluralStringResource(R.plurals.import_these, now.size, now.size))
                    }
                }
            }
        },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            // Those that came over before there were groups here, or without them
            val without = there.filter { one ->
                val host = one.find(hosts)
                host != null && one.groups.any { name -> saved?.groups.orEmpty().none { it.name.equals(name, ignoreCase = true) && host.id in it.hosts } }
            }
            if (without.isNotEmpty()) {
                Note(stringResource(R.string.groups_left)) {
                    TextButton({ app.store.group(without.associate { it.find(hosts)!! to it.groups }) }) { Text(stringResource(R.string.groups_bring)) }
                }
            }
            problem?.let { Note(it.text()) { TextButton({ attempt++ }) { Text(stringResource(R.string.try_again)) } } }
            if (all == null) {
                if (problem == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            if (left.isEmpty() && servers.isNotEmpty()) {
                Nothing(stringResource(R.string.all_imported), stringResource(R.string.all_imported_more), Modifier.fillMaxWidth(), Icons.Filled.CheckCircle)
            } else if (servers.isEmpty()) {
                Nothing(stringResource(R.string.juicessh_empty), null, Modifier.fillMaxWidth())
            }
            if (groups.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    FilterChip(group == null, { group = null }, { Text(stringResource(R.string.all_groups)) })
                    for (one in groups) FilterChip(group == one, { group = one }, { Text(one) })
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                if (left.isNotEmpty()) {
                    item { Text(stringResource(R.string.import_how), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
                }
                items(shown, { it.id }) { server ->
                    val on = server.id in chosen
                    val toggle = { chosen = if (on) chosen - server.id else chosen + server.id }
                    Line(server.name, about(server), Modifier.clickable(onClick = toggle), start = { Checkbox(on, { toggle() }) })
                }
                heading(there, R.string.import_there)
                items(there, { it.id }) { Line(it.name, about(it)) }
                heading(others, R.string.import_others)
                items(others, { it.id }) { Line(it.name, null) }
            }
        }
    }
    if (choosing) {
        WayDialog(
            now.size, others = now.count { !it.kind.commands }, no = { choosing = false },
            handover = {
                choosing = false
                app.handover.choose(now.filter { it.kind.commands })
                go.go(Page.HANDOVER)
            },
        ) {
            choosing = false
            asking = true
        }
    }
    if (asking) {
        LoginDialog(go, saved?.keys.orEmpty(), now.size, { asking = false }) { user, password, key ->
            app.store.add(now.associate { it.host(user, password, key) to it.groups })
            chosen = chosen - now.map { it.id }.toSet()
            if (group != null && now.size == shown.size) group = null
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.heading(servers: List<JuiceSsh.Server>, title: Int) {
    if (servers.isNotEmpty()) {
        item { Text(stringResource(title), Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
    }
}

internal fun about(server: JuiceSsh.Server): String {
    val kind = server.kind.own ?: Kind.SSH
    return (listOfNotNull(kind.label.takeIf { kind != Kind.SSH }, server.address + if (server.port == kind.port) "" else ":${server.port}") + server.groups).joinToString(" · ")
}

/**
 * JuiceSSH keeps to itself how it logs in. Either it does that once more for us, or somebody has to know.
 *
 * @param others how many of them JuiceSSH can't do anything with for us
 */
@Composable
private fun WayDialog(count: Int, others: Int, no: () -> Unit, handover: () -> Unit, login: () -> Unit) = AlertDialog(
    onDismissRequest = no,
    title = { Text(pluralStringResource(R.plurals.import_way, count, count)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val more = if (others in 1..<count) "\n\n" + pluralStringResource(R.plurals.import_way_mosh, others, others) else ""
            if (others < count) Way(stringResource(R.string.import_way_handover), stringResource(R.string.import_way_handover_more) + more, handover)
            Way(stringResource(R.string.import_way_login), stringResource(R.string.import_way_login_more), login)
        }
    },
    confirmButton = { },
    dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
)

@Composable
private fun Way(title: String, more: String, click: () -> Unit) = Card(click, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(more, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What JuiceSSH keeps for itself: who one is on these servers */
@Composable
private fun LoginDialog(go: Navigation, keys: List<Key>, count: Int, no: () -> Unit, done: (String, String?, String?) -> Unit) {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = no,
        title = { Text(pluralStringResource(R.plurals.import_login, count, count)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    user, { user = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.server_user)) },
                    supportingText = { Text(stringResource(R.string.import_user_more)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                LoginWith(keys, key, { key = it }, password) { password = it }
                TextButton({
                    no()
                    go.go(Page.KEYS)
                }) {
                    Icon(Icons.Filled.Key, null)
                    Text(stringResource(R.string.manage_keys), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton({
                no()
                done(user, password.takeIf { key == null }?.ifEmpty { null }, key)
            }) { Text(stringResource(R.string.import_now)) }
        },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}
