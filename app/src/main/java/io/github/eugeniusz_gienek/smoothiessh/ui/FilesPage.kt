@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DataArray
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.ChosenFolder
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.DownloadFolder
import io.github.eugeniusz_gienek.smoothiessh.OneFile
import io.github.eugeniusz_gienek.smoothiessh.Kind
import io.github.eugeniusz_gienek.smoothiessh.Order
import io.github.eugeniusz_gienek.smoothiessh.Paths
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.RemoteFile
import io.github.eugeniusz_gienek.smoothiessh.SharedCopies
import io.github.eugeniusz_gienek.smoothiessh.Transfer
import io.github.eugeniusz_gienek.smoothiessh.Transfers
import io.github.eugeniusz_gienek.smoothiessh.TEXT
import io.github.eugeniusz_gienek.smoothiessh.UNKNOWN
import io.github.eugeniusz_gienek.smoothiessh.couldBeText
import io.github.eugeniusz_gienek.smoothiessh.isText
import io.github.eugeniusz_gienek.smoothiessh.nameAndSize
import io.github.eugeniusz_gienek.smoothiessh.typeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The files on the server */
@Composable
fun FilesPage(app: App, go: Navigation, connection: Connection) {
    val browser = connection.browser
    val settings = app.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by connection.state.collectAsStateWithLifecycle()
    val tab by connection.tab.collectAsStateWithLifecycle()
    val incoming by app.incoming.collectAsStateWithLifecycle()
    val transfers by connection.transfers.list.collectAsStateWithLifecycle()
    val all = browser.files
    val shown = remember(all, settings.hiddenFiles, settings.order) { sorted(all.filter { settings.hiddenFiles || !it.hidden }, settings.order) }
    val chosen = shown.filter { it.path in browser.selected }
    val folder = browser.folder

    var sheet by remember { mutableStateOf<RemoteFile?>(null) }
    var delete by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }
    var rename by remember { mutableStateOf<RemoteFile?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var newFile by remember { mutableStateOf(false) }
    // One no other app can open
    var unknown by remember { mutableStateOf<Pair<RemoteFile, Boolean>?>(null) }
    var adding by remember { mutableStateOf(false) }
    var conflict by remember { mutableStateOf<Conflict?>(null) }
    // What the file picker is asked for. The answer comes later
    var saving by remember { mutableStateOf<List<RemoteFile>>(emptyList()) }

    /** Puts files from the phone here, after asking what to do about those that exist already */
    fun upload(uris: List<Uri>) {
        val here = folder ?: return
        scope.launch {
            val files = withContext(Dispatchers.IO) { uris.map { uri -> context.nameAndSize(uri).let { (name, size) -> Transfers.Upload(uri, name, size, false) } } }
            val there = all.map { it.name }.toSet()
            val same = files.filter { it.name in there }.map { it.name }
            if (same.isEmpty()) connection.transfers.upload(different(files, emptySet()), here) else conflict = Conflict(files, there, same, here)
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) upload(it) }
    val pickPlace = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = saving.firstOrNull()
        if (uri != null && file != null) connection.transfers.download(file) { OneFile(context, uri) }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && saving.isNotEmpty()) connection.transfers.download(saving, ChosenFolder(context, uri))
    }

    fun saveElsewhere(files: List<RemoteFile>) {
        saving = files
        browser.selected = emptySet()
        val one = files.singleOrNull()
        if (one != null && !one.folder) pickPlace.launch(one.name) else pickFolder.launch(null)
    }

    fun saveDownloads(files: List<RemoteFile>) {
        browser.selected = emptySet()
        // Up to Android 9 this needs a permission for all files, so it's the picker there
        if (Build.VERSION.SDK_INT >= 29) connection.transfers.download(files, DownloadFolder(context)) else saveElsewhere(files)
    }

    fun edit(path: String, root: Boolean = browser.root, fresh: Boolean = false, bytes: Boolean = false) {
        go.go(Page.EDITOR + app.desk.open(connection.host.id, path, root, fresh, bytes).id)
    }

    fun give(files: List<RemoteFile>, open: Boolean) {
        browser.selected = emptySet()
        val transfer = connection.transfers.download(files, SharedCopies(context))
        val usual = transfer.again
        transfer.again = {
            if (scope.isActive) {
                connection.transfers.forget(transfer)
                give(files, open)
            } else {
                usual()
            }
        }
        scope.launch {
            val uris = runCatching { transfer.result.await() }.getOrDefault(emptyList())
            if (uris.isNotEmpty()) {
                connection.transfers.forget(transfer)
                val type = typeOf(uris[0].lastPathSegment.orEmpty())
                val text = open && withContext(Dispatchers.IO) { context.isText(uris[0]) }
                // Android knows only a few endings, but a config is a text, whatever it's called
                val fine = context.give(uris, open, if (text && type == UNKNOWN) TEXT else type) || text && context.give(uris, true, TEXT)
                if (!fine && open) unknown = files[0] to text
            }
        }
    }

    NoKeyboard()
    BackHandler(browser.selected.isNotEmpty()) { browser.selected = emptySet() }
    LaunchedEffect(state) { if (state is Connection.State.Connected && browser.problem != null) browser.refresh() }

    Scaffold(
        topBar = {
            if (chosen.isEmpty()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(folder?.let { Paths.name(it) } ?: stringResource(R.string.files), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (browser.root) "root · ${connection.host.title}" else connection.host.title, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                                // Nobody should forget about that
                                color = if (browser.root) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = { BackButton { browser.visible = false } },
                    actions = {
                        if (browser.couldBeRoot) {
                            IconToggleButton(browser.root, { browser.become(it) }, enabled = state is Connection.State.Connected, colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = MaterialTheme.colorScheme.error)) {
                                Icon(if (browser.root) Icons.Filled.Shield else Icons.Outlined.Shield, stringResource(R.string.sudo))
                            }
                        }
                        IconButton({ browser.visible = false }) { Icon(Icons.Filled.Terminal, stringResource(R.string.terminal)) }
                        More { close ->
                            Item(stringResource(R.string.terminal_here), Icons.Filled.Terminal, folder != null) {
                                close()
                                if (connection.open(folder) != null) browser.visible = false
                            }
                            Item(stringResource(R.string.copy_path), Icons.Filled.ContentCopy, folder != null) { close(); folder?.let { context.copy(it) } }
                            Item(stringResource(R.string.select_all), Icons.Filled.SelectAll, shown.isNotEmpty()) { close(); browser.selected = shown.map { it.path }.toSet() }
                            Item(stringResource(R.string.refresh), Icons.Filled.Refresh) { close(); browser.refresh() }
                            HorizontalDivider()
                            for ((order, name) in listOf(Order.NAME to R.string.sort_name, Order.DATE to R.string.sort_date, Order.SIZE to R.string.sort_size)) {
                                DropdownMenuItem({ Text(stringResource(name)) }, { close(); settings.order = order }, leadingIcon = { RadioButton(settings.order == order, null) })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                { Text(stringResource(R.string.show_hidden)) }, { close(); settings.hiddenFiles = !settings.hiddenFiles },
                                leadingIcon = { Checkbox(settings.hiddenFiles, null) },
                            )
                            DropdownMenuItem(
                                { Text(stringResource(R.string.follow)) }, { close(); settings.follow = !settings.follow },
                                leadingIcon = { Checkbox(settings.follow, null) },
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.selected, chosen.size, chosen.size)) },
                    navigationIcon = { IconButton({ browser.selected = emptySet() }) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) } },
                    actions = {
                        IconButton({ saveDownloads(chosen) }) { Icon(Icons.Filled.Download, stringResource(R.string.save_downloads)) }
                        IconButton({ give(chosen, false) }) { Icon(Icons.Filled.Share, stringResource(R.string.send)) }
                        IconButton({ delete = chosen }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                        More { close ->
                            Item(stringResource(R.string.save_elsewhere), Icons.Filled.SaveAs) { close(); saveElsewhere(chosen) }
                            Item(stringResource(R.string.select_all), Icons.Filled.SelectAll) { close(); browser.selected = shown.map { it.path }.toSet() }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (chosen.isEmpty() && incoming.isEmpty() && folder != null) {
                FloatingActionButton({ adding = true }) { Icon(Icons.Filled.Add, stringResource(R.string.upload)) }
            }
        },
        bottomBar = { if (transfers.isNotEmpty()) Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding()) { for (one in transfers.takeLast(3)) TransferLine(connection, one) } },
    ) { inside ->
        Column(Modifier.padding(inside).fillMaxSize()) {
            if (folder != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Steps(folder, app.phone.home.path.takeIf { connection.host.kind == Kind.PHONE }, Modifier.weight(1f)) { browser.go(it) }
                    IconButton({ browser.toTerminal(tab) }, enabled = tab != null) { Icon(Icons.Filled.MyLocation, stringResource(R.string.to_terminal)) }
                }
            }
            if (browser.unsure) Note(stringResource(R.string.unsure_place))
            (state as? Connection.State.Lost)?.let { Note(it.why.text()) { TextButton({ connection.connect() }) { Text(stringResource(R.string.reconnect)) } } }
            if (state is Connection.State.Returning) Note(stringResource(R.string.returning)) { TextButton(connection::hurry) { Text(stringResource(R.string.try_now)) } }
            if (state is Connection.State.Connected) browser.problem?.let { Note(it.text()) { TextButton({ browser.problem = null }) { Text(stringResource(R.string.ok)) } } }
            if (incoming.isEmpty()) Unsaved(app, go, connection.host.id)
            if (incoming.isNotEmpty() && folder != null) {
                Note(pluralStringResource(R.plurals.incoming_here, incoming.size, incoming.size)) {
                    TextButton({ app.incoming.value = emptyList() }) { Text(stringResource(R.string.cancel)) }
                    TextButton({
                        upload(incoming)
                        app.incoming.value = emptyList()
                    }) { Text(stringResource(R.string.put_here)) }
                }
            }
            PullToRefreshBox(browser.loading, browser::refresh, Modifier.weight(1f).fillMaxWidth()) {
                // Another folder begins at the top again
                val list = remember(folder) { LazyListState() }
                LazyColumn(Modifier.fillMaxSize().testTag("files"), list, contentPadding = PaddingValues(bottom = 96.dp)) {
                    if (shown.isEmpty() && folder != null && !browser.loading) {
                        item { Nothing(stringResource(if (all.isEmpty()) R.string.empty_folder else R.string.only_hidden), null, Modifier.fillParentMaxSize(), Icons.Filled.FolderOpen) }
                    }
                    items(shown, { it.path }) { file ->
                        val selected = file.path in browser.selected
                        val toggle = { browser.selected = if (selected) browser.selected - file.path else browser.selected + file.path }
                        val waiting = app.desk.papers.any { it.path == file.path && it.server == connection.host.id && it.changed }
                        Line(
                            file.name, if (waiting) stringResource(R.string.unsaved_mark, about(context, file)) else about(context, file),
                            Modifier
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
                                .combinedClickable(onLongClick = toggle) {
                                    when {
                                        chosen.isNotEmpty() -> toggle()
                                        file.folder -> browser.go(file.path)
                                        else -> sheet = file
                                    }
                                },
                            start = {
                                when {
                                    selected -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                                    file.folder -> Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.tertiary)
                                    else -> Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            end = { if (chosen.isEmpty()) IconButton({ sheet = file }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) } },
                        )
                    }
                }
            }
        }
    }

    sheet?.let { file ->
        Sheet({ sheet = null }) { close ->
            Text(file.name, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(about(context, file), Paths.rights(file.mode)).joinToString(" · "),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!file.folder) {
                if (couldBeText(file.name)) Item(stringResource(R.string.open_editor), Icons.Filled.EditNote) { close(); edit(file.path) }
                Item(stringResource(R.string.open_app), Icons.AutoMirrored.Filled.OpenInNew) { close(); give(listOf(file), true) }
                Item(stringResource(R.string.open_hex), Icons.Filled.DataArray) { close(); edit(file.path, bytes = true) }
            }
            if (Build.VERSION.SDK_INT >= 29) Item(stringResource(R.string.save_downloads), Icons.Filled.Download) { close(); saveDownloads(listOf(file)) }
            Item(stringResource(R.string.save_elsewhere), Icons.Filled.SaveAs) { close(); saveElsewhere(listOf(file)) }
            if (!file.folder) Item(stringResource(R.string.send), Icons.Filled.Share) { close(); give(listOf(file), false) }
            HorizontalDivider()
            Item(stringResource(R.string.select), Icons.Filled.CheckCircle) { close(); browser.selected += file.path }
            Item(stringResource(R.string.copy_path), Icons.Filled.ContentCopy) { close(); context.copy(file.path) }
            Item(stringResource(R.string.rename), Icons.Filled.DriveFileRenameOutline) { close(); rename = file }
            Item(stringResource(R.string.delete), Icons.Filled.Delete) { close(); delete = listOf(file) }
        }
    }
    if (adding) {
        Sheet({ adding = false }) { close ->
            Item(stringResource(R.string.upload), Icons.Filled.Upload) { close(); pick.launch(arrayOf("*/*")) }
            Item(stringResource(R.string.new_file), Icons.AutoMirrored.Filled.NoteAdd) { close(); newFile = true }
            Item(stringResource(R.string.new_folder), Icons.Filled.CreateNewFolder) { close(); newFolder = true }
        }
    }
    val name: (String) -> Boolean = ::isFileName
    if (newFile && folder != null) {
        AskName(stringResource(R.string.new_file), stringResource(R.string.file_called), "", { newFile = false }, name) { new ->
            // If it's there already, that one is meant
            val there = all.find { it.name == new }
            if (there?.folder == true) browser.go(there.path) else edit(Paths.join(folder, new), fresh = there == null)
        }
    }
    unknown?.let { (file, text) ->
        Choice(stringResource(R.string.no_app), stringResource(if (text) R.string.no_app_text else R.string.no_app_more), { unknown = null }) { answer ->
            if (text) answer(stringResource(R.string.open_editor)) { edit(file.path) } else answer(stringResource(R.string.open_hex)) { edit(file.path, bytes = true) }
            answer(stringResource(R.string.send)) { give(listOf(file), false) }
            answer(stringResource(R.string.save_elsewhere)) { saveElsewhere(listOf(file)) }
        }
    }
    if (newFolder && folder != null) {
        AskName(stringResource(R.string.new_folder), stringResource(R.string.folder_name), "", { newFolder = false }, name) { new ->
            browser.change { it.newFolder(Paths.join(folder, new)) }
        }
    }
    rename?.let { file ->
        AskName(stringResource(R.string.rename), stringResource(R.string.file_name), file.name, { rename = null }, { name(it) && it != file.name }) { new ->
            browser.change { it.rename(file.path, Paths.join(Paths.parent(file.path) ?: "/", new)) }
        }
    }
    if (delete.isNotEmpty()) {
        val files = delete
        Ask(
            if (files.size == 1) stringResource(R.string.delete_one, files[0].name) else pluralStringResource(R.plurals.delete_several, files.size, files.size),
            stringResource(if (files.any { it.folder && !it.link }) R.string.delete_folder_more else R.string.delete_file_more),
            stringResource(R.string.delete), { delete = emptyList() }, danger = true,
        ) {
            browser.selected = emptySet()
            // With sudo, only what's still there
            val left = files.toMutableList()
            browser.change {
                while (left.isNotEmpty()) {
                    it.delete(left[0])
                    left.removeAt(0)
                }
            }
        }
    }
    browser.denied?.let { denied ->
        val path = denied.folder
        Ask(
            stringResource(R.string.denied), if (path != null) stringResource(R.string.denied_folder, connection.host.user, path) else stringResource(R.string.denied_change, connection.host.user),
            stringResource(R.string.with_sudo), browser::leaveIt,
        ) { browser.become(true, denied.again) }
    }
    conflict?.let { now ->
        AlertDialog(
            onDismissRequest = { conflict = null },
            title = { Text(stringResource(R.string.already_there)) },
            text = { Text(pluralStringResource(R.plurals.already_there_more, now.same.size) + "\n\n" + now.same.take(8).joinToString("\n") + if (now.same.size > 8) "\n…" else "") },
            confirmButton = {
                Row {
                    TextButton({
                        conflict = null
                        connection.transfers.upload(different(now.files, now.there), now.folder)
                    }) { Text(stringResource(R.string.keep_both)) }
                    TextButton({
                        conflict = null
                        connection.transfers.upload(now.files.map { it.copy(replace = it.name in now.same) }, now.folder)
                    }) { Text(stringResource(R.string.replace)) }
                }
            },
            dismissButton = { TextButton({ conflict = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** @property same names that are there already */
private class Conflict(val files: List<Transfers.Upload>, val there: Set<String>, val same: List<String>, val folder: String)

/** With names nothing else has */
private fun different(files: List<Transfers.Upload>, there: Set<String>): List<Transfers.Upload> {
    val taken = there.toMutableSet()
    return files.map { file ->
        val name = Paths.free(file.name, taken)
        taken += name
        file.copy(name = name)
    }
}

private fun sorted(files: List<RemoteFile>, order: Order): List<RemoteFile> {
    val names = compareBy(String.CASE_INSENSITIVE_ORDER, RemoteFile::name).thenBy(RemoteFile::name)
    val folders = compareByDescending(RemoteFile::folder)
    return files.sortedWith(
        when (order) {
            Order.NAME -> folders.then(names)
            // What was changed last, whichever it is: that's what one is looking for
            Order.DATE -> compareByDescending(RemoteFile::time).then(names)
            Order.SIZE -> folders.thenByDescending(RemoteFile::size).then(names)
        },
    )
}

@Composable
private fun about(context: Context, file: RemoteFile): String {
    val date = DateUtils.formatDateTime(context, file.time * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR)
    val size = Formatter.formatShortFileSize(context, file.size)
    return when {
        file.folder && file.link -> stringResource(R.string.folder_link)
        file.folder -> date
        file.link -> stringResource(R.string.file_link, size)
        else -> "$size · $date"
    }
}

/** The way to the folder, each step of it can be tapped */
@Composable
fun Steps(path: String, home: String?, modifier: Modifier = Modifier, go: (String) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Paths.steps(path, home).forEachIndexed { i, (name, to) ->
            if (i > 1) Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                name, Modifier.clickable { go(to) }.padding(horizontal = 6.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = if (to == path) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun Sheet(no: () -> Unit, content: @Composable ColumnScope.(() -> Unit) -> Unit) = ModalBottomSheet(no, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    Column(Modifier.padding(bottom = 16.dp)) { content(no) }
}

/** Something on its way, or how it ended */
@Composable
private fun TransferLine(connection: Connection, transfer: Transfer) {
    val context = LocalContext.current
    val state by transfer.state.collectAsStateWithLifecycle()
    var details by remember { mutableStateOf(false) }
    val label = transfer.label.text()
    val total = state.total
    Column(Modifier.clickable(state.problems.isNotEmpty()) { details = true }) {
        Line(
            stringResource(
                when {
                    state.cancelled -> R.string.transfer_cancelled
                    state.finished && state.copied == 0 -> R.string.as_it_is
                    state.finished && transfer.up -> R.string.uploaded
                    state.finished -> R.string.downloaded
                    transfer.up -> R.string.uploading
                    else -> R.string.downloading
                },
                label,
            ),
            when {
                state.problems.size == 1 -> state.problems[0].second.text()
                state.problems.isNotEmpty() -> pluralStringResource(R.plurals.not_copied, state.problems.size, state.problems.size)
                state.finished -> null
                total != null -> stringResource(R.string.progress, Formatter.formatShortFileSize(context, state.done), Formatter.formatShortFileSize(context, total))
                else -> Formatter.formatShortFileSize(context, state.done)
            },
            end = {
                if (state.denied && connection.browser.couldBeRoot && !connection.browser.root) {
                    TextButton({ connection.browser.become(true, transfer.again) }) { Text(stringResource(R.string.with_sudo)) }
                }
                IconButton({ if (state.finished) connection.transfers.forget(transfer) else transfer.cancel() }) {
                    Icon(Icons.Filled.Close, stringResource(if (state.finished) R.string.close else R.string.cancel))
                }
            },
        )
        if (!state.finished) {
            if (total != null && total > 0) {
                LinearProgressIndicator({ (state.done.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text(stringResource(R.string.not_copied_title)) },
            text = {
                LazyColumn {
                    items(state.problems) { (name, why) ->
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        Text(why.text(), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton({ details = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/**
 * Opens copies of files in another app, or sends them there.
 *
 * @param first what the first one of them is
 * @return false if there's no app for that
 */
private fun Context.give(uris: List<Uri>, open: Boolean, first: String): Boolean {
    val types = (listOf(first) + uris.drop(1).map { typeOf(it.lastPathSegment.orEmpty()) }).toSet()
    val type = types.singleOrNull() ?: "*/*"
    val intent = when {
        open -> Intent(Intent.ACTION_VIEW).setDataAndType(uris[0], type)
        uris.size == 1 -> Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uris[0])
        else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    // The other app may read exactly these, and nothing else
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newUri(contentResolver, null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    try {
        startActivity(if (open) intent else Intent.createChooser(intent, null))
        return true
    } catch (_: ActivityNotFoundException) {
        return false
    }
}

/** What isn't saved yet, on this server or on all of them. It can be forgotten easily otherwise */
@Composable
fun Unsaved(app: App, go: Navigation, server: String? = null) {
    val papers = app.desk.waiting(server)
    var all by remember { mutableStateOf(false) }
    val one = papers.singleOrNull()
    if (one != null) {
        Note(stringResource(R.string.unsaved_one, one.name)) { TextButton({ go.go(Page.EDITOR + one.id) }) { Text(stringResource(R.string.go_on)) } }
    } else if (papers.isNotEmpty()) {
        Note(pluralStringResource(R.plurals.unsaved, papers.size, papers.size)) { TextButton({ all = true }) { Text(stringResource(R.string.show)) } }
    }
    if (all && papers.isNotEmpty()) {
        Sheet({ all = false }) { close ->
            for (paper in papers) {
                Line(
                    paper.name, listOfNotNull(paper.where, Paths.parent(paper.path)).joinToString(" · "),
                    Modifier.clickable {
                        close()
                        go.go(Page.EDITOR + paper.id)
                    },
                    start = { Icon(Icons.Filled.EditNote, null, tint = MaterialTheme.colorScheme.primary) },
                )
            }
        }
    }
}
