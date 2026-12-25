@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderDelete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.Address
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Group
import io.github.eugeniusz_gienek.smoothiessh.Host
import io.github.eugeniusz_gienek.smoothiessh.JuiceSsh
import io.github.eugeniusz_gienek.smoothiessh.Key
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import java.util.UUID

/** The first page: all the servers */
@Composable
fun ServersPage(app: App, go: Navigation, connect: (Host) -> Unit) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val broken by app.store.broken.collectAsStateWithLifecycle()
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val incoming by app.incoming.collectAsStateWithLifecycle()
    var delete by remember { mutableStateOf<Host?>(null) }
    var deleteGroup by remember { mutableStateOf<Group?>(null) }
    val groups = saved?.groups.orEmpty()
    val group = groups.find { it.id == app.settings.group }
    val context = LocalContext.current
    val juiceSsh = remember { JuiceSsh.isThere(context) }
    // What somebody is looking for, or null
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    val found = remember(saved, search) { search?.let { saved?.find(it) } }
    val there = saved?.hosts.orEmpty().isNotEmpty()

    fun open(host: Host) {
        val connection = connections.find { it.host.id == host.id }
        if (connection != null && host == connection.host) go.go(Page.SESSION + host.id) else connect(host)
    }

    if (search == null) NoKeyboard()
    BackHandler(search != null) { search = null }
    Page(
        stringResource(R.string.app_name), if (search == null) null else { { search = null } },
        heading = {
            // The keyboard's own button for that opens the one that's left
            search?.let { text -> SearchField(text, { search = it }, stringResource(R.string.search_hint)) { found?.singleOrNull()?.let(::open) } }
                ?: Text(stringResource(R.string.app_name), maxLines = 1)
        },
        actions = {
            if (search == null && there) IconButton({ search = "" }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
            if (search == null) More { close ->
                if (group != null) {
                    Item(stringResource(R.string.edit_group), Icons.Filled.Edit) { close(); go.go(Page.GROUP + group.id) }
                    Item(stringResource(R.string.delete_group), Icons.Filled.FolderDelete) { close(); deleteGroup = group }
                }
                if (there) Item(stringResource(R.string.new_group), Icons.Filled.CreateNewFolder) { close(); go.go(Page.GROUP) }
                if (juiceSsh) Item(stringResource(R.string.import_juicessh), Icons.Filled.MoveToInbox) { close(); go.go(Page.IMPORT) }
                Item(stringResource(R.string.keys), Icons.Filled.Key) { close(); go.go(Page.KEYS) }
                Item(stringResource(R.string.settings), Icons.Filled.Settings) { close(); go.go(Page.SETTINGS) }
            }
        },
        button = {
            if (search == null) ExtendedFloatingActionButton({ go.go(Page.SERVER) }) {
                Icon(Icons.Filled.Add, null)
                Text(stringResource(R.string.add_server), Modifier.padding(start = 12.dp))
            }
        },
    ) { inside ->
        val hosts = saved?.hosts ?: return@Page
        Column(Modifier.padding(inside).fillMaxSize()) {
            if (broken) Note(stringResource(R.string.safe_broken))
            if (incoming.isNotEmpty()) {
                Note(pluralStringResource(R.plurals.incoming_choose, incoming.size, incoming.size)) {
                    TextButton({ app.incoming.value = emptyList() }) { Text(stringResource(R.string.cancel)) }
                }
            }
            if (hosts.isEmpty()) {
                Nothing(stringResource(R.string.no_servers), stringResource(R.string.no_servers_more), Modifier.weight(1f).fillMaxWidth(), Icons.Filled.Dns)
                Column(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (juiceSsh) TextButton({ go.go(Page.IMPORT) }) { Text(stringResource(R.string.import_juicessh)) }
                    TextButton({ go.go(Page.RESTORE) }) { Text(stringResource(R.string.backup_restore)) }
                }
            } else {
                if (groups.isNotEmpty() && search == null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                        FilterChip(group == null, { app.settings.group = "" }, { Text(stringResource(R.string.all_groups)) })
                        for (one in groups) FilterChip(group == one, { app.settings.group = one.id }, { Text(one.name) })
                    }
                }
                val shown = found ?: if (group == null) hosts else hosts.filter { it.id in group.hosts }
                if (shown.isEmpty() && found != null) {
                    Nothing(stringResource(R.string.nothing_found), stringResource(R.string.nothing_found_more), Modifier.fillMaxWidth(), Icons.Filled.SearchOff)
                } else if (shown.isEmpty() && group != null) {
                    Nothing(stringResource(R.string.group_empty), null, Modifier.fillMaxWidth(), Icons.Filled.Dns)
                    TextButton({ go.go(Page.GROUP + group.id) }, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.group_choose)) }
                }
                LazyColumn(Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, { it.id }) { host ->
                        val connection = connections.find { it.host.id == host.id }
                        ServerCard(
                            host, connection,
                            click = { open(host) },
                        ) { close ->
                            if (connection != null) {
                                Item(stringResource(R.string.disconnect), Icons.Filled.LinkOff) { close(); app.connections.close(connection) }
                            }
                            Item(stringResource(R.string.edit), Icons.Filled.Edit) { close(); go.go(Page.SERVER + host.id) }
                            Item(stringResource(R.string.duplicate), Icons.Filled.ContentCopy) {
                                close()
                                val copy = host.copy(id = UUID.randomUUID().toString())
                                app.store.put(copy)
                                app.store.put(copy, groups.filter { host.id in it.hosts }.map { it.id }.toSet())
                            }
                            Item(stringResource(R.string.delete), Icons.Filled.Delete) { close(); delete = host }
                        }
                    }
                }
            }
        }
    }
    delete?.let { host ->
        Ask(stringResource(R.string.delete_server, host.title), stringResource(R.string.delete_server_more), stringResource(R.string.delete), { delete = null }, danger = true) {
            app.connections.find(host.id)?.let(app.connections::close)
            app.store.remove(host)
        }
    }
    deleteGroup?.let { one ->
        Ask(stringResource(R.string.delete_group_title, one.name), stringResource(R.string.delete_group_more), stringResource(R.string.delete), { deleteGroup = null }) {
            app.store.remove(one)
            app.settings.group = ""
        }
    }
}

