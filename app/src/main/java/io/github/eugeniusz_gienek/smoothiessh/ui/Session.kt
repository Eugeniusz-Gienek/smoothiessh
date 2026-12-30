@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Kind
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Question
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.Tab
import kotlinx.coroutines.launch
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.SelectionMode
import org.connectbot.terminal.Terminal

/** A connection: its terminals, or its files */
@Composable
fun SessionPage(app: App, go: Navigation, connection: Connection) {
    val state by connection.state.collectAsStateWithLifecycle()
    val tab by connection.tab.collectAsStateWithLifecycle()
    val question by connection.question.collectAsStateWithLifecycle()
    val incoming by app.incoming.collectAsStateWithLifecycle()
    val browser = connection.browser

    // From here on, it may ask something again
    LifecycleResumeEffect(connection) {
        connection.watched.value = true
        app.connections.look(connection)
        onPauseOrDispose { connection.watched.value = false }
    }
    LaunchedEffect(incoming, state) {
        if (incoming.isNotEmpty() && state is Connection.State.Connected && !browser.visible) browser.show(tab)
    }
    if (browser.visible) {
        FilesPage(app, go, connection)
        // From the files back to the terminal, and from there to the servers
        BackHandler { browser.visible = false }
    } else {
        Terminals(app, go, connection, state, tab, asking = question != null)
    }
    Questions(question)
}

/** What a connection wants to know */
@Composable
fun Questions(question: Question?) = when (question) {
    is Question.Secret -> key(question) { SecretQuestion(question) }
    is Question.Server -> key(question) { ServerQuestion(question) }
    null -> Unit
}

