@file:OptIn(ExperimentalLayoutApi::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DataArray
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.Connection
import io.github.eugeniusz_gienek.smoothiessh.Hex
import io.github.eugeniusz_gienek.smoothiessh.MainActivity
import io.github.eugeniusz_gienek.smoothiessh.Paper
import io.github.eugeniusz_gienek.smoothiessh.Paths
import io.github.eugeniusz_gienek.smoothiessh.Phone
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Said
import io.github.eugeniusz_gienek.smoothiessh.Syntax
import io.github.eugeniusz_gienek.smoothiessh.nextSpot
import io.github.eugeniusz_gienek.smoothiessh.said
import io.github.eugeniusz_gienek.smoothiessh.spotBefore
import io.github.eugeniusz_gienek.smoothiessh.spots
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A text, to read it and to change it */
@Composable
fun EditorPage(app: App, go: Navigation, id: String) {
    var paper by remember(id) { mutableStateOf<Paper?>(null) }
    LaunchedEffect(id) {
        // If Android has ended the app in the meantime, there's only something left of it if it was changed
        val found = app.desk.find(id)
        found?.wake()
        if (found == null) go.back() else paper = found
    }
    paper?.let { Editor(app, go, it) }
}

/** What somebody is looking for in it */
private class Search(val from: Int, replacing: Boolean) {
    var what by mutableStateOf("")
    var with by mutableStateOf("")
    var exactly by mutableStateOf(false)
    var replacing by mutableStateOf(replacing)
    var spots by mutableStateOf(IntArray(0))
    var now by mutableIntStateOf(-1)
}

@Composable
private fun Editor(app: App, go: Navigation, paper: Paper) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = app.settings
    val connections by app.connections.list.collectAsStateWithLifecycle()
    val connection = connections.find { it.host.id == paper.server }
    val connected by remember(connection) { connection?.state ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val question by remember(connection) { connection?.question ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val ready = paper.state == Paper.State.Ready
    val reachable = remember(connection, connected) { paper.reachable }
    var pad by remember { mutableStateOf<Pad?>(null) }
    var search by remember { mutableStateOf<Search?>(null) }
    var place by remember { mutableStateOf(1 to 1) }
    // Something in front of it
    var closing by remember { mutableStateOf(false) }
    var elsewhere by remember { mutableStateOf(false) }
    var line by remember { mutableStateOf(false) }
    var look by remember { mutableStateOf(false) }
    var anew by remember { mutableStateOf(false) }
    // From a text to its bytes, or back
    var turning by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val hex = paper.hex
    val eye = remember(hex) { hex?.let { Eye(paper, it) } }
    // It's closed as soon as it's saved
    var leaving by remember { mutableStateOf(false) }

    fun say(text: Int, vararg args: Any) = Toast.makeText(context, Said(text, *args).text(context), Toast.LENGTH_SHORT).show()

    fun leave() {
        app.desk.close(paper)
        go.back()
    }

    fun close() = if (paper.changed) closing = true else leave()

    fun save(wish: Paper.Wish = Paper.Wish(paper.path, paper.root)) {
        scope.launch {
            if (paper.save(wish)) {
                say(R.string.editor_saved)
                if (leaving) leave()
            }
        }
    }

    fun turn() = if (paper.changed) turning = true else paper.load(bytes = hex == null)

    val toPhone = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    paper.copyTo(uri)
                    say(R.string.editor_copied)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, e.said().text(context), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(paper.trouble) {
        paper.trouble?.let { Toast.makeText(context, it.text(context), Toast.LENGTH_LONG).show() }
        paper.trouble = null
    }

    LifecycleResumeEffect(connection) {
        connection?.watched?.value = true
        onPauseOrDispose {
            connection?.watched?.value = false
            // Android could end the app from now on
            app.scope.launch { paper.keep() }
        }
    }
    DisposableEffect(Unit) {
        MainActivity.editorVisible = true
        onDispose { MainActivity.editorVisible = false }
    }

    if (elsewhere) {
        SaveAs(paper, {
            elsewhere = false
            leaving = false
        }) { path ->
            elsewhere = false
            save(Paper.Wish(path, paper.root))
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(::close)
                Column(Modifier.weight(1f)) {
                    // As on a computer, the dot says that there's something to be saved
                    Text(if (paper.changed) "• ${paper.name}" else paper.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull("root".takeIf { paper.root }, paper.where, Paths.parent(paper.path)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (paper.root) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val whole = ready && paper.part == null && !paper.fixed
                if (whole && !paper.locked) {
                    IconButton({ paper.undo() }, enabled = paper.canUndo && !paper.unsure) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                    IconButton({ paper.redo() }, enabled = paper.canRedo && !paper.unsure) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                }
                if (whole && hex != null && paper.locked) {
                    IconButton({ paper.locked = false }) { Icon(Icons.Filled.Edit, stringResource(R.string.edit_bytes)) }
                } else if (whole) {
                    if (paper.saving) {
                        Box(Modifier.size(48.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    } else {
                        IconButton({ save() }, enabled = paper.changed || paper.fresh) { Icon(Icons.Filled.Save, stringResource(R.string.save)) }
                    }
                }
                if (ready && hex != null && eye != null) {
                    More { close ->
                        Item(stringResource(R.string.find), Icons.Filled.Search) { close(); search = Search(0, false) }
                        Item(stringResource(R.string.go_to_byte), Icons.Filled.Numbers, hex.length > 0) { close(); line = true }
                        Item(stringResource(R.string.show_begin), Icons.Filled.VerticalAlignTop) { close(); paper.wanted = 0 }
                        Item(stringResource(R.string.show_end), Icons.Filled.VerticalAlignBottom) {
                            close()
                            scope.launch {
                                paper.findEnd()
                                paper.wanted = maxOf(0, hex.length - 1)
                            }
                        }
                        if (whole && !paper.locked) Item(stringResource(R.string.write_text), Icons.Filled.TextFields) { close(); writing = true }
                        HorizontalDivider()
                        if (whole) {
                            Item(stringResource(R.string.save_as), Icons.Filled.SaveAs, reachable) { close(); elsewhere = true }
                            Item(stringResource(R.string.save_copy), Icons.Filled.PhoneAndroid) { close(); toPhone.launch(paper.name) }
                        }
                        Item(stringResource(R.string.read_again), Icons.Filled.Refresh, reachable) { close(); if (paper.changed) anew = true else paper.load() }
                        Item(stringResource(R.string.show_text), Icons.Filled.EditNote, reachable) { close(); turn() }
                        HorizontalDivider()
                        if (whole) DropdownMenuItem({ Text(stringResource(R.string.read_only)) }, { close(); paper.locked = !paper.locked }, leadingIcon = { Checkbox(paper.locked, null) })
                        Item(stringResource(R.string.editor_look), Icons.Filled.Palette) { close(); look = true }
                    }
                } else if (ready) {
                    More(keepKeyboard = true) { close ->
                        Item(stringResource(R.string.find), Icons.Filled.Search) { close(); search = Search(pad?.selection()?.first ?: 0, false) }
                        if (whole && !paper.locked) Item(stringResource(R.string.find_replace), Icons.Filled.FindReplace) { close(); search = Search(pad?.selection()?.first ?: 0, true) }
                        Item(stringResource(R.string.go_to_line), Icons.Filled.Numbers) { close(); line = true }
                        Item(stringResource(R.string.select_all), Icons.Filled.SelectAll) {
                            close()
                            pad?.apply {
                                requestFocus()
                                onTextContextMenuItem(android.R.id.selectAll)
                            }
                            if (paper.glass?.let { it.atBegin && it.atEnd } == false) say(R.string.selected_part)
                        }
                        if (paper.glass != null) {
                            Item(stringResource(R.string.show_begin), Icons.Filled.VerticalAlignTop) { close(); paper.goTo(0f) }
                            Item(stringResource(R.string.show_end), Icons.Filled.VerticalAlignBottom) { close(); paper.goTo(1f) }
                        }
                        HorizontalDivider()
                        if (whole) {
                            Item(stringResource(R.string.save_as), Icons.Filled.SaveAs, reachable) { close(); elsewhere = true }
                            Item(stringResource(R.string.save_copy), Icons.Filled.PhoneAndroid) { close(); toPhone.launch(paper.name) }
                            if (!paper.fresh) Item(stringResource(R.string.read_again), Icons.Filled.Refresh, reachable) { close(); if (paper.changed) anew = true else paper.load() }
                            if (!paper.fresh) Item(stringResource(R.string.show_hex), Icons.Filled.DataArray, reachable) { close(); turn() }
                            HorizontalDivider()
                            DropdownMenuItem({ Text(stringResource(R.string.read_only)) }, { close(); paper.locked = !paper.locked }, leadingIcon = { Checkbox(paper.locked, null) })
                        }
                        DropdownMenuItem(
                            { Text(stringResource(R.string.editor_wrap)) }, { close(); settings.editorWrap = !settings.editorWrap },
                            leadingIcon = { Checkbox(settings.editorWrap, null) },
                        )
                        Item(stringResource(R.string.editor_look), Icons.Filled.Palette) { close(); look = true }
                    }
                }
            }
            Busy(paper.busy)
            search?.let { if (eye != null) HexFind(eye) { search = null } else FindBar(it, paper, pad) { search = null } }
            Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.imeAnimationTarget).navigationBarsPadding()) {
                when (val now = paper.state) {
                    is Paper.State.Ready -> Column(Modifier.fillMaxSize()) {
                        Banner(app, paper, connection, connected, reachable, { save() }, { toPhone.launch(paper.name) }, { context.copy(paper.changes()) }) { anew = true }
                        if (eye != null) {
                            val letters = paper.usual
                            HexPad(eye, settings, remember(letters) { Hex.table(letters) }, Modifier.weight(1f))
                            if (eye.mark != null) HexRange(eye) { digits ->
                                val range = eye.range ?: return@HexRange
                                scope.launch {
                                    val data = paper.part(range.first, (range.last - range.first + 1).toInt()) ?: return@launch
                                    context.copy(if (digits) Hex.text(data) else String(data, charset(letters)).replace('\u0000', ' '))
                                    if (Build.VERSION.SDK_INT < 33) say(R.string.copied)
                                    eye.mark = null
                                }
                            } else {
                                HexStatus(eye)
                            }
                            if (!paper.locked && search == null) HexKeys(eye)
                            return@Column
                        }
                        TheText(app, paper, Modifier.weight(1f), { pad = it }, { row, column -> place = row to column }) { key ->
                            when (key) {
                                KeyEvent.KEYCODE_S -> if (paper.changed || paper.fresh) save()
                                KeyEvent.KEYCODE_F -> search = Search(pad?.selection()?.first ?: 0, false)
                                KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_R -> search = Search(pad?.selection()?.first ?: 0, !paper.locked)
                                KeyEvent.KEYCODE_G, KeyEvent.KEYCODE_L -> line = true
                                else -> return@TheText false
                            }
                            true
                        }
                        val field = pad
                        if (WindowInsets.isImeVisible && search == null && field != null && !paper.locked) PadKeys(field, settings.twoRows) else Status(paper, field, place)
                    }
                    is Paper.State.Resting, is Paper.State.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(48.dp), Alignment.Center) {
                        val total = (now as? Paper.State.Loading)?.total ?: 0
                        if (total > 100_000) LinearProgressIndicator({ ((now as Paper.State.Loading).done.toFloat() / total).coerceIn(0f, 1f) }) else CircularProgressIndicator()
                    }
                    is Paper.State.Failed -> Instead(now.why.text(), if (paper.replaced) stringResource(R.string.way_replaced_more) else null) {
                        if (paper.replaced) {
                            Button({ context.copy(paper.changes()) }) { Text(stringResource(R.string.copy_changes)) }
                            TextButton({ anew = true }) { Text(stringResource(R.string.read_again)) }
                        }
                        if (now.forbidden) Button({ paper.load(asRoot = true) }) { Text(stringResource(R.string.open_sudo)) }
                        if (!reachable && connection != null) Button({ connection.connect() }) { Text(stringResource(R.string.reconnect)) }
                        TextButton({ paper.wake() }) { Text(stringResource(R.string.try_again)) }
                        TextButton(::leave) { Text(stringResource(R.string.close)) }
                    }
                    is Paper.State.Big -> Instead(stringResource(R.string.too_big), stringResource(R.string.too_big_more, Formatter.formatShortFileSize(context, now.size))) {
                        Button({ paper.load(end = true) }) { Text(stringResource(R.string.show_end)) }
                        Button({ paper.load(end = false) }) { Text(stringResource(R.string.show_begin)) }
                        Button({ paper.load(bytes = true) }) { Text(stringResource(R.string.open_hex)) }
                        TextButton(::leave) { Text(stringResource(R.string.close)) }
                    }
                    is Paper.State.Strange -> Instead(stringResource(R.string.no_text), stringResource(R.string.no_text_more)) {
                        Button({ paper.load(bytes = true) }) { Text(stringResource(R.string.open_hex)) }
                        TextButton(::leave) { Text(stringResource(R.string.back)) }
                    }
                }
            }
        }
        BackHandler { if (search != null) search = null else close() }
    }

    if (closing) {
        Choice(stringResource(R.string.close_title, paper.name), stringResource(if (paper.half) R.string.half_saved else R.string.close_more), { closing = false }) {
            it(stringResource(R.string.save)) {
                leaving = true
                save()
            }
            it(stringResource(R.string.keep_later), ::leave)
            it(stringResource(R.string.discard)) {
                app.desk.remove(paper)
                go.back()
            }
        }
    }
    if (anew) Ask(stringResource(R.string.read_again), stringResource(if (paper.half) R.string.half_saved else R.string.read_again_more), stringResource(R.string.discard), { anew = false }, danger = true) { paper.load() }
    if (turning) {
        Ask(stringResource(R.string.turn_title), stringResource(R.string.turn_more), stringResource(R.string.save), { turning = false }) {
            scope.launch { if (paper.save()) paper.load(bytes = hex == null) }
        }
    }
    if (writing && hex != null && eye != null) {
        AskName(stringResource(R.string.write_text), stringResource(R.string.write_text_more, "0x%X".format(eye.cursor)), "", { writing = false }, { it.isNotEmpty() }) { text ->
            paper.bytesLater { it.write(eye.cursor, paper.encode(text)) }
        }
    }
    if (line && hex != null) {
        GoToByte(hex.length - 1, { line = false }) { paper.wanted = it }
    } else if (line) {
        val rows = pad?.rowCount ?: 1
        GoToLine(if (paper.glass == null) rows else null, { line = false }) {
            val row = paper.above?.let { above -> it - 1 - above }
            if (paper.glass == null || row != null && row in 0 until rows) pad?.showRow(row!!.toInt()) else paper.goToLine(it - 1)
        }
    }
    if (look) Sheet({ look = false }) { EditorLook(settings) }
    paper.obstacle?.let { now ->
        InTheWay(paper, now, {
            paper.obstacle = null
            leaving = false
        }, { paper.obstacle = null }, { elsewhere = true }, {
            leaving = false
            toPhone.launch(paper.name)
        }, {
            paper.saveLater(now.wish)
            if (leaving) leave()
        }, { anew = true }, { context.copy(paper.changes()) }, ::save)
    }
    Questions(question)
}

/** The text itself */
@Composable
private fun TheText(app: App, paper: Paper, modifier: Modifier, there: (Pad?) -> Unit, moved: (Int, Int) -> Unit, shortcut: (Int) -> Boolean) {
    val settings = app.settings
    val context = LocalContext.current
    val ink = ink(settings)
    val font = settings.editorFont
    val face = remember(font) { font.typeface(context) }
    val name = paper.name
    var pad by remember(paper) { mutableStateOf<Pad?>(null) }
    val version = paper.version
    val syntax = remember(paper.path, paper.part) { Syntax.of(paper.path, paper.text.subSequence(0, minOf(paper.text.length, 300)).toString()) }
    LaunchedEffect(pad, version, syntax, settings.editorHues) {
        val field = pad ?: return@LaunchedEffect
        if (syntax == null || !settings.editorHues) {
            field.parts(IntArray(0), version)
        } else {
            // Not after every letter
            if (paper.canUndo) delay(80)
            val text = paper.text.toString()
            field.parts(withContext(Dispatchers.Default) { syntax.read(text) }, version)
        }
    }
    Box(modifier.fillMaxWidth()) {
        androidx.compose.runtime.key(paper) { AndroidView(
            { Pad(it, paper).also { new -> pad = new } },
            // The line at the top is only half there, and its number would be on the banner
            Modifier.fillMaxSize().clipToBounds().testTag("editor").semantics { contentDescription = name },
            onRelease = { there(null) },
        ) {
            it.moved = moved
            it.zoomed = { by -> settings.editorSize = ((settings.editorSize * by) * 2).toInt().coerceIn(12, 60) / 2f }
            it.shortcut = shortcut
            it.above = paper.above
            it.refused = { letter -> Toast.makeText(context, Said(R.string.letter_missing, paper.writing.letters, letter).text(context), Toast.LENGTH_SHORT).show() }
            it.look(ink, face, settings.editorSize, settings.editorWrap, settings.editorNumbers && paper.part?.end != true, paper.locked || paper.part != null)
            there(it)
        } }
        pad?.takeIf { paper.glass != null }?.let { Elevator({ it.part }, Modifier.align(Alignment.TopEnd), paper::goTo) }
    }
}

/** For the way through a big file. What's dragged is where it goes, as soon as the finger is gone */
@Composable
fun Elevator(part: () -> Float, modifier: Modifier, go: (Float) -> Unit) {
    var room by remember { mutableIntStateOf(0) }
    var wanted by remember { mutableStateOf<Float?>(null) }
    val name = stringResource(R.string.place_in_file)
    val density = LocalDensity.current
    val size = with(density) { 56.dp.roundToPx() }
    val ways = maxOf(1, room - size)
    val now by rememberUpdatedState(part)
    Box(modifier.fillMaxHeight().onSizeChanged { room = it.height }) {
        Row(
            Modifier.offset { IntOffset(0, ((wanted ?: part()) * ways).roundToInt()) }.height(56.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            wanted?.let {
                Text(
                    "${(it * 100).roundToInt()} %",
                    Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 12.dp, vertical = 6.dp),
                    MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
            Box(
                Modifier.fillMaxHeight().width(28.dp).systemGestureExclusion().testTag("elevator").semantics { contentDescription = name }.pointerInput(ways) {
                    detectVerticalDragGestures(
                        onDragStart = { wanted = now() },
                        onDragEnd = {
                            wanted?.let(go)
                            wanted = null
                        },
                        onDragCancel = { wanted = null },
                    ) { change, by ->
                        change.consume()
                        wanted = ((wanted ?: now()) + by / ways).coerceIn(0f, 1f)
                    }
                },
                Alignment.CenterEnd,
            ) {
                Box(Modifier.padding(end = 4.dp).width(if (wanted == null) 6.dp else 10.dp).height(48.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = if (wanted == null) 0.6f else 1f)))
            }
        }
    }
}

/** Only if it takes longer than a moment */
@Composable
private fun Busy(busy: Boolean) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) delay(400)
        shown = busy
    }
    if (shown) LinearProgressIndicator(Modifier.fillMaxWidth())
}

/** What somebody should know while writing */
@Composable
private fun Banner(app: App, paper: Paper, connection: Connection?, state: Connection.State?, reachable: Boolean, save: () -> Unit, copy: () -> Unit, changes: () -> Unit, discard: () -> Unit) {
    val context = LocalContext.current
    val part = paper.part
    val since = paper.since
    val host = app.store.host(paper.server)
    val connect = { if (connection != null) connection.connect() else if (host != null) app.connections.open(host) }
    // If it isn't on its way already
    val gone = !reachable && state !is Connection.State.Returning && state !is Connection.State.Connecting
    if (part != null) {
        val size = Formatter.formatShortFileSize(context, part.size)
        Note(stringResource(if (part.end) R.string.part_end else R.string.part_begin, Formatter.formatShortFileSize(context, Paper.PART.toLong()), size)) {
            TextButton({ paper.load(end = !part.end) }) { Text(stringResource(if (part.end) R.string.show_begin else R.string.show_end)) }
        }
    } else if (paper.replaced) {
        Note(stringResource(R.string.way_replaced, paper.name)) {
            // The other one is in the menu
            if (paper.changed) TextButton(changes) { Text(stringResource(R.string.copy_changes)) } else TextButton({ paper.load() }) { Text(stringResource(R.string.read_again)) }
        }
    } else if (paper.later) {
        Note(stringResource(R.string.saved_later)) {
            TextButton(paper::stopWaiting) { Text(stringResource(R.string.cancel)) }
            if (gone) TextButton({ connect() }) { Text(stringResource(R.string.reconnect)) }
        }
    } else if (!reachable && connection == null && host == null) {
        Note(stringResource(R.string.no_server_any_more)) { TextButton(copy) { Text(stringResource(R.string.save_copy)) } }
    } else if (!reachable && state !is Connection.State.Connecting) {
        Note(stringResource(if (paper.unsure) R.string.half_saved else if (paper.changed) R.string.offline_changed else R.string.offline)) {
            if (state is Connection.State.Returning && connection != null) {
                TextButton(connection::hurry) { Text(stringResource(R.string.try_now)) }
            } else {
                TextButton({ connect() }) { Text(stringResource(R.string.reconnect)) }
            }
        }
    } else if ((paper.half || paper.unsure) && !paper.saving) {
        Note(stringResource(R.string.half_saved)) { TextButton(save) { Text(stringResource(R.string.save)) } }
    } else if (since != null) {
        Note(stringResource(R.string.changes_from, DateUtils.formatDateTime(context, since, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH))) {
            if (!paper.fresh) TextButton(discard) { Text(stringResource(R.string.discard)) }
        }
    }
}

/** While nobody is typing */
@Composable
private fun Status(paper: Paper, pad: Pad?, place: Pair<Int, Int>) = Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 6.dp),
    Arrangement.spacedBy(16.dp),
) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    // Nobody knows which line that is if there's something missing before it
    val above = paper.above
    val where = when {
        paper.part?.end == true -> stringResource(R.string.place_unknown)
        above != null -> stringResource(R.string.place, above + place.first, place.second)
        paper.counting -> stringResource(R.string.place_counting)
        else -> stringResource(R.string.place_unknown)
    }
    Text(where, Modifier.weight(1f), color, style = style, maxLines = 2)
    val glass = paper.glass
    if (glass != null && pad != null) {
        // So it isn't written anew with every line
        val percent by remember(pad) { derivedStateOf { (pad.part * 100).toInt() } }
        Text("$percent % · ${Formatter.formatShortFileSize(LocalContext.current, glass.pieces.length)}", color = color, style = style, maxLines = 1)
    }
    if (paper.locked || paper.part != null) Text(stringResource(R.string.read_only), color = color, style = style, maxLines = 1)
    // Only what isn't usual
    if (paper.writing.windows) Text("CR LF", color = color, style = style, maxLines = 1)
    Text(paper.writing.letters, color = color, style = style, maxLines = 1)
}

