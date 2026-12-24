@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Question
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Tab
import org.connectbot.terminal.Terminal

/** A connection: its terminals, or its files */
@Composable
fun SessionPage(app: App, go: Navigation, connection: Connection) {
    val state by connection.state.collectAsStateWithLifecycle()
    val tab by connection.tab.collectAsStateWithLifecycle()
    val question by connection.question.collectAsStateWithLifecycle()
    val incoming by app.incoming.collectAsStateWithLifecycle()
    val browser = connection.browser

    LaunchedEffect(incoming, state) {
        if (incoming.isNotEmpty() && state is Connection.State.Connected && !browser.visible) browser.show(tab)
    }
    if (browser.visible) {
        FilesPage(app, connection)
        // From the files back to the terminal, and from there to the servers
        BackHandler { browser.visible = false }
    } else {
        Terminals(app, go, connection, state, tab, asking = question != null)
    }
    when (val now = question) {
        is Question.Secret -> key(now) { SecretQuestion(now) }
        is Question.Server -> key(now) { ServerQuestion(now) }
        null -> Unit
    }
}

@Composable
private fun Terminals(app: App, go: Navigation, connection: Connection, state: Connection.State, tab: Tab?, asking: Boolean) {
    val tabs by connection.tabs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val screenOn = app.settings.screenOn
    DisposableEffect(screenOn) {
        MainActivity.terminalVisible = true
        view.keepScreenOn = screenOn
        onDispose {
            MainActivity.terminalVisible = false
            view.keepScreenOn = false
        }
    }

    fun paste() {
        val text = context.clipboard()
        if (text == null) Toast.makeText(context, R.string.clipboard_empty, Toast.LENGTH_SHORT).show() else tab?.paste(text)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(go::back)
            if (tabs.size > 1) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    for (one in tabs) {
                        val name = stringResource(R.string.terminal_number, one.number)
                        FilterChip(one == tab, { connection.tab.value = one }, { Text(name) })
                    }
                }
            } else {
                Text(connection.host.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val connected = state is Connection.State.Connected
            IconButton({ connection.browser.show(tab) }, enabled = connected) { Icon(Icons.Filled.Folder, stringResource(R.string.files)) }
            More { close ->
                Item(stringResource(R.string.new_terminal), Icons.Filled.Add, connected) { close(); connection.open() }
                Item(stringResource(R.string.files), Icons.Filled.Folder, connected) { close(); connection.browser.show(tab) }
                Item(stringResource(R.string.paste), Icons.Filled.ContentPaste, connected) { close(); paste() }
                if (tabs.size > 1 && tab != null) Item(stringResource(R.string.close_terminal), Icons.Filled.Close) { close(); connection.close(tab) }
                Item(stringResource(R.string.settings), Icons.Filled.Settings) { close(); go.go(Page.SETTINGS) }
                Item(stringResource(R.string.disconnect), Icons.Filled.LinkOff) { close(); app.connections.close(connection) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().imePadding().navigationBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
                val modifiers = remember(connection) { Modifiers() }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (tab != null) key(tab) { Screen(app, tab, modifiers, ::paste) }
                    when (state) {
                        // The question is in the same place
                        is Connection.State.Connecting -> if (!asking) Cover {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.connecting, connection.host.title))
                            TextButton({ app.connections.close(connection) }) { Text(stringResource(R.string.cancel)) }
                        }
                        is Connection.State.Lost -> Cover {
                            Text(state.why.text())
                            Button(connection::connect) { Text(stringResource(R.string.reconnect)) }
                            Row {
                                TextButton({ go.go(Page.SERVER + connection.host.id) }) { Text(stringResource(R.string.edit_server)) }
                                TextButton({ app.connections.close(connection) }) { Text(stringResource(R.string.close)) }
                            }
                        }
                        is Connection.State.Connected -> Unit
                    }
                }
                if (tab != null) KeyRow(tab.emulator, modifiers, ::paste)
            }
        }
    }
}

/** Over the terminal, so what was written last can still be read */
@Composable
private fun Cover(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
    androidx.compose.material3.ElevatedCard {
        Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun Screen(app: App, tab: Tab, modifiers: Modifiers, paste: () -> Unit) {
    val context = LocalContext.current
    val colors = app.settings.colors
    val focus = remember { FocusRequester() }
    Terminal(
        terminalEmulator = tab.emulator,
        modifier = Modifier.fillMaxSize().testTag("terminal"),
        initialFontSize = app.settings.textSize.sp,
        backgroundColor = Color(colors.background),
        foregroundColor = Color(colors.text),
        keyboardEnabled = true,
        // A tap brings it back after it was closed
        showSoftKeyboard = true,
        focusRequester = focus,
        onTerminalTap = { focus.requestFocus() },
        modifierManager = modifiers,
        onHyperlinkClick = { address ->
            val uri = address.toUri()
            if (uri.scheme in setOf("http", "https")) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        },
        onPasteRequest = paste,
        onInterceptKey = {
            // As in the terminals on a computer
            val wanted = it.isCtrlPressed && it.isShiftPressed && it.key == Key.V
            if (wanted && it.type == KeyEventType.KeyDown) paste()
            wanted
        },
    )
}

@Composable
private fun SecretQuestion(question: Question.Secret) {
    var text by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val no = { question.answer.complete(null); Unit }
    val yes = { question.answer.complete(Question.Secret.Answer(text, keep)); Unit }
    AlertDialog(
        onDismissRequest = { },
        title = { Text(question.title.text()) },
        text = {
            Column {
                SecretField(
                    text, { text = it }, question.label.text(), Modifier.fillMaxWidth().focusRequester(focus),
                    if (question.wrong) stringResource(R.string.wrong_try_again) else null, question.wrong, question.shown, yes,
                )
                if (question.keep) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text(stringResource(R.string.remember))
                    }
                }
            }
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        confirmButton = { TextButton(yes) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ServerQuestion(question: Question.Server) {
    val other = question.before != null
    val no = { question.answer.complete(false); Unit }
    val yes = { question.answer.complete(true); Unit }
    AlertDialog(
        // Not by accident, with a tap next to it
        onDismissRequest = { },
        title = { Text(stringResource(if (other) R.string.other_server_title else R.string.new_server_title)) },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (question.before != null) {
                        Text(stringResource(R.string.other_server_text, question.name))
                        Text(stringResource(R.string.other_server_before))
                        Code(question.before)
                        Text(stringResource(R.string.other_server_now, question.type))
                        Code(question.fingerprint)
                    } else {
                        Text(stringResource(R.string.new_server_text, question.name, question.type))
                        Code(question.fingerprint)
                        Text(stringResource(R.string.new_server_more))
                        Code("ssh-keygen -lf /etc/ssh/ssh_host_${kind(question.type)}_key.pub")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(yes) {
                Text(stringResource(if (other) R.string.other_server_yes else R.string.new_server_yes), color = if (other) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun kind(type: String) = when {
    "ed25519" in type -> "ed25519"
    "ecdsa" in type -> "ecdsa"
    else -> "rsa"
}

@Composable
private fun Code(text: String) = Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