@Composable
private fun Terminals(app: App, go: Navigation, connection: Connection, state: Connection.State, tab: Tab?, asking: Boolean) {
    val tabs by connection.tabs.collectAsStateWithLifecycle()
    // With Mosh, a terminal is fine without the connection it began with
    val apart = tab?.apart?.collectAsStateWithLifecycle()?.value == true
    val ssh = connection.host.kind.ssh
    var snippets by remember { mutableStateOf(false) }
    var forwards by remember { mutableStateOf(false) }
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

    val pen = remember(tab) { tab?.let(::Pen) }
    val still = tab?.still?.collectAsStateWithLifecycle()?.value == true
    // It has been put away, or somebody types
    LaunchedEffect(pen, still) { if (!still) pen?.end() }
    DisposableEffect(pen) { onDispose { pen?.end() } }
    val scope = rememberCoroutineScope()
    var keyboard by remember { mutableStateOf(true) }
    // The keys remember what to do when they're pressed. So that has to look at what's true then, and not when they came
    val keyboardThere by rememberUpdatedState(WindowInsets.isImeVisible)
    val shown by rememberUpdatedState(tab)

    fun paste() {
        val text = context.clipboard()
        if (text == null) Toast.makeText(context, R.string.clipboard_empty, Toast.LENGTH_SHORT).show() else shown?.paste(text)
    }

    fun toggleKeyboard() {
        keyboard = false
        if (keyboardThere) return
        scope.launch {
            // If it has closed the keyboard itself, the terminal doesn't know that. So it's told both, one after the other
            repeat(2) { withFrameNanos { } }
            keyboard = true
        }
    }

    LifecycleResumeEffect(tab) {
        app.shown = tab
        app.ringer.forget(connection)
        onPauseOrDispose { app.shown = null }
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
            val files = connection.host.kind != Kind.TELNET
            val end = stringResource(if (connection.host.kind == Kind.PHONE) R.string.close else R.string.disconnect)
            val plan by app.goodbye.plan.collectAsStateWithLifecycle()
            IconButton({ app.goodbye.end(connection) }) {
                // The server is asked what's going on there
                val looking = plan?.let { !it.asking && connection in it.connections } == true
                if (looking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.LinkOff, end)
            }
            if (files) IconButton({ connection.browser.show(tab) }, enabled = connected || apart) { Icon(Icons.Filled.Folder, stringResource(R.string.files)) }
            More(keepKeyboard = true) { close ->
                Item(stringResource(R.string.new_terminal), Icons.Filled.Add, connected) { close(); connection.open() }
                if (files) Item(stringResource(R.string.files), Icons.Filled.Folder, connected || apart) { close(); connection.browser.show(tab) }
                Item(stringResource(R.string.paste), Icons.Filled.ContentPaste, connected || apart) { close(); paste() }
                Item(stringResource(R.string.snippets), Icons.Filled.Code, connected || apart) { close(); snippets = true }
                if (ssh) Item(stringResource(R.string.forwards), Icons.Filled.SwapHoriz, connected) { close(); forwards = true }
                if (tabs.size > 1 && tab != null) Item(stringResource(R.string.close_terminal), Icons.Filled.Close) { close(); app.goodbye.end(connection, tab) }
                Item(stringResource(R.string.settings), Icons.Filled.Settings) { close(); go.go(Page.SETTINGS) }
                Item(end, Icons.Filled.LinkOff) { close(); app.goodbye.end(connection) }
            }
        }
        // Where the keyboard is going to be, not where it's at the moment. So the terminal changes its size only once, and
        // not with every step the keyboard takes on its way
        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.imeAnimationTarget).navigationBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
                val modifiers = remember(connection) { Modifiers() }
                val keys = @Composable {
                    if (tab != null && pen != null) {
                        if (still && pen.works) PenRow(pen, app.settings.twoRows) else KeyRow(tab.emulator, modifiers, app.settings.twoRows, ::paste, ::toggleKeyboard)
                    }
                }
                if (app.settings.keysAbove) keys()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (tab != null && pen != null) {
                        key(tab) { Screen(app, tab, pen, still, modifiers, state is Connection.State.Connected || apart, keyboard, { keyboard = it }, ::paste) }
                    }
                    if (!apart) when (state) {
                        // The question is in the same place
                        is Connection.State.Connecting -> if (!asking) Cover {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.connecting, connection.host.title))
                            TextButton({ app.connections.close(connection) }) { Text(stringResource(R.string.cancel)) }
                        }
                        // What was written last can still be read, and the terminal keeps its size
                        is Connection.State.Returning -> if (!asking) Strip(state.why, connection::hurry)
                        is Connection.State.Lost -> Cover {
                            Text(state.why.text())
                            Button({ connection.connect() }) { Text(stringResource(R.string.reconnect)) }
                            Row {
                                if (connection.host.kind != Kind.PHONE) TextButton({ go.go(Page.SERVER + connection.host.id) }) { Text(stringResource(R.string.edit_server)) }
                                TextButton({ app.connections.close(connection) }) { Text(stringResource(R.string.close)) }
                            }
                        }
                        is Connection.State.Connected -> Unit
                    }
                }
                if (!app.settings.keysAbove) keys()
            }
        }
    }
    if (snippets && tab != null) SnippetSheet(app, go, tab) { snippets = false }
    if (forwards) ForwardSheet(app, connection) { forwards = false }
}

/** Over the terminal, so what was written last can still be read */
@Composable
private fun Cover(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
    androidx.compose.material3.ElevatedCard {
        Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { content() }
    }
}

/** At the top of the terminal, while the connection comes back by itself */
@Composable
private fun Strip(why: Said, now: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    CircularProgressIndicator(Modifier.size(20.dp), MaterialTheme.colorScheme.onTertiaryContainer, strokeWidth = 2.dp)
    Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.returning), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
        Text(why.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
    }
    TextButton(now) { Text(stringResource(R.string.try_now), color = MaterialTheme.colorScheme.onTertiaryContainer) }
}