private val moves = mapOf(
    "←" to KeyEvent.KEYCODE_DPAD_LEFT, "↓" to KeyEvent.KEYCODE_DPAD_DOWN, "↑" to KeyEvent.KEYCODE_DPAD_UP, "→" to KeyEvent.KEYCODE_DPAD_RIGHT,
    "Home" to KeyEvent.KEYCODE_MOVE_HOME, "End" to KeyEvent.KEYCODE_MOVE_END, "PgUp" to KeyEvent.KEYCODE_PAGE_UP, "PgDn" to KeyEvent.KEYCODE_PAGE_DOWN,
)

/** What phone keyboards hide, or don't have at all */
@Composable
private fun PadKeys(pad: Pad, two: Boolean) {
    var shift by remember { mutableStateOf(false) }
    val held = if (shift) Modifiers.State.KEPT else Modifiers.State.OFF

    fun press(name: String) {
        val code = moves[name]
        when {
            code != null -> pad.press(code, if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
            name == "Tab" -> if (shift) pad.untab() else pad.tab()
            name == "Del" -> pad.press(KeyEvent.KEYCODE_FORWARD_DEL)
            else -> pad.write(name)
        }
    }
    val paste = { pad.onTextContextMenuItem(android.R.id.paste); Unit }
    if (two) {
        // Where they are in the terminal, too
        var more by remember { mutableStateOf(false) }

        @Composable
        fun RowScope.Keys(vararg names: String) {
            for (name in names) Knob(name, repeats = name in moves && name != "Home" && name != "End" || name == "Del") { press(name) }
        }
        Board(
            {
                if (more) Keys("{", "}", "[", "]", "(", ")", "<", ">") else Keys("Tab", "/", "-", "_", "Home", "↑", "End", "PgUp")
                Knob("{#}", if (more) Modifiers.State.KEPT else Modifiers.State.OFF) { more = !more }
            },
            {
                if (more) {
                    Keys("#", "$", "|", "&", "*", "\\", "~", "`")
                } else {
                    Knob("Shift", held) { shift = !shift }
                    Keys("\"", "'", "=", "←", "↓", "→", "PgDn")
                }
                Knob(stringResource(R.string.paste), icon = Icons.Filled.ContentPaste, press = paste)
            },
        )
        return
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(4.dp), Arrangement.spacedBy(4.dp)) {
            Cap("Tab") { press("Tab") }
            Cap("Shift", held) { shift = !shift }
            for (name in listOf("←", "↓", "↑", "→")) Cap(name, repeats = true) { press(name) }
            for (one in "/-_\"'=:#\$") Cap(one.toString()) { press(one.toString()) }
            for (name in listOf("Home", "End")) Cap(name) { press(name) }
            for (one in "{}[]()<>|&*\\~`;@+%!?") Cap(one.toString()) { press(one.toString()) }
            for (name in listOf("PgUp", "PgDn", "Del")) Cap(name, repeats = true) { press(name) }
        }
        IconButton(paste) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.paste)) }
    }
}