@Composable
private fun ServerCard(host: Host, connection: Connection?, click: () -> Unit, menu: @Composable androidx.compose.foundation.layout.ColumnScope.(() -> Unit) -> Unit) = Card(
    Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
) {
    val state = connection?.state?.collectAsStateWithLifecycle()?.value
    Line(
        host.title,
        when (state) {
            null -> if (host.user.isEmpty()) stringResource(R.string.no_user, host.subtitle) else host.subtitle
            is Connection.State.Connecting -> stringResource(R.string.connecting, host.title)
            is Connection.State.Connected -> stringResource(R.string.connected)
            is Connection.State.Returning -> stringResource(R.string.returning)
            is Connection.State.Lost -> stringResource(R.string.connection_lost)
        },
        Modifier.clickable(onClick = click).padding(vertical = 4.dp),
        start = {
            Box(
                Modifier.size(12.dp).background(
                    when (state) {
                        null -> MaterialTheme.colorScheme.outlineVariant
                        is Connection.State.Lost -> MaterialTheme.colorScheme.error
                        is Connection.State.Returning -> androidx.compose.ui.graphics.Color(0xffff9800)
                        else -> androidx.compose.ui.graphics.Color(0xff4caf50)
                    },
                    CircleShape,
                ),
            )
        },
        end = { More(items = menu) },
    )
}

/** Something to know, at the top of a page */
@Composable
fun Note(text: String, actions: @Composable () -> Unit = {}) = Card(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
) {
    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
        actions()
    }
}