@Composable
private fun Screen(
    app: App, tab: Tab, pen: Pen, still: Boolean, modifiers: Modifiers, connected: Boolean, keyboard: Boolean, bring: (Boolean) -> Unit, paste: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val colors = app.settings.colors
    val focus = remember { FocusRequester() }
    val keyboardThere = WindowInsets.isImeVisible
    var selection by remember { mutableStateOf<SelectionController?>(null) }
    var area by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Where the menu is open
    var menu by remember { mutableStateOf<Offset?>(null) }
    var closed by remember { mutableStateOf(0L) }
    // While it's us who touches the terminal
    var ours by remember { mutableStateOf(false) }

    fun close() {
        menu = null
        closed = SystemClock.uptimeMillis()
    }

    val margin = with(LocalDensity.current) { app.settings.margin.dp.toPx() }
    val near = with(LocalDensity.current) { 24.dp.toPx() }

    /** Without the pen: the word there, with handles to take more or less */
    fun word(place: Offset) {
        val root = area?.takeIf { it.isAttached }?.localToRoot(place) ?: return
        // If the keyboard is away, it shouldn't come up only because of this
        if (!keyboardThere) bring(false)
        ours = true
        scope.launch {
            withFrameNanos { }
            view.doubleTap(root)
            selection?.setSelectionMode(SelectionMode.CHARACTER)
            ours = false
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(tab.colors.background)).onGloballyPositioned { area = it }.rightClick(
            on = { !still },
            // A tap next to the menu only closes it
            busy = { !ours && (menu != null || SystemClock.uptimeMillis() - closed < 150).also { if (it) close() } },
            // What's there, and nothing if nothing is there
            twice = {
                pen.works && !ours && run {
                    pen.begin()
                    if (!pen.tap(it - Offset(margin, margin), near)) pen.end()
                    true
                }
            },
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            menu = it
        },
    ) {
        NoLongPress {
            Terminal(
                terminalEmulator = tab.emulator,
                modifier = Modifier.fillMaxSize().padding(app.settings.margin.dp).testTag("terminal"),
                initialFontSize = app.settings.textSize.sp,
                backgroundColor = Color(colors.background),
                foregroundColor = Color(colors.text),
                keyboardEnabled = true,
                // A tap brings it back after it was closed
                showSoftKeyboard = keyboard,
                focusRequester = focus,
                onTerminalTap = {
                    if (!ours) {
                        bring(true)
                        focus.requestFocus()
                    }
                },
                modifierManager = modifiers,
                onSelectionControllerAvailable = {
                    selection = it
                    pen.take(it)
                },
                onHyperlinkClick = { address ->
                    val uri = address.toUri()
                    if (!ours && uri.scheme in setOf("http", "https")) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                },
                onPasteRequest = paste,
                onInterceptKey = {
                    // As in the terminals on a computer
                    val wanted = it.isCtrlPressed && it.isShiftPressed && it.key == Key.V
                    if (wanted && it.type == KeyEventType.KeyDown) paste()
                    wanted
                },
                resizeSuspended = somethingInFront(),
            )
        }
        if (still && pen.works) PenLayer(pen, Modifier.padding(app.settings.margin.dp))
        BackHandler(menu != null) { close() }
        Box(Modifier.offset { (menu ?: Offset.Zero).round() }.size(1.dp)) {
            // Doesn't take the focus, so the keyboard stays where it is
            DropdownMenu(menu != null, ::close, properties = PopupProperties(focusable = false)) {
                val selected = remember { selection?.isSelectionActive == true }
                val place = remember { menu ?: Offset.Zero }
                if (selected) {
                    Item(stringResource(R.string.copy), Icons.Filled.ContentCopy) {
                        close()
                        selection?.copySelection()
                    }
                }
                Item(stringResource(R.string.paste), Icons.Filled.ContentPaste, connected) {
                    close()
                    selection?.clearSelection()
                    paste()
                }
                if (!selected) {
                    Item(stringResource(R.string.select), Icons.Filled.HighlightAlt) {
                        close()
                        if (pen.works) pen.begin() else word(place)
                    }
                }
                Item(stringResource(R.string.select_all), Icons.Filled.SelectAll) {
                    close()
                    if (pen.works) {
                        pen.begin()
                        pen.all()
                    } else {
                        selection?.selectAll()
                    }
                }
            }
        }
    }
}

@Composable
fun SecretQuestion(question: Question.Secret) {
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
                    Row(Modifier.fillMaxWidth().clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text(stringResource(R.string.remember))
                    }
                }
            }
            BeginHere(focus)
        },
        confirmButton = { TextButton(yes) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ServerQuestion(question: Question.Server) {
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
fun Code(text: String) = Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