@Composable
private fun FindBar(search: Search, paper: Paper, pad: Pad?, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val big = paper.glass != null

    // In a big file, somebody has to look in the parts that aren't here. That takes longer, and nobody knows how many there are
    var looking by remember { mutableStateOf(false) }
    var none by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    val focus = remember { FocusRequester() }

    fun go(to: Int) {
        search.now = to
        if (to >= 0) pad?.show(search.spots[to], search.spots[to] + search.what.length)
        pad?.spots(search.spots, search.what.length, to, paper.version)
    }

    suspend fun far(ahead: Boolean) {
        val what = search.what
        if (what.isEmpty()) return
        looking = true
        try {
            none = !paper.find(what, search.exactly, ahead)
            val spots = paper.text.toString().spots(what, search.exactly)
            search.spots = spots
            search.now = if (none) -1 else spots.binarySearch(pad?.selection()?.first ?: 0).coerceAtLeast(-1)
            pad?.spots(spots, what.length, search.now, paper.version)
        } finally {
            looking = false
        }
    }

    fun next() {
        val from = pad?.selection()?.let { (from, to) -> if (search.now >= 0) maxOf(to, from + 1) else from } ?: 0
        if (!big) return go(search.spots.nextSpot(from))
        val here = search.spots.indexOfFirst { it >= from }
        if (here >= 0) go(here) else if (!looking) scope.launch { far(true) }
    }

    fun before() {
        val from = pad?.selection()?.first ?: 0
        if (!big) return go(search.spots.spotBefore(from))
        val here = search.spots.indexOfLast { it < from }
        if (here >= 0) go(here) else if (!looking) scope.launch { far(false) }
    }

    // What's found, and where to begin. Both change if somebody types on
    var last by remember { mutableStateOf("" to false) }
    LaunchedEffect(search.what, search.exactly, paper.version, pad) {
        val version = paper.version
        val text = paper.text.toString()
        val (what, exactly) = search.what to search.exactly
        val spots = withContext(Dispatchers.Default) { text.spots(what, exactly) }
        search.spots = spots
        if (last != what to exactly) {
            none = false
            val here = if (big) spots.indexOfFirst { it >= minOf(search.from, text.length) } else spots.nextSpot(search.from)
            if (big && here < 0 && what.isNotEmpty()) {
                search.now = -1
                pad?.spots(spots, what.length, -1, version)
                // Not after every letter
                delay(600)
                last = what to exactly
                far(true)
            } else {
                last = what to exactly
                go(here)
            }
        } else {
            search.now = spots.binarySearch(pad?.selection()?.first ?: 0).coerceAtLeast(-1)
            pad?.spots(spots, what.length, search.now, version)
        }
    }
    DisposableEffect(pad) { onDispose { pad?.spots(IntArray(0), 0, -1, paper.version) } }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(search.what, { search.what = it }, stringResource(R.string.find), Modifier.weight(1f).focusRequester(focus), ImeAction.Search, ::next) {
                if (looking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else if (search.what.isNotEmpty() && (!big || none)) {
                    Text(
                        if (search.spots.isEmpty()) "0" else "${search.now + 1}/${search.spots.size}", style = MaterialTheme.typography.bodySmall,
                        color = if (search.spots.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val some = search.spots.isNotEmpty() || big && search.what.isNotEmpty() && !none
            IconButton(::before, enabled = some) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.find_before)) }
            IconButton(::next, enabled = some) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.find_next)) }
            IconButton(close) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
        }
        val some = search.spots.isNotEmpty()
        if (search.replacing) {
            Row(Modifier.padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(search.with, { search.with = it }, stringResource(R.string.replace_with), Modifier.weight(1f), ImeAction.Done, {}) { }
                TextButton({
                    if (search.now < 0) {
                        next()
                    } else {
                        pad?.show(search.spots[search.now], search.spots[search.now] + search.what.length)
                        pad?.write(search.with)
                        // The others are somewhere else now
                        search.spots = paper.text.toString().spots(search.what, search.exactly)
                        search.now = -1
                        next()
                    }
                }, enabled = some) { Text(stringResource(R.string.replace)) }
                TextButton({
                    if (big) {
                        Toast.makeText(context, R.string.replace_big, Toast.LENGTH_LONG).show()
                        return@TextButton
                    }
                    val count = search.spots.size
                    paper.replaceAll(search.spots, search.what.length, search.with)
                    Toast.makeText(context, resources.getQuantityString(R.plurals.replaced, count, count), Toast.LENGTH_SHORT).show()
                }, enabled = some) { Text(stringResource(R.string.replace_all)) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            FilterChip(search.exactly, { search.exactly = !search.exactly }, { Text(stringResource(R.string.exactly)) })
            if (!paper.locked && paper.part == null) FilterChip(search.replacing, { search.replacing = !search.replacing }, { Text(stringResource(R.string.replace)) })
        }
    }
    BeginHere(focus)
}