/** Adding or changing a server */
@Composable
fun ServerPage(app: App, go: Navigation, id: String, connect: (Host) -> Unit) {
    val saved by app.store.saved.collectAsStateWithLifecycle()
    val old = remember(id) { app.store.host(id) }
    var address by rememberSaveable(id) { mutableStateOf(old?.address.orEmpty()) }
    var port by rememberSaveable(id) { mutableStateOf((old?.port ?: 22).toString()) }
    var user by rememberSaveable(id) { mutableStateOf(old?.user.orEmpty()) }
    var name by rememberSaveable(id) { mutableStateOf(old?.name.orEmpty()) }
    // Not saveable: Android would write it down somewhere
    var password by remember(id) { mutableStateOf(old?.password.orEmpty()) }
    var key by rememberSaveable(id) { mutableStateOf(old?.key) }
    var terminal by rememberSaveable(id) { mutableStateOf(old?.terminal) }
    var agent by rememberSaveable(id) { mutableStateOf(old?.agent == true) }
    var start by rememberSaveable(id) { mutableStateOf(old?.start.orEmpty()) }
    val groups = saved?.groups.orEmpty()
    // A new one goes into the group that's on the screen
    var inside by rememberSaveable(id) {
        mutableStateOf(app.store.saved.value?.groups.orEmpty().filter { if (old == null) it.id == app.settings.group else old.id in it.hosts }.map { it.id })
    }
    var options by rememberSaveable(id) { mutableStateOf(terminal != null || agent || start.isNotEmpty()) }

    // Somebody may have pasted everything into the first field
    val read = Address.read(address)
    val finalUser = user.trim().ifEmpty { read.user.orEmpty() }
    val finalPort = if (read.port != null) read.port else port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val fine = read.host.isNotEmpty() && finalUser.isNotEmpty() && finalPort != null

    fun save(): Host {
        val host = (old ?: Host()).copy(
            address = read.host, port = finalPort ?: 22, user = finalUser, name = name.trim(),
            password = password.ifEmpty { null }, key = key, terminal = terminal, agent = agent,
            start = start.trim().ifEmpty { null },
        )
        app.store.put(host)
        app.store.put(host, inside.toSet())
        return host
    }

    Page(stringResource(if (old == null) R.string.new_server else R.string.edit_server), go::back) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.server_address)) },
                supportingText = { Text(stringResource(R.string.server_address_more)) },
                singleLine = true, keyboardOptions = plain,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    user.ifEmpty { read.user.orEmpty() }, { user = it }, Modifier.weight(1f),
                    label = { Text(stringResource(R.string.server_user)) }, singleLine = true, keyboardOptions = plain,
                    // It came from JuiceSSH without one
                    isError = old != null && finalUser.isEmpty(),
                )
                OutlinedTextField(
                    read.port?.toString() ?: port, { port = it }, Modifier.width(96.dp), enabled = read.port == null,
                    label = { Text(stringResource(R.string.server_port)) }, isError = finalPort == null, singleLine = true,
                    keyboardOptions = plain.copy(keyboardType = KeyboardType.Number),
                )
            }
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.server_name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            LoginWith(saved?.keys.orEmpty(), key, { key = it }, password) { password = it }
            TextButton({ go.go(Page.KEYS) }) {
                Icon(Icons.Filled.Key, null)
                Text(stringResource(R.string.manage_keys), Modifier.padding(start = 8.dp))
            }
            if (groups.isNotEmpty()) {
                Text(stringResource(R.string.groups), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (one in groups) FilterChip(one.id in inside, { inside = if (one.id in inside) inside - one.id else inside + one.id }, { Text(one.name) })
                }
            }
            if (!options) {
                TextButton({ options = true }) {
                    Icon(Icons.Filled.ExpandMore, null)
                    Text(stringResource(R.string.more_options), Modifier.padding(start = 8.dp))
                }
            } else {
                OutlinedTextField(
                    start, { start = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.start)) }, supportingText = { Text(stringResource(R.string.start_more)) },
                    singleLine = true, keyboardOptions = plain.copy(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                )
                if (start.isEmpty()) {
                    // The one that's worth it for everybody, and that nobody knows by heart
                    AssistChip({ start = TMUX }, { Text(TMUX, fontFamily = FontFamily.Monospace) })
                    Text(stringResource(R.string.start_tmux), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Pick(
                    stringResource(R.string.terminal_type), listOf<String?>(null) + Settings.TERMINALS, terminal,
                    { it ?: stringResource(R.string.terminal_type_usual, app.settings.terminal) }, stringResource(R.string.terminal_type_more), sides = 0.dp,
                ) { terminal = it }
                OnOff(stringResource(R.string.agent), stringResource(R.string.agent_more), agent, sides = 0.dp) { agent = it }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp, Alignment.End)) {
                OutlinedButton({ save(); go.back() }, enabled = fine) { Text(stringResource(R.string.save)) }
                Button({ connect(save()) }, enabled = fine) { Text(stringResource(R.string.save_and_connect)) }
            }
        }
    }
}

private const val TMUX = "tmux new -A -s phone"

/** With a password or with one of the keys */
@Composable
fun LoginWith(keys: List<Key>, key: String?, changeKey: (String?) -> Unit, password: String, changePassword: (String) -> Unit) {
    Text(stringResource(R.string.login_with), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Choice(stringResource(R.string.with_password), key == null) { changeKey(null) }
    for (one in keys) Choice(one.name, key == one.id) { changeKey(one.id) }
    if (key == null) SecretField(password, changePassword, stringResource(R.string.password), Modifier.fillMaxWidth(), stringResource(R.string.password_more))
}

@Composable
fun Choice(text: String, chosen: Boolean, click: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = click), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(chosen, click)
    Text(text)
}