/** A field that isn't higher than necessary */
@Composable
fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier, action: ImeAction, done: () -> Unit, end: @Composable () -> Unit) = BasicTextField(
    value, change, modifier.semantics { contentDescription = hint },
    textStyle = MaterialTheme.typography.bodyLarge.copy(LocalContentColor.current),
    singleLine = true,
    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = action),
    keyboardActions = KeyboardActions { done() },
    decorationBox = { field ->
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp).height(42.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            end()
        }
    },
)

@Composable
private fun GoToLine(last: Int?, no: () -> Unit, go: (Long) -> Unit) {
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val number = value.toLongOrNull()?.coerceIn(1, last?.toLong() ?: Long.MAX_VALUE)
    val finish = {
        if (number != null) {
            no()
            go(number)
        }
    }
    AlertDialog(
        onDismissRequest = no,
        title = { Text(stringResource(R.string.go_to_line)) },
        text = {
            OutlinedTextField(
                value, { new -> value = new.filter(Char::isDigit).take(if (last == null) 12 else 9) }, Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(if (last == null) stringResource(R.string.line_any) else stringResource(R.string.line_number, last)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { finish() },
            )
            BeginHere(focus)
        },
        confirmButton = { TextButton(finish, enabled = number != null) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(no) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A page with something to say instead of a text, and what one can do about that */
@Composable
private fun Instead(title: String, more: String?, buttons: @Composable () -> Unit) = Column(
    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
    Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Nothing(title, more)
    buttons()
}

/** A question with more than one answer. Each of them closes it */
@Composable
fun Choice(title: String, text: String, no: () -> Unit, chosen: () -> Unit = no, answers: @Composable (@Composable (String, () -> Unit) -> Unit) -> Unit) = AlertDialog(
    onDismissRequest = no,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        Column(horizontalAlignment = Alignment.End) {
            answers { name, click ->
                TextButton({
                    chosen()
                    click()
                }) { Text(name) }
            }
            TextButton(no) { Text(stringResource(R.string.cancel)) }
        }
    },
)

/** Why it isn't saved, and what else one can do */
@Composable
private fun InTheWay(
    paper: Paper, now: Paper.Obstacle, no: () -> Unit, chosen: () -> Unit, elsewhere: () -> Unit, copy: () -> Unit, later: () -> Unit, reload: () -> Unit, changes: () -> Unit,
    save: (Paper.Wish) -> Unit,
) {
    val name = Paths.name(now.wish.path)
    val title = when (now.why) {
        Paper.Why.CHANGED -> stringResource(R.string.way_changed, name)
        Paper.Why.GROWN -> stringResource(R.string.way_grown, name)
        Paper.Why.REPLACED -> stringResource(R.string.way_replaced, paper.name)
        Paper.Why.GONE -> stringResource(R.string.way_gone, name)
        Paper.Why.EXISTS -> stringResource(R.string.way_exists, name)
        Paper.Why.LETTERS -> stringResource(R.string.way_letters, paper.writing.letters)
        Paper.Why.OFFLINE -> stringResource(R.string.way_offline)
        Paper.Why.FORBIDDEN, Paper.Why.OTHER -> stringResource(R.string.way_other, name)
    }
    val text = when (now.why) {
        Paper.Why.CHANGED -> stringResource(R.string.way_changed_more)
        Paper.Why.GROWN -> stringResource(R.string.way_grown_more)
        Paper.Why.REPLACED -> stringResource(R.string.way_replaced_more)
        Paper.Why.GONE -> stringResource(R.string.way_gone_more)
        Paper.Why.EXISTS -> stringResource(R.string.way_exists_more)
        Paper.Why.LETTERS -> stringResource(R.string.way_letters_more)
        Paper.Why.OFFLINE -> stringResource(R.string.way_offline_more)
        Paper.Why.FORBIDDEN, Paper.Why.OTHER -> now.said?.text().orEmpty()
    }
    Choice(title, text, no, chosen) { answer ->
        when (now.why) {
            Paper.Why.CHANGED -> {
                answer(stringResource(R.string.overwrite)) { save(now.wish.copy(anyway = true)) }
                answer(stringResource(R.string.save_as), elsewhere)
                answer(stringResource(R.string.read_again), reload)
            }
            Paper.Why.GROWN -> {
                answer(stringResource(R.string.save_anyway)) { save(now.wish.copy(anyway = true)) }
                answer(stringResource(R.string.save_as), elsewhere)
            }
            Paper.Why.REPLACED -> {
                answer(stringResource(R.string.copy_changes), changes)
                answer(stringResource(R.string.read_again), reload)
            }
            Paper.Why.GONE -> {
                answer(stringResource(R.string.create_again)) { save(now.wish.copy(anyway = true)) }
                answer(stringResource(R.string.save_as), elsewhere)
            }
            Paper.Why.EXISTS -> {
                answer(stringResource(R.string.replace)) { save(now.wish.copy(anyway = true)) }
                answer(stringResource(R.string.other_name), elsewhere)
            }
            Paper.Why.LETTERS -> answer(stringResource(R.string.save_unicode)) { save(now.wish.copy(unicode = true)) }
            Paper.Why.OFFLINE -> {
                answer(stringResource(R.string.save_later), later)
                answer(stringResource(R.string.save_copy), copy)
            }
            Paper.Why.FORBIDDEN, Paper.Why.OTHER -> {
                if (now.why == Paper.Why.OTHER) answer(stringResource(R.string.try_again)) { save(now.wish) }
                if (now.why == Paper.Why.FORBIDDEN && paper.rootCould(now.wish)) answer(stringResource(R.string.save_sudo)) { save(now.wish.copy(root = true)) }
                answer(stringResource(R.string.save_as), elsewhere)
                answer(stringResource(R.string.save_copy), copy)
            }
        }
    }
}
